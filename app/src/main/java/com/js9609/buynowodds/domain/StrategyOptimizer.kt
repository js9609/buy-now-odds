package com.js9609.buynowodds.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * 파라미터화된 단일 기술적 지표 조건.
 * 역방향 전략 탐색(StrategyOptimizer)과 일봉 조건 감시(AlertEvaluator)에서 동일 수식을 공유한다.
 */
sealed class AtomicCondition {
    abstract val family: IndicatorType
    abstract val warmupBars: Int
    abstract fun label(): String
    abstract fun encode(): String

    /** RSI(period)가 [minVal, maxVal) 구간에 속함 (maxVal >= 100이면 상한 포함). */
    data class RsiZone(
        val period: Int,
        val minVal: Double,
        val maxVal: Double,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.RSI
        override val warmupBars: Int = period + 1
        override fun label(): String = when {
            minVal <= 0.0 -> "RSI($period) ${fmtInt(maxVal)} 미만"
            maxVal >= 100.0 -> "RSI($period) ${fmtInt(minVal)} 이상"
            else -> "RSI($period) ${fmtInt(minVal)}~${fmtInt(maxVal)}"
        }

        override fun encode(): String = "RSI:$period:${fmtInt(minVal)}:${fmtInt(maxVal)}"
    }

    /** MACD(fast, slow, signal)의 4분류 구간(0:상승 강화, 1:상승 둔화, 2:하락 반등, 3:하락 강화). */
    data class MacdZone(
        val fast: Int,
        val slow: Int,
        val signal: Int,
        val bucket: Int,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.MACD
        override val warmupBars: Int = slow + signal - 1
        override fun label(): String = "MACD($fast,$slow,$signal) ${MacdState.LABELS[bucket]}"
        override fun encode(): String = "MACD:$fast:$slow:$signal:$bucket"
    }

    /** 볼린저밴드(period, ±multσ)의 %B 4분류 구간(0:하단 이탈, 1:하단~중앙, 2:중앙~상단, 3:상단 돌파). */
    data class BollingerZone(
        val period: Int,
        val mult: Double,
        val bucket: Int,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.BOLLINGER
        override val warmupBars: Int = period
        override fun label(): String {
            val mStr = if (mult == mult.toInt().toDouble()) mult.toInt().toString()
            else String.format(Locale.US, "%.1f", mult)
            return "볼린저($period, ${mStr}σ) ${BollingerState.LABELS[bucket]}"
        }

        override fun encode(): String = "BB:$period:${String.format(Locale.US, "%.1f", mult)}:$bucket"
    }

    /** 거래량 비율(period일 평균 대비) 조건. maxRatio가 null이면 하한(이상), minRatio가 0이면 상한(미만). */
    data class VolumeZone(
        val period: Int,
        val minRatio: Double,
        val maxRatio: Double?,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.VOLUME
        override val warmupBars: Int = period
        override fun label(): String = when {
            maxRatio != null && minRatio <= 0.0 -> "거래량(${period}일) ${fmtRatio(maxRatio)}배 미만"
            maxRatio == null -> "거래량(${period}일) ${fmtRatio(minRatio)}배 이상"
            else -> "거래량(${period}일) ${fmtRatio(minRatio)}~${fmtRatio(maxRatio)}배"
        }

        override fun encode(): String =
            "VOL:$period:${fmtRatio(minRatio)}:${maxRatio?.let(::fmtRatio) ?: "INF"}"
    }

    /** 단기 이평선이 장기 이평선 위(above=true) 또는 아래(above=false). */
    data class MaCross(
        val shortPeriod: Int,
        val longPeriod: Int,
        val above: Boolean,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.MA
        override val warmupBars: Int = longPeriod
        override fun label(): String =
            "${shortPeriod}일선 ${if (above) ">" else "<"} ${longPeriod}일선"

        override fun encode(): String = "MA:$shortPeriod:$longPeriod:${if (above) 1 else 0}"
    }

    /** 종가가 특정 이평선 위(above=true) 또는 아래(above=false). */
    data class CloseVsMa(
        val period: Int,
        val above: Boolean,
    ) : AtomicCondition() {
        override val family: IndicatorType = IndicatorType.MA
        override val warmupBars: Int = period
        override fun label(): String =
            "종가 ${if (above) ">" else "<"} ${period}일선"

        override fun encode(): String = "CMA:$period:${if (above) 1 else 0}"
    }

    companion object {
        private fun fmtInt(v: Double): String =
            if (v == v.toInt().toDouble()) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

        private fun fmtRatio(v: Double): String = String.format(Locale.US, "%.1f", v)

        fun decode(raw: String): AtomicCondition? {
            val p = raw.trim().split(":")
            return when (p.firstOrNull()) {
                "RSI" -> {
                    val period = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 2..100 } ?: return null
                    val minV = p.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                    val maxV = p.getOrNull(3)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > minV } ?: return null
                    RsiZone(period, minV, maxV)
                }
                "MACD" -> {
                    val fast = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 2..50 } ?: return null
                    val slow = p.getOrNull(2)?.toIntOrNull()?.takeIf { it > fast && it <= 120 } ?: return null
                    val sig = p.getOrNull(3)?.toIntOrNull()?.takeIf { it in 2..50 } ?: return null
                    val b = p.getOrNull(4)?.toIntOrNull()?.takeIf { it in MacdState.LABELS.indices } ?: return null
                    MacdZone(fast, slow, sig, b)
                }
                "BB" -> {
                    val period = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 5..120 } ?: return null
                    val mult = p.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return null
                    val b = p.getOrNull(3)?.toIntOrNull()?.takeIf { it in BollingerState.LABELS.indices } ?: return null
                    BollingerZone(period, mult, b)
                }
                "VOL" -> {
                    val period = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 5..120 } ?: return null
                    val minR = p.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
                    val maxToken = p.getOrNull(3) ?: return null
                    val maxR = if (maxToken == "INF") null else maxToken.toDoubleOrNull()?.takeIf { it.isFinite() && it > minR } ?: return null
                    VolumeZone(period, minR, maxR)
                }
                "MA" -> {
                    val s = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 2..200 } ?: return null
                    val l = p.getOrNull(2)?.toIntOrNull()?.takeIf { it > s && it <= 300 } ?: return null
                    val above = when (p.getOrNull(3)) {
                        "1" -> true
                        "0" -> false
                        else -> return null
                    }
                    MaCross(s, l, above)
                }
                "CMA" -> {
                    val period = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 2..300 } ?: return null
                    val above = when (p.getOrNull(2)) {
                        "1" -> true
                        "0" -> false
                        else -> return null
                    }
                    CloseVsMa(period, above)
                }
                else -> null
            }
        }
    }
}

/** 1~2개 서로 다른 지표 조건을 결합한 탐색·알림 규칙. */
data class StrategyRule(val conditions: List<AtomicCondition>) {
    init {
        require(conditions.isNotEmpty()) { "StrategyRule must have at least 1 condition" }
    }

    fun label(): String = conditions.joinToString(" + ") { it.label() }
    fun encode(): String = conditions.joinToString("&") { it.encode() }
    val warmupBars: Int get() = conditions.maxOf { it.warmupBars }

    companion object {
        fun decode(raw: String): StrategyRule? {
            val parts = raw.trim().split("&").mapNotNull { AtomicCondition.decode(it) }
            return if (parts.isEmpty()) null else StrategyRule(parts)
        }
    }
}

data class SplitPerformance(
    val n: Int,
    val hits: Int,
    val hitProb: Double,
    val baselineProb: Double,
    val baselineN: Int,
    val meanReturn: Double,
    val clusters: Int,
    val ciLow: Double,
    val ciHigh: Double,
) {
    val edge: Double? get() = if (n > 0 && baselineN > 0) hitProb - baselineProb else null
}

enum class ValidationVerdict(val label: String) {
    PASS("검증 통과"),
    HOLD("검증 보합"),
    WEAK("과최적화 주의"),
}

data class StrategyCandidate(
    val rule: StrategyRule,
    val total: SplitPerformance,
    val train: SplitPerformance,
    val test: SplitPerformance,
    val verdict: ValidationVerdict,
    val trainScore: Double,        // Wilson 하한 - 탐색 기준선 (정렬 기준, Test 미참조)
    val todayMatched: Boolean,
    val todayDetails: List<String>,
)

data class OptimizationReport(
    val asOf: LocalDate,
    val windowStart: LocalDate,
    val months: Int,
    val horizonDays: Int,
    val targetPct: Double,
    val minSamples: Int,
    val minClusters: Int,
    val evaluatedRules: Int,
    val trainStart: LocalDate?,
    val trainEnd: LocalDate?,
    val testStart: LocalDate?,
    val testEnd: LocalDate?,
    val overallBaselineProb: Double,
    val overallBaselineN: Int,
    val candidates: List<StrategyCandidate>,
    val emptyReason: String? = null,
)

data class LatestRuleEvaluation(
    val asOf: LocalDate,
    val close: Double,
    val valid: Boolean,
    val matched: Boolean,
    val details: List<String>,
)

/**
 * 과거 백데이터를 70% 탐색(Train) / 30% 실전 검증(Out-of-Sample Test)으로 엄밀히 분리해
 * 최소 표본(N>=20)·최소 독립 시기(clusters>=5)를 만족하는 최적 파라미터 조건을 탐색한다.
 * 미래 정보 누수 방지를 위해 Train 종료일 이후의 데이터는 순위 산정에 일절 참조하지 않는다.
 */
object StrategyOptimizer {
    const val DEFAULT_MIN_SAMPLES = 20
    const val DEFAULT_MIN_CLUSTERS = 5
    const val DEFAULT_TOP_K = 5

    /** 단일 규칙을 최신 일봉(오늘) 기준으로 평가한다(탐색기 카드 & 일봉 알림 워커 공용). */
    fun evaluateLatest(rawCandles: List<Candle>, rule: StrategyRule): LatestRuleEvaluation {
        val candles = cleanCandles(rawCandles)
        if (candles.isEmpty()) {
            return LatestRuleEvaluation(LocalDate.MIN, 0.0, valid = false, matched = false, details = emptyList())
        }
        val last = candles.lastIndex
        val closes = DoubleArray(candles.size) { candles[it].close }
        val volumes = DoubleArray(candles.size) { candles[it].volume ?: Double.NaN }
        val cache = SeriesCache(closes, volumes)

        var allValid = true
        var allMatched = true
        val details = ArrayList<String>(rule.conditions.size)
        for (cond in rule.conditions) {
            val (valid, matched, desc) = evalSingleAt(cond, last, closes, volumes, cache)
            if (!valid) {
                allValid = false
                allMatched = false
            } else if (!matched) {
                allMatched = false
            }
            details.add(desc)
        }
        return LatestRuleEvaluation(
            asOf = candles[last].date,
            close = closes[last],
            valid = allValid,
            matched = allValid && allMatched,
            details = details,
        )
    }

    fun optimize(
        rawCandles: List<Candle>,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
        minSamples: Int = DEFAULT_MIN_SAMPLES,
        minClusters: Int = DEFAULT_MIN_CLUSTERS,
        topK: Int = DEFAULT_TOP_K,
    ): OptimizationReport {
        require(months > 0) { "months must be positive" }
        require(horizonDays in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS)
        require(targetPct.isFinite())
        require(minSamples >= 5 && minClusters >= 2 && topK >= 1)

        val candles = cleanCandles(rawCandles)
        if (candles.size < 40 + horizonDays) {
            val asOf = candles.lastOrNull()?.date ?: LocalDate.MIN
            return OptimizationReport(
                asOf = asOf,
                windowStart = asOf,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                minSamples = minSamples,
                minClusters = minClusters,
                evaluatedRules = 0,
                trainStart = null, trainEnd = null, testStart = null, testEnd = null,
                overallBaselineProb = 0.0, overallBaselineN = 0,
                candidates = emptyList(),
                emptyReason = "과거 일봉 데이터가 너무 적어 최적 조건을 탐색할 수 없어요.",
            )
        }

        val last = candles.lastIndex
        val asOf = candles[last].date
        val windowStart = asOf.minusMonths(months.toLong())
        val closes = DoubleArray(candles.size) { candles[it].close }
        val volumes = DoubleArray(candles.size) { candles[it].volume ?: Double.NaN }
        val target = targetPct / 100.0
        val cache = SeriesCache(closes, volumes)

        // 선택 기간 내 수익률 계산 가능한 전체 인덱스(보유기간 미래 참조 없음)
        val maxEntry = last - horizonDays
        val windowIndices = ArrayList<Int>()
        for (i in 0..maxEntry) {
            if (candles[i].date >= windowStart) windowIndices.add(i)
        }

        if (windowIndices.size < minSamples) {
            return OptimizationReport(
                asOf = asOf,
                windowStart = windowStart,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                minSamples = minSamples,
                minClusters = minClusters,
                evaluatedRules = 0,
                trainStart = null, trainEnd = null, testStart = null, testEnd = null,
                overallBaselineProb = 0.0, overallBaselineN = windowIndices.size,
                candidates = emptyList(),
                emptyReason = "선택한 기간(${months}개월)의 유효 거래일이 ${windowIndices.size}일뿐이라 최소 ${minSamples}회 조건을 찾을 수 없어요. 1년~5년 이상으로 기간을 넓혀 보세요.",
            )
        }

        // 미리 각 진입일의 수익률과 목표 달성 여부 계산
        val retByIdx = DoubleArray(candles.size) { Double.NaN }
        val hitByIdx = BooleanArray(candles.size)
        for (i in windowIndices) {
            val r = (closes[i + horizonDays] - closes[i]) / closes[i]
            retByIdx[i] = r
            hitByIdx[i] = r >= target
        }

        // 엄밀한 시간순 70/30 분리: Train의 만기일(i + horizonDays)이 Test 시작일(splitCandleIdx)을 침범하지 않도록 격리
        val splitPos = ((windowIndices.size * 7) / 10).coerceIn(1, windowIndices.lastIndex)
        val splitCandleIdx = windowIndices[splitPos]
        val trainEndCandidate = windowIndices.lastOrNull { it + horizonDays <= splitCandleIdx }
        val trainIndices = windowIndices.filter { it + horizonDays <= splitCandleIdx }
        val testIndices = windowIndices.filter { it >= splitCandleIdx }

        val overallBaseHits = windowIndices.count { hitByIdx[it] }
        val overallBaseProb = overallBaseHits.toDouble() / windowIndices.size

        if (trainIndices.size < minSamples / 2 || testIndices.isEmpty()) {
            return OptimizationReport(
                asOf = asOf,
                windowStart = windowStart,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                minSamples = minSamples,
                minClusters = minClusters,
                evaluatedRules = 0,
                trainStart = null, trainEnd = null, testStart = null, testEnd = null,
                overallBaselineProb = overallBaseProb, overallBaselineN = windowIndices.size,
                candidates = emptyList(),
                emptyReason = "선택한 기간이 70/30 탐색·검증으로 나누기에 너무 짧아요. 기간을 넓히거나 보유기간을 줄여 보세요.",
            )
        }

        val minTrainSamples = maxOf(10, (minSamples * 6) / 10) // 기본 minSamples=20 → Train 최소 12회
        val minTrainClusters = maxOf(3, (minClusters * 6) / 10) // 기본 minClusters=5 → Train 최소 3개 시기

        // 탐색 그리드 생성 및 각 단일 조건의 valid/match 마스크 사전 계산
        val grid = buildAtomicGrid()
        data class PreparedAtomic(
            val cond: AtomicCondition,
            val validMask: BooleanArray,
            val matchMask: BooleanArray,
            val totalMatches: Int,
        )

        val prepared = ArrayList<PreparedAtomic>(grid.size)
        for (cond in grid) {
            val validMask = BooleanArray(candles.size)
            val matchMask = BooleanArray(candles.size)
            var totalMatchCount = 0
            for (i in windowIndices) {
                val (v, m) = evalFast(cond, i, closes, volumes, cache)
                validMask[i] = v
                if (v && m) {
                    matchMask[i] = true
                    totalMatchCount++
                }
            }
            // 가지치기: 단일 조건 자체의 전체 검출 횟수가 minSamples 미만이면 2중 조합에서도 절대 불가
            if (totalMatchCount >= minSamples) {
                prepared.add(PreparedAtomic(cond, validMask, matchMask, totalMatchCount))
            }
        }

        val trainStartDate = candles[trainIndices.first()].date
        val trainEndDate = candles[trainEndCandidate ?: trainIndices.last()].date
        val testStartDate = candles[testIndices.first()].date
        val testEndDate = candles[testIndices.last()].date

        var evaluatedCount = 0
        val qualifying = ArrayList<StrategyCandidate>()

        fun evaluateCandidate(
            conditions: List<AtomicCondition>,
            validA: BooleanArray,
            matchA: BooleanArray,
            validB: BooleanArray? = null,
            matchB: BooleanArray? = null,
        ) {
            evaluatedCount++
            // 1) 전체 구간 카운트 & 클러스터 체크
            var totN = 0; var totHits = 0; var totSum = 0.0; var totClusters = 0; var totPrev = -2
            var totBaseN = 0; var totBaseHits = 0
            for (i in windowIndices) {
                val v = validA[i] && (validB == null || validB[i])
                if (!v) continue
                totBaseN++
                if (hitByIdx[i]) totBaseHits++
                val m = matchA[i] && (matchB == null || matchB[i])
                if (m) {
                    totN++
                    if (hitByIdx[i]) totHits++
                    totSum += retByIdx[i]
                    if (i != totPrev + 1) totClusters++
                    totPrev = i
                }
            }
            if (totN < minSamples || totClusters < minClusters || totBaseN == 0) return

            // 2) 앞 70% Train 평가 (순위 산정 전용 — Test 미참조)
            var trN = 0; var trHits = 0; var trSum = 0.0; var trClusters = 0; var trPrev = -2
            var trBaseN = 0; var trBaseHits = 0
            for (i in trainIndices) {
                val v = validA[i] && (validB == null || validB[i])
                if (!v) continue
                trBaseN++
                if (hitByIdx[i]) trBaseHits++
                val m = matchA[i] && (matchB == null || matchB[i])
                if (m) {
                    trN++
                    if (hitByIdx[i]) trHits++
                    trSum += retByIdx[i]
                    if (i != trPrev + 1) trClusters++
                    trPrev = i
                }
            }
            if (trN < minTrainSamples || trClusters < minTrainClusters || trBaseN == 0) return

            val trProb = trHits.toDouble() / trN
            val trBaseProb = trBaseHits.toDouble() / trBaseN
            // 탐색 구간에서도 기준선을 못 넘으면 제외
            if (trProb <= trBaseProb) return

            val (trLo, trHi) = Indicators.wilson(trHits, trN)
            val trainScore = trLo - trBaseProb

            // 3) 최근 30% Test(Out-of-Sample) 검증
            var teN = 0; var teHits = 0; var teSum = 0.0; var teClusters = 0; var tePrev = -2
            var teBaseN = 0; var teBaseHits = 0
            for (i in testIndices) {
                val v = validA[i] && (validB == null || validB[i])
                if (!v) continue
                teBaseN++
                if (hitByIdx[i]) teBaseHits++
                val m = matchA[i] && (matchB == null || matchB[i])
                if (m) {
                    teN++
                    if (hitByIdx[i]) teHits++
                    teSum += retByIdx[i]
                    if (i != tePrev + 1) teClusters++
                    tePrev = i
                }
            }

            val teProb = if (teN == 0) 0.0 else teHits.toDouble() / teN
            val teBaseProb = if (teBaseN == 0) 0.0 else teBaseHits.toDouble() / teBaseN
            val (teLo, teHi) = Indicators.wilson(teHits, teN)
            val (totLo, totHi) = Indicators.wilson(totHits, totN)

            val verdict = when {
                teN < 5 || teBaseN == 0 -> ValidationVerdict.HOLD
                teProb - teBaseProb >= 0.02 -> ValidationVerdict.PASS
                teProb - teBaseProb <= -0.03 -> ValidationVerdict.WEAK
                else -> ValidationVerdict.HOLD
            }

            val rule = StrategyRule(conditions)
            var todayValid = true
            var todayMatched = true
            val todayDetails = ArrayList<String>(conditions.size)
            for (c in conditions) {
                val (v, m, desc) = evalSingleAt(c, last, closes, volumes, cache)
                if (!v) {
                    todayValid = false
                    todayMatched = false
                } else if (!m) {
                    todayMatched = false
                }
                todayDetails.add(desc)
            }

            qualifying.add(
                StrategyCandidate(
                    rule = rule,
                    total = SplitPerformance(
                        n = totN, hits = totHits,
                        hitProb = totHits.toDouble() / totN,
                        baselineProb = totBaseHits.toDouble() / totBaseN,
                        baselineN = totBaseN,
                        meanReturn = totSum / totN,
                        clusters = totClusters,
                        ciLow = totLo, ciHigh = totHi,
                    ),
                    train = SplitPerformance(
                        n = trN, hits = trHits,
                        hitProb = trProb,
                        baselineProb = trBaseProb,
                        baselineN = trBaseN,
                        meanReturn = trSum / trN,
                        clusters = trClusters,
                        ciLow = trLo, ciHigh = trHi,
                    ),
                    test = SplitPerformance(
                        n = teN, hits = teHits,
                        hitProb = teProb,
                        baselineProb = teBaseProb,
                        baselineN = teBaseN,
                        meanReturn = if (teN == 0) 0.0 else teSum / teN,
                        clusters = teClusters,
                        ciLow = teLo, ciHigh = teHi,
                    ),
                    verdict = verdict,
                    trainScore = trainScore,
                    todayMatched = todayValid && todayMatched,
                    todayDetails = todayDetails,
                ),
            )
        }

        // 단일 조건 평가
        for (a in prepared) {
            evaluateCandidate(listOf(a.cond), a.validMask, a.matchMask)
        }
        // 서로 다른 지표 패밀리 간 2중 조합 평가
        for (i in prepared.indices) {
            val a = prepared[i]
            for (j in i + 1 until prepared.size) {
                val b = prepared[j]
                if (a.cond.family == b.cond.family) continue
                evaluateCandidate(
                    listOf(a.cond, b.cond),
                    a.validMask, a.matchMask,
                    b.validMask, b.matchMask,
                )
            }
        }

        // Train 점수(Wilson 하한 - Train 기준선) 내림차순 정렬 후, 동일 지표군 조합 중복은 최대 2개로 제한해 다양성 확보
        qualifying.sortWith(
            compareByDescending<StrategyCandidate> { it.trainScore }
                .thenByDescending { it.train.hitProb }
                .thenByDescending { it.total.n },
        )

        val familyCounts = HashMap<String, Int>()
        val selected = ArrayList<StrategyCandidate>(topK)
        for (cand in qualifying) {
            if (selected.size >= topK) break
            val sig = cand.rule.conditions.map { it.family.name }.sorted().joinToString("+")
            val count = familyCounts.getOrDefault(sig, 0)
            if (count >= 2) continue
            familyCounts[sig] = count + 1
            selected.add(cand)
        }

        val emptyReason = if (selected.isEmpty()) {
            "총 ${evaluatedCount}개 조합을 탐색했지만 최소 ${minSamples}회(독립 시기 ${minClusters}회) 이상이면서 평소보다 승률이 높은 조건을 찾지 못했어요. 분석 기간을 넓히거나 목표 수익률을 조정해 보세요."
        } else null

        return OptimizationReport(
            asOf = asOf,
            windowStart = windowStart,
            months = months,
            horizonDays = horizonDays,
            targetPct = targetPct,
            minSamples = minSamples,
            minClusters = minClusters,
            evaluatedRules = evaluatedCount,
            trainStart = trainStartDate,
            trainEnd = trainEndDate,
            testStart = testStartDate,
            testEnd = testEndDate,
            overallBaselineProb = overallBaseProb,
            overallBaselineN = windowIndices.size,
            candidates = selected,
            emptyReason = emptyReason,
        )
    }

    private fun buildAtomicGrid(): List<AtomicCondition> = buildList {
        // 1) RSI: 기간 7/9/14/21 × 주요 구간
        for (p in listOf(7, 9, 14, 21)) {
            add(AtomicCondition.RsiZone(p, 0.0, 30.0))
            add(AtomicCondition.RsiZone(p, 0.0, 35.0))
            add(AtomicCondition.RsiZone(p, 30.0, 45.0))
            add(AtomicCondition.RsiZone(p, 45.0, 60.0))
            add(AtomicCondition.RsiZone(p, 55.0, 70.0))
            add(AtomicCondition.RsiZone(p, 70.0, 100.0))
        }
        // 2) MACD: 단기(6,13,5) / 표준(12,26,9) / 장기(19,39,9) × 4상태
        for ((f, s, sig) in listOf(Triple(6, 13, 5), Triple(12, 26, 9), Triple(19, 39, 9))) {
            for (b in 0..3) add(AtomicCondition.MacdZone(f, s, sig, b))
        }
        // 3) 볼린저밴드: (10/20) × (1.5σ/2.0σ) × 4구간
        for (p in listOf(10, 20)) {
            for (m in listOf(1.5, 2.0)) {
                for (b in 0..3) add(AtomicCondition.BollingerZone(p, m, b))
            }
        }
        // 4) 거래량 비율: (10/20일) × 침체/유입/급증/폭발
        for (p in listOf(10, 20)) {
            add(AtomicCondition.VolumeZone(p, 0.0, 0.7))
            add(AtomicCondition.VolumeZone(p, 1.3, null))
            add(AtomicCondition.VolumeZone(p, 1.5, null))
            add(AtomicCondition.VolumeZone(p, 2.0, null))
        }
        // 5) 이평선 교차 및 종가-이평선 위치
        for ((s, l) in listOf(5 to 20, 5 to 60, 20 to 60, 20 to 120, 60 to 120)) {
            add(AtomicCondition.MaCross(s, l, above = true))
            add(AtomicCondition.MaCross(s, l, above = false))
        }
        for (p in listOf(5, 20, 60, 120)) {
            add(AtomicCondition.CloseVsMa(p, above = true))
            add(AtomicCondition.CloseVsMa(p, above = false))
        }
    }

    private class SeriesCache(
        private val closes: DoubleArray,
        private val volumes: DoubleArray,
    ) {
        private val smaMap = HashMap<Int, DoubleArray>()
        private val rsiMap = HashMap<Int, DoubleArray>()
        private val macdMap = HashMap<String, Indicators.MacdSeries>()
        private val bbMap = HashMap<String, Indicators.BollingerSeries>()
        private val volMap = HashMap<Int, Indicators.VolumeSeries>()

        fun sma(period: Int): DoubleArray = smaMap.getOrPut(period) { Indicators.sma(closes, period) }
        fun rsi(period: Int): DoubleArray = rsiMap.getOrPut(period) { Indicators.rsi(closes, period) }
        fun macd(fast: Int, slow: Int, signal: Int): Indicators.MacdSeries =
            macdMap.getOrPut("$fast:$slow:$signal") { Indicators.macd(closes, fast, slow, signal) }

        fun bollinger(period: Int, mult: Double): Indicators.BollingerSeries =
            bbMap.getOrPut("$period:$mult") { Indicators.bollinger(closes, period, mult) }

        fun volumeRatio(period: Int): Indicators.VolumeSeries =
            volMap.getOrPut(period) {
                val minValid = maxOf(5, (period * 3) / 4)
                Indicators.volumeRatio(volumes, period, minValid)
            }
    }

    private fun evalFast(
        cond: AtomicCondition,
        i: Int,
        closes: DoubleArray,
        volumes: DoubleArray,
        cache: SeriesCache,
    ): Pair<Boolean, Boolean> = when (cond) {
        is AtomicCondition.RsiZone -> {
            val v = cache.rsi(cond.period)[i]
            if (v.isNaN()) false to false
            else true to (v >= cond.minVal && (if (cond.maxVal >= 100.0) v <= cond.maxVal else v < cond.maxVal))
        }
        is AtomicCondition.MacdZone -> {
            val s = cache.macd(cond.fast, cond.slow, cond.signal)
            val m = s.macd[i]; val h = s.histogram[i]
            if (m.isNaN() || h.isNaN()) false to false
            else true to (Indicators.macdBucket(m, h) == cond.bucket)
        }
        is AtomicCondition.BollingerZone -> {
            val pb = cache.bollinger(cond.period, cond.mult).percentB[i]
            if (pb.isNaN()) false to false
            else true to (Indicators.bollingerBucket(pb) == cond.bucket)
        }
        is AtomicCondition.VolumeZone -> {
            val r = cache.volumeRatio(cond.period).ratio[i]
            if (r.isNaN() || volumes[i].isNaN()) false to false
            else {
                val ok = r >= cond.minRatio && (cond.maxRatio == null || r < cond.maxRatio)
                true to ok
            }
        }
        is AtomicCondition.MaCross -> {
            val s = cache.sma(cond.shortPeriod)[i]
            val l = cache.sma(cond.longPeriod)[i]
            if (s.isNaN() || l.isNaN()) false to false
            else true to (if (cond.above) s > l else s < l)
        }
        is AtomicCondition.CloseVsMa -> {
            val m = cache.sma(cond.period)[i]
            if (m.isNaN()) false to false
            else true to (if (cond.above) closes[i] > m else closes[i] < m)
        }
    }

    private fun evalSingleAt(
        cond: AtomicCondition,
        i: Int,
        closes: DoubleArray,
        volumes: DoubleArray,
        cache: SeriesCache,
    ): Triple<Boolean, Boolean, String> {
        val (v, m) = evalFast(cond, i, closes, volumes, cache)
        val desc = when (cond) {
            is AtomicCondition.RsiZone -> {
                val rv = cache.rsi(cond.period)[i]
                if (rv.isNaN()) "RSI(${cond.period}) 데이터 부족"
                else "RSI(${cond.period}) ${String.format(Locale.US, "%.1f", rv)}"
            }
            is AtomicCondition.MacdZone -> {
                val s = cache.macd(cond.fast, cond.slow, cond.signal)
                if (s.histogram[i].isNaN()) "MACD(${cond.fast},${cond.slow},${cond.signal}) 데이터 부족"
                else "MACD(${cond.fast},${cond.slow},${cond.signal}) ${MacdState.LABELS[Indicators.macdBucket(s.macd[i], s.histogram[i])]}"
            }
            is AtomicCondition.BollingerZone -> {
                val pb = cache.bollinger(cond.period, cond.mult).percentB[i]
                if (pb.isNaN()) "볼린저(${cond.period}) 데이터 부족"
                else "볼린저(${cond.period}) ${BollingerState.LABELS[Indicators.bollingerBucket(pb)]} (${String.format(Locale.US, "%.0f", pb * 100)}%)"
            }
            is AtomicCondition.VolumeZone -> {
                val r = cache.volumeRatio(cond.period).ratio[i]
                if (r.isNaN()) "거래량(${cond.period}일) 데이터 없음"
                else "거래량(${cond.period}일) ${String.format(Locale.US, "%.2f", r)}배"
            }
            is AtomicCondition.MaCross -> {
                val s = cache.sma(cond.shortPeriod)[i]
                val l = cache.sma(cond.longPeriod)[i]
                if (s.isNaN() || l.isNaN()) "${cond.shortPeriod}/${cond.longPeriod}일선 데이터 부족"
                else {
                    val gap = (s - l) / l * 100.0
                    val sign = if (gap >= 0) "+" else ""
                    "${cond.shortPeriod}일선 ${if (s > l) ">" else "<"} ${cond.longPeriod}일선 ($sign${String.format(Locale.US, "%.1f", gap)}%)"
                }
            }
            is AtomicCondition.CloseVsMa -> {
                val ma = cache.sma(cond.period)[i]
                if (ma.isNaN()) "${cond.period}일선 데이터 부족"
                else {
                    val gap = (closes[i] - ma) / ma * 100.0
                    val sign = if (gap >= 0) "+" else ""
                    "종가 ${if (closes[i] > ma) ">" else "<"} ${cond.period}일선 ($sign${String.format(Locale.US, "%.1f", gap)}%)"
                }
            }
        }
        return Triple(v, m, desc)
    }

    private fun cleanCandles(rawCandles: List<Candle>): List<Candle> {
        val dedup = LinkedHashMap<LocalDate, Candle>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) {
                val cleanVol = c.volume?.takeIf { it.isFinite() && it > 0.0 } ?: dedup[c.date]?.volume
                dedup[c.date] = Candle(c.date, c.close, cleanVol)
            }
        }
        return dedup.values.sortedBy { it.date }
    }
}
