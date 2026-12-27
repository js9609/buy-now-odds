package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.HorizonStats
import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.MarketState
import com.js9609.buynowodds.domain.MatchMode
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs

object ResultFormatters {
    /** 한 줄 요약과 배지 색상이 일관되게 사용하는 평소 대비 유의미 격차 임계값(%p). */
    const val EDGE_THRESHOLD_PP = 3.0

    fun formatMonths(months: Int): String = when {
        months >= 12 && months % 12 == 0 -> "${months}개월 (${months / 12}년)"
        else -> "${months}개월"
    }

    /** 결과 화면 가로 칩용 간결 라벨 (예: 1개월, 3개월, 6개월, 1년, 5년, 10년). */
    fun formatMonthsShort(months: Int): String = when {
        months >= 12 && months % 12 == 0 -> "${months / 12}년"
        else -> "${months}개월"
    }

    /** 보유 기간 짧은 라벨 (예: 3일, 1주일, 2주일, 1달, 3달, 6달, 1년, 15거래일). */
    fun formatHorizonShort(days: Int): String = when (days) {
        3 -> "3일"
        5 -> "1주일"
        10 -> "2주일"
        21 -> "1달"
        63 -> "3달"
        126 -> "6달"
        252 -> "1년"
        else -> "${days}거래일"
    }

    /** 보유 기간 상세 제목 (예: "1주일 뒤 (5거래일)", 사용자 직접 입력 "15거래일 뒤"). */
    fun formatHorizonTitle(days: Int): String = when (days) {
        3 -> "3일 뒤 (3거래일)"
        5 -> "1주일 뒤 (5거래일)"
        10 -> "2주일 뒤 (10거래일)"
        21 -> "1달 뒤 (21거래일)"
        63 -> "3달 뒤 (63거래일)"
        126 -> "6달 뒤 (126거래일)"
        252 -> "1년 뒤 (252거래일)"
        else -> "${days}거래일 뒤"
    }

    fun formatHorizonListShort(daysList: List<Int>): String =
        daysList.joinToString("/") { formatHorizonShort(it) }

    fun formatIndicatorListShort(indicators: Set<IndicatorType>): String =
        IndicatorType.ordered(indicators).joinToString("·") { it.shortLabel }

    /** 선택한 지표들만 반영한 오늘 상태 한 줄 요약 (예: "정배열 · RSI 50~70 · 일목 구름 돌파"). */
    fun formatTodaySummary(today: MarketState, indicators: Set<IndicatorType>): String =
        IndicatorType.ordered(indicators).mapNotNull { ind ->
            when (ind) {
                IndicatorType.MA -> today.trend.takeIf { it.isNotEmpty() }
                IndicatorType.RSI -> if (today.hasRsi) today.rsiLabel else null
                IndicatorType.MACD -> today.macd?.let { "MACD ${it.label}" }
                IndicatorType.BOLLINGER -> today.bollinger?.let { "볼린저 ${it.label}" }
                IndicatorType.VOLUME -> today.volume?.label
                IndicatorType.ICHIMOKU -> today.ichimoku?.let { "일목 ${it.label}" }
            }
        }.joinToString(" · ")

    /** LOOSE 모드(조건 완화) 배너 설명. 기본 MA+RSI는 친숙한 문구를 유지하고, 확장 지표는 선택 조합을 명시한다. */
    fun formatLooseCriteria(analysis: Analysis): String {
        val today = analysis.today
        if (analysis.indicators == IndicatorType.DEFAULT_SET) {
            return "정확한 이평선 순서 표본이 적어, 큰 흐름(${today.trend}) + ${today.rsiLabel} 기준으로 넓혀 찾았어요."
        }
        val parts = IndicatorType.ordered(analysis.indicators).mapNotNull { ind ->
            when (ind) {
                IndicatorType.MA -> today.trend.takeIf { it.isNotEmpty() }
                IndicatorType.RSI -> if (today.hasRsi) today.rsiLabel else null
                IndicatorType.MACD -> today.macd?.looseLabel
                IndicatorType.BOLLINGER -> today.bollinger?.looseLabel
                IndicatorType.VOLUME -> today.volume?.looseLabel
                IndicatorType.ICHIMOKU -> today.ichimoku?.looseLabel
            }
        }
        return "세부 조건 표본이 적어 큰 기준(${parts.joinToString(" · ")})으로 넓혀 찾았어요."
    }

    fun formatVolumeCompact(volume: Double): String {
        if (!volume.isFinite() || volume <= 0.0) return "-"
        return when {
            volume >= 100_000_000.0 -> "${String.format(Locale.US, "%.2f", volume / 100_000_000.0)}억"
            volume >= 10_000.0 -> "${String.format(Locale.US, "%,.1f", volume / 10_000.0)}만"
            else -> String.format(Locale.US, "%,.0f", volume)
        }
    }

    fun formatNum(v: Double): String {
        val clean = if (abs(v) < 1e-9) 0.0 else v
        return if (clean == clean.toLong().toDouble()) clean.toLong().toString()
        else BigDecimal.valueOf(clean).stripTrailingZeros().toPlainString()
    }

    /** 목표 수익률 표기 통일: 정수는 +5%, 소수는 +7.5%, 0은 0%. */
    fun formatTargetPct(v: Double): String {
        val clean = if (abs(v) < 1e-9) 0.0 else v
        val sign = if (clean > 0) "+" else ""
        return "$sign${formatNum(clean)}%"
    }

    fun formatPct1(v: Double): String = "${String.format(Locale.US, "%.1f", v)}%"
    fun formatPct0(v: Double): String = "${String.format(Locale.US, "%.0f", v)}%"

    fun formatSignedPct(v: Double): String {
        val clean = if (abs(v) < 1e-9) 0.0 else v
        val sign = if (clean > 0) "+" else ""
        return "$sign${String.format(Locale.US, "%.1f", clean)}%"
    }

    /** MACD 등 가격 스케일에 비례하는 지표용 적응형 부호 숫자 포맷터. */
    fun formatSignedNumber(v: Double): String {
        if (!v.isFinite()) return "-"
        val clean = if (abs(v) < 1e-12) 0.0 else v
        val sign = if (clean > 0) "+" else if (clean < 0) "-" else ""
        val a = abs(clean)
        val body = when {
            a >= 1000.0 -> String.format(Locale.US, "%,.0f", a)
            a >= 100.0 -> String.format(Locale.US, "%,.1f", a)
            a >= 1.0 || a == 0.0 -> String.format(Locale.US, "%.2f", a)
            else -> String.format(Locale.US, "%.4f", a)
        }
        return "$sign$body"
    }

    /** 스레드 안전·로케일 고정(Locale.US) 가격 포맷터. */
    fun formatPrice(price: Double, market: Market): String {
        if (!price.isFinite()) return "-"
        val clean = if (abs(price) < 1e-12) 0.0 else price
        val sign = if (clean < 0) "-" else ""
        val a = abs(clean)
        return when (market) {
            Market.KR -> "$sign${String.format(Locale.US, "%,.0f", a)}원"
            Market.INDEX -> "$sign${String.format(Locale.US, "%,.2f", a)}"
            Market.US, Market.CRYPTO -> if (a >= 1.0 || a == 0.0) {
                "$sign$${String.format(Locale.US, "%,.2f", a)}"
            } else {
                "$sign$${String.format(Locale.US, "%,.4f", a)}"
            }
        }
    }

    /**
     * 매매 권유 없이 순수 과거 통계 사실만 대칭적으로 한 문장 요약한다.
     * 사용자가 선택한 임의 개수(1~4개)의 보유 시점과 지표 조합을 모두 공정하게 반영한다.
     */
    fun buildTakeawaySentence(analysis: Analysis): String {
        val period = formatMonths(analysis.months)
        val target = formatTargetPct(analysis.targetPct)
        val canWiden = Presets.nextWiderMonths(analysis.months) != null
        val tooManyInd = analysis.indicators.size > IndicatorType.RECOMMENDED_MAX
        val widenHint = when {
            tooManyInd && canWiden -> " 지표 수를 줄이거나 기간을 넓혀 비교해 보세요."
            tooManyInd -> " 지표 수를 줄여 비교해 보세요."
            canWiden -> " 기간을 넓혀 비교해 보세요."
            else -> ""
        }

        val all = analysis.horizons
        if (all.all { it.baselineN == 0 }) {
            val shortWiden = if (canWiden) " 기간을 넓혀 비교해 보세요." else ""
            return "최근 ${period} 구간이 선택한 보유 시점(${formatHorizonListShort(all.map { it.horizonDays })})보다 짧아 결과를 확인할 수 없어요.$shortWiden"
        }
        if (all.all { it.n == 0 }) {
            val todayDesc = formatTodaySummary(analysis.today, analysis.indicators)
            return "최근 ${period} 안에 오늘($todayDesc)과 비슷한 과거 날이 없었어요.$widenHint"
        }

        val reliable = all.filter { it.n > 0 && !it.lowSample && it.edge != null }
        if (reliable.isEmpty()) {
            val maxN = all.maxOf { it.n }
            return "최근 ${period} 중 비슷한 날이 ${maxN}일뿐이라 통계적 신뢰도가 낮아요.$widenHint"
        }

        val hasUnreliableOther = reliable.size < all.size
        val otherNote = if (hasUnreliableOther) " (일부 시점 표본 부족)" else ""

        if (reliable.size == 1) {
            val s = reliable.first()
            val label = "${formatHorizonShort(s.horizonDays)} 뒤"
            val edgePp = (s.edge ?: 0.0) * 100.0
            return when {
                edgePp >= EDGE_THRESHOLD_PP ->
                    "최근 ${period} 기준 ${label} 목표(${target}) 달성률이 평소보다 ${formatAbsPp(edgePp)} 높았어요$otherNote."
                edgePp <= -EDGE_THRESHOLD_PP ->
                    "최근 ${period} 기준 ${label} 목표(${target}) 달성률이 평소보다 ${formatAbsPp(edgePp)} 낮았어요$otherNote."
                else ->
                    "최근 ${period} 기준 ${label} 목표(${target}) 달성률은 ${formatPct1(s.hitProb * 100)}로 평소 평균(${formatPct1(s.baselineHitProb * 100)})과 큰 차이가 없었어요$otherNote."
            }
        }

        val highs = reliable.filter { (it.edge ?: 0.0) * 100.0 >= EDGE_THRESHOLD_PP }
        val lows = reliable.filter { (it.edge ?: 0.0) * 100.0 <= -EDGE_THRESHOLD_PP }

        return when {
            highs.size == reliable.size -> {
                val detail = reliable.joinToString("/") {
                    "${formatHorizonShort(it.horizonDays)}(${formatEdgePp((it.edge ?: 0.0) * 100.0)})"
                }
                "최근 ${period} 기준 ${detail} 모두 목표(${target}) 달성률이 평소보다 높았어요$otherNote."
            }
            lows.size == reliable.size -> {
                val detail = reliable.joinToString("/") {
                    "${formatHorizonShort(it.horizonDays)}(${formatEdgePp((it.edge ?: 0.0) * 100.0)})"
                }
                "최근 ${period} 기준 ${detail} 모두 목표(${target}) 달성률이 평소보다 낮았어요$otherNote."
            }
            highs.isNotEmpty() && lows.isNotEmpty() -> {
                val best = highs.maxBy { it.edge ?: 0.0 }
                val worst = lows.minBy { it.edge ?: 0.0 }
                "최근 ${period} 기준 ${formatHorizonShort(best.horizonDays)} 뒤는 평소보다 높았지만(${formatEdgePp((best.edge ?: 0.0) * 100.0)}), ${formatHorizonShort(worst.horizonDays)} 뒤는 낮았어요(${formatEdgePp((worst.edge ?: 0.0) * 100.0)})$otherNote."
            }
            highs.isNotEmpty() -> {
                val best = highs.maxBy { it.edge ?: 0.0 }
                val bestAbs = formatAbsPp((best.edge ?: 0.0) * 100.0)
                val detail = highs.joinToString("/") { "${formatHorizonShort(it.horizonDays)} 뒤" }
                if (highs.size == 1) {
                    "최근 ${period} 기준 ${detail}에서 목표(${target}) 달성률이 평소보다 ${bestAbs} 높았어요$otherNote."
                } else {
                    "최근 ${period} 기준 ${detail}에서 목표(${target}) 달성률이 평소보다 높았어요 (최대 +${bestAbs})$otherNote."
                }
            }
            lows.isNotEmpty() -> {
                val worst = lows.minBy { it.edge ?: 0.0 }
                val worstAbs = formatAbsPp((worst.edge ?: 0.0) * 100.0)
                val detail = lows.joinToString("/") { "${formatHorizonShort(it.horizonDays)} 뒤" }
                if (lows.size == 1) {
                    "최근 ${period} 기준 ${detail}에서 목표(${target}) 달성률이 평소보다 ${worstAbs} 낮았어요$otherNote."
                } else {
                    "최근 ${period} 기준 ${detail}에서 목표(${target}) 달성률이 평소보다 낮았어요 (최대 ${worstAbs} 낮음)$otherNote."
                }
            }
            else -> {
                val detail = reliable.joinToString("/") {
                    "${formatHorizonShort(it.horizonDays)}(${formatPct1(it.hitProb * 100)})"
                }
                "최근 ${period} 기준 ${detail} 모두 평소 평균과 큰 차이가 없었어요$otherNote."
            }
        }
    }

    private fun formatAbsPp(pp: Double): String = "${String.format(Locale.US, "%.1f", abs(pp))}%p"

    /** 카카오톡·메모 등에 붙여넣기 좋은 정직한 결과 공유 텍스트를 생성한다. */
    fun buildShareText(symbol: SymbolItem, analysis: Analysis): String = buildString {
        val title = if (symbol.name.equals(symbol.symbol, ignoreCase = true)) {
            symbol.symbol
        } else {
            "${symbol.name} (${symbol.symbol})"
        }
        appendLine("[지금 사면?] $title")
        appendLine("기간: 최근 ${formatMonths(analysis.months)} · 목표: ${formatTargetPct(analysis.targetPct)} · 지표: ${formatIndicatorListShort(analysis.indicators)}")
        val stateParts = IndicatorType.ordered(analysis.indicators).mapNotNull { ind ->
            when (ind) {
                IndicatorType.MA -> if (analysis.today.hasMa) "${analysis.today.trend} (${analysis.today.maOrder})" else null
                IndicatorType.RSI -> if (analysis.today.hasRsi) "RSI(14) ${String.format(Locale.US, "%.1f", analysis.today.rsi)}" else null
                IndicatorType.MACD -> analysis.today.macd?.let { "MACD ${it.label} (${formatSignedNumber(it.histogram)})" }
                IndicatorType.BOLLINGER -> analysis.today.bollinger?.let { "볼린저 ${it.label} (밴드 위치 ${formatPct0(it.percentB * 100)})" }
                IndicatorType.VOLUME -> analysis.today.volume?.let { "거래량 ${it.label} (${String.format(Locale.US, "%.2f", it.ratio)}배)" }
                IndicatorType.ICHIMOKU -> analysis.today.ichimoku?.let {
                    val extra = if (it.tripleBullish) "·삼역호전" else if (it.tripleBearish) "·삼역역전" else ""
                    "일목 ${it.label}(${it.cloudTypeLabel}$extra)"
                }
            }
        }.joinToString(", ")
        appendLine("오늘 상태(${analysis.asOf}): $stateParts")
        appendLine()
        for (h in analysis.horizons) {
            appendLine(formatShareLine(formatHorizonTitle(h.horizonDays), h))
        }
        appendLine()
        append("※ 과거 데이터 기반 단순 통계이며 투자 권유가 아닙니다.")
    }

    private fun formatShareLine(label: String, s: HorizonStats): String {
        if (s.n == 0) return "• $label: 표본 없음"
        val tags = buildList {
            add("${s.hits}/${s.n}일")
            if (s.mode == MatchMode.LOOSE) add("느슨한 기준")
            if (s.lowSample) add("표본 적음")
            else if (s.clusters <= 3) add("구간 집중")
        }.joinToString(" · ")
        val edgeText = s.edge?.let {
            " (평소 ${formatPct1(s.baselineHitProb * 100)} 대비 ${formatEdgePp(it * 100)})"
        }.orEmpty()
        return "• $label: ${formatPct1(s.hitProb * 100)} [$tags]$edgeText"
    }

    fun formatEdgePp(pp: Double): String {
        val clean = if (abs(pp) < 0.05) 0.0 else pp
        return "${if (clean >= 0) "+" else ""}${String.format(Locale.US, "%.1f", clean)}%p"
    }
}
