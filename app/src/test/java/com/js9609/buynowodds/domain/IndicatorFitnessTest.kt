package com.js9609.buynowodds.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin

class IndicatorFitnessTest {

    private fun oscillatingCandles(days: Int = 720, withVolume: Boolean = true): List<Candle> {
        val start = LocalDate.of(2022, 1, 3)
        return (0 until days).map { i ->
            // 주기 40거래일 진폭 ±14% 사인파: 과매도(저점) 구간에서 10거래일 뒤 반등이 앞 70%와 최근 30% 모두 일관됨
            val wave = 100.0 + 14.0 * sin(2.0 * PI * i / 40.0)
            val vol = if (withVolume) 1_000_000.0 * (1.0 + 0.4 * sin(2.0 * PI * i / 17.0)) else null
            Candle(
                date = start.plusDays(i.toLong()),
                close = wave,
                volume = vol,
                high = wave * 1.01,
                low = wave * 0.99,
            )
        }
    }

    @Test
    fun oscillatingSeriesRanksRsiAndBollingerHighWithOosConfirmation() {
        val candles = oscillatingCandles(days = 720, withVolume = true)
        val report = IndicatorFitness.evaluate(
            rawCandles = candles,
            months = 24,
            horizonDays = 10,
            targetPct = 5.0,
        )

        assertNull(report.emptyReason)
        assertEquals(6, report.items.size)
        assertNotNull(report.trainStart)
        assertNotNull(report.trainEnd)
        assertNotNull(report.testStart)
        assertNotNull(report.testEnd)
        assertTrue(report.trainEnd!!.isBefore(report.testStart!!))

        val rsiItem = report.items.first { it.indicator == IndicatorType.RSI }
        val bbItem = report.items.first { it.indicator == IndicatorType.BOLLINGER }
        assertEquals(FitnessOosStatus.CONFIRMED, rsiItem.oosStatus)
        assertEquals(FitnessVerdict.STRONG, rsiItem.verdict)
        assertTrue("RSI train spread should be large", rsiItem.trainSpread >= 0.30)
        assertEquals(FitnessOosStatus.CONFIRMED, bbItem.oosStatus)
        assertEquals(FitnessVerdict.STRONG, bbItem.verdict)

        val volItem = report.items.first { it.indicator == IndicatorType.VOLUME }
        assertTrue("Recommended indicators should not be empty", report.recommendedIndicators.isNotEmpty())
        assertTrue("Recommended indicators should be capped at 2", report.recommendedIndicators.size <= 2)
        for (ind in report.recommendedIndicators) {
            val item = report.items.first { it.indicator == ind }
            assertTrue(
                "Recommended indicator $ind must be STRONG or MODERATE",
                item.verdict == FitnessVerdict.STRONG || item.verdict == FitnessVerdict.MODERATE,
            )
            assertTrue("Recommended indicator $ind must be applicable today", item.canApplyToday)
        }
        assertTrue(
            "Uncorrelated VOLUME should score lower than RSI",
            volItem.score < rsiItem.score,
        )
        assertFalse(
            "Uncorrelated VOLUME must not be recommended",
            IndicatorType.VOLUME in report.recommendedIndicators,
        )
    }

    @Test
    fun missingVolumeMarksVolumeUnavailableAndNeverRecommendsIt() {
        val candles = oscillatingCandles(days = 720, withVolume = false)
        val report = IndicatorFitness.evaluate(
            rawCandles = candles,
            months = 24,
            horizonDays = 10,
            targetPct = 5.0,
        )

        val volItem = report.items.first { it.indicator == IndicatorType.VOLUME }
        assertEquals(FitnessVerdict.UNAVAILABLE, volItem.verdict)
        assertFalse(volItem.canApplyToday)
        assertFalse(IndicatorType.VOLUME in report.recommendedIndicators)
    }

    @Test
    fun regimeFlipInTest30PenalizesIndicatorToFailedAndWeak() {
        val start = LocalDate.of(2022, 1, 3)
        val n = 600
        val horizon = 5
        val splitApprox = 400
        // 앞 구간에서는 거래량 급증(>=2x) 때 +10% 상승, 저거래량(<0.5x) 때 -5% 하락
        // 최근 30% 구간에서는 정확히 반대(거래량 급증 때 -10% 하락, 저거래량 때 +10% 상승)로 국면 반전
        val closes = DoubleArray(n) { 100.0 }
        val vols = DoubleArray(n) { 1_000_000.0 }
        var i = 30
        while (i + horizon < n) {
            val isSurge = ((i / 10) % 2 == 0)
            vols[i] = if (isSurge) 2_800_000.0 else 350_000.0
            val rally = if (i < splitApprox) isSurge else !isSurge
            closes[i + horizon] = if (rally) 112.0 else 90.0
            i += 10
        }
        val candles = (0 until n).map { idx ->
            Candle(
                date = start.plusDays(idx.toLong()),
                close = closes[idx],
                volume = vols[idx],
                high = closes[idx] * 1.01,
                low = closes[idx] * 0.99,
            )
        }

        val report = IndicatorFitness.evaluate(
            rawCandles = candles,
            months = 24,
            horizonDays = horizon,
            targetPct = 5.0,
        )
        val volItem = report.items.first { it.indicator == IndicatorType.VOLUME }
        assertNotNull(volItem.bestBucket)
        assertEquals(FitnessOosStatus.FAILED, volItem.oosStatus)
        assertEquals(FitnessVerdict.WEAK, volItem.verdict)
        assertFalse("Flipped indicator must never be recommended", IndicatorType.VOLUME in report.recommendedIndicators)
    }

    @Test
    fun shortWindowReturnsHonestEmptyReason() {
        val candles = oscillatingCandles(days = 400, withVolume = true)
        val report = IndicatorFitness.evaluate(
            rawCandles = candles,
            months = 1,
            horizonDays = 21,
            targetPct = 5.0,
        )

        assertNotNull(report.emptyReason)
        assertTrue(report.items.isEmpty())
        assertTrue(report.recommendedIndicators.isEmpty())
    }

    @Test
    fun zeroLookAheadLeakageMutatingFutureTestPricesDoesNotAffectTrainStats() {
        val base = oscillatingCandles(days = 650, withVolume = true)
        val horizon = 10
        val rep1 = IndicatorFitness.evaluate(base, months = 24, horizonDays = horizon, targetPct = 5.0)
        assertNotNull(rep1.testStart)
        val testStartIdx = base.indexOfFirst { it.date == rep1.testStart }
        assertTrue(testStartIdx > 0)

        // Test 시작일 이후의 가격만 극단적으로 변형(단, Test 시작일 당일 종가까지는 유지해 Train 만기 수익률 불변 확인)
        val mutated = base.mapIndexed { idx, c ->
            if (idx > testStartIdx) {
                val factor = if (idx % 2 == 0) 1.35 else 0.75
                c.copy(close = c.close * factor, high = (c.high ?: c.close) * factor, low = (c.low ?: c.close) * factor)
            } else {
                c
            }
        }
        val rep2 = IndicatorFitness.evaluate(mutated, months = 24, horizonDays = horizon, targetPct = 5.0)

        assertEquals(rep1.trainStart, rep2.trainStart)
        assertEquals(rep1.trainEnd, rep2.trainEnd)
        assertEquals(rep1.testStart, rep2.testStart)

        for (ind in IndicatorType.entries) {
            val a = rep1.items.first { it.indicator == ind }
            val b = rep2.items.first { it.indicator == ind }
            assertEquals("Train N must not leak for $ind", a.trainN, b.trainN)
            assertEquals("Train baseline must not leak for $ind", a.trainBaselineProb, b.trainBaselineProb, 1e-12)
            assertEquals("Best bucket must not leak for $ind", a.bestBucket, b.bestBucket)
            assertEquals("Worst bucket must not leak for $ind", a.worstBucket, b.worstBucket)
            assertEquals("Train spread must not leak for $ind", a.trainSpread, b.trainSpread, 1e-12)
        }
    }
}
