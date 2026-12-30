package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/** Gemini가 앱의 확정 통계를 바탕으로 정리한 종목 종합 브리핑(투자 권유 아님). */
data class AiStockOpinion(
    val symbol: String,
    val asOf: LocalDate,
    val model: String,
    val stanceTag: String,          // 예: "통계 우위·주의 동반", "데이터 중립", "리스크 경계"
    val headline: String,           // 1줄 핵심 그림
    val summary: String,            // 2~3문장 종합 해석
    val positives: List<String>,    // 긍정 데이터 근거
    val risks: List<String>,        // 주의·리스크·통계 한계
    val checkpoints: List<String>,  // 판단 전 별도 확인할 질문/항목
    val indicatorTip: String,       // 지표 적합도·오늘 상태 요약
)

/** Gemini가 제안한 동종 업계(유사 사업) 코스피·나스닥 후보 1건. */
data class AiPeerCandidate(
    val name: String,
    val ticker: String,
    val market: Market,
    val similarityReason: String,
)

/** Gemini가 제안한 사업 요약 및 유사 사업 종목 후보 목록. */
data class AiPeerSuggestion(
    val businessSummary: String,
    val peers: List<AiPeerCandidate>,
)

/** 현재 종목과 유사 사업 피어 종목을 앱의 동일 조건으로 직접 분석한 비교 행 1건. */
data class PeerComparisonRow(
    val symbol: SymbolItem,
    val isTargetStock: Boolean,
    val similarityReason: String,
    val asOf: LocalDate,
    val close: Double,
    val todaySummary: String,
    val stats: HorizonStats,
    val avgMae: Double?,
    val mdd1y: Double?,
    val reliable: Boolean,
    val vsTargetStockPp: Double?,
    val score: Double,
)

/** 현재 종목 vs 유사 사업 종목(코스피·나스닥) 동일 목표 비교 리포트. */
data class PeerComparisonReport(
    val targetSymbol: SymbolItem,
    val businessSummary: String,
    val model: String,
    val months: Int,
    val horizonDays: Int,
    val targetPct: Double,
    val indicators: Set<IndicatorType>,
    val rows: List<PeerComparisonRow>,
    val failedPeers: List<String>,
)

/**
 * 1) 앱이 이미 계산한 모든 확정 통계(확률·손익비·MAE·52주·RS·ETF·지표 적합도·대가 합의)를
 *    Gemini에 전달할 팩트 JSON으로 직렬화(할루시네이션 차단).
 * 2) Gemini가 제안하고 시세가 검증된 유사 사업 종목들을 현재 종목과 동일 조건으로 직접 분석·순위화.
 */
object AiAdvisor {

    fun buildOpinionPrompt(
        symbol: SymbolItem,
        analysis: Analysis,
        diagnostics: StockDiagnostics?,
        fitness: IndicatorFitnessReport?,
        etfBenchmarks: List<EtfBenchmarkStat>,
        optimization: OptimizationReport?,
    ): String {
        val facts = buildFactsJson(
            symbol = symbol,
            analysis = analysis,
            diagnostics = diagnostics,
            fitness = fitness,
            etfBenchmarks = etfBenchmarks,
            optimization = optimization,
        )
        return """
            아래 JSON은 '지금 사면?' 앱이 과거 일봉 데이터로 직접 계산한 확정 통계입니다.
            이 JSON에 포함된 수치만 근거로 한국어 종합 브리핑 JSON을 작성하세요.

            [필수 규칙]
            1. JSON에 없는 가격·실적·뉴스·확률을 절대 지어내지 마세요.
            2. '매수하세요 / 매도하세요 / 목표가 얼마' 같은 투자 권유·매매 지시를 절대 쓰지 마세요.
            3. 표본 수(n), 독립 시기 수(clusters), 신뢰구간(ciLow~ciHigh), 평소 기준선 대비 우위(edgePp), 보유 중 최대낙폭(avgMae/worstMae)을 정직하게 반영하세요.
            4. 초보자도 이해하기 쉬운 간결한 한국어로 작성하세요.

            [출력 JSON 스키마 - 반드시 이 키만 포함한 순수 JSON 객체로 응답]
            {
              "stanceTag": "2~10자 중립 상태 태그 (예: 통계 우위·변동성 주의 / 데이터 중립 / 표본 부족 주의 / 추세 강세·이격 경계)",
              "headline": "핵심 그림 1문장 (45자 이내)",
              "summary": "전체 지표·리스크·시장/ETF 비교를 꿰어주는 2~3문장 종합 해석",
              "positives": ["긍정적 데이터 근거 2~3개 (구체적 수치 인용)"],
              "risks": ["주의할 리스크·약점·통계적 한계 2~3개 (구체적 수치 인용)"],
              "checkpoints": ["판단 전 별도 확인할 항목 2~3개 (예: 최근 실적/공시, 감내 가능한 낙폭 등)"],
              "indicatorTip": "지표 적합도 진단 및 오늘 지표 상태 관점의 1문장 참고 팁"
            }

            [확정 통계 JSON]
            $facts
        """.trimIndent()
    }

    fun buildPeerSuggestionPrompt(symbol: SymbolItem): String {
        val marketLabel = when (symbol.market) {
            Market.KR -> "한국 코스피/코스닥"
            Market.US -> "미국 나스닥/NYSE"
            Market.CRYPTO -> "암호화폐"
            Market.INDEX -> "시장 지수"
        }
        return """
            대상 종목: ${symbol.name} (티커: ${symbol.symbol}, 시장: $marketLabel)

            이 종목과 핵심 사업 모델·산업군·매출 구조가 가장 유사한 상장 기업을
            한국 코스피(KOSPI)에서 최대 3개, 미국 나스닥(NASDAQ)에서 최대 3개(총 최대 6개) 골라 주세요.

            [필수 규칙]
            1. 대상 종목 본인(${symbol.symbol})은 절대 포함하지 마세요.
            2. 한국 코스피 종목 티커는 반드시 '6자리숫자.KS' 형식(예: 000660.KS, 005930.KS)으로 쓰세요.
            3. 미국 나스닥 종목 티커는 공식 영문 티커(예: NVDA, MU, AVGO, MSFT)로 쓰세요.
            4. 실제로 상장되어 거래 중인 대표적인 대형·중견 동종 기업만 고르세요.
            5. similarityReason은 왜 사업이 비슷한지 한국어 1줄(30자 이내)로 쓰세요.

            [출력 JSON 스키마 - 반드시 이 키만 포함한 순수 JSON 객체로 응답]
            {
              "businessSummary": "대상 종목의 핵심 사업 1줄 요약 (35자 이내 한국어)",
              "peers": [
                {
                  "name": "종목명 (한국 종목은 한글명, 미국 종목은 한글명 또는 영문명)",
                  "ticker": "000660.KS 또는 MU",
                  "market": "KR 또는 US",
                  "similarityReason": "유사한 사업 이유 1줄"
                }
              ]
            }
        """.trimIndent()
    }

    /** 앱이 계산한 모든 확정 통계를 간결한 JSON 문자열로 직렬화한다. */
    fun buildFactsJson(
        symbol: SymbolItem,
        analysis: Analysis,
        diagnostics: StockDiagnostics?,
        fitness: IndicatorFitnessReport?,
        etfBenchmarks: List<EtfBenchmarkStat>,
        optimization: OptimizationReport?,
    ): String {
        val root = JSONObject()
        root.put("symbol", symbol.symbol)
        root.put("name", symbol.name)
        root.put("market", symbol.market.name)
        root.put("asOf", analysis.asOf.toString())
        root.put("close", round2(analysis.today.close))
        root.put("analysisMonths", analysis.months)
        root.put("targetPct", round2(analysis.targetPct))
        root.put(
            "selectedIndicators",
            JSONArray(IndicatorType.ordered(analysis.indicators).map { it.shortLabel }),
        )

        // 오늘 지표 상태
        val todayObj = JSONObject()
        val t = analysis.today
        if (t.hasMa) {
            todayObj.put("maTrend", t.trend)
            todayObj.put("maOrder", t.maOrder)
        }
        if (t.hasRsi) {
            todayObj.put("rsi14", round1(t.rsi))
            todayObj.put("rsiBucket", t.rsiLabel)
        }
        t.macd?.let {
            todayObj.put("macdState", it.label)
            todayObj.put("macdHistPositive", it.histogram >= 0.0)
        }
        t.bollinger?.let {
            todayObj.put("bollingerPercentB", round2(it.percentB))
            todayObj.put("bollingerState", it.label)
        }
        t.volume?.let {
            todayObj.put("volumeRatio20d", round2(it.ratio))
            todayObj.put("volumeState", it.label)
        }
        t.ichimoku?.let {
            val ichiObj = JSONObject()
            ichiObj.put("position", it.label)
            ichiObj.put("cloudType", it.cloudTypeLabel)
            ichiObj.put("tripleBullish", it.tripleBullish)
            ichiObj.put("tripleBearish", it.tripleBearish)
            todayObj.put("ichimoku", ichiObj)
        }
        root.put("todayIndicators", todayObj)

        // 보유기간별 확률 & 리스크
        val hArr = JSONArray()
        for (h in analysis.horizons) {
            val ho = JSONObject()
            ho.put("horizonTradingDays", h.horizonDays)
            ho.put("matchMode", h.mode.name)
            ho.put("samplesN", h.n)
            ho.put("independentClusters", h.clusters)
            ho.put("hitProbPct", round1(h.hitProb * 100.0))
            ho.put("baselineHitProbPct", round1(h.baselineHitProb * 100.0))
            h.edge?.let { ho.put("edgeVsBaselinePp", round1(it * 100.0)) }
            ho.put("wilson95CiPct", "${round1(h.ciLow * 100.0)}~${round1(h.ciHigh * 100.0)}")
            ho.put("upProbPct", round1(h.upProb * 100.0))
            ho.put("touchProbPct", round1(h.touchProb * 100.0))
            ho.put("meanReturnPct", round1(h.mean * 100.0))
            ho.put("medianReturnPct", round1(h.median * 100.0))
            h.risk?.let { r ->
                val ro = JSONObject()
                r.payoffRatio?.let { ro.put("payoffRatio", round2(it)) }
                r.profitFactor?.let { ro.put("profitFactor", round2(it)) }
                ro.put("expectancyPct", round2(r.expectancy * 100.0))
                ro.put("avgMaePct", round1(r.avgMae * 100.0))
                ro.put("worstMaePct", round1(r.worstMae * 100.0))
                ro.put("avgMfePct", round1(r.avgMfe * 100.0))
                r.bullRegimeHitProb?.let { ro.put("above200dHitProbPct", round1(it * 100.0)) }
                r.bearRegimeHitProb?.let { ro.put("below200dHitProbPct", round1(it * 100.0)) }
                ho.put("risk", ro)
            }
            hArr.put(ho)
        }
        root.put("horizons", hArr)

        // 종목 건강 진단 & 시장 대비 상대강도
        diagnostics?.let { d ->
            val dObj = JSONObject()
            dObj.put("position52wPct", round1(d.position52w * 100.0))
            dObj.put("fromHigh52wPct", round1(d.fromHigh52wPct * 100.0))
            d.atr14Pct?.let { dObj.put("atr14Pct", round2(it * 100.0)) }
            d.annualizedVolatility?.let { dObj.put("annualizedVolPct", round1(it * 100.0)) }
            d.mdd1y?.let { dObj.put("mdd1yPct", round1(it * 100.0)) }
            d.aboveMa200?.let { dObj.put("aboveMa200", it) }
            d.ma200SlopeUp?.let { dObj.put("ma200SlopeUp", it) }
            d.relativeStrength?.let { rs ->
                val rsObj = JSONObject()
                rsObj.put("benchmark", rs.benchmarkName)
                val pts = JSONArray()
                for (p in rs.points) {
                    pts.put(
                        JSONObject().apply {
                            put("period", p.label)
                            put("excessPp", round1(p.excessReturn * 100.0))
                        },
                    )
                }
                rsObj.put("points", pts)
                dObj.put("relativeStrength", rsObj)
            }
            root.put("diagnostics", dObj)
        }

        // 종목별 지표 적합도 (70/30 OOS)
        if (fitness != null && fitness.items.isNotEmpty()) {
            val fObj = JSONObject()
            fObj.put("horizonDays", fitness.horizonDays)
            fObj.put(
                "recommendedIndicators",
                JSONArray(IndicatorType.ordered(fitness.recommendedIndicators).map { it.shortLabel }),
            )
            val topArr = JSONArray()
            for (item in fitness.items.take(4)) {
                topArr.put(
                    JSONObject().apply {
                        put("indicator", item.indicator.shortLabel)
                        put("score", item.score)
                        put("verdict", item.verdict.label)
                        put("oosStatus", item.oosStatus.label)
                        put("trainSpreadPp", round1(item.trainSpread * 100.0))
                        put("todayMatchesBest", item.todayMatchesBest)
                        put("todayMatchesWorst", item.todayMatchesWorst)
                    },
                )
            }
            fObj.put("topIndicators", topArr)
            root.put("indicatorFitness", fObj)
        }

        // 대표 ETF 비교 (로드된 경우)
        if (etfBenchmarks.isNotEmpty()) {
            val eArr = JSONArray()
            for (e in etfBenchmarks) {
                eArr.put(
                    JSONObject().apply {
                        put("symbol", e.symbol.symbol)
                        put("name", e.symbol.name)
                        put("baselineHitProbPct", round1(e.baselineHitProb * 100.0))
                        e.mdd1y?.let { put("mdd1yPct", round1(it * 100.0)) }
                        put("isLeveraged", e.isLeveraged)
                    },
                )
            }
            root.put("etfBenchmarks", eArr)
        }

        // 투자 대가·일목 대표 신호 합의 (로드된 경우)
        if (optimization != null) {
            val allPresets = optimization.masterPresets + optimization.ichimokuPresets
            if (allPresets.isNotEmpty()) {
                val matched = allPresets.filter { it.todayMatched }.map { it.title }
                root.put(
                    "masterAndIchimokuConsensus",
                    JSONObject().apply {
                        put("total", allPresets.size)
                        put("matchedCount", matched.size)
                        put("matchedNames", JSONArray(matched))
                    },
                )
            }
        }

        return root.toString()
    }

    /**
     * 현재 종목과 검증된 유사 사업 피어 종목들을 동일 조건(기간·보유기간·목표%·지표)으로 직접 분석해 비교 순위표를 만든다.
     */
    fun rankPeers(
        targetSymbol: SymbolItem,
        targetCandles: List<Candle>,
        businessSummary: String,
        model: String,
        verifiedPeers: List<Pair<AiPeerCandidate, Pair<SymbolItem, List<Candle>>>>,
        failedPeers: List<String>,
        months: Int,
        horizonDays: Int,
        targetPct: Double,
        indicators: Set<IndicatorType>,
        summaryBuilder: (MarketState, Set<IndicatorType>) -> String = { _, _ -> "" },
    ): PeerComparisonReport {
        val rawRows = ArrayList<PeerComparisonRow>(verifiedPeers.size + 1)

        fun evalOne(
            sym: SymbolItem,
            candles: List<Candle>,
            isTarget: Boolean,
            reason: String,
        ): PeerComparisonRow? {
            val analysis = runCatching {
                Analyzer.analyze(
                    rawCandles = candles,
                    months = months,
                    targetPct = targetPct,
                    horizonDays = listOf(horizonDays),
                    indicators = indicators,
                )
            }.recoverCatching {
                // 거래량 결측 피어가 있을 경우 거래량 제외하고 폴백해 비교 누락 최소화
                if (IndicatorType.VOLUME in indicators && indicators.size > 1) {
                    Analyzer.analyze(
                        rawCandles = candles,
                        months = months,
                        targetPct = targetPct,
                        horizonDays = listOf(horizonDays),
                        indicators = indicators - IndicatorType.VOLUME,
                    )
                } else throw it
            }.getOrNull() ?: return null

            val h = analysis.horizons.first()
            val diag = Diagnostics.analyzeStock(candles)
            val reliable = h.n >= MarketScreener.MIN_RELIABLE_SAMPLES && h.clusters >= MarketScreener.MIN_RELIABLE_CLUSTERS
            val edge = h.edge ?: 0.0
            val score = if (h.n > 0) {
                h.ciLow + 0.35 * edge + 0.15 * h.mean.coerceIn(-0.5, 0.5)
            } else -1.0

            return PeerComparisonRow(
                symbol = sym,
                isTargetStock = isTarget,
                similarityReason = reason,
                asOf = analysis.asOf,
                close = analysis.today.close,
                todaySummary = summaryBuilder(analysis.today, analysis.indicators),
                stats = h,
                avgMae = h.risk?.avgMae,
                mdd1y = diag?.mdd1y,
                reliable = reliable,
                vsTargetStockPp = null,
                score = score,
            )
        }

        val targetRow = evalOne(targetSymbol, targetCandles, isTarget = true, reason = "현재 분석 중인 종목")
        if (targetRow != null) rawRows.add(targetRow)

        val seenNorm = HashSet<String>()
        seenNorm.add(targetSymbol.symbol.uppercase(Locale.US))
        for ((cand, pair) in verifiedPeers) {
            val (peerSym, peerCandles) = pair
            if (!seenNorm.add(peerSym.symbol.uppercase(Locale.US))) continue
            val row = evalOne(peerSym, peerCandles, isTarget = false, reason = cand.similarityReason)
            if (row != null) rawRows.add(row)
        }

        val targetProb = targetRow?.takeIf { it.stats.n > 0 }?.stats?.hitProb
        val withDelta = rawRows.map { row ->
            val delta = if (!row.isTargetStock && targetProb != null && row.stats.n > 0) {
                (row.stats.hitProb - targetProb) * 100.0
            } else null
            row.copy(vsTargetStockPp = delta)
        }

        val sorted = withDelta.sortedWith(
            compareByDescending<PeerComparisonRow> { it.reliable }
                .thenByDescending { it.score }
                .thenByDescending { it.stats.hitProb }
                .thenByDescending { it.stats.n },
        )

        return PeerComparisonReport(
            targetSymbol = targetSymbol,
            businessSummary = businessSummary,
            model = model,
            months = months,
            horizonDays = horizonDays,
            targetPct = targetPct,
            indicators = indicators,
            rows = sorted,
            failedPeers = failedPeers,
        )
    }

    private fun round1(v: Double): Double =
        if (v.isFinite()) kotlin.math.round(v * 10.0) / 10.0 else 0.0

    private fun round2(v: Double): Double =
        if (v.isFinite()) kotlin.math.round(v * 100.0) / 100.0 else 0.0
}
