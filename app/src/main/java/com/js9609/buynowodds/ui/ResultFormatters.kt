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
     * 소표본(lowSample)을 신뢰 요약으로 과장하지 않고, 1주/1달이 엇갈리면 두 방향을 모두 밝힌다.
     */
    fun buildTakeawaySentence(analysis: Analysis): String {
        val period = formatMonths(analysis.months)
        val target = formatTargetPct(analysis.targetPct)
        val canWiden = Presets.nextWiderMonths(analysis.months) != null
        val widenHint = if (canWiden) " 기간을 넓혀 비교해 보세요." else ""

        val w = analysis.week
        val m = analysis.month

        if (w.n == 0 && m.n == 0) {
            return "최근 ${period} 안에 오늘(${analysis.today.trend} · ${analysis.today.rsiLabel})과 비슷한 과거 날이 없었어요.$widenHint"
        }

        val wReliable = w.n > 0 && !w.lowSample && w.edge != null
        val mReliable = m.n > 0 && !m.lowSample && m.edge != null

        if (!wReliable && !mReliable) {
            val maxN = maxOf(w.n, m.n)
            return "최근 ${period} 중 비슷한 날이 ${maxN}일뿐이라 통계적 신뢰도가 낮아요.$widenHint"
        }

        val wEdge = (w.edge ?: 0.0) * 100.0
        val mEdge = (m.edge ?: 0.0) * 100.0

        if (wReliable && mReliable) {
            val wHigh = wEdge >= EDGE_THRESHOLD_PP
            val wLow = wEdge <= -EDGE_THRESHOLD_PP
            val mHigh = mEdge >= EDGE_THRESHOLD_PP
            val mLow = mEdge <= -EDGE_THRESHOLD_PP
            return when {
                wHigh && mHigh ->
                    "최근 ${period} 기준 1주(${formatEdgePp(wEdge)})·1달(${formatEdgePp(mEdge)}) 모두 목표(${target}) 달성률이 평소보다 높았어요."
                wLow && mLow ->
                    "최근 ${period} 기준 1주(${formatEdgePp(wEdge)})·1달(${formatEdgePp(mEdge)}) 모두 목표(${target}) 달성률이 평소보다 낮았어요."
                wHigh && mLow ->
                    "최근 ${period} 기준 1주 뒤는 평소보다 높았지만(${formatEdgePp(wEdge)}), 1달 뒤는 낮았어요(${formatEdgePp(mEdge)})."
                wLow && mHigh ->
                    "최근 ${period} 기준 1주 뒤는 평소보다 낮았지만(${formatEdgePp(wEdge)}), 1달 뒤는 높았어요(${formatEdgePp(mEdge)})."
                mHigh ->
                    "최근 ${period} 기준 비슷한 날 ${m.n}일에서 1달 뒤 목표(${target}) 달성률이 평소보다 ${formatEdgePp(mEdge)} 높았어요."
                mLow ->
                    "최근 ${period} 기준 비슷한 날 ${m.n}일에서 1달 뒤 목표(${target}) 달성률이 평소보다 ${formatEdgePp(mEdge)} 낮았어요."
                wHigh ->
                    "최근 ${period} 기준 비슷한 날 ${w.n}일에서 1주 뒤 목표(${target}) 달성률이 평소보다 ${formatEdgePp(wEdge)} 높았어요."
                wLow ->
                    "최근 ${period} 기준 비슷한 날 ${w.n}일에서 1주 뒤 목표(${target}) 달성률이 평소보다 ${formatEdgePp(wEdge)} 낮았어요."
                else ->
                    "최근 ${period} 기준 1주(${formatPct1(w.hitProb * 100)})·1달(${formatPct1(m.hitProb * 100)}) 모두 평소 평균과 큰 차이가 없었어요."
            }
        }

        val (label, stats, edgePp) = if (mReliable) Triple("1달 뒤", m, mEdge) else Triple("1주 뒤", w, wEdge)
        val otherNote = if (mReliable) " (1주 표본 부족)" else " (1달 표본 부족)"
        return when {
            edgePp >= EDGE_THRESHOLD_PP ->
                "최근 ${period} 기준 ${label} 목표(${target}) 달성률이 평소보다 ${formatEdgePp(edgePp)} 높았어요$otherNote."
            edgePp <= -EDGE_THRESHOLD_PP ->
                "최근 ${period} 기준 ${label} 목표(${target}) 달성률이 평소보다 ${formatEdgePp(edgePp)} 낮았어요$otherNote."
            else ->
                "최근 ${period} 기준 ${label} 목표(${target}) 달성률은 ${formatPct1(stats.hitProb * 100)}로 평소 평균(${formatPct1(stats.baselineHitProb * 100)})과 큰 차이가 없었어요$otherNote."
        }
    }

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
        appendLine(formatShareLine("1주일 뒤(5거래일)", analysis.week))
        appendLine(formatShareLine("1달 뒤(21거래일)", analysis.month))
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
