package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.Candle
import java.io.File
import java.time.LocalDate
import java.util.Locale

data class CachedHistory(
    val candles: List<Candle>,
    val fetchedAtMillis: Long,
    val source: String,
)

interface PriceCache {
    fun read(symbol: String): CachedHistory?
    fun write(symbol: String, history: CachedHistory)
}

/**
 * 종목별 일봉을 CSV 파일로 캐싱한다.
 * 동기화 락 + File.createTempFile + 단조 타임스탬프 검사로 동시 읽기/쓰기 및 역전 덮어쓰기를 방지한다.
 */
class FilePriceCache(private val dir: File) : PriceCache {
    private val lock = Any()

    private fun fileFor(symbol: String): File {
        val norm = symbol.trim().uppercase(Locale.ROOT)
        val safe = buildString(norm.length + 8) {
            for (ch in norm) {
                if (ch.isLetterOrDigit() || ch == '.' || ch == '-') append(ch)
                else append('_').append(ch.code.toString(16))
            }
        }
        return File(dir, "$safe.csv")
    }

    override fun read(symbol: String): CachedHistory? = synchronized(lock) {
        readUnlocked(symbol)
    }

    private fun readUnlocked(symbol: String): CachedHistory? {
        val file = fileFor(symbol)
        if (!file.exists()) return null
        return runCatching {
            val lines = file.readLines(Charsets.UTF_8)
            if (lines.size < 2 || !lines.first().startsWith("#")) return null
            val meta = lines.first().removePrefix("#").split("|")
            if (meta.size < 2) return null
            val source = meta[0]
            val fetchedAt = meta[1].toLong()
            val candles = ArrayList<Candle>(lines.size - 1)
            for (i in 1 until lines.size) {
                val parts = lines[i].split(",")
                if (parts.size != 2) continue
                val date = LocalDate.parse(parts[0])
                val close = parts[1].toDouble()
                if (close.isFinite() && close > 0.0) candles.add(Candle(date, close))
            }
            if (candles.isEmpty()) null else CachedHistory(candles, fetchedAt, source)
        }.getOrNull()
    }

    override fun write(symbol: String, history: CachedHistory) = synchronized(lock) {
        val existing = readUnlocked(symbol)
        if (existing != null && existing.fetchedAtMillis > history.fetchedAtMillis) {
            return@synchronized
        }
        if (!dir.exists()) dir.mkdirs()
        val tmp = runCatching { File.createTempFile("cache_", ".tmp", dir) }.getOrNull() ?: return@synchronized
        val target = fileFor(symbol)
        runCatching {
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                val cleanSource = history.source.replace('|', ' ').replace('\n', ' ')
                w.append('#').append(cleanSource).append('|')
                    .append(history.fetchedAtMillis.toString()).append('\n')
                for (c in history.candles) {
                    w.append(c.date.toString()).append(',').append(c.close.toString()).append('\n')
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { tmp.delete() }
    }
}

/** 최근 조회한 종목을 최대 8개까지 로컬 파일에 원자적으로 보관한다. */
class RecentSymbolsStore(private val file: File, private val maxItems: Int = 8) {
    private val lock = Any()

    fun load(): List<SymbolItem> = synchronized(lock) {
        loadUnlocked()
    }

    private fun loadUnlocked(): List<SymbolItem> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                val p = line.split("\t")
                if (p.size < 3) return@mapNotNull null
                val market = runCatching { Market.valueOf(p[2]) }.getOrDefault(Market.US)
                SymbolItem(p[0], p[1], market)
            }
        }.getOrDefault(emptyList())
    }

    fun record(item: SymbolItem): List<SymbolItem> = synchronized(lock) {
        val updated = (listOf(item) + loadUnlocked().filterNot { it.symbol.equals(item.symbol, true) })
            .take(maxItems)
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File.createTempFile("recent_", ".tmp", parent ?: File("."))
            try {
                tmp.writeText(
                    updated.joinToString("\n") {
                        "${sanitize(it.symbol)}\t${sanitize(it.name)}\t${it.market.name}"
                    },
                    Charsets.UTF_8,
                )
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
        updated
    }

    private fun sanitize(s: String): String =
        s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()
}
