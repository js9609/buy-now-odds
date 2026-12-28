package com.js9609.buynowodds.domain

import java.time.LocalDate

/** 일봉 하나. close는 배당/분할 반영 종가(adjclose), volume은 일 거래량, high/low는 동일 비율로 조정된 고가/저가(없으면 null). */
data class Candle(
    val date: LocalDate,
    val close: Double,
    val volume: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
)

/** 사용자가 자유롭게 ON/OFF 할 수 있는 기술적 지표 목록. */
enum class IndicatorType(
    val shortLabel: String,
    val displayName: String,
    val summary: String,
    val warmupBars: Int,
) {
    MA("이평선", "이동평균선 (5/20/60/120)", "종가와 이평선 배열", 120),
    RSI("RSI", "RSI (14)", "과매수·과매도 모멘텀", 15),
    MACD("MACD", "MACD (12, 26, 9)", "추세 전환·모멘텀", 34),
    BOLLINGER("볼린저", "볼린저밴드 (20, ±2σ)", "최근 가격 변동폭 내 위치", 20),
    VOLUME("거래량", "거래량 비율 (20일 평균)", "평소 대비 수급 강도", 20),
    ICHIMOKU("일목균형표", "일목균형표 (9, 26, 52)", "구름대 돌파·전환/기준·후행스팬", 83),
    ;

    companion object {
        val DEFAULT_SET: Set<IndicatorType> = setOf(MA, RSI)
        const val RECOMMENDED_MAX = 3

        /** UI·저장소 일관성을 위해 항상 enum 선언 순서를 유지한다. */
        fun ordered(set: Set<IndicatorType>): List<IndicatorType> =
            entries.filter { it in set }
    }
}

data class MacdState(
    val macd: Double,
    val signal: Double,
    val histogram: Double,
    val bucket: Int, // 0:상승 강화, 1:상승 둔화, 2:하락 반등, 3:하락 강화
) {
    val label: String get() = LABELS[bucket]
    val looseLabel: String get() = if (histogram >= 0.0) "MACD 매수 우위" else "MACD 매도 우위"

    companion object {
        val LABELS = listOf("상승 강화", "상승 둔화", "하락 반등", "하락 강화")
    }
}

data class BollingerState(
    val upper: Double,
    val middle: Double,
    val lower: Double,
    val percentB: Double, // (close - lower) / (upper - lower)
    val bucket: Int,      // 0:하단 이탈(<0), 1:하단~중앙(0~0.5), 2:중앙~상단(0.5~1), 3:상단 돌파(>=1)
) {
    val label: String get() = LABELS[bucket]
    val looseLabel: String get() = if (percentB < 0.5) "볼린저 밴드 하부" else "볼린저 밴드 상부"

    companion object {
        val LABELS = listOf("하단 이탈", "하단~중앙", "중앙~상단", "상단 돌파")
    }
}

data class VolumeState(
    val volume: Double,
    val avg20: Double,
    val ratio: Double, // volume / avg20
    val bucket: Int,   // 0:거래 침체(<0.7x), 1:평균 미만(0.7~1.0x), 2:평균 이상(1.0~1.5x), 3:거래 급증(>=1.5x)
) {
    val label: String get() = LABELS[bucket]
    val looseLabel: String get() = if (ratio >= 1.0) "거래량 평균 이상" else "거래량 평균 미만"

    companion object {
        val LABELS = listOf("거래 침체", "평균 미만", "평균 이상", "거래 급증")
    }
}

data class IchimokuState(
    val tenkan: Double,          // 전환선(9)
    val kijun: Double,           // 기준선(26)
    val spanA: Double,           // 오늘 차트의 선행스팬1 (26일 전 계산값)
    val spanB: Double,           // 오늘 차트의 선행스팬2 (26일 전 계산값)
    val cloudTop: Double,        // 구름 상단 max(spanA, spanB)
    val cloudBottom: Double,     // 구름 하단 min(spanA, spanB)
    val futureSpanA: Double,     // 26일 앞 선행 구름 스팬1
    val futureSpanB: Double,     // 26일 앞 선행 구름 스팬2
    val chikouBullish: Boolean,  // 후행스팬 호전 (오늘 종가 > 26일 전 종가)
    val tenkanAboveKijun: Boolean,
    val bullishCloud: Boolean,   // 양운(spanA >= spanB)
    val futureBullishCloud: Boolean,
    val tripleBullish: Boolean,  // 삼역호전 (구름 위 + 전환>기준 + 후행 호전)
    val tripleBearish: Boolean,  // 삼역역전 (구름 아래 + 전환<기준 + 후행 역전)
    val bucket: Int,             // 0:구름 아래, 1:구름 안, 2:구름 돌파(5일 내), 3:구름 위
) {
    val label: String get() = LABELS[bucket]
    val looseLabel: String get() = if (bucket >= 2) "일목 구름 위" else "일목 구름 안·아래"
    val cloudTypeLabel: String get() = if (bullishCloud) "양운" else "음운"
    val futureCloudLabel: String get() = if (futureBullishCloud) "앞구름 양운" else "앞구름 음운"

    companion object {
        val LABELS = listOf("구름 아래", "구름 안", "구름 돌파", "구름 위")
    }
}

/** 오늘의 지표 상태. 워밍업/데이터가 충분한 지표는 항상 채워 UI·공유에서 활용할 수 있게 한다. */
data class MarketState(
    val close: Double,
    val ma5: Double,
    val ma20: Double,
    val ma60: Double,
    val ma120: Double,
    val maOrder: String,      // 예: "종가>5>20>60>120" (워밍업 부족 시 빈 문자열)
    val trend: String,        // 정배열 / 역배열 / 혼조 (워밍업 부족 시 빈 문자열)
    val rsi: Double,
    val rsiBucket: Int,       // 0:<30, 1:30-50, 2:50-70, 3:>=70 (-1이면 미계산)
    val macd: MacdState? = null,
    val bollinger: BollingerState? = null,
    val volume: VolumeState? = null,
    val ichimoku: IchimokuState? = null,
) {
    val hasMa: Boolean get() = !ma120.isNaN() && maOrder.isNotEmpty()
    val hasRsi: Boolean get() = !rsi.isNaN() && rsiBucket in RSI_LABELS.indices
    val rsiLabel: String get() = RSI_LABELS.getOrElse(rsiBucket) { "-" }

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

/** 보유기간 동안의 손익비·기대값·장중 최대 평가손실(MAE)·최대 도달수익(MFE)·국면별 승률 통계. */
data class RiskMetrics(
    val avgWin: Double?,             // 수익 마감일(>0) 평균 수익률 (ratio)
    val avgLoss: Double?,            // 손실 마감일(<0) 평균 손실률 (음수 ratio)
    val payoffRatio: Double?,        // 손익비 = avgWin / abs(avgLoss)
    val profitFactor: Double?,       // 수익 팩터 = sum(wins) / abs(sum(losses))
    val expectancy: Double,          // 1회 기대 수익률 (ratio)
    val avgMae: Double,              // 보유 중 장중 최대 평가손실 평균 (<= 0)
    val medianMae: Double,           // 보유 중 장중 최대 평가손실 중앙값 (<= 0)
    val worstMae: Double,            // 보유 중 장중 최악 평가손실 (<= 0)
    val avgMfe: Double,              // 보유 중 장중 최대 도달수익 평균 (>= 0)
    val medianMfe: Double,           // 보유 중 장중 최대 도달수익 중앙값 (>= 0)
    val bestMfe: Double,             // 보유 중 장중 최고 도달수익 (>= 0)
    val bullRegimeN: Int = 0,        // 진입 시점이 200일선 위(상승 국면)였던 표본 수
    val bullRegimeHitProb: Double? = null,
    val bearRegimeN: Int = 0,        // 진입 시점이 200일선 이하(하락 국면)였던 표본 수
    val bearRegimeHitProb: Double? = null,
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
    val risk: RiskMetrics? = null,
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
    val indicators: Set<IndicatorType> = IndicatorType.DEFAULT_SET,
) {
    init {
        require(horizons.isNotEmpty()) { "horizons must not be empty" }
        require(indicators.isNotEmpty()) { "indicators must not be empty" }
    }

    fun statsFor(days: Int): HorizonStats? = horizons.firstOrNull { it.horizonDays == days }
    val week: HorizonStats get() = statsFor(Analyzer.WEEK) ?: horizons.first()
    val month: HorizonStats get() = statsFor(Analyzer.MONTH) ?: horizons.last()
}

class InsufficientDataException(
    message: String,
    val emptyWindow: Boolean = false,
    val missingVolume: Boolean = false,
) : Exception(message)
