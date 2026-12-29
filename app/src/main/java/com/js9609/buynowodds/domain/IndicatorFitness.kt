package com.js9609.buynowodds.domain

import java.time.LocalDate
import kotlin.math.roundToInt

/** 종목별 지표 적합도 판정. */
enum class FitnessVerdict(val label: String) {
    STRONG("우수"),
    MODERATE("참고"),
    WEAK("변별력 약함"),
    INSUFFICIENT("기간 부족"),
    UNAVAILABLE("데이터 없음"),
}

/** 앞 70% 학습 구간에서 고른 유리 구간이 최근 30% 미관측 구간에서도 통했는지 판정. */
enum class FitnessOosStatus(val label: String) {
    CONFIRMED("검증 일치"),
    MIXED("검증 보합"),
    FAILED("검증 불일치"),
    INSUFFICIENT_TEST("검증 표본 부족"),
    NONE("검증 불가"),
}

data class IndicatorBucketStat(
    val bucket: Int,
    val label: String,
    val n: Int,
    val hits: Int,
    val clusters: Int,
    val hitProb: Double,
    val ciLow: Double,
    val ciHigh: Double,
)

data class IndicatorFitnessItem(
    val indicator: IndicatorType,
    val score: Int,                      // 0 ~ 100
    val verdict: FitnessVerdict,
    val oosStatus: FitnessOosStatus,
    val canApplyToday: Boolean,          // 오늘 시점에 Analyzer 적용 가능 여부
    val trainN: Int,
    val testN: Int,
    val trainBaselineProb: Double,
    val testBaselineProb: Double,
    val bestBucket: IndicatorBucketStat?,
    val worstBucket: IndicatorBucketStat?,
    val trainSpread: Double,             // best.hitProb - worst.hitProb (>= 0)
    val trainBestEdge: Double,           // best.hitProb - trainBaselineProb
    val testBestN: Int,
    val testBestHits: Int,
    val testBestProb: Double?,
    val testBestEdge: Double?,           // testBestProb - testBaselineProb
    val testWorstN: Int,
    val testWorstProb: Double?,
    val testSpread: Double?,             // testBestProb - testWorstProb
    val todayBucketLabel: String?,
    val todayMatchesBest: Boolean,
    val todayMatchesWorst: Boolean,
    val summaryReason: String,
)

data class IndicatorFitnessReport(
    val asOf: LocalDate,
    val windowStart: LocalDate,
    val months: Int,
    val horizonDays: Int,
    val targetPct: Double,
    val trainStart: LocalDate?,
    val trainEnd: LocalDate?,
    val testStart: LocalDate?,
    val testEnd: LocalDate?,
    val overallBaselineProb: Double,
    val overallBaselineN: Int,
    val items: List<IndicatorFitnessItem>,
    val recommendedIndicators: Set<IndicatorType>,
    val emptyReason: String? = null,
)

/**
 * 개별 종목에서 6개 기술적 지표(이평선·RSI·MACD·볼린저·거래량·일목균형표)가
 * 목표 수익률 달성 여부를 얼마나 잘 갈라냈는지(구간 변별력)와
 * 앞 70% 학습에서 유리했던 구간이 보지 않은 최근 30% 구간에서도 통했는지(실전 일관성)를 채점한다.
 *
 * - 미래 참조(look-ahead) 누수 차단: 앞 70% Train의 만기일(i + horizonDays)은 최근 30% Test 시작일을 절대 넘지 않는다.
 * - 모든 유리/불리 구간 선정은 오직 Train에서만 수행하고, Test는 순수 사후 검증에만 사용한다.
 */
object IndicatorFitness {
    private const val MIN_WINDOW_DAYS = 30
    private const val MIN_TRAIN_DAYS = 15
    private const val MIN_TEST_DAYS = 5
    private const val MIN_BUCKET_TRAIN_N = 6
    private const val MIN_BUCKET_TRAIN_CLUSTERS = 2
    private const val MIN_TEST_BEST_N = 5
    private const val MAX_RECOMMENDED = 2

    private val MA_TREND_LABELS = listOf("역배열", "혼조", "정배열")

    fun evaluate(
        rawCandles: List<Candle>,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
    ): IndicatorFitnessReport {
        require(months > 0) { "months must be positive" }
        require(horizonDays in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) {
            "horizonDays out of range"
        }
        require(targetPct.isFinite()) { "targetPct must be finite" }

        val candles = cleanCandles(rawCandles)
        val last = candles.lastIndex
        val asOf = candles.lastOrNull()?.date ?: LocalDate.MIN
        val windowStart = if (candles.isNotEmpty()) asOf.minusMonths(months.toLong()) else LocalDate.MIN

        if (candles.size < MIN_WINDOW_DAYS + horizonDays) {
            return emptyReport(
                asOf = asOf,
                windowStart = windowStart,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                overallBaselineProb = 0.0,
                overallBaselineN = 0,
                reason = "일봉 데이터가 부족해 지표별 적합도를 검증할 수 없어요.",
            )
        }

        val closes = DoubleArray(candles.size) { candles[it].close }
        val highs = DoubleArray(candles.size) { candles[it].high ?: candles[it].close }
        val lows = DoubleArray(candles.size) { candles[it].low ?: candles[it].close }
        val volumes = DoubleArray(candles.size) { candles[it].volume ?: Double.NaN }
        val target = targetPct / 100.0

        val maxEntry = last - horizonDays
        val windowIndices = ArrayList<Int>(candles.size)
        for (i in 0..maxEntry) {
            if (candles[i].date >= windowStart) windowIndices.add(i)
        }

        val hitByIdx = BooleanArray(candles.size)
        var overallHits = 0
        for (i in windowIndices) {
            val r = (closes[i + horizonDays] - closes[i]) / closes[i]
            val h = r >= target
            hitByIdx[i] = h
            if (h) overallHits++
        }
        val overallBaselineProb = if (windowIndices.isEmpty()) 0.0 else overallHits.toDouble() / windowIndices.size

        if (windowIndices.size < MIN_WINDOW_DAYS) {
            return emptyReport(
                asOf = asOf,
                windowStart = windowStart,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                overallBaselineProb = overallBaselineProb,
                overallBaselineN = windowIndices.size,
                reason = "선택한 기간(${months}개월)의 유효 거래일이 ${windowIndices.size}일뿐이라 지표별 적합도를 나누기 어려워요. 6개월~5년 이상으로 기간을 넓혀 보세요.",
            )
        }

        // 엄밀한 시간순 70/30 분리: Train 만기일(i + horizonDays)이 Test 시작일(splitCandleIdx)을 침범하지 않도록 격리
        val splitPos = ((windowIndices.size * 7) / 10).coerceIn(1, windowIndices.lastIndex)
        val splitCandleIdx = windowIndices[splitPos]
        val trainIndices = windowIndices.filter { it + horizonDays <= splitCandleIdx }
        val testIndices = windowIndices.filter { it >= splitCandleIdx }

        if (trainIndices.size < MIN_TRAIN_DAYS || testIndices.size < MIN_TEST_DAYS) {
            return emptyReport(
                asOf = asOf,
                windowStart = windowStart,
                months = months,
                horizonDays = horizonDays,
                targetPct = targetPct,
                overallBaselineProb = overallBaselineProb,
                overallBaselineN = windowIndices.size,
                reason = "선택한 기간이 앞 70% 학습 · 최근 30% 검증으로 나누기에는 짧아요. 기간을 넓히거나 보유기간을 줄여 보세요.",
            )
        }

        val ma5 = Indicators.sma(closes, 5)
        val ma20 = Indicators.sma(closes, 20)
        val ma60 = Indicators.sma(closes, 60)
        val ma120 = Indicators.sma(closes, 120)
        val rsi = Indicators.rsi(closes, 14)
        val macd = Indicators.macd(closes)
        val bb = Indicators.bollinger(closes)
        val vol = Indicators.volumeRatio(volumes)
        val ichi = Indicators.ichimoku(highs, lows, closes)

        val evaluated = IndicatorType.entries.map { ind ->
            val labels = bucketLabelsFor(ind)
            val buckets = IntArray(candles.size) { -1 }
            for (i in candles.indices) {
                buckets[i] = computeBucket(
                    indicator = ind,
                    index = i,
                    closes = closes,
                    ma5 = ma5,
                    ma20 = ma20,
                    ma60 = ma60,
                    ma120 = ma120,
                    rsi = rsi,
                    macd = macd,
                    bb = bb,
                    vol = vol,
                    ichi = ichi,
                )
            }
            evaluateSingleIndicator(
                indicator = ind,
                bucketLabels = labels,
                buckets = buckets,
                trainIndices = trainIndices,
                testIndices = testIndices,
                hitByIdx = hitByIdx,
                lastIndex = last,
            )
        }

        val ranked = evaluated.sortedWith(
            compareBy<IndicatorFitnessItem> { verdictSortOrder(it.verdict) }
                .thenByDescending { it.score }
                .thenByDescending { it.trainSpread }
                .thenBy { it.indicator.ordinal },
        )

        val recommended = ranked
            .filter {
                (it.verdict == FitnessVerdict.STRONG || it.verdict == FitnessVerdict.MODERATE) &&
                    it.canApplyToday
            }
            .take(MAX_RECOMMENDED)
            .map { it.indicator }
            .let { IndicatorType.ordered(it.toSet()).toSet() }

        return IndicatorFitnessReport(
            asOf = asOf,
            windowStart = windowStart,
            months = months,
            horizonDays = horizonDays,
            targetPct = targetPct,
            trainStart = candles[trainIndices.first()].date,
            trainEnd = candles[trainIndices.last()].date,
            testStart = candles[testIndices.first()].date,
            testEnd = candles[testIndices.last()].date,
            overallBaselineProb = overallBaselineProb,
            overallBaselineN = windowIndices.size,
            items = ranked,
            recommendedIndicators = recommended,
            emptyReason = null,
        )
    }

    private fun evaluateSingleIndicator(
        indicator: IndicatorType,
        bucketLabels: List<String>,
        buckets: IntArray,
        trainIndices: List<Int>,
        testIndices: List<Int>,
        hitByIdx: BooleanArray,
        lastIndex: Int,
    ): IndicatorFitnessItem {
        val validTrain = trainIndices.filter { buckets[it] >= 0 }
        val validTest = testIndices.filter { buckets[it] >= 0 }
        val todayBucket = buckets[lastIndex]
        val canApplyToday = todayBucket >= 0
        val todayLabel = if (canApplyToday) bucketLabels.getOrNull(todayBucket) else null

        if (indicator == IndicatorType.VOLUME && (validTrain.size < MIN_TRAIN_DAYS || !canApplyToday)) {
            return IndicatorFitnessItem(
                indicator = indicator,
                score = 0,
                verdict = FitnessVerdict.UNAVAILABLE,
                oosStatus = FitnessOosStatus.NONE,
                canApplyToday = false,
                trainN = validTrain.size,
                testN = validTest.size,
                trainBaselineProb = 0.0,
                testBaselineProb = 0.0,
                bestBucket = null,
                worstBucket = null,
                trainSpread = 0.0,
                trainBestEdge = 0.0,
                testBestN = 0,
                testBestHits = 0,
                testBestProb = null,
                testBestEdge = null,
                testWorstN = 0,
                testWorstProb = null,
                testSpread = null,
                todayBucketLabel = todayLabel,
                todayMatchesBest = false,
                todayMatchesWorst = false,
                summaryReason = "거래량 데이터가 부족해 이 종목에서는 거래량 지표를 계산할 수 없어요.",
            )
        }

        if (validTrain.size < MIN_TRAIN_DAYS) {
            return IndicatorFitnessItem(
                indicator = indicator,
                score = 0,
                verdict = FitnessVerdict.INSUFFICIENT,
                oosStatus = FitnessOosStatus.NONE,
                canApplyToday = canApplyToday,
                trainN = validTrain.size,
                testN = validTest.size,
                trainBaselineProb = 0.0,
                testBaselineProb = 0.0,
                bestBucket = null,
                worstBucket = null,
                trainSpread = 0.0,
                trainBestEdge = 0.0,
                testBestN = 0,
                testBestHits = 0,
                testBestProb = null,
                testBestEdge = null,
                testWorstN = 0,
                testWorstProb = null,
                testSpread = null,
                todayBucketLabel = todayLabel,
                todayMatchesBest = false,
                todayMatchesWorst = false,
                summaryReason = "워밍업 기간(${indicator.warmupBars}거래일) 대비 분석 구간이 짧아 검증할 수 없어요.",
            )
        }

        val trainBaseHits = validTrain.count { hitByIdx[it] }
        val trainBaseProb = trainBaseHits.toDouble() / validTrain.size
        val testBaseHits = validTest.count { hitByIdx[it] }
        val testBaseProb = if (validTest.isEmpty()) 0.0 else testBaseHits.toDouble() / validTest.size

        // 오직 Train 구간에서만 구간별 승률과 독립 시기 수를 집계
        val bucketStats = bucketLabels.indices.map { b ->
            val idx = validTrain.filter { buckets[it] == b }
            val n = idx.size
            val hits = idx.count { hitByIdx[it] }
            val prob = if (n == 0) 0.0 else hits.toDouble() / n
            val (lo, hi) = Indicators.wilson(hits, n)
            IndicatorBucketStat(
                bucket = b,
                label = bucketLabels[b],
                n = n,
                hits = hits,
                clusters = countClusters(idx),
                hitProb = prob,
                ciLow = lo,
                ciHigh = hi,
            )
        }

        val eligible = bucketStats.filter {
            it.n >= MIN_BUCKET_TRAIN_N && it.clusters >= MIN_BUCKET_TRAIN_CLUSTERS
        }

        if (eligible.size < 2) {
            return IndicatorFitnessItem(
                indicator = indicator,
                score = 0,
                verdict = FitnessVerdict.WEAK,
                oosStatus = FitnessOosStatus.NONE,
                canApplyToday = canApplyToday,
                trainN = validTrain.size,
                testN = validTest.size,
                trainBaselineProb = trainBaseProb,
                testBaselineProb = testBaseProb,
                bestBucket = eligible.firstOrNull(),
                worstBucket = null,
                trainSpread = 0.0,
                trainBestEdge = 0.0,
                testBestN = 0,
                testBestHits = 0,
                testBestProb = null,
                testBestEdge = null,
                testWorstN = 0,
                testWorstProb = null,
                testSpread = null,
                todayBucketLabel = todayLabel,
                todayMatchesBest = false,
                todayMatchesWorst = false,
                summaryReason = "선택 기간 대부분이 한 구간에 머물러 승률 차이를 가르기 어려워요.",
            )
        }

        // Wilson 보수적 점수로 유리/불리 구간 선정(소표본 착시 억제)
        val best = eligible.maxWith(
            compareBy<IndicatorBucketStat> { 0.5 * (it.hitProb + it.ciLow) }
                .thenBy { it.hitProb }
                .thenBy { it.n },
        )
        val worst = eligible
            .filter { it.bucket != best.bucket }
            .minWith(
                compareBy<IndicatorBucketStat> { 0.5 * (it.hitProb + it.ciHigh) }
                    .thenBy { it.hitProb }
                    .thenByDescending { it.n },
            )

        val trainSpread = (best.hitProb - worst.hitProb).coerceAtLeast(0.0)
        val trainBestEdge = best.hitProb - trainBaseProb
        val consSpread = (best.ciLow - worst.ciHigh).coerceAtLeast(0.0)

        // 최근 30% 미관측(Test) 구간 사후 검증
        val testBestIdx = validTest.filter { buckets[it] == best.bucket }
        val testWorstIdx = validTest.filter { buckets[it] == worst.bucket }
        val testBestN = testBestIdx.size
        val testBestHits = testBestIdx.count { hitByIdx[it] }
        val testBestProb = if (testBestN > 0) testBestHits.toDouble() / testBestN else null
        val testBestEdge = testBestProb?.let { it - testBaseProb }
        val testWorstN = testWorstIdx.size
        val testWorstProb = if (testWorstN > 0) testWorstIdx.count { hitByIdx[it] }.toDouble() / testWorstN else null
        val testSpread = if (testBestN >= 3 && testWorstN >= 3 && testBestProb != null && testWorstProb != null) {
            testBestProb - testWorstProb
        } else null

        val oosStatus = when {
            validTest.isEmpty() || testBestN < MIN_TEST_BEST_N || testBestEdge == null -> FitnessOosStatus.INSUFFICIENT_TEST
            testBestEdge >= 0.03 || (testBestEdge >= 0.0 && (testSpread ?: -1.0) >= 0.06) -> FitnessOosStatus.CONFIRMED
            testBestEdge > -0.03 -> FitnessOosStatus.MIXED
            else -> FitnessOosStatus.FAILED
        }

        val trainComponent = if (trainBestEdge <= 0.0 || trainSpread < 0.05) {
            (trainSpread * 120.0).coerceIn(0.0, 15.0)
        } else {
            (trainSpread * 110.0 + trainBestEdge * 80.0 + consSpread * 60.0).coerceIn(0.0, 55.0)
        }

        val oosComponent = when (oosStatus) {
            FitnessOosStatus.CONFIRMED ->
                (22.0 + (testBestEdge ?: 0.0).coerceAtLeast(0.0) * 140.0 + (testSpread ?: 0.0).coerceAtLeast(0.0) * 40.0)
                    .coerceIn(22.0, 45.0)
            FitnessOosStatus.MIXED ->
                (12.0 + ((testBestEdge ?: 0.0) + 0.03) * 150.0).coerceIn(8.0, 20.0)
            FitnessOosStatus.INSUFFICIENT_TEST -> 10.0
            FitnessOosStatus.FAILED, FitnessOosStatus.NONE -> 0.0
        }

        val rawScore = if (oosStatus == FitnessOosStatus.FAILED) {
            trainComponent * 0.45
        } else {
            trainComponent + oosComponent
        }
        val score = rawScore.roundToInt().coerceIn(0, 100)

        val verdict = when {
            oosStatus == FitnessOosStatus.CONFIRMED &&
                trainSpread >= 0.12 &&
                trainBestEdge >= 0.05 &&
                score >= 60 -> FitnessVerdict.STRONG
            (oosStatus == FitnessOosStatus.CONFIRMED || oosStatus == FitnessOosStatus.MIXED) &&
                trainSpread >= 0.08 &&
                trainBestEdge >= 0.02 &&
                score >= 38 -> FitnessVerdict.MODERATE
            else -> FitnessVerdict.WEAK
        }

        val spreadPp = (trainSpread * 100.0).roundToInt()
        val reason = when {
            verdict == FitnessVerdict.STRONG ->
                "'${best.label}' 구간 승률이 불리 구간보다 +${spreadPp}%p 높았고, 최근 30% 검증에서도 우위를 유지했어요."
            verdict == FitnessVerdict.MODERATE && oosStatus == FitnessOosStatus.CONFIRMED ->
                "'${best.label}' 구간이 +${spreadPp}%p 우세했고 최근 30% 검증과 방향이 일치했어요."
            verdict == FitnessVerdict.MODERATE ->
                "과거 구간 격차는 +${spreadPp}%p였지만 최근 30% 검증에서는 보합 수준이라 보조 참고용이에요."
            oosStatus == FitnessOosStatus.FAILED ->
                "앞 70%에서는 '${best.label}'이 유리했지만 최근 30% 검증에서 우위가 깨졌어요(국면 변화 주의)."
            oosStatus == FitnessOosStatus.INSUFFICIENT_TEST ->
                "앞 70% 구간 격차는 +${spreadPp}%p였지만 최근 30%에 유리 구간 표본이 ${testBestN}건뿐이라 검증이 부족해요."
            else ->
                "구간별 승률 격차(+${spreadPp}%p)가 작아 이 종목에서 단독 변별력이 뚜렷하지 않아요."
        }

        return IndicatorFitnessItem(
            indicator = indicator,
            score = score,
            verdict = verdict,
            oosStatus = oosStatus,
            canApplyToday = canApplyToday,
            trainN = validTrain.size,
            testN = validTest.size,
            trainBaselineProb = trainBaseProb,
            testBaselineProb = testBaseProb,
            bestBucket = best,
            worstBucket = worst,
            trainSpread = trainSpread,
            trainBestEdge = trainBestEdge,
            testBestN = testBestN,
            testBestHits = testBestHits,
            testBestProb = testBestProb,
            testBestEdge = testBestEdge,
            testWorstN = testWorstN,
            testWorstProb = testWorstProb,
            testSpread = testSpread,
            todayBucketLabel = todayLabel,
            todayMatchesBest = canApplyToday && todayBucket == best.bucket,
            todayMatchesWorst = canApplyToday && todayBucket == worst.bucket,
            summaryReason = reason,
        )
    }

    private fun bucketLabelsFor(indicator: IndicatorType): List<String> = when (indicator) {
        IndicatorType.MA -> MA_TREND_LABELS
        IndicatorType.RSI -> MarketState.RSI_LABELS
        IndicatorType.MACD -> MacdState.LABELS
        IndicatorType.BOLLINGER -> BollingerState.LABELS
        IndicatorType.VOLUME -> VolumeState.LABELS
        IndicatorType.ICHIMOKU -> IchimokuState.LABELS
    }

    private fun computeBucket(
        indicator: IndicatorType,
        index: Int,
        closes: DoubleArray,
        ma5: DoubleArray,
        ma20: DoubleArray,
        ma60: DoubleArray,
        ma120: DoubleArray,
        rsi: DoubleArray,
        macd: Indicators.MacdSeries,
        bb: Indicators.BollingerSeries,
        vol: Indicators.VolumeSeries,
        ichi: Indicators.IchimokuSeries,
    ): Int = when (indicator) {
        IndicatorType.MA -> {
            if (ma120[index].isNaN()) -1
            else when (Indicators.trend(ma5[index], ma20[index], ma60[index], ma120[index])) {
                "역배열" -> 0
                "혼조" -> 1
                else -> 2
            }
        }
        IndicatorType.RSI -> {
            if (rsi[index].isNaN()) -1 else Indicators.rsiBucket(rsi[index])
        }
        IndicatorType.MACD -> {
            if (macd.histogram[index].isNaN()) -1 else Indicators.macdBucket(macd.macd[index], macd.histogram[index])
        }
        IndicatorType.BOLLINGER -> {
            if (bb.percentB[index].isNaN()) -1 else Indicators.bollingerBucket(bb.percentB[index])
        }
        IndicatorType.VOLUME -> {
            if (vol.ratio[index].isNaN()) -1 else Indicators.volumeBucket(vol.ratio[index])
        }
        IndicatorType.ICHIMOKU -> {
            if (index < 82 || ichi.cloudTop[index].isNaN() || ichi.cloudTop[index - 5].isNaN()) -1
            else Indicators.ichimokuBucket(closes, ichi, index)
        }
    }

    private fun verdictSortOrder(v: FitnessVerdict): Int = when (v) {
        FitnessVerdict.STRONG -> 0
        FitnessVerdict.MODERATE -> 1
        FitnessVerdict.WEAK -> 2
        FitnessVerdict.INSUFFICIENT -> 3
        FitnessVerdict.UNAVAILABLE -> 4
    }

    private fun countClusters(indices: List<Int>): Int {
        var clusters = 0
        var prev = -2
        for (i in indices) {
            if (i != prev + 1) clusters++
            prev = i
        }
        return clusters
    }

    private fun emptyReport(
        asOf: LocalDate,
        windowStart: LocalDate,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
        overallBaselineProb: Double,
        overallBaselineN: Int,
        reason: String,
    ): IndicatorFitnessReport = IndicatorFitnessReport(
        asOf = asOf,
        windowStart = windowStart,
        months = months,
        horizonDays = horizonDays,
        targetPct = targetPct,
        trainStart = null,
        trainEnd = null,
        testStart = null,
        testEnd = null,
        overallBaselineProb = overallBaselineProb,
        overallBaselineN = overallBaselineN,
        items = emptyList(),
        recommendedIndicators = emptySet(),
        emptyReason = reason,
    )

    private fun cleanCandles(rawCandles: List<Candle>): List<Candle> {
        val dedup = LinkedHashMap<LocalDate, Candle>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) {
                val prev = dedup[c.date]
                val cleanVol = c.volume?.takeIf { it.isFinite() && it > 0.0 } ?: prev?.volume
                val cleanHigh = c.high?.takeIf { it.isFinite() && it > 0.0 }?.let { maxOf(it, c.close) }
                    ?: prev?.high?.let { maxOf(it, c.close) }
                val cleanLow = c.low?.takeIf { it.isFinite() && it > 0.0 }?.let { minOf(it, c.close) }
                    ?: prev?.low?.let { minOf(it, c.close) }
                dedup[c.date] = Candle(c.date, c.close, cleanVol, cleanHigh, cleanLow)
            }
        }
        return dedup.values.sortedBy { it.date }
    }
}
