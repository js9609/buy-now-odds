package com.js9609.buynowodds.domain

import java.time.LocalDate

/** 일봉 하나. close는 배당/분할 반영 종가(adjclose) 사용을 전제로 한다. */
data class Candle(val date: LocalDate, val close: Double)

/** 오늘의 상태: MA 배열 + RSI. */
data class MarketState(
    val maOrder: String,      // 예: "종가>5>20>60>120"
    val trend: String,        // 정배열 / 역배열 / 혼조
    val rsi: Double,
    val rsiBucket: Int,       // 0:<30, 1:30-50, 2:50-70, 3:>=70
) {
    val rsiLabel: String get() = RSI_LABELS[rsiBucket]

    companion object {
        val RSI_LABELS = listOf("RSI 30 미만", "RSI 30~50", "RSI 50~70", "RSI 70 이상")
    }
}

enum class MatchMode { EXACT, LOOSE }

data class HorizonStats(
    val horizonDays: Int,
    val mode: MatchMode,
    val n: Int,                 // 유사일 표본 수
    val hits: Int,              // 목표 수익률 이상 달성 수
    val hitProb: Double,        // 주 지표
    val upProb: Double,
    val touchProb: Double,      // 기간 중 한 번이라도 종가 기준 목표 도달
    val mean: Double,
    val median: Double,
    val min: Double,
    val max: Double,
    val ciLow: Double,          // Wilson 95%
    val ciHigh: Double,
    val clusters: Int,          // 연속된 유사일 묶음 수
    val baselineHitProb: Double,
    val baselineN: Int,
) {
    val lowSample: Boolean get() = n in 1 until Analyzer.MIN_SAMPLES
    val edge: Double? get() = if (n > 0 && baselineN > 0) hitProb - baselineHitProb else null
}

data class Analysis(
    val asOf: LocalDate,
    val windowStart: LocalDate,
    val months: Int,
    val targetPct: Double,
    val today: MarketState,
    val week: HorizonStats,
    val month: HorizonStats,
)

class InsufficientDataException(message: String) : Exception(message)
