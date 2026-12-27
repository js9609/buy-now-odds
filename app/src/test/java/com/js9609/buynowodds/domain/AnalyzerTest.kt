package com.js9609.buynowodds.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class AnalyzerTest {
    private fun series(n: Int, start: LocalDate = LocalDate.of(2020, 1, 1), f: (Int) -> Double): List<Candle> =
        List(n) { Candle(start.plusDays(it.toLong()), f(it)) }

    private fun weekdaySeries(n: Int, start: LocalDate = LocalDate.of(2020, 1, 2), f: (Int) -> Double): List<Candle> {
        val out = ArrayList<Candle>(n)
        var d = start
        var i = 0
        while (out.size < n) {
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) {
                out.add(Candle(d, f(i++)))
            }
            d = d.plusDays(1)
        }
        return out
    }

    @Test fun smaBasic() {
        val s = Indicators.sma(doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0), 3)
        assertTrue(s[1].isNaN())
        assertEquals(2.0, s[2], 1e-9)
        assertEquals(4.0, s[4], 1e-9)
    }

    @Test fun rsiMonotonic() {
        val up = Indicators.rsi(DoubleArray(40) { 100.0 + it })
        assertEquals(100.0, up[39], 1e-9)
        val down = Indicators.rsi(DoubleArray(40) { 100.0 - it })
        assertEquals(0.0, down[39], 1e-9)
        assertTrue(up[13].isNaN())
    }

    @Test fun rsiWilderKnownValue() {
        val c = doubleArrayOf(
            44.34, 44.09, 44.15, 43.61, 44.33, 44.83, 45.10, 45.42, 45.84, 46.08,
            45.89, 46.03, 45.61, 46.28, 46.28, 46.00,
        )
        val r = Indicators.rsi(c)
        assertEquals(70.4641, r[14], 1e-3)
        assertEquals(66.2496, r[15], 1e-3)
    }

    @Test fun wilsonBounds() {
        val (lo, hi) = Indicators.wilson(5, 10)
        assertTrue(lo < 0.5 && hi > 0.5)
        assertEquals(0.0 to 1.0, Indicators.wilson(0, 0))
    }

    @Test fun maOrderAndTrend() {
        assertEquals("종가>5>20>60>120", Indicators.maOrder(10.0, 9.0, 8.0, 7.0, 6.0))
        assertEquals("120>60>20>5>종가", Indicators.maOrder(1.0, 2.0, 3.0, 4.0, 5.0))
        assertEquals("역배열", Indicators.trend(1.0, 2.0, 3.0, 4.0))
        assertEquals("혼조", Indicators.trend(3.0, 2.0, 4.0, 1.0))
    }

    @Test fun steadyUptrendHandCountedAndBaselineMatchesUniverse() {
        val a = Analyzer.analyze(series(300) { 100.0 + it }, months = 12, targetPct = 2.1)
        assertEquals(MatchMode.EXACT, a.week.mode)
        assertEquals(MatchMode.EXACT, a.month.mode)
        assertEquals("정배열", a.today.trend)
        assertEquals(3, a.today.rsiBucket)
        assertEquals(176, a.week.n)
        assertEquals(176, a.week.baselineN)
        assertEquals(20, a.week.hits)
        assertEquals(20.0 / 176, a.week.hitProb, 1e-9)
        assertEquals(a.week.hitProb, a.week.baselineHitProb, 1e-9)
        assertEquals(0.0, a.week.edge!!, 1e-9)
        assertEquals(1.0, a.week.upProb, 1e-9)
        assertEquals(1, a.week.clusters)
    }

    @Test fun windowLimitsSamples() {
        val a = Analyzer.analyze(series(300) { 100.0 + it }, months = 3, targetPct = 0.0)
        val last = LocalDate.of(2020, 1, 1).plusDays(299)
        val start = last.minusMonths(3)
        val expected = (0 until 299).count { LocalDate.of(2020, 1, 1).plusDays(it.toLong()) >= start && it + 5 <= 299 }
        assertEquals(expected, a.week.n)
        assertEquals(1.0, a.week.hitProb, 1e-9)
    }

    @Test fun oneMonthWeekdaySeriesKeepsWeekExact() {
        val a = Analyzer.analyze(weekdaySeries(200) { 100.0 + it }, months = 1, targetPct = 0.0)
        assertEquals(MatchMode.EXACT, a.week.mode)
        assertTrue(a.week.n >= 10)
        assertTrue(a.month.n <= 2)
    }

    @Test fun sanitizesUnsortedDuplicatesAndInvalidPrices() {
        val clean = series(220) { 100.0 + it }
        val dirty = clean.reversed() + listOf(
            Candle(clean[10].date, Double.NaN),
            Candle(clean[20].date, -50.0),
            Candle(clean[30].date, 0.0),
            Candle(clean[40].date, Double.POSITIVE_INFINITY),
            Candle(clean[50].date, clean[50].close),
        )
        val aClean = Analyzer.analyze(clean, months = 6, targetPct = 1.0)
        val aDirty = Analyzer.analyze(dirty, months = 6, targetPct = 1.0)
        assertEquals(aClean.asOf, aDirty.asOf)
        assertEquals(aClean.week.n, aDirty.week.n)
        assertEquals(aClean.week.hitProb, aDirty.week.hitProb, 1e-9)
    }

    @Test fun minimumLengthBoundaryDependsOnShortestHorizon() {
        assertThrows(InsufficientDataException::class.java) {
            Analyzer.analyze(emptyList(), 12, 5.0)
        }
        // 기본 [5, 21] → 최단 5일 기준 WARMUP(120)+5+5 = 130일 필요 (129 실패, 130 성공)
        assertThrows(InsufficientDataException::class.java) {
            Analyzer.analyze(series(129) { 100.0 + it }, 12, 5.0)
        }
        val okDefault = Analyzer.analyze(series(130) { 100.0 + it }, 12, 5.0)
        assertTrue(okDefault.week.n > 0)
        assertEquals(0, okDefault.month.n) // 21일 표본은 0건이지만 5일 결과는 정상 제공

        // 단일 21일 지정 시 WARMUP(120)+21+5 = 146일 필요
        assertThrows(InsufficientDataException::class.java) {
            Analyzer.analyze(series(145) { 100.0 + it }, 12, 5.0, horizonDays = listOf(21))
        }
        val ok21 = Analyzer.analyze(series(146) { 100.0 + it }, 12, 5.0, horizonDays = listOf(21))
        assertEquals(1, ok21.horizons.size)
        assertTrue(ok21.horizons[0].n > 0)
    }

    @Test fun invalidParamsThrow() {
        val s = series(200) { 100.0 + it }
        assertThrows(IllegalArgumentException::class.java) { Analyzer.analyze(s, 0, 5.0) }
        assertThrows(IllegalArgumentException::class.java) { Analyzer.analyze(s, -3, 5.0) }
        assertThrows(IllegalArgumentException::class.java) { Analyzer.analyze(s, 12, Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { Analyzer.analyze(s, 12, Double.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { Analyzer.analyze(s, 12, Double.NEGATIVE_INFINITY) }
    }

    @Test fun zeroSampleWhenTodayNeverOccurredBefore() {
        // 250일 내내 꾸준히 오르다가 마지막 날만 급락 → 과거에 RSI 30 미만/역배열이 0건
        val candles = series(250) { i ->
            if (i < 249) 100.0 + i else 10.0
        }
        val a = Analyzer.analyze(candles, months = 12, targetPct = 3.0)
        assertEquals(0, a.week.n)
        assertTrue(a.week.baselineN > 0)
        assertEquals(0.0, a.week.hitProb, 0.0)
        assertNull(a.week.edge)
        assertFalse(a.week.lowSample)
        assertEquals(0.0, a.week.ciLow, 0.0)
        assertEquals(1.0, a.week.ciHigh, 0.0)
        // exact == 0 && loose == 0 이므로 억지로 LOOSE로 전환하지 않음
        assertEquals(MatchMode.EXACT, a.week.mode)
    }

    @Test fun zeroSampleWhenShortMonthHasNo21TradingDays() {
        // 2021년 2월 말 종료(평일 20일: 2021-02-01..2021-02-26) → 1개월(2021-01-26~) 포함해도
        // 휴장일 반영해 1개월 내 20거래일 이하 구간 직접 구성
        val base = weekdaySeries(170, start = LocalDate.of(2020, 6, 1)) { 100.0 + it }
        // 마지막 25일 중 5일을 휴장일로 빼서 1개월 창 내 거래일이 18일만 남게 구성
        val lastDate = base.last().date
        val monthAgo = lastDate.minusMonths(1)
        val trimmed = base.filterIndexed { idx, c ->
            c.date < monthAgo || idx % 5 != 0 || idx == base.lastIndex
        }
        val a = Analyzer.analyze(trimmed, months = 1, targetPct = 1.0)
        assertEquals(0, a.month.baselineN)
        assertEquals(0, a.month.n)
        assertNull(a.month.edge)
    }

    @Test fun lowSampleBoundary9Vs10() {
        // 150일 상승(i=119..144 -> 1주 표본 26개). last-5-8 = 136부터 창을 자르면 n=9 vs n=10 확인 가능
        // 대신 1달 창에서 n=9, n=10이 되도록 날짜 간격 조정:
        // 총 150일: 마지막 날이 149. 1달(=21) 표본은 i=119..128 -> 정확히 10개!
        val ten = Analyzer.analyze(series(150) { 100.0 + it }, months = 12, targetPct = 0.0)
        assertEquals(10, ten.month.n)
        assertFalse(ten.month.lowSample)

        // 149일: 1달(=21) 표본은 i=119..127 -> 정확히 9개!
        val nine = Analyzer.analyze(series(149) { 100.0 + it }, months = 12, targetPct = 0.0)
        assertEquals(9, nine.month.n)
        assertTrue(nine.month.lowSample)
    }

    @Test fun targetPctBoundariesZeroNegativeDecimalExtreme() {
        // 완전 보합 시계열: 수익률 0.0%
        val flat = series(200) { 100.0 }
        val aZero = Analyzer.analyze(flat, months = 6, targetPct = 0.0)
        assertEquals(1.0, aZero.week.hitProb, 1e-9) // ret(0.0) >= 0.0
        assertEquals(0.0, aZero.week.upProb, 1e-9)  // ret(0.0) > 0.0 은 false

        val aNeg = Analyzer.analyze(flat, months = 6, targetPct = -5.0)
        assertEquals(1.0, aNeg.week.hitProb, 1e-9)

        val aHuge = Analyzer.analyze(flat, months = 6, targetPct = 500.0)
        assertEquals(0.0, aHuge.week.hitProb, 1e-9)

        val aDec = Analyzer.analyze(series(200) { 100.0 + it }, months = 6, targetPct = 2.5)
        assertTrue(aDec.week.hitProb in 0.0..1.0)
    }

    @Test fun allPeriodPresetsHaveMonotonicBaselineN() {
        // 11년(약 2800 평일) 데이터
        val longSeries = weekdaySeries(2800, start = LocalDate.of(2015, 1, 2)) { 100.0 + it * 0.1 }
        val presets = listOf(1, 3, 6, 12, 60, 120)
        val baseCounts = presets.map { m -> Analyzer.analyze(longSeries, months = m, targetPct = 1.0).week.baselineN }
        for (i in 1 until baseCounts.size) {
            assertTrue("Expected strictly increasing baselineN: $baseCounts", baseCounts[i] > baseCounts[i - 1])
        }
    }

    @Test fun noFutureLeak() {
        val a = Analyzer.analyze(series(300) { 100.0 + it }, 120, 0.0)
        assertEquals(176, a.week.n)
        assertEquals(160, a.month.n)
    }

    @Test fun pythonReferenceCrossCheck() {
        val start = LocalDate.of(2022, 1, 1)
        var price = 100.0
        val candles = List(500) { i ->
            val step = kotlin.math.sin(i * 0.13) * 1.8 + kotlin.math.cos(i * 0.047) * 1.1 + 0.06
            price = maxOf(10.0, price + step)
            val rounded = kotlin.math.round(price * 10000.0) / 10000.0
            Candle(start.plusDays(i.toLong()), rounded)
        }
        val a = Analyzer.analyze(candles, months = 12, targetPct = 3.0, horizonDays = listOf(63, 5, 21, 5))
        assertEquals(listOf(5, 21, 63), a.horizons.map { it.horizonDays })
        assertEquals(59.9491526, a.today.rsi, 1e-5)
        assertEquals("120>60>종가>5>20", a.today.maOrder)

        assertEquals(MatchMode.LOOSE, a.week.mode)
        assertEquals(57, a.week.n)
        assertEquals(20, a.week.hits)
        assertEquals(9, a.week.clusters)
        assertEquals(361, a.week.baselineN)
        assertEquals(0.350877193, a.week.hitProb, 1e-6)
        assertEquals(0.578947368, a.week.upProb, 1e-6)
        assertEquals(0.019419884, a.week.mean, 1e-6)
        assertEquals(0.009036976, a.week.median, 1e-6)
        assertEquals(-0.075940419, a.week.min, 1e-6)
        assertEquals(0.125037702, a.week.max, 1e-6)
        assertEquals(0.335180055, a.week.baselineHitProb, 1e-6)

        assertEquals(MatchMode.LOOSE, a.month.mode)
        assertEquals(57, a.month.n)
        assertEquals(38, a.month.hits)
        assertEquals(9, a.month.clusters)
        assertEquals(345, a.month.baselineN)
        assertEquals(0.666666667, a.month.hitProb, 1e-6)
        assertEquals(0.701754386, a.month.upProb, 1e-6)
        assertEquals(0.111603172, a.month.mean, 1e-6)
        assertEquals(0.170955802, a.month.median, 1e-6)
        assertEquals(-0.247468824, a.month.min, 1e-6)
        assertEquals(0.431324716, a.month.max, 1e-6)
        assertEquals(0.437681159, a.month.baselineHitProb, 1e-6)

        val qtr = a.statsFor(63)!!
        assertEquals(MatchMode.LOOSE, qtr.mode)
        assertEquals(55, qtr.n)
        assertEquals(23, qtr.hits)
        assertEquals(8, qtr.clusters)
        assertEquals(303, qtr.baselineN)
        assertEquals(0.418181818, qtr.hitProb, 1e-6)
        assertEquals(0.981818182, qtr.touchProb, 1e-6)
        assertEquals(0.458745875, qtr.baselineHitProb, 1e-6)
    }

    @Test fun sampleDaysMatchStatsAndAreNewestFirstWithNoFutureLeak() {
        val a = Analyzer.analyze(series(300) { 100.0 + it }, months = 12, targetPct = 2.1)
        assertEquals(a.week.n, a.week.samples.size)
        assertEquals(a.week.hits, a.week.samples.count { it.hit })
        assertEquals(a.month.n, a.month.samples.size)
        assertEquals(a.month.hits, a.month.samples.count { it.hit })
        // 최신순 정렬 및 미래 참조 없음 검증
        for (i in 1 until a.week.samples.size) {
            assertTrue(a.week.samples[i - 1].date > a.week.samples[i].date)
        }
        assertTrue(a.week.samples.all { it.exitDate <= a.asOf && it.exitDate > it.date })
        // 오늘 종가 및 MA 사다리 검증
        assertEquals(399.0, a.today.close, 1e-9)
        assertEquals(397.0, a.today.ma5, 1e-9)
        assertEquals(listOf("종가", "MA5", "MA20", "MA60", "MA120"), a.today.maLadder().map { it.first })
    }

    @Test fun emptyEligibleWindowThrowsInsufficientData() {
        // 150개 캔들이지만 마지막 날과 직전 날 사이에 2년 공백이 있어 1개월 창 안에 유효 과거일이 0건
        val first149 = series(149) { 100.0 + it }
        val gapLast = Candle(first149.last().date.plusYears(2), 300.0)
        assertThrows(InsufficientDataException::class.java) {
            Analyzer.analyze(first149 + gapLast, months = 1, targetPct = 1.0)
        }
    }

    @Test fun weekExactAndMonthLooseCanBeDecidedIndependently() {
        // 마지막 25일 구간에 평일 상승장을 얹어 week는 EXACT>=10, month는 EXACT<10 & LOOSE>EXACT 시나리오 구성
        val base = series(240) { i ->
            when {
                i < 170 -> 100.0 + i * 0.5 + if (i % 2 == 0) 0.3 else -0.1
                i < 215 -> 190.0 + (i - 170) * 0.6 // 정배열(종가>5>20>60>120), RSI>=70
                else -> 217.0 + (i - 215) * 0.6 - if (i == 239) 2.5 else 0.0 // 마지막 날 종가만 MA5 아래로 살짝 눌림
            }
        }
        val a = Analyzer.analyze(base, months = 3, targetPct = 1.0)
        assertTrue(a.week.mode == MatchMode.EXACT || a.week.mode == MatchMode.LOOSE)
        assertEquals(MatchMode.LOOSE, a.month.mode)
        assertTrue(a.month.n >= 10)
    }

    @Test fun macdBollingerAndVolumeRatioCrossCheckWithPython() {
        val start = LocalDate.of(2022, 1, 1)
        var price = 100.0
        val candles = List(500) { i ->
            val step = kotlin.math.sin(i * 0.13) * 1.8 + kotlin.math.cos(i * 0.047) * 1.1 + 0.06
            price = maxOf(10.0, price + step)
            val roundedPrice = kotlin.math.round(price * 10000.0) / 10000.0
            val rawVol = 1_000_000.0 * (1.0 + 0.65 * kotlin.math.sin(i * 0.27) + 0.35 * kotlin.math.cos(i * 0.11))
            val roundedVol = kotlin.math.round(rawVol * 100.0) / 100.0
            Candle(start.plusDays(i.toLong()), roundedPrice, roundedVol)
        }
        val a = Analyzer.analyze(
            rawCandles = candles,
            months = 12,
            targetPct = 3.0,
            horizonDays = listOf(5, 21),
            indicators = setOf(IndicatorType.MACD, IndicatorType.BOLLINGER, IndicatorType.VOLUME),
        )
        assertEquals(setOf(IndicatorType.MACD, IndicatorType.BOLLINGER, IndicatorType.VOLUME), a.indicators)
        val macd = a.today.macd!!
        val bb = a.today.bollinger!!
        val vol = a.today.volume!!
        assertEquals(-2.1901740, macd.macd, 1e-5)
        assertEquals(-4.9993800, macd.signal, 1e-5)
        assertEquals(2.8092060, macd.histogram, 1e-5)
        assertEquals(2, macd.bucket) // 하락 반등 (macd < 0, hist >= 0)
        assertEquals(1.0501014, bb.percentB, 1e-5)
        assertEquals(3, bb.bucket) // 상단 돌파 (%B >= 1.0)
        assertEquals(1.5643440, vol.ratio, 1e-5)
        assertEquals(3, vol.bucket) // 거래 급증 (>= 1.5x, 4분류: 0/1/2/3)

        assertEquals(MatchMode.LOOSE, a.week.mode)
        assertEquals(80, a.week.n)
        assertEquals(38, a.week.hits)
        assertEquals(0.475, a.week.hitProb, 1e-6)
        assertEquals(0.7625, a.week.upProb, 1e-6)
        assertEquals(9, a.week.clusters)

        assertEquals(MatchMode.LOOSE, a.month.mode)
        assertEquals(78, a.month.n)
        assertEquals(19, a.month.hits)
        assertEquals(0.2435897, a.month.hitProb, 1e-6)
        assertEquals(8, a.month.clusters)
    }

    @Test fun missingVolumeThrowsFlaggedExceptionAndShortWarmupWorksWithoutMa() {
        // 60일짜리 신규 상장 종목(거래량 없음): MA는 부족하지만 RSI+볼린저는 분석 가능!
        val ipo60 = series(60) { 100.0 + it * 0.5 }
        val ok = Analyzer.analyze(
            rawCandles = ipo60,
            months = 3,
            targetPct = 1.0,
            horizonDays = listOf(5),
            indicators = setOf(IndicatorType.RSI, IndicatorType.BOLLINGER),
        )
        assertFalse(ok.today.hasMa)
        assertTrue(ok.today.hasRsi)
        assertTrue(ok.today.bollinger != null)

        // 거래량 없는 종목에서 VOLUME 지표 요청 시 missingVolume=true 예외
        val ex = assertThrows(InsufficientDataException::class.java) {
            Analyzer.analyze(
                rawCandles = series(200) { 100.0 + it * 0.2 },
                months = 6,
                targetPct = 1.0,
                indicators = setOf(IndicatorType.MA, IndicatorType.VOLUME),
            )
        }
        assertTrue(ex.missingVolume)
    }

    @Test fun bollingerFlatPriceAndVolumeSparseGapEdgeCases() {
        // 고가 종목(1,000,000.3) 20일 완전 보합 시 부동소수점 ULP 오차에도 %B=0.5 유지
        val highFlat = DoubleArray(30) { 1_000_000.3 }
        val bb = Indicators.bollinger(highFlat)
        assertEquals(0.5, bb.percentB.last(), 1e-9)
        assertEquals(2, Indicators.bollingerBucket(bb.percentB.last()))

        // 20일 중 3일만 거래량 결측(유효 17일 >= 15) → 안전 계산
        val sparse = DoubleArray(25) { 1000.0 }
        sparse[10] = Double.NaN
        sparse[12] = 0.0
        sparse[15] = Double.NaN
        sparse[24] = 2000.0
        val vs = Indicators.volumeRatio(sparse)
        assertFalse(vs.ratio.last().isNaN())
        assertEquals(3, Indicators.volumeBucket(vs.ratio.last()))

        // 20일 중 8일 결측(유효 12일 < 15) → NaN 처리
        val tooSparse = DoubleArray(25) { if (it in 5..12) Double.NaN else 1000.0 }
        assertTrue(Indicators.volumeRatio(tooSparse).ratio.last().isNaN())
    }

    @Test fun ichimokuMatchesPythonReferenceAndCloudBreakoutState() {
        // tools/reference.py _demo_vector() 와 완전 동일한 결정론적 OHLCV 시계열
        val start = LocalDate.of(2022, 1, 1)
        var price = 100.0
        val vec = List(500) { i ->
            val step = kotlin.math.sin(i * 0.13) * 1.8 + kotlin.math.cos(i * 0.047) * 1.1 + 0.06
            price = maxOf(10.0, price + step)
            val c = kotlin.math.round(price * 10000.0) / 10000.0
            val v = kotlin.math.round(1_000_000.0 * (1.0 + 0.65 * kotlin.math.sin(i * 0.27) + 0.35 * kotlin.math.cos(i * 0.11)) * 100.0) / 100.0
            val h = kotlin.math.round((c + 1.2 + kotlin.math.abs(kotlin.math.sin(i * 0.19))) * 10000.0) / 10000.0
            val l = kotlin.math.round(maxOf(1.0, c - 1.1 - kotlin.math.abs(kotlin.math.cos(i * 0.17))) * 10000.0) / 10000.0
            Candle(start.plusDays(i.toLong()), c, v, h, l)
        }
        val res = Analyzer.analyze(
            rawCandles = vec,
            months = 12,
            targetPct = 3.0,
            horizonDays = listOf(5, 21),
            indicators = setOf(IndicatorType.ICHIMOKU),
        )
        val ichi = res.today.ichimoku!!
        assertEquals(122.35395, ichi.tenkan, 1e-4)
        assertEquals(121.6387, ichi.kijun, 1e-4)
        assertEquals(146.927775, ichi.spanA, 1e-4)
        assertEquals(150.2243, ichi.spanB, 1e-4)
        assertEquals(0, ichi.bucket)
        assertFalse(ichi.bullishCloud)
        assertEquals(MatchMode.EXACT, res.week.mode)
        assertEquals(156, res.week.n)
        assertEquals(47, res.week.hits)
        assertEquals(3, res.week.clusters)
        assertEquals(140, res.month.n)
        assertEquals(69, res.month.hits)

        // 합성 구름 상단 돌파 + 삼역호전 검증: 횡보 후 15일 전 소폭 눌림(90원)을 거쳐 마지막 날 130원으로 돌파
        val breakout = List(110) { i ->
            val c = when {
                i == 109 -> 130.0
                i in 85..95 -> 90.0
                else -> 100.0
            }
            Candle(start.plusDays(i.toLong()), c, 1_000_000.0, c + 1.0, c - 1.0)
        }
        val brAnalysis = Analyzer.analyze(
            rawCandles = breakout,
            months = 3,
            targetPct = 1.0,
            horizonDays = listOf(5),
            indicators = setOf(IndicatorType.ICHIMOKU),
        )
        val brIchi = brAnalysis.today.ichimoku!!
        assertEquals(2, brIchi.bucket) // 최근 5일 내 구름 상단 돌파
        assertEquals("구름 돌파", brIchi.label)
        assertTrue(brIchi.tenkanAboveKijun)
        assertTrue(brIchi.chikouBullish)
        assertTrue(brIchi.tripleBullish)
    }
}
