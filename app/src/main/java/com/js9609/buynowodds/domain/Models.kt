package com.js9609.buynowodds.domain

import java.time.LocalDate

/** 일봉 하나. close는 배당/분할 반영 종가(adjclose) 사용을 전제로 한다. */
data class Candle(val date: LocalDate, val close: Double)

/** 오늘의 상태: 종가 + MA 5/20/60/120 + RSI. */
data class MarketState(
    val close: Double,
    val ma5: Double,
    val ma20: Double,
    val ma60: Double,
    val ma120: Double,
    val maOrder: String,      // 예: "종가>5>20>60>120"
    val trend: String,        // 정배열 / 역배열 / 혼조
    val rsi: Double,
    val rsiBucket: Int,       // 0:<30, 1:30-50, 2:50-70, 3:>=70
) {
    val rsiLabel: String get() = RSI_LABELS[rsiBucket]

    /** (라벨, 실제값)을 내림차순으로 정렬한 이평선 사다리. */
    fun maLadder(): List<Pair<String, Double>> = listOf(
        "종가" to close,
        "MA5" to ma5,
        "MA20" to ma20,
        "MA60" to ma60,
        "MA120" to ma120,
    ).withIndex()
        .sortedWith(compareByDescending<IndexedValue<Pair<String, Double>>> { it.value.second }.thenBy { it.index })
        .map { it.value }

    companion object {
        val RSI_LABELS = listOf("RSI 30 미만", "RSI 30~50", "RSI 50~70", "RSI 70 이상")
    }
}

enum class MatchMode { EXACT, LOOSE }

/** 오늘과 유사했던 과거 1건의 실제 진입·결과 내역. */
data class SampleDay(
    val date: LocalDate,
    val entryClose: Double,
    val exitDate: LocalDate,
    val exitClose: Double,
    val returnRatio: Double,    // 예: 0.068 (+6.8%)
    val hit: Boolean,
)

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
    val samples: List<SampleDay> = emptyList(), // 최신순 정렬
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
    val horizons: List<HorizonStats>, // 거래일 오름차순 정렬, 최소 1개
) {
    init {
        require(horizons.isNotEmpty()) { "horizons must not be empty" }
    }

    fun statsFor(days: Int): HorizonStats? = horizons.firstOrNull { it.horizonDays == days }
    val week: HorizonStats get() = statsFor(Analyzer.WEEK) ?: horizons.first()
    val month: HorizonStats get() = statsFor(Analyzer.MONTH) ?: horizons.last()
}

class InsufficientDataException(
    message: String,
    val emptyWindow: Boolean = false,
) : Exception(message)
