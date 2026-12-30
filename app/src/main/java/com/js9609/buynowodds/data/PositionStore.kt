package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.MarketState
import com.js9609.buynowodds.domain.PositionEvaluation
import com.js9609.buynowodds.domain.PositionMonitor
import com.js9609.buynowodds.domain.PositionStatus
import com.js9609.buynowodds.domain.TrackedPosition
import java.io.File
import java.time.LocalDate

/**
 * 가상 보유('지금 샀다고 가정하기') 추적 목록(최대 20개)을
 * 로컬 TSV 파일에 동기화 + 임시파일 원자 교체 방식으로 보관한다.
 */
class PositionStore(private val file: File, private val maxPositions: Int = 20) {
    private val lock = Any()

    fun load(): List<TrackedPosition> = synchronized(lock) { loadUnlocked() }

    private fun loadUnlocked(): List<TrackedPosition> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val seen = HashSet<String>()
            val out = ArrayList<TrackedPosition>()
            for (line in file.readLines(Charsets.UTF_8)) {
                if (out.size >= maxPositions) break
                val p = line.split("\t")
                if (p.size < 25) continue
                val id = p[0].trim()
                val sym = p[1].trim()
                val name = p[2].trim().ifBlank { sym }
                val market = runCatching { Market.valueOf(p[3].trim()) }
                    .getOrElse { SymbolCatalog.findOrCreate(sym).market }
                val entryDate = runCatching { LocalDate.parse(p[4].trim()) }.getOrNull() ?: continue
                val entryPrice = p[5].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: continue
                val targetPct = p[6].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                val horizonDays = p[7].toIntOrNull()?.takeIf { it in 1..365 } ?: continue
                val months = p[8].toIntOrNull()?.takeIf { it > 0 } ?: 12
                val indicators = parseIndicators(p[9])
                val entryHitProb = parseOptDouble(p[10])?.coerceIn(0.0, 1.0)
                val entryBaselineProb = parseOptDouble(p[11])?.coerceIn(0.0, 1.0)
                val entryAvgMae = parseOptDouble(p[12])
                val entryWorstMae = parseOptDouble(p[13])
                val entryAtr14Pct = parseOptDouble(p[14])
                val entryAboveMa20 = parseOptBool(p[15])
                val entryAboveMa200 = parseOptBool(p[16])
                val entryAboveCloud = parseOptBool(p[17])
                val entrySummary = p[18]
                val dailyEnabled = p[19] == "1"
                val lastChecked = parseOptDate(p[20])
                val lastStatus = p[21].takeIf { it.isNotBlank() }?.let { runCatching { PositionStatus.valueOf(it) }.getOrNull() }
                val lastReturnPct = parseOptDouble(p[22])
                val lastHeadline = p[23]
                val lastNotifiedDate = parseOptDate(p[24])
                val lastNotifiedStatus = p.getOrNull(25)?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { PositionStatus.valueOf(it) }.getOrNull() }
                val createdAt = p.getOrNull(26)?.toLongOrNull() ?: 0L

                if (id.isEmpty() || sym.isEmpty() || !seen.add(id)) continue
                out.add(
                    TrackedPosition(
                        id = id,
                        symbol = SymbolItem(sym, name, market),
                        entryDate = entryDate,
                        entryPrice = entryPrice,
                        targetPct = targetPct,
                        horizonDays = horizonDays,
                        months = months,
                        indicators = indicators,
                        entryHitProb = entryHitProb,
                        entryBaselineProb = entryBaselineProb,
                        entryAvgMae = entryAvgMae,
                        entryWorstMae = entryWorstMae,
                        entryAtr14Pct = entryAtr14Pct,
                        entryAboveMa20 = entryAboveMa20,
                        entryAboveMa200 = entryAboveMa200,
                        entryAboveIchimokuCloud = entryAboveCloud,
                        entrySummary = entrySummary,
                        dailyMonitorEnabled = dailyEnabled,
                        lastCheckedDate = lastChecked,
                        lastStatus = lastStatus,
                        lastReturnPct = lastReturnPct,
                        lastHeadline = lastHeadline,
                        lastNotifiedDate = lastNotifiedDate,
                        lastNotifiedStatus = lastNotifiedStatus,
                        createdAtMillis = createdAt,
                    ),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveAll(positions: List<TrackedPosition>): List<TrackedPosition> = synchronized(lock) {
        val clean = positions.distinctBy { it.id }.take(maxPositions)
        writeUnlocked(clean)
        clean
    }

    private fun writeUnlocked(positions: List<TrackedPosition>) {
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File.createTempFile("positions_", ".tmp", parent ?: File("."))
            try {
                val content = positions.joinToString("\n") { pos ->
                    listOf(
                        sanitize(pos.id),
                        sanitize(pos.symbol.symbol),
                        sanitize(pos.symbol.name),
                        pos.symbol.market.name,
                        pos.entryDate.toString(),
                        pos.entryPrice.toString(),
                        pos.targetPct.toString(),
                        pos.horizonDays.toString(),
                        pos.months.toString(),
                        IndicatorType.ordered(pos.indicators).joinToString(",") { it.name },
                        pos.entryHitProb?.toString().orEmpty(),
                        pos.entryBaselineProb?.toString().orEmpty(),
                        pos.entryAvgMae?.toString().orEmpty(),
                        pos.entryWorstMae?.toString().orEmpty(),
                        pos.entryAtr14Pct?.toString().orEmpty(),
                        encodeOptBool(pos.entryAboveMa20),
                        encodeOptBool(pos.entryAboveMa200),
                        encodeOptBool(pos.entryAboveIchimokuCloud),
                        sanitize(pos.entrySummary),
                        if (pos.dailyMonitorEnabled) "1" else "0",
                        pos.lastCheckedDate?.toString().orEmpty(),
                        pos.lastStatus?.name.orEmpty(),
                        pos.lastReturnPct?.toString().orEmpty(),
                        sanitize(pos.lastHeadline),
                        pos.lastNotifiedDate?.toString().orEmpty(),
                        pos.lastNotifiedStatus?.name.orEmpty(),
                        pos.createdAtMillis.toString(),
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

    private fun parseIndicators(raw: String): Set<IndicatorType> {
        val set = raw.split(",")
            .mapNotNull { token -> runCatching { IndicatorType.valueOf(token.trim()) }.getOrNull() }
            .toSet()
        return set.ifEmpty { IndicatorType.DEFAULT_SET }
    }

    private fun parseOptDouble(s: String): Double? =
        s.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun parseOptBool(s: String): Boolean? = when (s.trim()) {
        "1" -> true
        "0" -> false
        else -> null
    }

    private fun encodeOptBool(b: Boolean?): String = when (b) {
        true -> "1"
        false -> "0"
        null -> ""
    }

    private fun parseOptDate(s: String): LocalDate? =
        s.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }

    private fun sanitize(s: String): String =
        s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim()
}

data class TriggeredPositionAlert(
    val position: TrackedPosition,
    val evaluation: PositionEvaluation,
)

data class PositionCheckSummary(
    val updatedPositions: List<TrackedPosition>,
    val evaluationsById: Map<String, PositionEvaluation>,
    val newlyTriggered: List<TriggeredPositionAlert>,
    val checkedCount: Int,
    val failedSymbols: List<String>,
)

/**
 * 등록된 가상 보유 포지션을 종목 단위로 묶어 최신 일봉 1회 조회 후
 * 목표 달성·흐름 변화·유지 점검 리포트를 일괄 산출한다.
 */
class PositionEvaluator(
    private val repository: PriceRepository,
    private val store: PositionStore,
) {
    fun evaluateAll(
        onlyDailyEnabled: Boolean = false,
        forceRefresh: Boolean = true,
        cancelToken: CancelToken? = null,
        summaryBuilder: (MarketState, Set<IndicatorType>) -> String = { _, _ -> "" },
    ): PositionCheckSummary {
        val all = store.load()
        val targets = if (onlyDailyEnabled) all.filter { it.dailyMonitorEnabled } else all
        if (targets.isEmpty()) {
            return PositionCheckSummary(
                updatedPositions = all,
                evaluationsById = emptyMap(),
                newlyTriggered = emptyList(),
                checkedCount = 0,
                failedSymbols = emptyList(),
            )
        }

        val bySymbol = targets.groupBy { SymbolCatalog.normalizeSymbol(it.symbol.symbol) }
        val updatedById = all.associateBy { it.id }.toMutableMap()
        val evaluations = LinkedHashMap<String, PositionEvaluation>()
        val triggered = ArrayList<TriggeredPositionAlert>()
        val failed = ArrayList<String>()
        var checked = 0

        for ((normSym, posList) in bySymbol) {
            val history = runCatching {
                repository.getHistory(normSym, forceRefresh = forceRefresh, cancelToken = cancelToken)
            }.getOrNull()
            if (history == null) {
                failed.add(normSym)
                continue
            }
            for (pos in posList) {
                val eval = PositionMonitor.evaluate(pos, history.candles, summaryBuilder) ?: continue
                checked++
                evaluations[pos.id] = eval
                val shouldNotify = PositionMonitor.shouldNotifyNow(pos, eval)
                val updated = pos.copy(
                    lastCheckedDate = eval.asOf,
                    lastStatus = eval.status,
                    lastReturnPct = eval.returnPct,
                    lastHeadline = eval.headline,
                    lastNotifiedDate = if (shouldNotify) eval.asOf else pos.lastNotifiedDate,
                    lastNotifiedStatus = if (shouldNotify) eval.status else pos.lastNotifiedStatus,
                )
                updatedById[pos.id] = updated
                if (shouldNotify) {
                    triggered.add(TriggeredPositionAlert(updated, eval))
                }
            }
        }

        val finalList = all.map { updatedById[it.id] ?: it }
        store.saveAll(finalList)
        return PositionCheckSummary(
            updatedPositions = finalList,
            evaluationsById = evaluations,
            newlyTriggered = triggered,
            checkedCount = checked,
            failedSymbols = failed,
        )
    }
}
