package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.MarketUniverses
import com.js9609.buynowodds.data.ScreenerUniverse
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.ui.ResultFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

class MarketScreenerTest {

    @Test fun universesHave30UniqueValidSymbolsEachAndBenchmarkEtfs() {
        assertEquals(30, MarketUniverses.krTop30.size)
        assertEquals(30, MarketUniverses.krTop30.map { it.symbol }.distinct().size)
        assertTrue(MarketUniverses.krTop30.all { it.symbol.endsWith(".KS") || it.symbol.endsWith(".KQ") })

        assertEquals(30, MarketUniverses.nasdaqTop30.size)
        assertEquals(30, MarketUniverses.nasdaqTop30.map { it.symbol }.distinct().size)
        assertTrue(MarketUniverses.nasdaqTop30.all { it.market == Market.US })

        val usEtfs = MarketUniverses.benchmarkEtfsFor(ScreenerUniverse.NASDAQ_TOP30).map { it.symbol }
        assertEquals(listOf("SPY", "QQQ", "QLD"), usEtfs)
        val krEtfs = MarketUniverses.benchmarkEtfsFor(ScreenerUniverse.KR_TOP30).map { it.symbol }
        assertEquals(listOf("069500.KS", "SPY", "QQQ", "QLD"), krEtfs)
    }

    @Test fun rankPrioritizesReliableStocksAndComparesAgainstSpyQqqQld() {
        val start = LocalDate.of(2022, 1, 1)
        // 강세 종목: 꾸준히 상승 + 주기적 파동 → 21일 뒤 +3% 달성률 매우 높고 독립 시기 >= 3
        val strong = List(500) { i ->
            val c = 100.0 + i * 0.6 + sin(i * 0.25) * 4.0
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.5, c - 1.5)
        }
        // 약세/횡보 종목: 횡보 → 21일 뒤 +3% 달성률 낮음
        val weak = List(500) { i ->
            val c = 100.0 + sin(i * 0.25) * 1.2
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 0.8, c - 0.8)
        }
        // 소표본 종목: 160일 중 마지막 날만 급등(RSI>=70 유일/소표본) → reliable = false
        val lowSample = List(220) { i ->
            val c = if (i < 219) 100.0 - i * 0.05 else 135.0
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 0.5, c - 0.5)
        }
        // ETF 3종: 완만 횡보/소폭 상승
        val spy = List(500) { i ->
            val c = 400.0 + i * 0.05 + sin(i * 0.2) * 1.5
            Candle(start.plusDays(i.toLong()), c, 5_000_000.0, c + 1.0, c - 1.0)
        }
        val qqq = List(500) { i ->
            val c = 350.0 + i * 0.08 + sin(i * 0.2) * 2.0
            Candle(start.plusDays(i.toLong()), c, 5_000_000.0, c + 1.2, c - 1.2)
        }
        val qld = List(500) { i ->
            val c = 70.0 + i * 0.04 + sin(i * 0.2) * 1.5
            Candle(start.plusDays(i.toLong()), c, 2_000_000.0, c + 1.0, c - 1.0)
        }

        val sStrong = SymbolItem("NVDA", "엔비디아", Market.US)
        val sWeak = SymbolItem("INTC", "인텔", Market.US)
        val sLow = SymbolItem("TINY", "소표본", Market.US)

        val report = MarketScreener.rank(
            universe = ScreenerUniverse.NASDAQ_TOP30,
            universeSymbols = listOf(sWeak, sLow, sStrong),
            candlesBySymbol = mapOf(
                "NVDA" to strong,
                "INTC" to weak,
                "TINY" to lowSample,
                "SPY" to spy,
                "QQQ" to qqq,
                "QLD" to qld,
            ),
            etfSymbols = MarketUniverses.usBenchmarkEtfs,
            months = 12,
            horizonDays = 21,
            targetPct = 3.0,
            indicators = IndicatorType.DEFAULT_SET,
            summaryBuilder = ResultFormatters::formatTodaySummary,
        )

        assertEquals(3, report.analyzedCount)
        assertEquals(3, report.etfBenchmarks.size)
        assertTrue(report.etfBenchmarks.first { it.symbol.symbol == "QLD" }.isLeveraged)

        // 1위는 신뢰 표본 강세 종목 NVDA, SPY·QQQ·QLD 모두 상회
        val top = report.rankedStocks.first()
        assertEquals("NVDA", top.symbol.symbol)
        assertTrue(top.reliable)
        assertNotNull(top.vsSpyPp)
        assertNotNull(top.vsQqqPp)
        assertNotNull(top.vsQldPp)
        assertTrue(top.vsQqqPp!! > 0.0)
        assertEquals(EtfComparisonVerdict.BEATS_ALL_INCL_QLD, top.etfVerdict)

        // 소표본 종목은 신뢰 종목보다 아래에 배치되고 LOW_SAMPLE 판정
        val lowRes = report.rankedStocks.first { it.symbol.symbol == "TINY" }
        assertFalse(lowRes.reliable)
        assertEquals(EtfComparisonVerdict.LOW_SAMPLE, lowRes.etfVerdict)
        assertTrue(report.rankedStocks.indexOf(top) < report.rankedStocks.indexOf(lowRes))
    }
}
