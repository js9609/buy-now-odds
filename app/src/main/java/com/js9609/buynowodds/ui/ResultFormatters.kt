package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.HorizonStats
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
     * 사용자가 선택한 임의 개수(1~4개)의 보유 시점을 모두 공정하게 반영한다.
     */
    fun buildTakeawaySentence(analysis: Analysis): String {
        val period = formatMonths(analysis.months)
        val target = formatTargetPct(analysis.targetPct)
        val canWiden = Presets.nextWiderMonths(analysis.months) != null
        val widenHint = if (canWiden) " 기간을 넓혀 비교해 보세요." else ""

        val all = analysis.horizons
        if (all.all { it.baselineN == 0 }) {
            return "최근 ${period} 구간이 선택한 보유 시점(${formatHorizonListShort(all.map { it.horizonDays })})보다 짧아 결과를 확인할 수 없어요.$widenHint"
        }
        if (all.all { it.n == 0 }) {
            return "최근 ${period} 안에 오늘(${analysis.today.trend} · ${analysis.today.rsiLabel})과 비슷한 과거 날이 없었어요.$widenHint"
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
        appendLine("기간: 최근 ${formatMonths(analysis.months)} · 목표: ${formatTargetPct(analysis.targetPct)}")
        appendLine("오늘 상태(${analysis.asOf}): ${analysis.today.trend} (${analysis.today.maOrder}), RSI(14) ${String.format(Locale.US, "%.1f", analysis.today.rsi)}")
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
