package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.AlertEvaluator
import com.js9609.buynowodds.data.AlertRule
import com.js9609.buynowodds.data.AlertStore
import com.js9609.buynowodds.data.CancelToken
import com.js9609.buynowodds.data.HttpClient
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.SymbolItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

class StrategyOptimizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun oscillatingCandles(days: Int = 900): List<Candle> {
        val start = LocalDate.of(2021, 1, 1)
        var price = 100.0
        return List(days) { i ->
            // 주기적 반등 파동 + 완만 상승(과매도 반등 패턴이 실제로 존재하도록 구성)
            val wave = sin(i * 0.16) * 2.4 + cos(i * 0.055) * 1.4 + 0.05
            price = maxOf(20.0, price + wave)
            val p = round(price * 100.0) / 100.0
            val v = round(1_000_000.0 * (1.0 + 0.7 * sin(i * 0.23) + 0.4 * cos(i * 0.09)))
            Candle(start.plusDays(i.toLong()), p, maxOf(10_000.0, v))
        }
    }

    @Test fun ruleEncodeDecodeRoundTripAllConditionTypes() {
        val all = listOf(
            AtomicCondition.RsiZone(9, 0.0, 35.0),
            AtomicCondition.RsiZone(14, 30.0, 45.0),
            AtomicCondition.RsiZone(21, 70.0, 100.0),
            AtomicCondition.MacdZone(6, 13, 5, 2),
            AtomicCondition.BollingerZone(20, 1.5, 0),
            AtomicCondition.VolumeZone(10, 1.5, null),
            AtomicCondition.VolumeZone(20, 0.0, 0.7),
            AtomicCondition.MaCross(5, 20, true),
            AtomicCondition.CloseVsMa(60, false),
        )
        for (c in all) {
            val decoded = AtomicCondition.decode(c.encode())
            assertEquals(c, decoded)
            assertTrue(c.label().isNotBlank())
        }
        val pair = StrategyRule(listOf(all[0], all[5]))
        assertEquals(pair, StrategyRule.decode(pair.encode()))
    }

    @Test fun optimizerEnforcesMin20Min5ClustersStrictNoLeakage7030SplitAndLatestEvalParity() {
        val candles = oscillatingCandles(days = 900)
        val report = StrategyOptimizer.optimize(
            rawCandles = candles,
            months = 24,
            horizonDays = 10,
            targetPct = 3.0,
            minSamples = 20,
            minClusters = 5,
            topK = 5,
        )
        assertTrue("Expected many evaluated rules, got ${report.evaluatedRules}", report.evaluatedRules >= 50)
        assertTrue("Expected candidates found on oscillating wave", report.candidates.isNotEmpty())
        assertTrue(report.candidates.size <= 5)
        assertNotNull(report.trainStart)
        assertNotNull(report.trainEnd)
        assertNotNull(report.testStart)
        assertNotNull(report.testEnd)
        // 엄밀한 시간 격리: Train 종료일 + horizonDays <= Test 시작일 (미래 누수 0)
        assertTrue(report.trainEnd!!.plusDays(10) <= report.testStart!!)

        for (cand in report.candidates) {
            assertTrue("total.n >= 20 required", cand.total.n >= 20)
            assertTrue("total.clusters >= 5 required", cand.total.clusters >= 5)
            assertTrue("train beats baseline", cand.train.hitProb > cand.train.baselineProb)
            assertTrue("distinct indicator families", cand.rule.conditions.map { it.family }.distinct().size == cand.rule.conditions.size)
            // evaluateLatest와 candidate.todayMatched 완전 일치
            val live = StrategyOptimizer.evaluateLatest(candles, cand.rule)
            assertTrue(live.valid)
            assertEquals(cand.todayMatched, live.matched)
        }
    }

    @Test fun optimizerShortWindowReturnsGracefulEmptyReport() {
        val candles = oscillatingCandles(days = 250)
        val report = StrategyOptimizer.optimize(
            rawCandles = candles,
            months = 1,
            horizonDays = 21,
            targetPct = 5.0,
        )
        assertTrue(report.candidates.isEmpty())
        assertNotNull(report.emptyReason)
    }

    @Test fun alertStorePersistenceAndEvaluatorGroupedFetchWithSameDayDedup() {
        val file = tempFolder.newFile("alerts.tsv")
        val store = AlertStore(file)
        val sym = SymbolItem("AAPL", "애플", Market.US)

        // 종가가 단조 상승하는 200일 시계열 → "종가 > 5일선"은 항상 충족, "종가 < 5일선"은 미충족
        val start = LocalDate.of(2024, 1, 1)
        val ts = (0 until 200).joinToString(",") { (start.plusDays(it.toLong()).toEpochDay() * 86400L).toString() }
        val prices = (0 until 200).joinToString(",") { (100.0 + it).toString() }
        val vols = (0 until 200).joinToString(",") { "1000000" }
        val yahooJson = """{"chart":{"result":[{"meta":{"exchangeTimezoneName":"UTC"},"timestamp":[$ts],"indicators":{"quote":[{"close":[$prices],"volume":[$vols]}],"adjclose":[{"adjclose":[$prices]}]}}]}}"""

        var httpCalls = 0
        val repo = PriceRepository(
            http = object : HttpClient {
                override fun get(url: String, cancelToken: CancelToken?): String {
                    httpCalls++
                    return yahooJson
                }
            },
            cache = null,
        )

        val matchRule = StrategyRule(listOf(AtomicCondition.CloseVsMa(5, above = true)))
        val missRule = StrategyRule(listOf(AtomicCondition.CloseVsMa(5, above = false)))
        val a1 = AlertRule(
            id = AlertRule.stableId("AAPL", 21, 5.0, matchRule),
            symbol = sym,
            rule = matchRule,
            horizonDays = 21,
            targetPct = 5.0,
            expectedHitProb = 0.72,
            enabled = true,
            createdAtMillis = 1000L,
        )
        val a2 = AlertRule(
            id = AlertRule.stableId("AAPL", 21, 5.0, missRule),
            symbol = sym,
            rule = missRule,
            horizonDays = 21,
            targetPct = 5.0,
            expectedHitProb = 0.65,
            enabled = true,
            createdAtMillis = 2000L,
        )
        store.upsert(a1)
        store.upsert(a2)
        assertEquals(2, store.load().size)

        val evaluator = AlertEvaluator(repo, store)
        val firstRun = evaluator.evaluateAll(forceRefresh = true)
        // 동일 종목 2개 규칙은 HTTP 1회만 호출 (200봉 이상이라 range=max 폴백 없음)
        assertEquals(1, httpCalls)
        assertEquals(2, firstRun.checkedCount)
        assertEquals(1, firstRun.newlyTriggered.size)
        assertEquals(a1.id, firstRun.newlyTriggered.first().alert.id)

        // 같은 기준일(asOf)에 다시 실행하면 중복 알림 발송 금지!
        val secondRun = evaluator.evaluateAll(forceRefresh = true)
        assertEquals(0, secondRun.newlyTriggered.size)
        val persisted = store.load().associateBy { it.id }
        assertEquals(true, persisted[a1.id]?.lastMatched)
        assertEquals(false, persisted[a2.id]?.lastMatched)
        assertNotNull(persisted[a1.id]?.lastNotifiedDate)
    }

    @Test fun ichimokuSignalsEncodeDecodePresetsAndCloudBreakoutAlert() {
        // 모든 일목 신호 인코딩/디코딩 왕복 검증
        for (sig in IchimokuSignalType.entries) {
            val cond = AtomicCondition.IchimokuSignal(sig)
            assertEquals(cond, AtomicCondition.decode(cond.encode()))
            assertTrue(cond.label().isNotBlank())
        }

        // 100일 횡보 후 마지막 날 구름 상단 돌파하는 시계열
        val start = LocalDate.of(2024, 1, 1)
        val candles = List(120) { i ->
            val c = if (i < 119) 100.0 else 125.0
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.0, c - 1.0)
        }
        val breakoutRule = StrategyRule(listOf(AtomicCondition.IchimokuSignal(IchimokuSignalType.CLOUD_BREAKOUT_DAY)))
        val live = StrategyOptimizer.evaluateLatest(candles, breakoutRule)
        assertTrue(live.valid)
        assertTrue("Expected CLOUD_BREAKOUT_DAY to match on breakout bar", live.matched)

        // 전일(횡보 구간)에는 미충족 확인
        val prevDay = StrategyOptimizer.evaluateLatest(candles.dropLast(1), breakoutRule)
        assertTrue(prevDay.valid)
        assertFalse(prevDay.matched)

        // OptimizationReport에 4대 일목 기법 프리셋이 함께 산출되고 오늘 충족 상태가 일치
        val report = StrategyOptimizer.optimize(
            rawCandles = oscillatingCandles(days = 500),
            months = 12,
            horizonDays = 10,
            targetPct = 3.0,
        )
        assertEquals(4, report.ichimokuPresets.size)
        for (preset in report.ichimokuPresets) {
            val eval = StrategyOptimizer.evaluateLatest(oscillatingCandles(days = 500), preset.rule)
            assertEquals(eval.matched, preset.todayMatched)
        }
    }

    @Test fun masterStrategiesEncodeDecodeDetectionAndRiskStats() {
        for (sig in MasterSignalType.entries) {
            val cond = AtomicCondition.MasterSignal(sig)
            assertEquals(cond, AtomicCondition.decode(cond.encode()))
            assertTrue(cond.label().isNotBlank())
        }

        val start = LocalDate.of(2023, 1, 1)
        // 터틀 20일 돌파 검증: 30일간 100원 횡보 후 마지막 날 110원 돌파
        val turtleCandles = List(31) { i ->
            val c = if (i < 30) 100.0 else 110.0
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.0, c - 1.0)
        }
        val turtleRule = StrategyRule(listOf(AtomicCondition.MasterSignal(MasterSignalType.TURTLE_BREAKOUT_20)))
        assertTrue(StrategyOptimizer.evaluateLatest(turtleCandles, turtleRule).matched)
        assertFalse(StrategyOptimizer.evaluateLatest(turtleCandles.dropLast(1), turtleRule).matched)

        // 래리 코너스 RSI(2) 눌림목 검증: 250일 완만 상승(종가 > 200일선) 후 마지막 2일 급락 → RSI(2) < 10
        val connorsCandles = List(252) { i ->
            val c = when {
                i < 250 -> 100.0 + i * 0.4
                i == 250 -> 190.0
                else -> 182.0
            }
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.0, c - 1.0)
        }
        val connorsRule = StrategyRule(listOf(AtomicCondition.MasterSignal(MasterSignalType.CONNORS_RSI2)))
        assertTrue(StrategyOptimizer.evaluateLatest(connorsCandles, connorsRule).matched)

        // OptimizationReport에 투자 대가 5대 전략이 모두 포함되고 표본 있는 항목은 RiskMetrics 보유
        val wave = oscillatingCandles(days = 600)
        val report = StrategyOptimizer.optimize(rawCandles = wave, months = 12, horizonDays = 10, targetPct = 3.0)
        assertEquals(5, report.masterPresets.size)
        for (preset in report.masterPresets) {
            val eval = StrategyOptimizer.evaluateLatest(wave, preset.rule)
            assertEquals(eval.matched, preset.todayMatched)
            if (preset.performance.n > 0) {
                assertNotNull(preset.risk)
            }
        }
    }
}
