package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.ScreenerUniverse
import com.js9609.buynowodds.data.SymbolItem
import java.time.LocalDate

/** 대표 ETF(SPY·QQQ·QLD·KODEX 200)의 동일 목표 기준 성적표. */
data class EtfBenchmarkStat(
    val symbol: SymbolItem,
    val asOf: LocalDate,
    val close: Double,
    val todayHitProb: Double,      // ETF의 오늘 지표 상태 기준 달성률
    val todayN: Int,
    val baselineHitProb: Double,   // ETF를 같은 기간 아무 날이나 샀을 때 목표 달성률
    val baselineN: Int,
    val meanReturn: Double,        // 오늘 유사일 평균 수익률
    val baselineMeanReturn: Double,// 같은 기간 전체 평균 수익률
    val avgMae: Double?,           // 보유 중 장중 평균 최대낙폭
    val mdd1y: Double?,            // 최근 1년 MDD
    val isLeveraged: Boolean = false,
) {
    /** ETF 비교 기준 확률: 오늘 표본이 충분하면 오늘 기준과 평소 중 더 보수적인 기준이 아닌 '평소 무조건 매수'를 기준선으로 삼는다. */
    val referenceHitProb: Double get() = baselineHitProb
}

enum class EtfComparisonVerdict(val label: String) {
    BEATS_ALL_INCL_QLD("QLD까지 상회"),
    BEATS_SPY_QQQ("SPY·QQQ 상회"),
    BEATS_SPY_ONLY("SPY 상회"),
    BELOW_BENCHMARK("대표 ETF 미달"),
    LOW_SAMPLE("표본 적음"),
}

data class ScreenerStockResult(
    val symbol: SymbolItem,
    val asOf: LocalDate,
    val close: Double,
    val todaySummary: String,
    val stats: HorizonStats,
    val mdd1y: Double?,
    val reliable: Boolean,              // n >= 10 && clusters >= 3
    val score: Double,                  // 보수적 하한(Wilson) + 평소 우위 가중 점수
    val vsSpyPp: Double?,               // (종목 달성률 - SPY 평소 달성률) * 100
    val vsQqqPp: Double?,               // (종목 달성률 - QQQ 평소 달성률) * 100
    val vsQldPp: Double?,               // (종목 달성률 - QLD 평소 달성률) * 100
    val vsKodexPp: Double?,             // (종목 달성률 - KODEX200 평소 달성률) * 100
    val etfVerdict: EtfComparisonVerdict,
)

data class ScreenerReport(
    val universe: ScreenerUniverse,
    val months: Int,
    val horizonDays: Int,
    val targetPct: Double,
    val indicators: Set<IndicatorType>,
    val totalRequested: Int,
    val analyzedCount: Int,
    val failedCount: Int,
    val etfBenchmarks: List<EtfBenchmarkStat>,
    val rankedStocks: List<ScreenerStockResult>,
) {
    val reliableBeatsQqqCount: Int
        get() = rankedStocks.count { it.reliable && (it.vsQqqPp ?: Double.NEGATIVE_INFINITY) > 0.0 }

    val reliableBeatsQldCount: Int
        get() = rankedStocks.count { it.reliable && (it.vsQldPp ?: Double.NEGATIVE_INFINITY) > 0.0 }
}

/**
 * 한국 시총 Top 30 / 나스닥 Top 30 / 즐겨찾기 종목을 사용자 목표(기간·보유기간·목표%·지표)로 일괄 평가하고
 * SPY · QQQ · QLD (및 KODEX 200) 대표 ETF와 동일 조건으로 직접 비교·순위화한다.
 */
object MarketScreener {
    const val MIN_RELIABLE_SAMPLES = 10
    const val MIN_RELIABLE_CLUSTERS = 3

    fun evaluateEtfBenchmark(
        symbol: SymbolItem,
        rawCandles: List<Candle>,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
        indicators: Set<IndicatorType>,
    ): EtfBenchmarkStat? {
        val analysis = runCatching {
            Analyzer.analyze(
                rawCandles = rawCandles,
                months = months,
                targetPct = targetPct,
                horizonDays = listOf(horizonDays),
                indicators = indicators,
            )
        }.getOrNull() ?: return null
        val h = analysis.horizons.first()
        val diag = Diagnostics.analyzeStock(rawCandles)

        // 같은 기간 전체(무조건 매수) 평균 수익률 계산
        val baseMean = computeWindowMeanReturn(rawCandles, months, horizonDays)
        return EtfBenchmarkStat(
            symbol = symbol,
            asOf = analysis.asOf,
            close = analysis.today.close,
            todayHitProb = h.hitProb,
            todayN = h.n,
            baselineHitProb = h.baselineHitProb,
            baselineN = h.baselineN,
            meanReturn = h.mean,
            baselineMeanReturn = baseMean,
            avgMae = h.risk?.avgMae,
            mdd1y = diag?.mdd1y,
            isLeveraged = symbol.symbol.equals("QLD", ignoreCase = true),
        )
    }

    fun rank(
        universe: ScreenerUniverse,
        universeSymbols: List<SymbolItem>,
        candlesBySymbol: Map<String, List<Candle>>,
        etfSymbols: List<SymbolItem>,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
        indicators: Set<IndicatorType>,
        summaryBuilder: (MarketState, Set<IndicatorType>) -> String,
    ): ScreenerReport {
        val etfBenchmarks = etfSymbols.mapNotNull { etf ->
            val candles = candlesBySymbol[etf.symbol] ?: return@mapNotNull null
            evaluateEtfBenchmark(etf, candles, months, horizonDays, targetPct, indicators)
        }
        val spyProb = etfBenchmarks.firstOrNull { it.symbol.symbol.equals("SPY", true) }?.referenceHitProb
        val qqqProb = etfBenchmarks.firstOrNull { it.symbol.symbol.equals("QQQ", true) }?.referenceHitProb
        val qldProb = etfBenchmarks.firstOrNull { it.symbol.symbol.equals("QLD", true) }?.referenceHitProb
        val kodexProb = etfBenchmarks.firstOrNull { it.symbol.symbol.equals("069500.KS", true) }?.referenceHitProb

        val results = ArrayList<ScreenerStockResult>(universeSymbols.size)
        var failed = 0

        for (sym in universeSymbols) {
            val candles = candlesBySymbol[sym.symbol]
            if (candles.isNullOrEmpty()) {
                failed++
                continue
            }
            val analysis = runCatching {
                Analyzer.analyze(
                    rawCandles = candles,
                    months = months,
                    targetPct = targetPct,
                    horizonDays = listOf(horizonDays),
                    indicators = indicators,
                )
            }.getOrNull()
            if (analysis == null) {
                failed++
                continue
            }
            val h = analysis.horizons.first()
            val diag = Diagnostics.analyzeStock(candles)
            val reliable = h.n >= MIN_RELIABLE_SAMPLES && h.clusters >= MIN_RELIABLE_CLUSTERS

            // 보수적 하한(Wilson 95% lower) 중심 + 평소 대비 우위 가산 → 소표본 운(2/2=100%)이 1위에 오르지 않도록 차단
            val edge = h.edge ?: 0.0
            val score = if (h.n == 0) {
                -10.0
            } else {
                h.ciLow + 0.35 * edge + (h.mean.coerceIn(-0.5, 0.5) * 0.15)
            }

            val vsSpy = if (h.n > 0 && spyProb != null) (h.hitProb - spyProb) * 100.0 else null
            val vsQqq = if (h.n > 0 && qqqProb != null) (h.hitProb - qqqProb) * 100.0 else null
            val vsQld = if (h.n > 0 && qldProb != null) (h.hitProb - qldProb) * 100.0 else null
            val vsKodex = if (h.n > 0 && kodexProb != null) (h.hitProb - kodexProb) * 100.0 else null

            val verdict = when {
                !reliable -> EtfComparisonVerdict.LOW_SAMPLE
                vsQld != null && vsQld > 0.0 && (vsQqq == null || vsQqq > 0.0) && (vsSpy == null || vsSpy > 0.0) ->
                    EtfComparisonVerdict.BEATS_ALL_INCL_QLD
                (vsQqq != null && vsQqq > 0.0) && (vsSpy == null || vsSpy > 0.0) ->
                    EtfComparisonVerdict.BEATS_SPY_QQQ
                vsSpy != null && vsSpy > 0.0 ->
                    EtfComparisonVerdict.BEATS_SPY_ONLY
                else -> EtfComparisonVerdict.BELOW_BENCHMARK
            }

            results.add(
                ScreenerStockResult(
                    symbol = sym,
                    asOf = analysis.asOf,
                    close = analysis.today.close,
                    todaySummary = summaryBuilder(analysis.today, indicators),
                    stats = h,
                    mdd1y = diag?.mdd1y,
                    reliable = reliable,
                    score = score,
                    vsSpyPp = vsSpy,
                    vsQqqPp = vsQqq,
                    vsQldPp = vsQld,
                    vsKodexPp = vsKodex,
                    etfVerdict = verdict,
                ),
            )
        }

        // 신뢰 표본(n>=10, clusters>=3)을 항상 상단에 배치하고, 점수 → 달성률 → 표본 수 내림차순 정렬
        results.sortWith(
            compareByDescending<ScreenerStockResult> { it.reliable }
                .thenByDescending { it.score }
                .thenByDescending { it.stats.hitProb }
                .thenByDescending { it.stats.n },
        )

        return ScreenerReport(
            universe = universe,
            months = months,
            horizonDays = horizonDays,
            targetPct = targetPct,
            indicators = indicators,
            totalRequested = universeSymbols.size,
            analyzedCount = results.size,
            failedCount = failed,
            etfBenchmarks = etfBenchmarks,
            rankedStocks = results,
        )
    }

    private fun computeWindowMeanReturn(rawCandles: List<Candle>, months: Int, horizonDays: Int): Double {
        val dedup = LinkedHashMap<LocalDate, Double>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) dedup[c.date] = c.close
        }
        val sorted = dedup.entries.sortedBy { it.key }
        if (sorted.size <= horizonDays) return 0.0
        val lastDate = sorted.last().key
        val winStart = lastDate.minusMonths(months.toLong())
        var sum = 0.0
        var count = 0
        for (i in 0 until sorted.size - horizonDays) {
            if (sorted[i].key >= winStart) {
                val c0 = sorted[i].value
                val c1 = sorted[i + horizonDays].value
                sum += (c1 - c0) / c0
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }
}
