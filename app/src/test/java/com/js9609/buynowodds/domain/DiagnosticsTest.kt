package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.Market
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

class DiagnosticsTest {

    @Test fun atr14MatchesPythonReferenceExactly() {
        // tools/reference.py _demo_vector() 와 동일 시계열 → ATR14_LAST = 3.6304618850576427
        var price = 100.0
        val closes = DoubleArray(500)
        val highs = DoubleArray(500)
        val lows = DoubleArray(500)
        for (i in 0 until 500) {
            val step = sin(i * 0.13) * 1.8 + cos(i * 0.047) * 1.1 + 0.06
            price = maxOf(10.0, price + step)
            val c = round(price * 10000.0) / 10000.0
            closes[i] = c
            highs[i] = round((c + 1.2 + abs(sin(i * 0.19))) * 10000.0) / 10000.0
            lows[i] = round(maxOf(1.0, c - 1.1 - abs(cos(i * 0.17))) * 10000.0) / 10000.0
        }
        val atr = Indicators.atr(highs, lows, closes, 14)
        assertTrue(atr[13].isNaN())
        assertEquals(3.6304618850576427, atr.last(), 1e-6)
    }

    @Test fun riskMetricsComputesPayoffProfitFactorMaeMfeAndRegimeSplit() {
        // 2건의 명확한 트레이드:
        // Case 0 (상승장 ma200=90): 진입 100 → 중간 저가 95(MAE -5%), 고가 115(MFE +15%), 만기 110 (+10%)
        // Case 1 (하락장 ma200=120): 진입 100 → 중간 저가 88(MAE -12%), 고가 102(MFE +2%), 만기 95 (-5%)
        val closes = doubleArrayOf(100.0, 98.0, 110.0, 100.0, 92.0, 95.0)
        val highs = doubleArrayOf(101.0, 115.0, 112.0, 101.0, 102.0, 96.0)
        val lows = doubleArrayOf(99.0, 95.0, 108.0, 99.0, 88.0, 94.0)
        val ma200 = doubleArrayOf(90.0, 90.0, 90.0, 120.0, 120.0, 120.0)

        val risk = Diagnostics.computeRiskMetrics(
            indices = listOf(0, 3),
            horizonDays = 2,
            targetRatio = 0.05,
            closes = closes,
            highs = highs,
            lows = lows,
            ma200 = ma200,
        )!!
        assertEquals(0.10, risk.avgWin!!, 1e-9)
        assertEquals(-0.05, risk.avgLoss!!, 1e-9)
        assertEquals(2.0, risk.payoffRatio!!, 1e-9)
        assertEquals(2.0, risk.profitFactor!!, 1e-9)
        assertEquals(0.025, risk.expectancy, 1e-9)
        assertEquals(-0.085, risk.avgMae, 1e-9)
        assertEquals(-0.12, risk.worstMae, 1e-9)
        assertEquals(0.085, risk.avgMfe, 1e-9)
        assertEquals(0.15, risk.bestMfe, 1e-9)
        assertEquals(1, risk.bullRegimeN)
        assertEquals(1.0, risk.bullRegimeHitProb!!, 1e-9)
        assertEquals(1, risk.bearRegimeN)
        assertEquals(0.0, risk.bearRegimeHitProb!!, 1e-9)
    }

    @Test fun stockDiagnosticsComputes52wPositionMddAndBenchmarkRelativeStrength() {
        val start = LocalDate.of(2024, 1, 1)
        // 종목: 300일 동안 100 → 160 상승 (중간 150 → 120 조정으로 MDD = -20%)
        val stock = List(300) { i ->
            val c = when {
                i < 150 -> 100.0 + i * (50.0 / 150.0)
                i < 200 -> 150.0 - (i - 150) * (30.0 / 50.0)
                else -> 120.0 + (i - 200) * (40.0 / 99.0)
            }
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.0, c - 1.0)
        }
        // 벤치마크: 같은 기간 100 → 115 완만 상승 (종목이 강한 초과성과)
        val bench = List(300) { i ->
            val c = 100.0 + i * (15.0 / 299.0)
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 0.5, c - 0.5)
        }
        val diag = Diagnostics.analyzeStock(
            rawCandles = stock,
            benchmarkCandles = bench,
            benchmarkSymbol = "^GSPC",
            benchmarkName = "S&P 500",
        )!!
        assertTrue(diag.position52w > 0.95)
        assertTrue("Expected MDD around -20%, got ${diag.mdd1y}", diag.mdd1y!! <= -0.19)
        assertNotNull(diag.atr14)
        assertNotNull(diag.annualizedVolatility)
        assertEquals(true, diag.aboveMa200)

        val rs = diag.relativeStrength!!
        assertEquals("^GSPC", rs.benchmarkSymbol)
        assertEquals(4, rs.points.size)
        assertTrue("Expected strong positive 1y excess return", rs.points.last().excessReturn > 0.25)

        // 시장별 벤치마크 매핑 검증
        assertEquals("^KS11", Diagnostics.benchmarkFor("005930.KS", Market.KR)?.first)
        assertEquals("^GSPC", Diagnostics.benchmarkFor("NVDA", Market.US)?.first)
        assertEquals("BTC-USD", Diagnostics.benchmarkFor("ETH-USD", Market.CRYPTO)?.first)
        assertEquals("^GSPC", Diagnostics.benchmarkFor("BTC-USD", Market.CRYPTO)?.first)
        assertFalse(Diagnostics.benchmarkFor("^GSPC", Market.INDEX)?.first == "^GSPC")
    }
}
