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
