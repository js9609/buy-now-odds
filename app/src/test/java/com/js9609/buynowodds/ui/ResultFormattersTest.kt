package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.HorizonStats
import com.js9609.buynowodds.domain.MarketState
import com.js9609.buynowodds.domain.MatchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class ResultFormattersTest {

    private fun sampleState() = MarketState(
        close = 100.0, ma5 = 99.0, ma20 = 98.0, ma60 = 97.0, ma120 = 96.0,
        maOrder = "종가>5>20>60>120", trend = "정배열", rsi = 55.0, rsiBucket = 2,
    )

    private fun stats(
        h: Int,
        n: Int,
        hitProb: Double,
        baselineProb: Double,
        baselineN: Int = 100,
        mode: MatchMode = MatchMode.EXACT,
        clusters: Int = 6,
    ) = HorizonStats(
        horizonDays = h,
        mode = mode,
        n = n,
        hits = (n * hitProb).toInt(),
        hitProb = hitProb,
        upProb = hitProb,
        touchProb = hitProb,
        mean = 0.02,
        median = 0.02,
        min = -0.05,
        max = 0.10,
        ciLow = 0.2,
        ciHigh = 0.8,
        clusters = clusters,
        baselineHitProb = baselineProb,
        baselineN = baselineN,
    )

    private fun analysis(week: HorizonStats, month: HorizonStats, months: Int = 12) = Analysis(
        asOf = LocalDate.of(2026, 12, 24),
        windowStart = LocalDate.of(2025, 12, 24),
        months = months,
        targetPct = 5.0,
        today = sampleState(),
        horizons = listOf(week, month),
    )

    @Test fun formatPriceIsLocaleInvariantAndHandlesEdgeValues() {
        val original = Locale.getDefault()
        try {
            for (loc in listOf(Locale.US, Locale.KOREA, Locale.GERMANY)) {
                Locale.setDefault(loc)
                assertEquals("0원", ResultFormatters.formatPrice(0.0, Market.KR))
                assertEquals("0원", ResultFormatters.formatPrice(-0.0, Market.KR))
                assertEquals("10,000,000원", ResultFormatters.formatPrice(10_000_000.0, Market.KR))
                assertEquals("$0.00", ResultFormatters.formatPrice(0.0, Market.US))
                assertEquals("$0.0005", ResultFormatters.formatPrice(0.0005, Market.CRYPTO))
                assertEquals("$0.5432", ResultFormatters.formatPrice(0.5432, Market.CRYPTO))
                assertEquals("$185.40", ResultFormatters.formatPrice(185.4, Market.US))
                assertEquals("$100,000.00", ResultFormatters.formatPrice(100_000.0, Market.CRYPTO))
                assertEquals("-$12.34", ResultFormatters.formatPrice(-12.34, Market.US))
                assertEquals("2,642.15", ResultFormatters.formatPrice(2642.15, Market.INDEX))
                assertEquals("-", ResultFormatters.formatPrice(Double.NaN, Market.US))
                assertEquals("-", ResultFormatters.formatPrice(Double.POSITIVE_INFINITY, Market.KR))
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test fun takeawayCoversAllBranchesSymmetrically() {
        // 1) 양쪽 N=0 (12개월 vs 최대 120개월)
        val zero12 = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 0, 0.0, 0.3), stats(21, 0, 0.0, 0.4), months = 12),
        )
        assertTrue(zero12.contains("비슷한 과거 날이 없었어요") && zero12.contains("기간을 넓혀"))
        val zero120 = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 0, 0.0, 0.3), stats(21, 0, 0.0, 0.4), months = 120),
        )
        assertFalse(zero120.contains("기간을 넓혀"))

        // 2) 양쪽 소표본 (w=0, m=3 포함)
        val lowBoth = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 0, 0.0, 0.3), stats(21, 3, 1.0, 0.3)),
        )
        assertTrue(lowBoth.contains("신뢰도가 낮아요"))

        // 3) 회귀 검증: 1달 -25%p / 1주 0%p → 절대 "큰 차이가 없었어요"가 나오면 안 됨!
        val monthOnlyDown = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 20, 0.30, 0.30), stats(21, 20, 0.20, 0.45)),
        )
        assertTrue("Expected 낮았어요, got: $monthOnlyDown", monthOnlyDown.contains("낮았어요"))
        assertFalse(monthOnlyDown.contains("큰 차이가 없었어요"))

        // 4) 1주 높고 1달 낮은 상반 케이스 → 두 방향 모두 병기
        val divergent = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 20, 0.50, 0.30), stats(21, 20, 0.20, 0.45)),
        )
        assertTrue(divergent.contains("높았지만") && divergent.contains("낮았어요"))

        // 5) 1달 소표본(n=2)이고 1주 정상(n=20)이면 1주 기준으로 요약
        val weekReliableOnly = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 20, 0.50, 0.30), stats(21, 2, 1.0, 0.20), months = 1),
        )
        assertTrue(weekReliableOnly.contains("1주일 뒤") && weekReliableOnly.contains("표본 부족"))

        // 6) 양쪽 중립 (±3%p 이내)
        val neutral = ResultFormatters.buildTakeawaySentence(
            analysis(stats(5, 20, 0.31, 0.30), stats(21, 20, 0.41, 0.40)),
        )
        assertTrue(neutral.contains("큰 차이가 없었어요"))

        // 7) 회귀 검증: 모든 보유기간의 baselineN=0(예: 과거 1개월 vs 3달 뒤 보유)이면
        //    "비슷한 과거 날이 없었어요"가 아니라 분석 기간 부족 문구를 반환해야 함
        val tooShort = Analysis(
            asOf = LocalDate.of(2026, 12, 24),
            windowStart = LocalDate.of(2026, 11, 24),
            months = 1,
            targetPct = 5.0,
            today = sampleState(),
            horizons = listOf(stats(63, n = 0, hitProb = 0.0, baselineProb = 0.0, baselineN = 0)),
        )
        val tooShortMsg = ResultFormatters.buildTakeawaySentence(tooShort)
        assertTrue("Expected short-window message, got: $tooShortMsg", tooShortMsg.contains("짧아 결과를 확인할 수 없어요"))
        assertFalse(tooShortMsg.contains("비슷한 과거 날이 없었어요"))

        // 8) 회귀 검증: 단일 기간 음수 차이 문장에 "-25.0%p 낮았어요" 같은 이중 부정 금지
        val singleDown = Analysis(
            asOf = LocalDate.of(2026, 12, 24),
            windowStart = LocalDate.of(2025, 12, 24),
            months = 12,
            targetPct = 5.0,
            today = sampleState(),
            horizons = listOf(stats(63, n = 20, hitProb = 0.20, baselineProb = 0.45)),
        )
        val singleDownMsg = ResultFormatters.buildTakeawaySentence(singleDown)
        assertTrue("Expected 25.0%p 낮았어요, got: $singleDownMsg", singleDownMsg.contains("25.0%p 낮았어요"))
        assertFalse("Must not contain double-negative -25.0%p 낮았어요: $singleDownMsg", singleDownMsg.contains("-25.0%p 낮았어요"))
    }

    @Test fun shareTextIncludesWarningsAndAvoidsDuplicateSymbolName() {
        val a = analysis(
            stats(5, 5, 0.8, 0.4, mode = MatchMode.LOOSE, clusters = 2),
            stats(21, 0, 0.0, 0.4),
        )
        val share = ResultFormatters.buildShareText(SymbolItem("PLTR", "PLTR", Market.US), a)
        assertTrue(share.contains("[지금 사면?] PLTR\n"))
        assertFalse(share.contains("PLTR (PLTR)"))
        assertTrue(share.contains("느슨한 기준") && share.contains("표본 적음"))
        assertTrue(share.contains("평소 40.0% 대비 +40.0%p"))
        assertTrue(share.contains("투자 권유가 아닙니다"))
    }

    @Test fun shortMonthsHorizonsAndUnifiedTargetFormatting() {
        assertEquals("1개월", ResultFormatters.formatMonthsShort(1))
        assertEquals("6개월", ResultFormatters.formatMonthsShort(6))
        assertEquals("1년", ResultFormatters.formatMonthsShort(12))
        assertEquals("5년", ResultFormatters.formatMonthsShort(60))
        assertEquals("10년", ResultFormatters.formatMonthsShort(120))

        assertEquals("3일", ResultFormatters.formatHorizonShort(3))
        assertEquals("1주일", ResultFormatters.formatHorizonShort(5))
        assertEquals("3달", ResultFormatters.formatHorizonShort(63))
        assertEquals("1년", ResultFormatters.formatHorizonShort(252))
        assertEquals("15거래일", ResultFormatters.formatHorizonShort(15))
        assertEquals("15거래일 뒤", ResultFormatters.formatHorizonTitle(15))
        assertEquals("3달 뒤 (63거래일)", ResultFormatters.formatHorizonTitle(63))

        assertEquals("+5%", ResultFormatters.formatTargetPct(5.0))
        assertEquals("+7.5%", ResultFormatters.formatTargetPct(7.5))
        assertEquals("+2.25%", ResultFormatters.formatTargetPct(2.25))
        assertEquals("0%", ResultFormatters.formatTargetPct(0.0))
        assertEquals("0%", ResultFormatters.formatTargetPct(-0.0))
        assertEquals("-5%", ResultFormatters.formatTargetPct(-5.0))
        assertEquals("+0.0%p", ResultFormatters.formatEdgePp(-0.02))
        assertEquals("1.25억", ResultFormatters.formatVolumeCompact(125_000_000.0))
        assertEquals("85.4만", ResultFormatters.formatVolumeCompact(854_000.0))
        assertEquals("9,500", ResultFormatters.formatVolumeCompact(9_500.0))
        assertEquals("+0.0042", ResultFormatters.formatSignedNumber(0.0042))
        assertEquals("-12,451", ResultFormatters.formatSignedNumber(-12450.82))
        assertEquals("+123.5", ResultFormatters.formatSignedNumber(123.46))
        assertEquals("0.00", ResultFormatters.formatSignedNumber(-0.0))
    }

    @Test fun multiIndicatorSummaryLooseCriteriaAndShareText() {
        val state = sampleState().copy(
            macd = com.js9609.buynowodds.domain.MacdState(1.2, 0.8, 0.4, bucket = 0),
            bollinger = com.js9609.buynowodds.domain.BollingerState(110.0, 100.0, 90.0, 0.75, bucket = 2),
            volume = com.js9609.buynowodds.domain.VolumeState(2_000_000.0, 1_000_000.0, 2.0, bucket = 3),
        )
        val inds = setOf(
            com.js9609.buynowodds.domain.IndicatorType.MACD,
            com.js9609.buynowodds.domain.IndicatorType.BOLLINGER,
            com.js9609.buynowodds.domain.IndicatorType.VOLUME,
        )
        val a = Analysis(
            asOf = LocalDate.of(2026, 12, 24),
            windowStart = LocalDate.of(2025, 12, 24),
            months = 12,
            targetPct = 5.0,
            today = state,
            horizons = listOf(stats(5, n = 0, hitProb = 0.0, baselineProb = 0.3)),
            indicators = inds,
        )
        val summary = ResultFormatters.formatTodaySummary(state, inds)
        assertTrue(summary.contains("MACD 상승 강화") && summary.contains("볼린저 중앙~상단") && summary.contains("거래 급증"))

        val loose = ResultFormatters.formatLooseCriteria(a)
        assertTrue(loose.contains("MACD 매수 우위") && loose.contains("볼린저 밴드 상부") && loose.contains("거래량 평균 이상"))

        val share = ResultFormatters.buildShareText(SymbolItem("AAPL", "애플", Market.US), a)
        assertTrue(share.contains("지표: MACD·볼린저·거래량"))
        assertTrue(share.contains("거래량 거래 급증 (2.00배)"))

        // 4개 이상 지표 선택 + 표본 0건 → "지표 수를 줄이거나" 안내 포함
        val tooMany = a.copy(
            indicators = setOf(
                com.js9609.buynowodds.domain.IndicatorType.MA,
                com.js9609.buynowodds.domain.IndicatorType.RSI,
                com.js9609.buynowodds.domain.IndicatorType.MACD,
                com.js9609.buynowodds.domain.IndicatorType.VOLUME,
            ),
        )
        assertTrue(ResultFormatters.buildTakeawaySentence(tooMany).contains("지표 수를 줄이거나"))
    }
}
