package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.LatestRuleEvaluation
import com.js9609.buynowodds.domain.StrategyOptimizer
import com.js9609.buynowodds.domain.StrategyRule
import java.io.File
import java.time.LocalDate
import java.util.Locale

data class AlertRule(
    val id: String,
    val symbol: SymbolItem,
    val rule: StrategyRule,
    val horizonDays: Int,
    val targetPct: Double,
    val expectedHitProb: Double,
    val enabled: Boolean = true,
    val lastNotifiedDate: LocalDate? = null,
    val lastCheckedDate: LocalDate? = null,
    val lastMatched: Boolean? = null,
    val lastDetails: String = "",
    val createdAtMillis: Long = 0L,
) {
    companion object {
        fun stableId(symbol: String, horizonDays: Int, targetPct: Double, rule: StrategyRule): String {
            val normSym = SymbolCatalog.normalizeSymbol(symbol)
            val normTarget = String.format(Locale.US, "%.4f", targetPct)
            return "$normSym|$horizonDays|$normTarget|${rule.encode()}"
        }
    }
}

/** 조건 도달 감시 알림 규칙(최대 20개)을 로컬 TSV 파일에 동기화 + 원자 교체 방식으로 보관한다. */
class AlertStore(private val file: File, private val maxRules: Int = 20) {
    private val lock = Any()

    fun load(): List<AlertRule> = synchronized(lock) { loadUnlocked() }

    private fun loadUnlocked(): List<AlertRule> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val seen = HashSet<String>()
            val out = ArrayList<AlertRule>()
            for (line in file.readLines(Charsets.UTF_8)) {
                if (out.size >= maxRules) break
                val p = line.split("\t")
                if (p.size < 12) continue
                val id = p[0].trim()
                val sym = p[1].trim()
                val name = p[2].trim().ifBlank { sym }
                val market = runCatching { Market.valueOf(p[3].trim()) }
                    .getOrElse { SymbolCatalog.findOrCreate(sym).market }
                val rule = StrategyRule.decode(p[4]) ?: continue
                val horizon = p[5].toIntOrNull()?.takeIf { it in 1..365 } ?: continue
                val targetPct = p[6].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                val expectedHit = p[7].toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
                val enabled = p[8] == "1"
                val lastNotified = p[9].takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val lastChecked = p[10].takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val lastMatched = when (p[11]) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
                val lastDetails = p.getOrNull(12).orEmpty()
                val createdAt = p.getOrNull(13)?.toLongOrNull() ?: 0L
                if (id.isEmpty() || sym.isEmpty() || !seen.add(id)) continue
                out.add(
                    AlertRule(
                        id = id,
                        symbol = SymbolItem(sym, name, market),
                        rule = rule,
                        horizonDays = horizon,
                        targetPct = targetPct,
                        expectedHitProb = expectedHit,
                        enabled = enabled,
                        lastNotifiedDate = lastNotified,
                        lastCheckedDate = lastChecked,
                        lastMatched = lastMatched,
                        lastDetails = lastDetails,
                        createdAtMillis = createdAt,
                    ),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveAll(rules: List<AlertRule>): List<AlertRule> = synchronized(lock) {
        val clean = rules.distinctBy { it.id }.take(maxRules)
        writeUnlocked(clean)
        clean
    }

    fun upsert(rule: AlertRule): List<AlertRule> = synchronized(lock) {
        val cur = loadUnlocked()
        val updated = (listOf(rule) + cur.filterNot { it.id == rule.id }).take(maxRules)
        writeUnlocked(updated)
        updated
    }

    fun remove(id: String): List<AlertRule> = synchronized(lock) {
        val updated = loadUnlocked().filterNot { it.id == id }
        writeUnlocked(updated)
        updated
    }

    fun toggleEnabled(id: String): List<AlertRule> = synchronized(lock) {
        val updated = loadUnlocked().map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        writeUnlocked(updated)
        updated
    }

    private fun writeUnlocked(rules: List<AlertRule>) {
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File.createTempFile("alerts_", ".tmp", parent ?: File("."))
            try {
                val content = rules.joinToString("\n") { r ->
                    listOf(
                        sanitize(r.id),
                        sanitize(r.symbol.symbol),
                        sanitize(r.symbol.name),
                        r.symbol.market.name,
                        sanitize(r.rule.encode()),
                        r.horizonDays.toString(),
                        r.targetPct.toString(),
                        r.expectedHitProb.toString(),
                        if (r.enabled) "1" else "0",
                        r.lastNotifiedDate?.toString().orEmpty(),
                        r.lastCheckedDate?.toString().orEmpty(),
                        when (r.lastMatched) {
                            true -> "1"
                            false -> "0"
                            null -> ""
                        },
                        sanitize(r.lastDetails),
                        r.createdAtMillis.toString(),
                    ).joinToString("\t")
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

data class TriggeredAlert(
    val alert: AlertRule,
    val evaluation: LatestRuleEvaluation,
)

data class AlertCheckSummary(
    val updatedRules: List<AlertRule>,
    val newlyTriggered: List<TriggeredAlert>,
    val checkedCount: Int,
    val failedSymbols: List<String>,
)

/**
 * 등록된 감시 규칙을 종목 단위로 묶어 최신 일봉 1회 조회 후 조건 충족 여부를 일괄 판정한다.
 * 동일 기준일(asOf)에 이미 발송한 알림은 중복 발송하지 않는다.
 */
class AlertEvaluator(
    private val repository: PriceRepository,
    private val store: AlertStore,
) {
    fun evaluateAll(forceRefresh: Boolean = true, cancelToken: CancelToken? = null): AlertCheckSummary {
        val all = store.load()
        val enabled = all.filter { it.enabled }
        if (enabled.isEmpty()) {
            return AlertCheckSummary(all, emptyList(), checkedCount = 0, failedSymbols = emptyList())
        }

        val bySymbol = enabled.groupBy { SymbolCatalog.normalizeSymbol(it.symbol.symbol) }
        val updatedById = all.associateBy { it.id }.toMutableMap()
        val triggered = ArrayList<TriggeredAlert>()
        val failed = ArrayList<String>()
        var checked = 0

        for ((normSym, rulesForSym) in bySymbol) {
            val history = runCatching {
                repository.getHistory(normSym, forceRefresh = forceRefresh, cancelToken = cancelToken)
            }.getOrNull()
            if (history == null) {
                failed.add(normSym)
                continue
            }
            for (rule in rulesForSym) {
                val eval = StrategyOptimizer.evaluateLatest(history.candles, rule.rule)
                checked++
                if (!eval.valid) {
                    updatedById[rule.id] = rule.copy(
                        lastCheckedDate = eval.asOf.takeIf { it != LocalDate.MIN },
                        lastMatched = false,
                        lastDetails = eval.details.joinToString(" · "),
                    )
                    continue
                }
                val isNewTrigger = eval.matched && rule.lastNotifiedDate != eval.asOf
                val updated = rule.copy(
                    lastCheckedDate = eval.asOf,
                    lastMatched = eval.matched,
                    lastNotifiedDate = if (isNewTrigger) eval.asOf else rule.lastNotifiedDate,
                    lastDetails = eval.details.joinToString(" · "),
                )
                updatedById[rule.id] = updated
                if (isNewTrigger) {
                    triggered.add(TriggeredAlert(updated, eval))
                }
            }
        }

        val finalList = all.map { updatedById[it.id] ?: it }
        store.saveAll(finalList)
        return AlertCheckSummary(
            updatedRules = finalList,
            newlyTriggered = triggered,
            checkedCount = checked,
            failedSymbols = failed,
        )
    }
}
