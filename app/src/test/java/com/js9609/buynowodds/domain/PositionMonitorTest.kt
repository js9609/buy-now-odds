package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.PositionStore
import com.js9609.buynowodds.data.SymbolItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class PositionMonitorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun steadyUptrendCandles(days: Int = 260, startPrice: Double = 100.0): MutableList<Candle> {
        val start = LocalDate.of(2024, 1, 2)
        return (0 until days).map { i ->
            val p = startPrice + i * 0.25
            Candle(
                date = start.plusDays(i.toLong()),
                close = p,
                volume = 1_000_000.0,
                high = p * 1.01,
                low = p * 0.99,
            )
        }.toMutableList()
    }

    @Test
    fun targetReachedStatusAndIntradayMfeMaeTracking() {
        val candles = steadyUptrendCandles(240, 100.0)
        val entryCandle = candles.last()
        val entryPrice = entryCandle.close
        val pos = TrackedPosition(
            id = "POS|AAPL|1",
            symbol = SymbolItem("AAPL", "애플", Market.US),
            entryDate = entryCandle.date,
            entryPrice = entryPrice,
            targetPct = 5.0,
            horizonDays = 21,
            months = 12,
            indicators = IndicatorType.DEFAULT_SET,
            entryHitProb = 0.65,
            entryBaselineProb = 0.45,
            entryAvgMae = -0.04,
            entryWorstMae = -0.10,
            entryAboveMa20 = true,
            entryAboveMa200 = true,
        )

        // 진입 후 3거래일: 장중 -2% 흔들림 후 +6.5% 돌파
        candles.add(Candle(entryCandle.date.plusDays(1), entryPrice * 0.99, 1_000_000.0, entryPrice * 1.005, entryPrice * 0.98))
        candles.add(Candle(entryCandle.date.plusDays(2), entryPrice * 1.03, 1_100_000.0, entryPrice * 1.04, entryPrice * 0.995))
        candles.add(Candle(entryCandle.date.plusDays(3), entryPrice * 1.065, 1_300_000.0, entryPrice * 1.075, entryPrice * 1.03))

        val eval = PositionMonitor.evaluate(pos, candles)
        assertNotNull(eval)
        assertEquals(PositionStatus.TARGET_REACHED, eval!!.status)
        assertTrue(eval.targetReachedNow)
        assertTrue(eval.targetTouchedDuringHold)
        assertEquals(3, eval.tradingDaysHeld)
        assertEquals(18, eval.remainingTradingDays)
        assertEquals(6.5, eval.returnPct, 1e-4)
        assertEquals(-2.0, eval.minReturnPct, 1e-4)
        assertEquals(7.5, eval.maxReturnPct, 1e-4)
        assertTrue(eval.isAlertEvent)
    }

    @Test
    fun flowChangedDetectedOnWorstMaeBreachAndMa200Break() {
        val candles = steadyUptrendCandles(240, 100.0)
        val entryCandle = candles.last()
        val entryPrice = entryCandle.close
        val pos = TrackedPosition(
            id = "POS|005930.KS|2",
            symbol = SymbolItem("005930.KS", "삼성전자", Market.KR),
            entryDate = entryCandle.date,
            entryPrice = entryPrice,
            targetPct = 5.0,
            horizonDays = 21,
            months = 12,
            indicators = IndicatorType.DEFAULT_SET,
            entryHitProb = 0.70,
            entryBaselineProb = 0.45,
            entryAvgMae = -0.04,
            entryWorstMae = -0.09,
            entryAboveMa20 = true,
            entryAboveMa200 = true,
        )

        // 급락으로 과거 최악 낙폭(-9%) 이탈 + 200일선 하향 붕괴
        for (d in 1..5) {
            val dropPrice = entryPrice * (1.0 - 0.05 * d) // d=5 -> -25% (200일선 훨씬 하회)
            candles.add(Candle(entryCandle.date.plusDays(d.toLong()), dropPrice, 2_000_000.0, dropPrice * 1.01, dropPrice * 0.99))
        }

        val eval = PositionMonitor.evaluate(pos, candles)
        assertNotNull(eval)
        assertEquals(PositionStatus.FLOW_CHANGED, eval!!.status)
        assertFalse(eval.targetReachedNow)
        assertTrue(eval.checks.any { it.severity == CheckSeverity.BROKEN && it.title.contains("최악 낙폭") })
        assertTrue(eval.checks.any { it.severity == CheckSeverity.BROKEN && it.title.contains("200일선") })
        assertTrue(eval.isAlertEvent)
    }

    @Test
    fun horizonExpiredWithoutTargetTriggersWatchCloselyAndAlertEvent() {
        val candles = steadyUptrendCandles(240, 100.0)
        val entryCandle = candles.last()
        val entryPrice = entryCandle.close
        val pos = TrackedPosition(
            id = "POS|NVDA|3",
            symbol = SymbolItem("NVDA", "엔비디아", Market.US),
            entryDate = entryCandle.date,
            entryPrice = entryPrice,
            targetPct = 10.0,
            horizonDays = 10,
            months = 12,
            indicators = IndicatorType.DEFAULT_SET,
            entryAvgMae = -0.05,
            entryWorstMae = -0.12,
            entryAboveMa20 = true,
            entryAboveMa200 = true,
        )

        // 12거래일 동안 완만히 +1%대 횡보(20/200일선 유지, 목표 +10% 미달성, 기간 만기)
        for (d in 1..12) {
            val p = entryPrice * (1.0 + 0.001 * d)
            candles.add(Candle(entryCandle.date.plusDays(d.toLong()), p, 1_000_000.0, p * 1.005, p * 0.995))
        }

        val eval = PositionMonitor.evaluate(pos, candles)
        assertNotNull(eval)
        assertTrue(eval!!.horizonExpired)
        assertEquals(12, eval.tradingDaysHeld)
        assertEquals(0, eval.remainingTradingDays)
        assertTrue(eval.checks.any { it.severity == CheckSeverity.CAUTION && it.title.contains("만기") })
        assertTrue(eval.isAlertEvent)
    }

    @Test
    fun notificationDeduplicationPreventsDailySpamButEscalatesOnStatusChange() {
        val sym = SymbolItem("AAPL", "애플", Market.US)
        val d1 = LocalDate.of(2026, 12, 20)
        val d2 = LocalDate.of(2026, 12, 21)
        val basePos = TrackedPosition(
            id = "POS|AAPL|4",
            symbol = sym,
            entryDate = LocalDate.of(2026, 12, 1),
            entryPrice = 100.0,
            targetPct = 5.0,
            horizonDays = 21,
            months = 12,
            indicators = IndicatorType.DEFAULT_SET,
            dailyMonitorEnabled = true,
        )
        fun fakeEval(asOf: LocalDate, status: PositionStatus) = PositionEvaluation(
            positionId = basePos.id,
            asOf = asOf,
            currentPrice = if (status == PositionStatus.TARGET_REACHED) 106.0 else 88.0,
            returnPct = if (status == PositionStatus.TARGET_REACHED) 6.0 else -12.0,
            maxReturnPct = 6.0,
            minReturnPct = -12.0,
            tradingDaysHeld = 5,
            remainingTradingDays = 16,
            horizonExpired = false,
            targetPrice = 105.0,
            targetReachedNow = status == PositionStatus.TARGET_REACHED,
            targetTouchedDuringHold = status == PositionStatus.TARGET_REACHED,
            remainingToTargetPct = 0.0,
            freshHitProb = null,
            freshBaselineProb = null,
            freshSampleN = 0,
            probDeltaPp = null,
            remainingGoalHitProb = null,
            remainingGoalSampleN = 0,
            todaySummary = "",
            status = status,
            headline = "",
            holdGuidance = "",
            checks = emptyList(),
        )

        val brokenD1 = fakeEval(d1, PositionStatus.FLOW_CHANGED)
        assertTrue("First FLOW_CHANGED should notify", PositionMonitor.shouldNotifyNow(basePos, brokenD1))

        val notifiedPos = basePos.copy(
            lastCheckedDate = d1,
            lastStatus = PositionStatus.FLOW_CHANGED,
            lastNotifiedDate = d1,
            lastNotifiedStatus = PositionStatus.FLOW_CHANGED,
        )
        assertFalse("Same day same status must not repeat", PositionMonitor.shouldNotifyNow(notifiedPos, brokenD1))
        assertFalse(
            "Next day continuing FLOW_CHANGED must not spam",
            PositionMonitor.shouldNotifyNow(notifiedPos, fakeEval(d2, PositionStatus.FLOW_CHANGED)),
        )
        assertTrue(
            "Escalation to TARGET_REACHED must notify",
            PositionMonitor.shouldNotifyNow(notifiedPos, fakeEval(d2, PositionStatus.TARGET_REACHED)),
        )
        assertFalse(
            "Disabled monitor must never notify",
            PositionMonitor.shouldNotifyNow(basePos.copy(dailyMonitorEnabled = false), brokenD1),
        )
    }

    @Test
    fun positionStoreRoundTripPersistencePreservesAllFields() {
        val file = tempFolder.newFile("tracked_positions.tsv")
        val store = PositionStore(file)
        val pos = TrackedPosition(
            id = "POS|005930.KS|999",
            symbol = SymbolItem("005930.KS", "삼성전자", Market.KR),
            entryDate = LocalDate.of(2026, 12, 15),
            entryPrice = 71500.0,
            targetPct = 7.5,
            horizonDays = 21,
            months = 60,
            indicators = setOf(IndicatorType.ICHIMOKU, IndicatorType.RSI),
            entryHitProb = 0.68,
            entryBaselineProb = 0.42,
            entryAvgMae = -0.045,
            entryWorstMae = -0.118,
            entryAtr14Pct = 0.022,
            entryAboveMa20 = true,
            entryAboveMa200 = true,
            entryAboveIchimokuCloud = true,
            entrySummary = "일목 구름 위 · RSI 54",
            dailyMonitorEnabled = true,
            lastCheckedDate = LocalDate.of(2026, 12, 28),
            lastStatus = PositionStatus.WATCH_CLOSELY,
            lastReturnPct = -2.3,
            lastHeadline = "단기 추세(20일선) 이탈",
            lastNotifiedDate = LocalDate.of(2026, 12, 27),
            lastNotifiedStatus = PositionStatus.FLOW_CHANGED,
            createdAtMillis = 1735400000000L,
        )

        store.saveAll(listOf(pos))
        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals(pos, loaded.first())
    }
}
