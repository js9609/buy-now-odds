package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/** 가상 보유(또는 실제 매수) 포지션의 일봉 기반 흐름 점검 종합 상태. */
enum class PositionStatus(val label: String, val emoji: String) {
    TARGET_REACHED("목표 달성", "🎯"),
    FLOW_CHANGED("흐름 이탈", "🚨"),
    WATCH_CLOSELY("주의 관찰", "⚠️"),
    ON_TRACK("흐름 유지", "✅"),
}

enum class CheckSeverity { OK, CAUTION, BROKEN }

data class FlowCheckItem(
    val title: String,
    val detail: String,
    val severity: CheckSeverity,
)

/**
 * 사용자가 "지금 샀다고 가정하기"로 등록한 가상 보유 추적 항목.
 * 진입 시점의 가격·목표·보유기간·지표 상태·과거 흔들림(MAE)·ATR을 함께 스냅샷해
 * 이후 일봉에서 흐름이 예상과 다르게 바뀌었는지 비교한다.
 */
data class TrackedPosition(
    val id: String,
    val symbol: SymbolItem,
    val entryDate: LocalDate,
    val entryPrice: Double,
    val targetPct: Double,
    val horizonDays: Int,
    val months: Int,
    val indicators: Set<IndicatorType>,
    val entryHitProb: Double? = null,
    val entryBaselineProb: Double? = null,
    val entryAvgMae: Double? = null,
    val entryWorstMae: Double? = null,
    val entryAtr14Pct: Double? = null,
    val entryAboveMa20: Boolean? = null,
    val entryAboveMa200: Boolean? = null,
    val entryAboveIchimokuCloud: Boolean? = null,
    val entrySummary: String = "",
    val dailyMonitorEnabled: Boolean = true,
    val lastCheckedDate: LocalDate? = null,
    val lastStatus: PositionStatus? = null,
    val lastReturnPct: Double? = null,
    val lastHeadline: String = "",
    val lastNotifiedDate: LocalDate? = null,
    val lastNotifiedStatus: PositionStatus? = null,
    val createdAtMillis: Long = 0L,
) {
    val targetPrice: Double
        get() = entryPrice * (1.0 + targetPct / 100.0)

    companion object {
        fun newId(symbol: String, createdAtMillis: Long): String {
            val norm = SymbolCatalog.normalizeSymbol(symbol)
            return "POS|$norm|$createdAtMillis"
        }
    }
}

/** 최신 일봉 기준으로 계산한 가상 보유 포지션 유지 점검 리포트. */
data class PositionEvaluation(
    val positionId: String,
    val asOf: LocalDate,
    val currentPrice: Double,
    val returnPct: Double,
    val maxReturnPct: Double,
    val minReturnPct: Double,
    val tradingDaysHeld: Int,
    val remainingTradingDays: Int,
    val horizonExpired: Boolean,
    val targetPrice: Double,
    val targetReachedNow: Boolean,
    val targetTouchedDuringHold: Boolean,
    val remainingToTargetPct: Double,
    val freshHitProb: Double?,
    val freshBaselineProb: Double?,
    val freshSampleN: Int,
    val probDeltaPp: Double?,
    val remainingGoalHitProb: Double?,
    val remainingGoalSampleN: Int,
    val todaySummary: String,
    val status: PositionStatus,
    val headline: String,
    val holdGuidance: String,
    val checks: List<FlowCheckItem>,
) {
    /** 백그라운드 Daily Monitoring에서 알림을 보낼 만한 의미 있는 이벤트인지 판정. */
    val isAlertEvent: Boolean
        get() = status == PositionStatus.TARGET_REACHED ||
            status == PositionStatus.FLOW_CHANGED ||
            horizonExpired
}

object PositionMonitor {

    /**
     * Step 3 결과 화면의 현재 분석·진단 상태로 '지금 샀다고 가정하기' 스냅샷을 1탭 생성한다.
     */
    fun createSnapshot(
        symbol: SymbolItem,
        analysis: Analysis,
        diagnostics: StockDiagnostics?,
        horizonDays: Int,
        entrySummary: String,
        customEntryPrice: Double? = null,
        createdAtMillis: Long = System.currentTimeMillis(),
    ): TrackedPosition {
        val stats = analysis.statsFor(horizonDays) ?: analysis.horizons.last()
        val today = analysis.today
        val price = customEntryPrice?.takeIf { it.isFinite() && it > 0.0 } ?: today.close
        val aboveMa20 = if (!today.ma20.isNaN()) today.close > today.ma20 else null
        val aboveCloud = today.ichimoku?.let { today.close > it.cloudTop }
        return TrackedPosition(
            id = TrackedPosition.newId(symbol.symbol, createdAtMillis),
            symbol = symbol,
            entryDate = analysis.asOf,
            entryPrice = price,
            targetPct = analysis.targetPct,
            horizonDays = stats.horizonDays,
            months = analysis.months,
            indicators = analysis.indicators,
            entryHitProb = if (stats.n > 0) stats.hitProb else null,
            entryBaselineProb = if (stats.baselineN > 0) stats.baselineHitProb else null,
            entryAvgMae = stats.risk?.avgMae,
            entryWorstMae = stats.risk?.worstMae,
            entryAtr14Pct = diagnostics?.atr14Pct,
            entryAboveMa20 = aboveMa20,
            entryAboveMa200 = diagnostics?.aboveMa200,
            entryAboveIchimokuCloud = aboveCloud,
            entrySummary = entrySummary,
            dailyMonitorEnabled = true,
            lastCheckedDate = analysis.asOf,
            lastStatus = PositionStatus.ON_TRACK,
            lastReturnPct = (today.close - price) / price * 100.0,
            lastHeadline = "추적 시작 · 진입 기준 저장 완료",
            createdAtMillis = createdAtMillis,
        )
    }

    /**
     * 최신 일봉 시계열로 가상 보유 포지션의 목표 달성·보유 중 낙폭(MAE)·추세 이탈·오늘 기준 확률 변화를 점검한다.
     */
    fun evaluate(
        position: TrackedPosition,
        rawCandles: List<Candle>,
        summaryBuilder: (MarketState, Set<IndicatorType>) -> String = { _, _ -> "" },
    ): PositionEvaluation? {
        val candles = cleanCandles(rawCandles)
        if (candles.isEmpty()) return null

        val last = candles.lastIndex
        val latest = candles[last]
        val currentPrice = latest.close
        val entryPrice = position.entryPrice
        if (!entryPrice.isFinite() || entryPrice <= 0.0) return null

        val returnRatio = (currentPrice - entryPrice) / entryPrice
        val returnPct = returnRatio * 100.0
        val targetPrice = position.targetPrice
        val remainingToTargetPct = (targetPrice - currentPrice) / currentPrice * 100.0

        // 진입일 이후 거래일 수 및 보유 중 최고/최저 수익률(장중 고저 반영)
        var tradingDaysHeld = 0
        var maxHigh = maxOf(entryPrice, currentPrice)
        var minLow = minOf(entryPrice, currentPrice)
        for (c in candles) {
            if (c.date.isAfter(position.entryDate)) {
                tradingDaysHeld++
                val hi = maxOf(c.high ?: c.close, c.close)
                val lo = minOf(c.low ?: c.close, c.close)
                if (hi > maxHigh) maxHigh = hi
                if (lo < minLow) minLow = lo
            }
        }
        val maxReturnPct = (maxHigh - entryPrice) / entryPrice * 100.0
        val minReturnPct = (minLow - entryPrice) / entryPrice * 100.0
        val remainingDays = (position.horizonDays - tradingDaysHeld).coerceAtLeast(0)
        val targetReachedNow = returnPct >= position.targetPct - 1e-9
        val targetTouched = maxReturnPct >= position.targetPct - 1e-9
        val horizonExpired = tradingDaysHeld >= position.horizonDays && !targetReachedNow

        val checks = ArrayList<FlowCheckItem>(5)

        // 1) 목표 달성 여부 체크
        checks.add(
            when {
                targetReachedNow -> FlowCheckItem(
                    title = "목표 수익률 도달",
                    detail = "현재 ${fmtSigned(returnPct)}로 목표(${fmtTarget(position.targetPct)})에 도달했어요.",
                    severity = CheckSeverity.OK,
                )
                targetTouched -> FlowCheckItem(
                    title = "보유 중 목표 터치 후 되돌림",
                    detail = "장중 최고 ${fmtSigned(maxReturnPct)}까지 도달했다가 현재 ${fmtSigned(returnPct)}로 내려왔어요.",
                    severity = CheckSeverity.CAUTION,
                )
                else -> FlowCheckItem(
                    title = "목표 진행 중",
                    detail = "현재 ${fmtSigned(returnPct)} · 목표(${fmtTarget(position.targetPct)})까지 ${fmtSigned(remainingToTargetPct)} 남았어요.",
                    severity = CheckSeverity.OK,
                )
            },
        )

        // 2) 보유 중 낙폭 vs 진입 당시 과거 유사일 흔들림(MAE) · ATR 비교
        val avgMae = position.entryAvgMae
        val worstMae = position.entryWorstMae
        val atrPct = position.entryAtr14Pct
        checks.add(
            when {
                worstMae != null && worstMae < -0.005 && returnRatio < worstMae -> FlowCheckItem(
                    title = "과거 유사일 최악 낙폭 이탈",
                    detail = "현재 ${fmtSigned(returnPct)}로 진입 시 과거 최악 낙폭(${fmtSigned(worstMae * 100.0)})보다 더 밀렸어요.",
                    severity = CheckSeverity.BROKEN,
                )
                avgMae != null && avgMae < -0.005 && returnRatio < avgMae * 1.15 -> FlowCheckItem(
                    title = "과거 평균 흔들림 초과",
                    detail = "현재 ${fmtSigned(returnPct)}로 과거 유사일 평균 낙폭(${fmtSigned(avgMae * 100.0)})을 넘어섰어요.",
                    severity = CheckSeverity.CAUTION,
                )
                atrPct != null && atrPct > 0.0 && returnRatio < -2.0 * atrPct -> FlowCheckItem(
                    title = "변동성(-2 ATR) 하단 이탈",
                    detail = "현재 ${fmtSigned(returnPct)}로 진입 당시 2×ATR(${fmtSigned(-200.0 * atrPct)})보다 크게 하락했어요.",
                    severity = CheckSeverity.CAUTION,
                )
                else -> {
                    val refNote = when {
                        avgMae != null && avgMae < -0.001 -> "과거 평균 흔들림(${fmtSigned(avgMae * 100.0)}) 이내"
                        atrPct != null && atrPct > 0.0 -> "진입 시 -2 ATR(${fmtSigned(-200.0 * atrPct)}) 이내"
                        else -> "급격한 낙폭 이상 없음"
                    }
                    FlowCheckItem(
                        title = "예상 변동 범위 내",
                        detail = "보유 중 최저 ${fmtSigned(minReturnPct)} · $refNote",
                        severity = CheckSeverity.OK,
                    )
                }
            },
        )

        // 3) 핵심 추세선(20일선 · 200일선 · 일목 구름대) 붕괴 여부 체크
        val closes = DoubleArray(candles.size) { candles[it].close }
        val highs = DoubleArray(candles.size) { candles[it].high ?: candles[it].close }
        val lows = DoubleArray(candles.size) { candles[it].low ?: candles[it].close }
        val ma20 = Indicators.sma(closes, 20)
        val ma200 = Indicators.sma(closes, 200)
        val ichi = Indicators.ichimoku(highs, lows, closes)

        val nowAboveMa20 = if (!ma20[last].isNaN()) closes[last] > ma20[last] else null
        val nowAboveMa200 = if (!ma200[last].isNaN()) closes[last] > ma200[last] else null
        val nowAboveCloud = if (!ichi.cloudTop[last].isNaN()) closes[last] > ichi.cloudTop[last] else null

        val broke200 = position.entryAboveMa200 == true && nowAboveMa200 == false
        val brokeCloud = position.entryAboveIchimokuCloud == true && nowAboveCloud == false
        val broke20 = position.entryAboveMa20 == true && nowAboveMa20 == false

        checks.add(
            when {
                broke200 -> FlowCheckItem(
                    title = "장기 추세(200일선) 이탈",
                    detail = "진입 시 200일선 위였으나 현재 200일선 아래로 내려와 장기 추세가 약해졌어요.",
                    severity = CheckSeverity.BROKEN,
                )
                brokeCloud && broke20 -> FlowCheckItem(
                    title = "단기 추세·일목 구름 동시 이탈",
                    detail = "진입 시 지지받던 20일선과 일목 구름대 상단을 모두 하향 이탈했어요.",
                    severity = CheckSeverity.BROKEN,
                )
                brokeCloud -> FlowCheckItem(
                    title = "일목 구름대 지지 이탈",
                    detail = "진입 시 구름 위였으나 현재 구름 안·아래로 내려왔어요.",
                    severity = CheckSeverity.CAUTION,
                )
                broke20 -> FlowCheckItem(
                    title = "단기 추세(20일선) 이탈",
                    detail = "진입 시 20일선 위였으나 현재 20일선 아래에 있어요.",
                    severity = CheckSeverity.CAUTION,
                )
                else -> {
                    val held = buildList {
                        if (nowAboveMa20 == true) add("20일선 위")
                        if (nowAboveMa200 == true) add("200일선 위")
                        if (nowAboveCloud == true) add("구름 위")
                    }
                    val detail = if (held.isNotEmpty()) {
                        "${held.joinToString(" · ")} 유지 중이에요."
                    } else {
                        "진입 시점 대비 새로운 추세선 이탈은 없어요."
                    }
                    FlowCheckItem(
                        title = "추세 구조 유지",
                        detail = detail,
                        severity = CheckSeverity.OK,
                    )
                }
            },
        )

        // 4) 오늘 시점 재계산 확률 & 남은 기간 목표 도달 확률
        val freshAnalysis = runCatching {
            Analyzer.analyze(
                rawCandles = candles,
                months = position.months,
                targetPct = position.targetPct,
                horizonDays = listOf(position.horizonDays),
                indicators = position.indicators,
            )
        }.recoverCatching {
            Analyzer.analyze(
                rawCandles = candles,
                months = position.months,
                targetPct = position.targetPct,
                horizonDays = listOf(position.horizonDays),
                indicators = IndicatorType.DEFAULT_SET,
            )
        }.getOrNull()

        val freshStats = freshAnalysis?.horizons?.firstOrNull()
        val freshHitProb = if (freshStats != null && freshStats.n > 0) freshStats.hitProb else null
        val freshBaseProb = if (freshStats != null && freshStats.baselineN > 0) freshStats.baselineHitProb else null
        val freshSampleN = freshStats?.n ?: 0
        val probDeltaPp = if (freshHitProb != null && position.entryHitProb != null) {
            (freshHitProb - position.entryHitProb) * 100.0
        } else null
        val todaySummary = freshAnalysis?.let { summaryBuilder(it.today, it.indicators) }.orEmpty()

        // 남은 기간 동안 원래 목표가까지 도달할 과거 확률
        var remProb: Double? = null
        var remN = 0
        if (remainingDays >= 1 && !targetReachedNow && remainingToTargetPct in -50.0..500.0) {
            val remAnalysis = runCatching {
                Analyzer.analyze(
                    rawCandles = candles,
                    months = position.months,
                    targetPct = remainingToTargetPct,
                    horizonDays = listOf(remainingDays),
                    indicators = position.indicators,
                )
            }.recoverCatching {
                Analyzer.analyze(
                    rawCandles = candles,
                    months = position.months,
                    targetPct = remainingToTargetPct,
                    horizonDays = listOf(remainingDays),
                    indicators = IndicatorType.DEFAULT_SET,
                )
            }.getOrNull()
            val remStats = remAnalysis?.horizons?.firstOrNull()
            if (remStats != null && remStats.n > 0) {
                remProb = remStats.hitProb
                remN = remStats.n
            }
        }

        if (freshHitProb != null && freshSampleN >= 5) {
            val belowBase = freshBaseProb != null && freshHitProb < freshBaseProb
            val deltaStr = probDeltaPp?.let { " (진입 시 대비 ${fmtPp(it)})" }.orEmpty()
            val remStr = if (remProb != null && remN >= 5) {
                " · 남은 ${remainingDays}일 목표 도달 ${fmtPct0(remProb * 100.0)}"
            } else ""
            checks.add(
                when {
                    probDeltaPp != null && probDeltaPp <= -15.0 && belowBase -> FlowCheckItem(
                        title = "오늘 기준 통계 우위 급락",
                        detail = "오늘 재계산 승률 ${fmtPct0(freshHitProb * 100.0)}${deltaStr}로 평소(${fmtPct0(freshBaseProb!! * 100.0)}) 아래로 떨어졌어요.",
                        severity = CheckSeverity.BROKEN,
                    )
                    (probDeltaPp != null && probDeltaPp <= -10.0) ||
                        (freshBaseProb != null && freshHitProb < freshBaseProb - 0.05) -> FlowCheckItem(
                        title = "오늘 기준 승률 약화",
                        detail = "오늘 재계산 승률 ${fmtPct0(freshHitProb * 100.0)}$deltaStr$remStr",
                        severity = CheckSeverity.CAUTION,
                    )
                    else -> FlowCheckItem(
                        title = "오늘 기준 통계 흐름 양호",
                        detail = "오늘 재계산 승률 ${fmtPct0(freshHitProb * 100.0)}$deltaStr$remStr",
                        severity = CheckSeverity.OK,
                    )
                },
            )
        }

        // 5) 설정 보유기간 경과 체크
        if (horizonExpired) {
            checks.add(
                FlowCheckItem(
                    title = "설정한 보유기간 만기 도달",
                    detail = "목표 미달성 상태로 ${tradingDaysHeld}거래일(설정 ${position.horizonDays}거래일)이 지났어요.",
                    severity = CheckSeverity.CAUTION,
                ),
            )
        } else if (!targetReachedNow) {
            checks.add(
                FlowCheckItem(
                    title = "보유 기간 진행 중",
                    detail = "${tradingDaysHeld}/${position.horizonDays}거래일 경과 (남은 ${remainingDays}거래일)",
                    severity = CheckSeverity.OK,
                ),
            )
        }

        val brokenCount = checks.count { it.severity == CheckSeverity.BROKEN }
        val cautionCount = checks.count { it.severity == CheckSeverity.CAUTION }
        val status = when {
            targetReachedNow -> PositionStatus.TARGET_REACHED
            brokenCount >= 1 || cautionCount >= 2 -> PositionStatus.FLOW_CHANGED
            cautionCount == 1 -> PositionStatus.WATCH_CLOSELY
            else -> PositionStatus.ON_TRACK
        }

        val headline = when (status) {
            PositionStatus.TARGET_REACHED ->
                "목표(${fmtTarget(position.targetPct)}) 도달! 현재 ${fmtSigned(returnPct)}"
            PositionStatus.FLOW_CHANGED -> {
                val topIssue = checks.firstOrNull { it.severity == CheckSeverity.BROKEN }?.title
                    ?: checks.firstOrNull { it.severity == CheckSeverity.CAUTION }?.title
                    ?: "예상 흐름 이탈"
                "$topIssue · 현재 ${fmtSigned(returnPct)}"
            }
            PositionStatus.WATCH_CLOSELY -> {
                val topWarn = checks.firstOrNull { it.severity == CheckSeverity.CAUTION }?.title ?: "주의 신호"
                "$topWarn · 현재 ${fmtSigned(returnPct)}"
            }
            PositionStatus.ON_TRACK ->
                "예상 범위 내 진행 중 · 현재 ${fmtSigned(returnPct)} (${tradingDaysHeld}/${position.horizonDays}일)"
        }

        val holdGuidance = when (status) {
            PositionStatus.TARGET_REACHED ->
                "설정한 목표 수익률에 도달했어요. 계획했던 목표 기준을 점검하고 다음 대응을 결정해 보세요."
            PositionStatus.FLOW_CHANGED ->
                "진입 당시 전제했던 변동폭·추세 또는 통계 확률과 흐름이 달라졌어요. 보유 유지 근거가 여전히 유효한지 점검해 보세요."
            PositionStatus.WATCH_CLOSELY ->
                "일부 주의 신호가 감지됐어요. 추가 이탈 여부와 남은 기간 도달 확률을 함께 주시해 보세요."
            PositionStatus.ON_TRACK ->
                "진입 당시 예상했던 흔들림·추세·확률 범위 안에서 흐르고 있어요. 매일 마감 기준 점검이 이어집니다."
        }

        return PositionEvaluation(
            positionId = position.id,
            asOf = latest.date,
            currentPrice = currentPrice,
            returnPct = returnPct,
            maxReturnPct = maxReturnPct,
            minReturnPct = minReturnPct,
            tradingDaysHeld = tradingDaysHeld,
            remainingTradingDays = remainingDays,
            horizonExpired = horizonExpired,
            targetPrice = targetPrice,
            targetReachedNow = targetReachedNow,
            targetTouchedDuringHold = targetTouched,
            remainingToTargetPct = remainingToTargetPct,
            freshHitProb = freshHitProb,
            freshBaselineProb = freshBaseProb,
            freshSampleN = freshSampleN,
            probDeltaPp = probDeltaPp,
            remainingGoalHitProb = remProb,
            remainingGoalSampleN = remN,
            todaySummary = todaySummary,
            status = status,
            headline = headline,
            holdGuidance = holdGuidance,
            checks = checks,
        )
    }

    /** 동일 기준일(asOf)에 이미 같은 상태로 알림을 보냈다면 중복 발송을 막는다. */
    fun shouldNotifyNow(position: TrackedPosition, eval: PositionEvaluation): Boolean {
        if (!position.dailyMonitorEnabled) return false
        if (!eval.isAlertEvent) return false
        if (position.lastNotifiedDate == eval.asOf && position.lastNotifiedStatus == eval.status) return false
        // 이미 과거 날짜에 같은 상태(예: FLOW_CHANGED)를 보냈다가 계속 같은 상태면 매일 스팸하지 않고,
        // TARGET_REACHED로 승격되거나 새로운 상태 전환(ON_TRACK/WATCH -> FLOW_CHANGED 등)일 때 알림 발송
        if (position.lastNotifiedStatus == eval.status && position.lastStatus == eval.status) return false
        return true
    }

    private fun fmtSigned(pct: Double): String {
        val clean = if (abs(pct) < 0.05) 0.0 else pct
        return if (clean >= 0.0) String.format(Locale.US, "+%.1f%%", clean)
        else String.format(Locale.US, "%.1f%%", clean)
    }

    private fun fmtTarget(pct: Double): String {
        val clean = if (abs(pct) < 1e-9) 0.0 else pct
        val body = if (abs(clean - clean.toLong()) < 1e-6) clean.toLong().toString()
        else String.format(Locale.US, "%.1f", clean)
        return if (clean >= 0.0) "+$body%" else "$body%"
    }

    private fun fmtPct0(pct: Double): String = String.format(Locale.US, "%.0f%%", pct)

    private fun fmtPp(pp: Double): String {
        val clean = if (abs(pp) < 0.5) 0.0 else pp
        return if (clean >= 0.0) String.format(Locale.US, "+%.0f%%p", clean)
        else String.format(Locale.US, "%.0f%%p", clean)
    }

    private fun cleanCandles(rawCandles: List<Candle>): List<Candle> {
        val dedup = LinkedHashMap<LocalDate, Candle>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) {
                val prev = dedup[c.date]
                val cleanVol = c.volume?.takeIf { it.isFinite() && it > 0.0 } ?: prev?.volume
                val cleanHigh = c.high?.takeIf { it.isFinite() && it > 0.0 }?.let { maxOf(it, c.close) }
                    ?: prev?.high?.let { maxOf(it, c.close) }
                val cleanLow = c.low?.takeIf { it.isFinite() && it > 0.0 }?.let { minOf(it, c.close) }
                    ?: prev?.low?.let { minOf(it, c.close) }
                dedup[c.date] = Candle(c.date, c.close, cleanVol, cleanHigh, cleanLow)
            }
        }
        return dedup.values.sortedBy { it.date }
    }
}
