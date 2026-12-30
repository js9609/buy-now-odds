package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.AlertRule
import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.GeminiModelOption
import com.js9609.buynowodds.data.GeminiSettings
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.ScreenerUniverse
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.AiStockOpinion
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.Analyzer
import com.js9609.buynowodds.domain.EtfBenchmarkStat
import com.js9609.buynowodds.domain.IndicatorFitnessReport
import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.OptimizationReport
import com.js9609.buynowodds.domain.PeerComparisonReport
import com.js9609.buynowodds.domain.PositionEvaluation
import com.js9609.buynowodds.domain.PositionStatus
import com.js9609.buynowodds.domain.ScreenerReport
import com.js9609.buynowodds.domain.StockDiagnostics
import com.js9609.buynowodds.domain.TrackedPosition

enum class Step(val index: Int, val label: String) {
    SYMBOL(1, "종목"),
    CONFIG(2, "조건 설정"),
    RESULT(3, "결과"),
}

enum class ResultTab(val label: String) {
    TODAY("오늘 확률"),
    DIAGNOSTICS("리스크·진단"),
    OPTIMIZER("최적·대가"),
}

enum class ErrorKind {
    NETWORK,
    INSUFFICIENT_HISTORY,
    EMPTY_WINDOW,
    MISSING_VOLUME,
}

object Presets {
    val months = listOf(1, 3, 6, 12, 60, 120)
    val targets = listOf(1.0, 3.0, 5.0, 10.0, 20.0)
    // 확인할 시점(보유 기간, 거래일 기준): 3일, 1주일, 2주일, 1달, 3달, 6달, 1년
    val horizons = listOf(3, 5, 10, 21, 63, 126, 252)
    val indicators = IndicatorType.entries
    const val MAX_SELECTED_HORIZONS = 4
    const val MIN_TARGET_PCT = -50.0
    const val MAX_TARGET_PCT = 500.0

    fun nextWiderMonths(current: Int): Int? = months.firstOrNull { it > current }
}

data class UiState(
    val step: Step = Step.SYMBOL,
    val enteredResultDirectly: Boolean = false,
    // Step 1
    val query: String = "",
    val selectedMarket: Market? = null,
    val rawSearchResults: List<SymbolItem> = SymbolCatalog.popular,
    val searchResults: List<SymbolItem> = SymbolCatalog.popular,
    val favoriteSymbols: List<SymbolItem> = emptyList(),
    val recentSymbols: List<SymbolItem> = emptyList(),
    val searching: Boolean = false,
    // Step 2
    val selectedSymbol: SymbolItem? = null,
    val months: Int = 12,
    val selectedHorizons: List<Int> = Analyzer.DEFAULT_HORIZONS,
    val customHorizonInput: String = "",
    val customHorizonError: String? = null,
    val horizonHint: String? = null,
    val selectedIndicators: Set<IndicatorType> = IndicatorType.DEFAULT_SET,
    val indicatorHint: String? = null,
    val targetPct: Double = 5.0,
    val lastPresetTargetPct: Double = 5.0,
    val customTargetInput: String = "",
    val customTargetError: String? = null,
    // Data & Step 3
    val loadingHistory: Boolean = false,
    val history: FetchResult? = null,
    val analysis: Analysis? = null,
    val diagnostics: StockDiagnostics? = null,
    val fitnessReport: IndicatorFitnessReport? = null,
    val loadingBenchmark: Boolean = false,
    val diagnosticsHorizonDays: Int? = null,
    val etfBenchmarks: List<EtfBenchmarkStat> = emptyList(),
    val loadingEtfBenchmarks: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind? = null,
    // Step 3 최적 조건·대가 탐색기
    val resultTab: ResultTab = ResultTab.TODAY,
    val optimizerHorizonDays: Int = Analyzer.MONTH,
    val optimizing: Boolean = false,
    val optimizationReport: OptimizationReport? = null,
    // 조건 감시 알림
    val alertRules: List<AlertRule> = emptyList(),
    val showAlertsSheet: Boolean = false,
    val checkingAlerts: Boolean = false,
    val alertCheckStatus: String? = null,
    // 가상 보유('지금 샀다고 가정하기') 매일 추적 & 유지 점검
    val trackedPositions: List<TrackedPosition> = emptyList(),
    val positionEvaluations: Map<String, PositionEvaluation> = emptyMap(),
    val showPositionsSheet: Boolean = false,
    val checkingPositions: Boolean = false,
    val positionCheckStatus: String? = null,
    // Top 30 시장 스크리너 & 대표 ETF 비교
    val showScreenerSheet: Boolean = false,
    val screenerUniverse: ScreenerUniverse = ScreenerUniverse.KR_TOP30,
    val screenerHorizonDays: Int = Analyzer.MONTH,
    val screenerScanning: Boolean = false,
    val screenerProgressDone: Int = 0,
    val screenerProgressTotal: Int = 0,
    val screenerCurrentName: String = "",
    val screenerReport: ScreenerReport? = null,
    // Gemini AI 설정 · 종합 브리핑 · 유사 사업 피어 비교
    val geminiSettings: GeminiSettings = GeminiSettings(),
    val showSettingsSheet: Boolean = false,
    val testingGeminiKey: Boolean = false,
    val geminiTestMessage: String? = null,
    val geminiTestSuccess: Boolean? = null,
    val loadingGeminiModels: Boolean = false,
    val availableGeminiModels: List<GeminiModelOption> = emptyList(),
    val loadingAiOpinion: Boolean = false,
    val aiOpinion: AiStockOpinion? = null,
    val aiOpinionError: String? = null,
    val loadingPeerComparison: Boolean = false,
    val peerProgressText: String = "",
    val peerComparison: PeerComparisonReport? = null,
    val peerComparisonError: String? = null,
) {
    val isCustomTargetIncomplete: Boolean
        get() = customTargetInput.trim().let {
            it == "-" || it == "+" || it == "." || it == "-." || it == "+."
        }

    val canSubmitTarget: Boolean
        get() = customTargetError == null && !isCustomTargetIncomplete

    val tooManyIndicators: Boolean
        get() = selectedIndicators.size > IndicatorType.RECOMMENDED_MAX

    val enabledAlertCount: Int
        get() = alertRules.count { it.enabled }

    val enabledPositionMonitorCount: Int
        get() = trackedPositions.count { it.dailyMonitorEnabled }

    val attentionPositionCount: Int
        get() = trackedPositions.count { pos ->
            val st = positionEvaluations[pos.id]?.status ?: pos.lastStatus
            st == PositionStatus.TARGET_REACHED || st == PositionStatus.FLOW_CHANGED
        }

    fun positionForSymbol(symbol: String): TrackedPosition? =
        trackedPositions.firstOrNull { it.symbol.symbol.equals(symbol, ignoreCase = true) }

    fun isAlertRegistered(id: String): Boolean =
        alertRules.any { it.id == id }

    fun isFavorite(symbol: String): Boolean =
        favoriteSymbols.any { it.symbol.equals(symbol, ignoreCase = true) }
}
