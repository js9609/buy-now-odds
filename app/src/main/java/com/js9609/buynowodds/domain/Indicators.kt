package com.js9609.buynowodds.domain

import kotlin.math.sqrt

object Indicators {
    /** 단순이동평균(구간 직접 합산으로 장기 드리프트·NaN 전파 방지). 앞부분은 NaN. */
    fun sma(values: DoubleArray, period: Int): DoubleArray {
        require(period > 0) { "period must be positive" }
        val out = DoubleArray(values.size) { Double.NaN }
        if (values.size < period) return out
        for (i in period - 1 until values.size) {
            var sum = 0.0
            for (j in i - period + 1..i) sum += values[j]
            out[i] = sum / period
        }
        return out
    }

    /** Wilder RSI. index < period 는 NaN. */
    fun rsi(values: DoubleArray, period: Int = 14): DoubleArray {
        require(period > 0) { "period must be positive" }
        val out = DoubleArray(values.size) { Double.NaN }
        if (values.size <= period) return out
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val d = values[i] - values[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        var avgGain = gain / period
        var avgLoss = loss / period
        out[period] = rsiValue(avgGain, avgLoss)
        for (i in period + 1 until values.size) {
            val d = values[i] - values[i - 1]
            val g = if (d > 0) d else 0.0
            val l = if (d < 0) -d else 0.0
            avgGain = (avgGain * (period - 1) + g) / period
            avgLoss = (avgLoss * (period - 1) + l) / period
            out[i] = rsiValue(avgGain, avgLoss)
        }
        return out
    }

    private fun rsiValue(avgGain: Double, avgLoss: Double): Double = when {
        avgLoss == 0.0 && avgGain == 0.0 -> 50.0
        avgLoss == 0.0 -> 100.0
        else -> 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
    }

    fun rsiBucket(rsi: Double): Int {
        require(!rsi.isNaN()) { "RSI must not be NaN" }
        return when {
            rsi < 30 -> 0
            rsi < 50 -> 1
            rsi < 70 -> 2
            else -> 3
        }
    }

    /** 종가와 MA 5/20/60/120의 크기 순서(내림차순). 동률은 라벨 순서 고정. */
    fun maOrder(close: Double, ma5: Double, ma20: Double, ma60: Double, ma120: Double): String {
        val items = listOf("종가" to close, "5" to ma5, "20" to ma20, "60" to ma60, "120" to ma120)
        return items.withIndex()
            .sortedWith(compareByDescending<IndexedValue<Pair<String, Double>>> { it.value.second }.thenBy { it.index })
            .joinToString(">") { it.value.first }
    }

    fun trend(ma5: Double, ma20: Double, ma60: Double, ma120: Double): String = when {
        ma5 > ma20 && ma20 > ma60 && ma60 > ma120 -> "정배열"
        ma5 < ma20 && ma20 < ma60 && ma60 < ma120 -> "역배열"
        else -> "혼조"
    }

    /** 지수이동평균(EMA). index < period - 1 은 NaN, 초기값은 첫 period 구간 SMA. */
    fun ema(values: DoubleArray, period: Int): DoubleArray {
        require(period > 0) { "period must be positive" }
        val out = DoubleArray(values.size) { Double.NaN }
        if (values.size < period) return out
        var sum = 0.0
        for (i in 0 until period) sum += values[i]
        out[period - 1] = sum / period
        val k = 2.0 / (period + 1)
        for (i in period until values.size) {
            out[i] = values[i] * k + out[i - 1] * (1.0 - k)
        }
        return out
    }

    data class MacdSeries(
        val macd: DoubleArray,
        val signal: DoubleArray,
        val histogram: DoubleArray,
    )

    /** MACD(12, 26, 9). index < slow + signal - 2 (= 33) 의 signal/histogram 은 NaN. */
    fun macd(values: DoubleArray, fast: Int = 12, slow: Int = 26, signal: Int = 9): MacdSeries {
        require(fast > 0 && slow > fast && signal > 0) { "Invalid MACD periods: $fast/$slow/$signal" }
        val n = values.size
        val macdLine = DoubleArray(n) { Double.NaN }
        val signalLine = DoubleArray(n) { Double.NaN }
        val hist = DoubleArray(n) { Double.NaN }
        if (n < slow) return MacdSeries(macdLine, signalLine, hist)

        val emaFast = ema(values, fast)
        val emaSlow = ema(values, slow)
        val macdStart = slow - 1
        for (i in macdStart until n) {
            macdLine[i] = emaFast[i] - emaSlow[i]
        }

        val signalStart = macdStart + signal - 1
        if (n <= signalStart) return MacdSeries(macdLine, signalLine, hist)

        var sum = 0.0
        for (i in macdStart..signalStart) sum += macdLine[i]
        signalLine[signalStart] = sum / signal
        hist[signalStart] = macdLine[signalStart] - signalLine[signalStart]
        val k = 2.0 / (signal + 1)
        for (i in signalStart + 1 until n) {
            signalLine[i] = macdLine[i] * k + signalLine[i - 1] * (1.0 - k)
            hist[i] = macdLine[i] - signalLine[i]
        }
        return MacdSeries(macdLine, signalLine, hist)
    }

    /** MACD 4분류: 0=상승강화(>=0,>=0), 1=상승둔화(>=0,<0), 2=하락반등(<0,>=0), 3=하락강화(<0,<0). */
    fun macdBucket(macd: Double, histogram: Double): Int {
        require(!macd.isNaN() && !histogram.isNaN()) { "MACD/histogram must not be NaN" }
        return when {
            macd >= 0.0 && histogram >= 0.0 -> 0
            macd >= 0.0 -> 1
            histogram >= 0.0 -> 2
            else -> 3
        }
    }

    data class BollingerSeries(
        val upper: DoubleArray,
        val middle: DoubleArray,
        val lower: DoubleArray,
        val percentB: DoubleArray,
    )

    /** 볼린저밴드(20, ±2σ, 모표준편차). index < period - 1 은 NaN. */
    fun bollinger(values: DoubleArray, period: Int = 20, mult: Double = 2.0): BollingerSeries {
        require(period > 1 && mult.isFinite() && mult > 0.0) { "Invalid Bollinger params" }
        val n = values.size
        val middle = sma(values, period)
        val upper = DoubleArray(n) { Double.NaN }
        val lower = DoubleArray(n) { Double.NaN }
        val percentB = DoubleArray(n) { Double.NaN }
        if (n < period) return BollingerSeries(upper, middle, lower, percentB)

        for (i in period - 1 until n) {
            val m = middle[i]
            var sq = 0.0
            for (j in i - period + 1..i) {
                val d = values[j] - m
                sq += d * d
            }
            val sd = sqrt(sq / period)
            val u = m + mult * sd
            val l = m - mult * sd
            upper[i] = u
            lower[i] = l
            val band = u - l
            val eps = maxOf(1e-15, kotlin.math.abs(m) * 1e-10)
            percentB[i] = if (band <= eps) 0.5 else (values[i] - l) / band
        }
        return BollingerSeries(upper, middle, lower, percentB)
    }

    /** 볼린저 %B 4분류: 0=하단 이탈(<0), 1=하단~중앙(0~0.5), 2=중앙~상단(0.5~1), 3=상단 돌파(>=1). */
    fun bollingerBucket(percentB: Double): Int {
        require(!percentB.isNaN()) { "percentB must not be NaN" }
        return when {
            percentB < 0.0 -> 0
            percentB < 0.5 -> 1
            percentB < 1.0 -> 2
            else -> 3
        }
    }

    data class VolumeSeries(
        val avg: DoubleArray,
        val ratio: DoubleArray,
    )

    /**
     * 20일 평균 대비 거래량 비율(volume / avg20).
     * 결측(NaN) 또는 0 이하 거래량은 제외하며, 20일 창 안에 유효 거래일이 minValid(15)일 이상이고 당일 거래량이 유효할 때만 산출한다.
     */
    fun volumeRatio(volumes: DoubleArray, period: Int = 20, minValid: Int = 15): VolumeSeries {
        require(period > 0 && minValid in 1..period) { "Invalid volumeRatio params" }
        val n = volumes.size
        val avg = DoubleArray(n) { Double.NaN }
        val ratio = DoubleArray(n) { Double.NaN }
        if (n < period) return VolumeSeries(avg, ratio)

        for (i in period - 1 until n) {
            val cur = volumes[i]
            if (!cur.isFinite() || cur <= 0.0) continue
            var sum = 0.0
            var count = 0
            for (j in i - period + 1..i) {
                val v = volumes[j]
                if (v.isFinite() && v > 0.0) {
                    sum += v
                    count++
                }
            }
            if (count >= minValid && sum.isFinite() && sum > 0.0) {
                val a = sum / count
                avg[i] = a
                ratio[i] = cur / a
            }
        }
        return VolumeSeries(avg, ratio)
    }

    /** 거래량 비율 4분류: 0=거래 침체(<0.7x), 1=평균 미만(0.7~1.0x), 2=평균 이상(1.0~1.5x), 3=거래 급증(>=1.5x). */
    fun volumeBucket(ratio: Double): Int {
        require(!ratio.isNaN()) { "volume ratio must not be NaN" }
        return when {
            ratio < 0.7 -> 0
            ratio < 1.0 -> 1
            ratio < 1.5 -> 2
            else -> 3
        }
    }

    data class IchimokuSeries(
        val tenkan: DoubleArray,
        val kijun: DoubleArray,
        val spanA: DoubleArray,
        val spanB: DoubleArray,
        val cloudTop: DoubleArray,
        val cloudBottom: DoubleArray,
        val futureSpanA: DoubleArray,
        val futureSpanB: DoubleArray,
    )

    /**
     * 일목균형표(9, 26, 52, 선행 26).
     * - 전환선(9): 최근 9일 (최고가+최저가)/2
     * - 기준선(26): 최근 26일 (최고가+최저가)/2
     * - 선행스팬1/2(현재 차트 기준): 26거래일 전에 계산된 (전환+기준)/2 및 52일 중간값 (미래 누수 0)
     * - 고가/저가가 결측이면 종가를 사용한다.
     */
    fun ichimoku(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        tenkanPeriod: Int = 9,
        kijunPeriod: Int = 26,
        senkouBPeriod: Int = 52,
        displacement: Int = 26,
    ): IchimokuSeries {
        require(highs.size == closes.size && lows.size == closes.size) { "OHLC array size mismatch" }
        require(tenkanPeriod > 0 && kijunPeriod > 0 && senkouBPeriod > 0 && displacement > 0) {
            "Invalid Ichimoku periods"
        }
        val n = closes.size
        val effHigh = DoubleArray(n) { i ->
            val h = highs[i]
            val c = closes[i]
            if (h.isFinite() && h > 0.0) maxOf(h, c) else c
        }
        val effLow = DoubleArray(n) { i ->
            val l = lows[i]
            val c = closes[i]
            if (l.isFinite() && l > 0.0) minOf(l, c) else c
        }

        fun midpoint(period: Int): DoubleArray {
            val out = DoubleArray(n) { Double.NaN }
            if (n < period) return out
            for (i in period - 1 until n) {
                var hi = effHigh[i]
                var lo = effLow[i]
                for (j in i - period + 1 until i) {
                    if (effHigh[j] > hi) hi = effHigh[j]
                    if (effLow[j] < lo) lo = effLow[j]
                }
                out[i] = (hi + lo) / 2.0
            }
            return out
        }

        val tenkan = midpoint(tenkanPeriod)
        val kijun = midpoint(kijunPeriod)
        val futureSpanA = DoubleArray(n) { i ->
            if (!tenkan[i].isNaN() && !kijun[i].isNaN()) (tenkan[i] + kijun[i]) / 2.0 else Double.NaN
        }
        val futureSpanB = midpoint(senkouBPeriod)

        val spanA = DoubleArray(n) { Double.NaN }
        val spanB = DoubleArray(n) { Double.NaN }
        val cloudTop = DoubleArray(n) { Double.NaN }
        val cloudBottom = DoubleArray(n) { Double.NaN }

        for (i in displacement until n) {
            val a = futureSpanA[i - displacement]
            val b = futureSpanB[i - displacement]
            spanA[i] = a
            spanB[i] = b
            if (!a.isNaN() && !b.isNaN()) {
                cloudTop[i] = maxOf(a, b)
                cloudBottom[i] = minOf(a, b)
            }
        }

        return IchimokuSeries(
            tenkan = tenkan,
            kijun = kijun,
            spanA = spanA,
            spanB = spanB,
            cloudTop = cloudTop,
            cloudBottom = cloudBottom,
            futureSpanA = futureSpanA,
            futureSpanB = futureSpanB,
        )
    }

    /**
     * 일목균형표 구름대 4분류 (LOOSE: 구름 위[2,3] vs 구름 안·아래[0,1] 이 EXACT를 항상 포함).
     * 0=구름 아래, 1=구름 안, 2=구름 돌파(최근 5거래일 내 상향 돌파), 3=구름 위(상승 유지).
     */
    fun ichimokuBucket(closes: DoubleArray, series: IchimokuSeries, index: Int, breakoutLookback: Int = 5): Int {
        val top = series.cloudTop[index]
        val bot = series.cloudBottom[index]
        require(!top.isNaN() && !bot.isNaN()) { "Ichimoku cloud must not be NaN at $index" }
        val c = closes[index]
        return when {
            c < bot -> 0
            c <= top -> 1
            else -> {
                var freshBreakout = false
                val start = maxOf(0, index - breakoutLookback)
                for (k in start until index) {
                    val prevTop = series.cloudTop[k]
                    if (!prevTop.isNaN() && closes[k] <= prevTop) {
                        freshBreakout = true
                        break
                    }
                }
                if (freshBreakout) 2 else 3
            }
        }
    }

    /**
     * Wilder ATR(Average True Range, 기본 14일).
     * 고가/저가가 결측이면 종가 변동폭(|close[i] - close[i-1]|)을 사용한다. index < period 은 NaN.
     */
    fun atr(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int = 14,
    ): DoubleArray {
        require(highs.size == closes.size && lows.size == closes.size) { "OHLC array size mismatch" }
        require(period > 0) { "ATR period must be positive" }
        val n = closes.size
        val out = DoubleArray(n) { Double.NaN }
        if (n <= period) return out

        val tr = DoubleArray(n) { Double.NaN }
        for (i in 1 until n) {
            val c = closes[i]
            val prevC = closes[i - 1]
            val h = highs[i].let { if (it.isFinite() && it > 0.0) maxOf(it, c) else c }
            val l = lows[i].let { if (it.isFinite() && it > 0.0) minOf(it, c) else c }
            val hl = h - l
            val hc = kotlin.math.abs(h - prevC)
            val lc = kotlin.math.abs(l - prevC)
            tr[i] = maxOf(hl, hc, lc)
        }

        var sum = 0.0
        for (i in 1..period) sum += tr[i]
        var cur = sum / period
        out[period] = cur
        for (i in period + 1 until n) {
            cur = (cur * (period - 1) + tr[i]) / period
            out[i] = cur
        }
        return out
    }

    /** Wilson 95% 신뢰구간. */
    fun wilson(hits: Int, n: Int, z: Double = 1.96): Pair<Double, Double> {
        if (n <= 0) return 0.0 to 1.0
        require(hits in 0..n) { "hits ($hits) must be in 0..$n" }
        val p = hits.toDouble() / n
        val z2 = z * z
        val denom = 1 + z2 / n
        val center = (p + z2 / (2 * n)) / denom
        val half = z * sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denom
        return (center - half).coerceAtLeast(0.0) to (center + half).coerceAtMost(1.0)
    }
}
