package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.Market
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt

data class RelativeStrengthPoint(
    val label: String,           // "1개월", "3개월", "6개월", "1년"
    val tradingDays: Int,        // 21, 63, 126, 252
    val stockReturn: Double,     // ratio
    val benchmarkReturn: Double, // ratio
    val excessReturn: Double,    // stockReturn - benchmarkReturn
)

data class RelativeStrengthReport(
    val benchmarkSymbol: String, // "^KS11", "^GSPC", "BTC-USD"
    val benchmarkName: String,   // "코스피", "S&P 500", "비트코인"
    val points: List<RelativeStrengthPoint>,
) {
    /** 3개월(없으면 가장 긴 구간) 초과수익률 기준 1줄 요약 라벨. */
    val primaryPoint: RelativeStrengthPoint?
        get() = points.firstOrNull { it.tradingDays == 63 } ?: points.lastOrNull()
}

data class StockDiagnostics(
    val asOf: LocalDate,
    val close: Double,
    val rangeDays: Int,
    val high52w: Double,
    val low52w: Double,
    val position52w: Double,          // 0.0(52주 저점) ~ 1.0(52주 고점)
    val fromHigh52wPct: Double,       // (close - high52w) / high52w (<= 0)
    val fromLow52wPct: Double,        // (close - low52w) / low52w (>= 0)
    val atr14: Double?,               // 14일 Wilder ATR (가격 단위)
    val atr14Pct: Double?,            // 일간 평균 변동폭 비율 (atr14 / close)
    val annualizedVolatility: Double?,// 최근 60일(최소 20일) 연환산 변동성 (√252 × 일간수익률 표준편차)
    val mdd1y: Double?,               // 최근 1년(최대 252거래일) 고점 대비 최대 낙폭 (<= 0)
    val currentDrawdown1y: Double?,   // 현재 고점 대비 낙폭 (<= 0)
    val ma200: Double?,
    val aboveMa200: Boolean?,
    val ma200SlopeUp: Boolean?,       // 200일선이 20거래일 전보다 우상향
    val relativeStrength: RelativeStrengthReport? = null,
)

object Diagnostics {
    /** 시장·종목에 맞는 기준 지수(벤치마크) 티커와 이름. */
    fun benchmarkFor(symbol: String, market: Market): Pair<String, String>? {
        val norm = symbol.trim().uppercase()
        return when (market) {
            Market.KR -> if (norm == "^KS11") "^GSPC" to "S&P 500" else "^KS11" to "코스피"
            Market.US -> if (norm == "^GSPC") "^IXIC" to "나스닥" else "^GSPC" to "S&P 500"
            Market.CRYPTO -> if (norm == "BTC-USD") "^GSPC" to "S&P 500" else "BTC-USD" to "비트코인"
            Market.INDEX -> when (norm) {
                "^KS11", "^KQ11" -> "^GSPC" to "S&P 500"
                "^GSPC" -> "^IXIC" to "나스닥"
                "^IXIC", "^DJI" -> "^GSPC" to "S&P 500"
                else -> "^GSPC" to "S&P 500"
            }
        }
    }

    /**
     * 유사일 집합 [indices] 에 대해 보유기간 [horizonDays] 동안의
     * 손익비·수익팩터·기대값·장중 최대평가손실(MAE)·최대도달수익(MFE)·200일선 국면별 승률을 산출한다.
     */
    fun computeRiskMetrics(
        indices: List<Int>,
        horizonDays: Int,
        targetRatio: Double,
        closes: DoubleArray,
        highs: DoubleArray,
        lows: DoubleArray,
        ma200: DoubleArray,
    ): RiskMetrics? {
        if (indices.isEmpty()) return null
        var winSum = 0.0
        var winCount = 0
        var lossSum = 0.0 // 음수 누적
        var lossCount = 0
        var totalRet = 0.0

        val maes = DoubleArray(indices.size)
        val mfes = DoubleArray(indices.size)
        var bullN = 0
        var bullHits = 0
        var bearN = 0
        var bearHits = 0

        for ((pos, i) in indices.withIndex()) {
            val entry = closes[i]
            val exitRet = (closes[i + horizonDays] - entry) / entry
            totalRet += exitRet
            if (exitRet > 0.0) {
                winSum += exitRet
                winCount++
            } else if (exitRet < 0.0) {
                lossSum += exitRet
                lossCount++
            }

            var minLow = entry
            var maxHigh = entry
            for (k in 1..horizonDays) {
                val idx = i + k
                val c = closes[idx]
                val lo = lows[idx].let { if (it.isFinite() && it > 0.0) minOf(it, c) else c }
                val hi = highs[idx].let { if (it.isFinite() && it > 0.0) maxOf(it, c) else c }
                if (lo < minLow) minLow = lo
                if (hi > maxHigh) maxHigh = hi
            }
            maes[pos] = minOf(0.0, (minLow - entry) / entry)
            mfes[pos] = maxOf(0.0, (maxHigh - entry) / entry)

            val m200 = ma200[i]
            if (!m200.isNaN()) {
                val hit = exitRet >= targetRatio
                if (entry > m200) {
                    bullN++
                    if (hit) bullHits++
                } else {
                    bearN++
                    if (hit) bearHits++
                }
            }
        }

        val avgWin = if (winCount > 0) winSum / winCount else null
        val avgLoss = if (lossCount > 0) lossSum / lossCount else null
        val payoffRatio = if (avgWin != null && avgLoss != null && abs(avgLoss) > 1e-12) {
            avgWin / abs(avgLoss)
        } else null
        val profitFactor = if (winSum > 0.0 && abs(lossSum) > 1e-12) {
            winSum / abs(lossSum)
        } else null

        val sortedMae = maes.sortedArray()
        val sortedMfe = mfes.sortedArray()
        fun medianOf(sorted: DoubleArray): Double {
            val n = sorted.size
            return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
        }

        return RiskMetrics(
            avgWin = avgWin,
            avgLoss = avgLoss,
            payoffRatio = payoffRatio,
            profitFactor = profitFactor,
            expectancy = totalRet / indices.size,
            avgMae = maes.average(),
            medianMae = medianOf(sortedMae),
            worstMae = sortedMae.first(),
            avgMfe = mfes.average(),
            medianMfe = medianOf(sortedMfe),
            bestMfe = sortedMfe.last(),
            bullRegimeN = bullN,
            bullRegimeHitProb = if (bullN > 0) bullHits.toDouble() / bullN else null,
            bearRegimeN = bearN,
            bearRegimeHitProb = if (bearN > 0) bearHits.toDouble() / bearN else null,
        )
    }

    /** 일봉 시계열에서 52주 위치·ATR(14)·연환산 변동성·1년 MDD·200일선 국면·시장 상대강도를 계산한다. */
    fun analyzeStock(
        rawCandles: List<Candle>,
        benchmarkCandles: List<Candle>? = null,
        benchmarkSymbol: String? = null,
        benchmarkName: String? = null,
    ): StockDiagnostics? {
        val candles = cleanCandles(rawCandles)
        if (candles.size < 2) return null

        val n = candles.size
        val last = n - 1
        val closes = DoubleArray(n) { candles[it].close }
        val highs = DoubleArray(n) { candles[it].high ?: candles[it].close }
        val lows = DoubleArray(n) { candles[it].low ?: candles[it].close }
        val close = closes[last]

        // 52주(최대 252거래일) 고저점 및 MDD
        val start52w = maxOf(0, n - 252)
        val rangeDays = n - start52w
        var high52w = highs[start52w]
        var low52w = lows[start52w]
        var runningPeak = closes[start52w]
        var mdd = 0.0
        for (i in start52w..last) {
            val h = maxOf(highs[i], closes[i])
            val l = minOf(lows[i], closes[i])
            if (h > high52w) high52w = h
            if (l < low52w) low52w = l
            if (closes[i] > runningPeak) runningPeak = closes[i]
            val dd = (closes[i] - runningPeak) / runningPeak
            if (dd < mdd) mdd = dd
        }
        val currentDd = (close - runningPeak) / runningPeak
        val span52w = high52w - low52w
        val pos52w = if (span52w <= maxOf(1e-12, close * 1e-10)) 0.5
        else ((close - low52w) / span52w).coerceIn(0.0, 1.0)

        // ATR(14)
        val atrSeries = Indicators.atr(highs, lows, closes, 14)
        val atr14 = atrSeries[last].takeIf { it.isFinite() && it > 0.0 }
        val atr14Pct = atr14?.let { it / close }

        // 연환산 변동성 (최근 60거래일 일간 수익률 표본표준편차 × √252, 최소 20일)
        val volWindow = minOf(60, n - 1)
        val annVol = if (volWindow >= 20) {
            val rets = DoubleArray(volWindow) { k ->
                val idx = n - volWindow + k
                (closes[idx] - closes[idx - 1]) / closes[idx - 1]
            }
            val mean = rets.average()
            var sq = 0.0
            for (r in rets) {
                val d = r - mean
                sq += d * d
            }
            sqrt(sq / (volWindow - 1)) * sqrt(252.0)
        } else null

        // 200일선 추세 국면
        val ma200Series = Indicators.sma(closes, 200)
        val ma200 = ma200Series[last].takeIf { it.isFinite() }
        val aboveMa200 = ma200?.let { close > it }
        val ma200SlopeUp = if (ma200 != null && last >= 20 && !ma200Series[last - 20].isNaN()) {
            ma200 > ma200Series[last - 20]
        } else null

        val rs = if (!benchmarkCandles.isNullOrEmpty() && benchmarkSymbol != null && benchmarkName != null) {
            computeRelativeStrength(candles, cleanCandles(benchmarkCandles), benchmarkSymbol, benchmarkName)
        } else null

        return StockDiagnostics(
            asOf = candles[last].date,
            close = close,
            rangeDays = rangeDays,
            high52w = high52w,
            low52w = low52w,
            position52w = pos52w,
            fromHigh52wPct = (close - high52w) / high52w,
            fromLow52wPct = (close - low52w) / low52w,
            atr14 = atr14,
            atr14Pct = atr14Pct,
            annualizedVolatility = annVol,
            mdd1y = mdd,
            currentDrawdown1y = currentDd,
            ma200 = ma200,
            aboveMa200 = aboveMa200,
            ma200SlopeUp = ma200SlopeUp,
            relativeStrength = rs,
        )
    }

    /**
     * 날짜 정렬 매칭(휴장일 차이 시 직전 유효 거래일 보정)으로 1·3·6·12개월 시장 대비 초과수익률(RS)을 계산한다.
     */
    private fun computeRelativeStrength(
        stock: List<Candle>,
        bench: List<Candle>,
        benchSymbol: String,
        benchName: String,
    ): RelativeStrengthReport? {
        if (stock.size < 25 || bench.size < 25) return null

        fun benchCloseOnOrBefore(target: LocalDate): Candle? {
            var lo = 0
            var hi = bench.lastIndex
            var ans = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (bench[mid].date <= target) {
                    ans = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return if (ans >= 0) bench[ans] else null
        }

        val last = stock.lastIndex
        val endStock = stock[last]
        val endBench = benchCloseOnOrBefore(endStock.date) ?: return null
        // 벤치마크 최신 데이터가 종목보다 14일 이상 오래됐으면 비교 무효
        if (endBench.date.plusDays(14) < endStock.date) return null

        val horizons = listOf(
            "1개월" to 21,
            "3개월" to 63,
            "6개월" to 126,
            "1년" to 252,
        )
        val points = ArrayList<RelativeStrengthPoint>(horizons.size)
        for ((label, days) in horizons) {
            if (last < days) continue
            val startStock = stock[last - days]
            val startBench = benchCloseOnOrBefore(startStock.date) ?: continue
            if (startBench.date.plusDays(14) < startStock.date) continue
            if (startBench.date >= endBench.date) continue

            val sRet = (endStock.close - startStock.close) / startStock.close
            val bRet = (endBench.close - startBench.close) / startBench.close
            points.add(
                RelativeStrengthPoint(
                    label = label,
                    tradingDays = days,
                    stockReturn = sRet,
                    benchmarkReturn = bRet,
                    excessReturn = sRet - bRet,
                ),
            )
        }
        return if (points.isEmpty()) null else RelativeStrengthReport(benchSymbol, benchName, points)
    }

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
