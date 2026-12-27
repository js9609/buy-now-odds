package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.Analyzer
import com.js9609.buynowodds.domain.Candle
import com.js9609.buynowodds.domain.IndicatorType
import java.io.File
import java.time.LocalDate
import java.util.Locale

data class CachedHistory(
    val candles: List<Candle>,
    val fetchedAtMillis: Long,
    val source: String,
    val hasVolumeSchema: Boolean = true,
    val hasOhlcSchema: Boolean = true,
)

interface PriceCache {
    fun read(symbol: String): CachedHistory?
    fun write(symbol: String, history: CachedHistory)
}

/**
 * 종목별 일봉(종가+거래량+고가+저가)을 CSV 파일로 캐싱한다.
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
            val schema = meta.getOrNull(2)
            val hasOhlcSchema = schema == CACHE_SCHEMA_V3
            val hasVolumeSchema = hasOhlcSchema || schema == CACHE_SCHEMA_V2
            val candles = ArrayList<Candle>(lines.size - 1)
            for (i in 1 until lines.size) {
                val parts = lines[i].split(",")
                if (parts.size < 2) continue
                val date = LocalDate.parse(parts[0])
                val close = parts[1].toDouble()
                val volume = parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it > 0.0 }
                val high = parts.getOrNull(3)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it > 0.0 }
                val low = parts.getOrNull(4)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it > 0.0 }
                if (close.isFinite() && close > 0.0) {
                    candles.add(Candle(date, close, volume, high, low))
                }
            }
            if (candles.isEmpty()) null else CachedHistory(candles, fetchedAt, source, hasVolumeSchema, hasOhlcSchema)
        }.getOrNull()
    }

    override fun write(symbol: String, history: CachedHistory) = synchronized(lock) {
        val existing = readUnlocked(symbol)
        if (existing != null && existing.hasOhlcSchema && existing.fetchedAtMillis > history.fetchedAtMillis) {
            return@synchronized
        }
        if (!dir.exists()) dir.mkdirs()
        val tmp = runCatching { File.createTempFile("cache_", ".tmp", dir) }.getOrNull() ?: return@synchronized
        val target = fileFor(symbol)
        runCatching {
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                val cleanSource = history.source.replace('|', ' ').replace('\n', ' ')
                w.append('#').append(cleanSource).append('|')
                    .append(history.fetchedAtMillis.toString()).append('|')
                    .append(CACHE_SCHEMA_V3).append('\n')
                for (c in history.candles) {
                    w.append(c.date.toString()).append(',').append(c.close.toString()).append(',')
                    if (c.volume != null && c.volume.isFinite() && c.volume > 0.0) {
                        w.append(c.volume.toString())
                    }
                    w.append(',')
                    if (c.high != null && c.high.isFinite() && c.high > 0.0) {
                        w.append(c.high.toString())
                    }
                    w.append(',')
                    if (c.low != null && c.low.isFinite() && c.low > 0.0) {
                        w.append(c.low.toString())
                    }
                    w.append('\n')
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { tmp.delete() }
    }

    companion object {
        private const val CACHE_SCHEMA_V2 = "v2"
        private const val CACHE_SCHEMA_V3 = "v3"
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
            val seen = HashSet<String>()
            val out = ArrayList<SymbolItem>(maxItems)
            for (line in file.readLines(Charsets.UTF_8)) {
                if (out.size >= maxItems) break
                val p = line.split("\t")
                if (p.size < 3) continue
                val sym = p[0].trim()
                if (sym.isEmpty() || !seen.add(sym.uppercase(Locale.ROOT))) continue
                val name = p[1].trim().ifBlank { sym }
                val market = runCatching { Market.valueOf(p[2].trim()) }
                    .getOrElse { SymbolCatalog.findOrCreate(sym).market }
                out.add(SymbolItem(sym, name, market))
            }
            out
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

data class UserPrefs(
    val months: Int = 12,
    val targetPct: Double = 5.0,
    val horizons: List<Int> = Analyzer.DEFAULT_HORIZONS,
    val indicators: Set<IndicatorType> = IndicatorType.DEFAULT_SET,
    val favorites: List<SymbolItem> = emptyList(),
)

/** 사용자의 마지막 분석 설정(기간·목표%·보유시점·선택 지표)과 즐겨찾기 종목을 로컬 파일에 원자적으로 저장한다. */
class UserPrefsStore(private val file: File, private val maxFavorites: Int = 12) {
    private val lock = Any()

    fun load(): UserPrefs = synchronized(lock) {
        if (!file.exists()) return@synchronized UserPrefs()
        runCatching {
            val lines = file.readLines(Charsets.UTF_8)
            var months = 12
            var targetPct = 5.0
            var horizons = Analyzer.DEFAULT_HORIZONS
            var indicators = IndicatorType.DEFAULT_SET
            val favs = ArrayList<SymbolItem>()
            val seen = HashSet<String>()
            for (line in lines) {
                val p = line.split("\t")
                when (p.firstOrNull()) {
                    "M" -> p.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { months = it }
                    "T" -> p.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { targetPct = it }
                    "H" -> {
                        val parsed = p.getOrNull(1).orEmpty()
                            .split(",")
                            .mapNotNull { it.trim().toIntOrNull() }
                            .filter { it in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS }
                            .distinct()
                            .sorted()
                            .take(4)
                        if (parsed.isNotEmpty()) horizons = parsed
                    }
                    "I" -> {
                        val parsed = p.getOrNull(1).orEmpty()
                            .split(",")
                            .mapNotNull { token ->
                                runCatching { IndicatorType.valueOf(token.trim()) }.getOrNull()
                            }
                            .toSet()
                        if (parsed.isNotEmpty()) indicators = parsed
                    }
                    "F" -> if (p.size >= 4 && favs.size < maxFavorites) {
                        val sym = p[1].trim()
                        if (sym.isEmpty() || !seen.add(sym.uppercase(Locale.ROOT))) continue
                        val name = p[2].trim().ifBlank { sym }
                        val market = runCatching { Market.valueOf(p[3].trim()) }
                            .getOrElse { SymbolCatalog.findOrCreate(sym).market }
                        favs.add(SymbolItem(sym, name, market))
                    }
                }
            }
            UserPrefs(
                months = months,
                targetPct = targetPct,
                horizons = horizons,
                indicators = indicators,
                favorites = favs,
            )
        }.getOrDefault(UserPrefs())
    }

    fun save(prefs: UserPrefs) = synchronized(lock) {
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File.createTempFile("prefs_", ".tmp", parent ?: File("."))
            try {
                val cleanHorizons = prefs.horizons
                    .filter { it in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS }
                    .distinct()
                    .sorted()
                    .take(4)
                    .ifEmpty { Analyzer.DEFAULT_HORIZONS }
                val cleanIndicators = IndicatorType.ordered(prefs.indicators)
                    .ifEmpty { IndicatorType.ordered(IndicatorType.DEFAULT_SET) }
                val content = buildString {
                    append("M\t").append(prefs.months).append('\n')
                    append("T\t").append(prefs.targetPct).append('\n')
                    append("H\t").append(cleanHorizons.joinToString(",")).append('\n')
                    append("I\t").append(cleanIndicators.joinToString(",") { it.name }).append('\n')
                    for (item in prefs.favorites.take(maxFavorites)) {
                        append("F\t")
                            .append(sanitize(item.symbol)).append('\t')
                            .append(sanitize(item.name)).append('\t')
                            .append(item.market.name).append('\n')
                    }
                }
                tmp.writeText(content, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
    }

    private fun sanitize(s: String): String =
        s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()
}
