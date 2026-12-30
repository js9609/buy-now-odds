package com.js9609.buynowodds.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.js9609.buynowodds.alerts.AlertScheduleBridge
import com.js9609.buynowodds.data.AlertEvaluator
import com.js9609.buynowodds.data.AlertRule
import com.js9609.buynowodds.data.AlertStore
import com.js9609.buynowodds.data.CancelToken
import com.js9609.buynowodds.data.DataFetchException
import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.GeminiClient
import com.js9609.buynowodds.data.GeminiException
import com.js9609.buynowodds.data.GeminiSettings
import com.js9609.buynowodds.data.GeminiSettingsStore
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.MarketUniverses
import com.js9609.buynowodds.data.PositionStore
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.RecentSymbolsStore
import com.js9609.buynowodds.data.RequestCancelledException
import com.js9609.buynowodds.data.ScreenerUniverse
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.data.TriggeredAlert
import com.js9609.buynowodds.data.TriggeredPositionAlert
import com.js9609.buynowodds.data.UserPrefs
import com.js9609.buynowodds.data.UserPrefsStore
import com.js9609.buynowodds.domain.AiAdvisor
import com.js9609.buynowodds.domain.AiPeerCandidate
import com.js9609.buynowodds.domain.AiPeerSuggestion
import com.js9609.buynowodds.domain.AiStockOpinion
import com.js9609.buynowodds.domain.Analyzer
import com.js9609.buynowodds.domain.Candle
import com.js9609.buynowodds.domain.IndicatorFitness
import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.InsufficientDataException
import com.js9609.buynowodds.domain.MarketScreener
import com.js9609.buynowodds.domain.PositionEvaluation
import com.js9609.buynowodds.domain.PositionMonitor
import com.js9609.buynowodds.domain.PositionStatus
import com.js9609.buynowodds.domain.StrategyCandidate
import com.js9609.buynowodds.domain.StrategyOptimizer
import com.js9609.buynowodds.domain.TrackedPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class MainViewModel(
    private val repository: PriceRepository,
    private val recentStore: RecentSymbolsStore? = null,
    private val prefsStore: UserPrefsStore? = null,
    private val alertStore: AlertStore? = null,
    private val alertScheduler: AlertScheduleBridge? = null,
    private val positionStore: PositionStore? = null,
    private val geminiSettingsStore: GeminiSettingsStore? = null,
    private val geminiClient: GeminiClient = GeminiClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val searchDebounceMs: Long = 300L,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val memoryCacheTtlMillis: Long = 6L * 60 * 60 * 1000,
) : ViewModel() {

    private data class MemoryCacheEntry(val result: FetchResult, val cachedAtMillis: Long)
    private data class CachedPeerSet(
        val suggestion: AiPeerSuggestion,
        val verifiedPeers: List<Pair<AiPeerCandidate, SymbolItem>>,
        val failedPeers: List<String>,
        val model: String,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // 세션 내 종목 재방문 시 0ms 즉시 전환을 위한 TTL 기반 메모리 LRU 캐시(최대 8종목, stale 제외)
    private val memoryCache = object : LinkedHashMap<String, MemoryCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemoryCacheEntry>?): Boolean =
            size > 8
    }

    private val prefsMutex = Mutex()
    private val recentMutex = Mutex()
    private val alertMutex = Mutex()
    private val positionMutex = Mutex()
    private val geminiMutex = Mutex()

    private val screenerCandleCache = ConcurrentHashMap<String, List<Candle>>()
    private val screenerFetchResultCache = ConcurrentHashMap<String, FetchResult>()
    private val aiOpinionCache = ConcurrentHashMap<String, AiStockOpinion>()
    private val aiPeerCache = ConcurrentHashMap<String, CachedPeerSet>()

    private var initJob: Job? = null
    private var searchJob: Job? = null
    private var searchToken: CancelToken? = null
    private var fetchJob: Job? = null
    private var fetchToken: CancelToken? = null
    private var optimizeJob: Job? = null
    private var benchmarkJob: Job? = null
    private var benchmarkToken: CancelToken? = null
    private var etfBenchJob: Job? = null
    private var etfBenchToken: CancelToken? = null
    private var screenerJob: Job? = null
    private var screenerToken: CancelToken? = null
    private var alertCheckJob: Job? = null
    private var alertCheckToken: CancelToken? = null
    private var positionCheckJob: Job? = null
    private var positionCheckToken: CancelToken? = null
    private var geminiTestJob: Job? = null
    private var geminiTestToken: CancelToken? = null
    private var aiOpinionJob: Job? = null
    private var aiOpinionToken: CancelToken? = null
    private var peerJob: Job? = null
    private var peerToken: CancelToken? = null
    private var fetchSeq = 0L
    private var recentSeq = 0L
    private var optimizeSeq = 0L
    private var benchmarkSeq = 0L
    private var etfBenchSeq = 0L
    private var screenerSeq = 0L
    private var aiOpinionSeq = 0L
    private var peerSeq = 0L

    private var userChangedMonths = false
    private var userChangedTarget = false
    private var userChangedHorizons = false
    private var userChangedIndicators = false
    private var userChangedFavorites = false
    private var userChangedAlerts = false
    private var userChangedPositions = false
    private var userChangedGeminiSettings = false
    private val removedAlertIds = HashSet<String>()
    private val removedPositionIds = HashSet<String>()

    private fun cancelTokenOffMain(token: CancelToken?) {
        if (token == null) return
        val listeners = token.markCancelledAndDrain()
        if (listeners.isEmpty()) return
        runCatching {
            ioDispatcher.dispatch(kotlin.coroutines.EmptyCoroutineContext) {
                for (action in listeners) runCatching(action)
            }
        }
    }

    override fun onCleared() {
        cancelTokenOffMain(searchToken)
        cancelTokenOffMain(fetchToken)
        cancelTokenOffMain(benchmarkToken)
        cancelTokenOffMain(etfBenchToken)
        cancelTokenOffMain(screenerToken)
        cancelTokenOffMain(alertCheckToken)
        cancelTokenOffMain(positionCheckToken)
        cancelTokenOffMain(geminiTestToken)
        cancelTokenOffMain(aiOpinionToken)
        cancelTokenOffMain(peerToken)
        super.onCleared()
    }

    init {
        if (recentStore != null || prefsStore != null || alertStore != null || positionStore != null || geminiSettingsStore != null) {
            initJob = viewModelScope.launch {
                val loadedRecent = recentStore?.let { withContext(ioDispatcher) { it.load() } }
                val loadedPrefs = prefsStore?.let { withContext(ioDispatcher) { it.load() } }
                val loadedAlerts = alertStore?.let { withContext(ioDispatcher) { it.load() } }
                val loadedPositions = positionStore?.let { withContext(ioDispatcher) { it.load() } }
                val loadedGemini = geminiSettingsStore?.let { withContext(ioDispatcher) { it.load() } }
                var configApplied = false
                _state.update { cur ->
                    var next = cur
                    if (loadedRecent != null && recentSeq == 0L && cur.recentSymbols.isEmpty()) {
                        next = next.copy(recentSymbols = loadedRecent)
                    }
                    if (loadedAlerts != null) {
                        if (!userChangedAlerts) {
                            next = next.copy(alertRules = loadedAlerts)
                        } else if (loadedAlerts.isNotEmpty()) {
                            val curIds = cur.alertRules.mapTo(HashSet()) { it.id }
                            val merged = (cur.alertRules + loadedAlerts.filterNot {
                                it.id in curIds || it.id in removedAlertIds
                            }).take(20)
                            next = next.copy(alertRules = merged)
                        }
                    }
                    if (loadedPositions != null) {
                        if (!userChangedPositions) {
                            next = next.copy(trackedPositions = loadedPositions)
                        } else if (loadedPositions.isNotEmpty()) {
                            val curIds = cur.trackedPositions.mapTo(HashSet()) { it.id }
                            val merged = (cur.trackedPositions + loadedPositions.filterNot {
                                it.id in curIds || it.id in removedPositionIds
                            }).take(20)
                            next = next.copy(trackedPositions = merged)
                        }
                    }
                    if (loadedGemini != null && !userChangedGeminiSettings) {
                        next = next.copy(geminiSettings = loadedGemini)
                    }
                    if (loadedPrefs != null) {
                        if (!userChangedFavorites) {
                            next = next.copy(favoriteSymbols = loadedPrefs.favorites)
                        } else if (loadedPrefs.favorites.isNotEmpty()) {
                            val merged = (cur.favoriteSymbols + loadedPrefs.favorites.filterNot { saved ->
                                cur.favoriteSymbols.any { it.symbol.equals(saved.symbol, ignoreCase = true) }
                            }).take(12)
                            next = next.copy(favoriteSymbols = merged)
                        }
                        if (!userChangedMonths) {
                            val validMonths = loadedPrefs.months.takeIf { it in Presets.months } ?: 12
                            if (validMonths != next.months) {
                                next = next.copy(months = validMonths)
                                configApplied = true
                            }
                        }
                        if (!userChangedHorizons) {
                            val validHorizons = loadedPrefs.horizons
                                .filter { it in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS }
                                .distinct()
                                .sorted()
                                .take(Presets.MAX_SELECTED_HORIZONS)
                            if (validHorizons.isNotEmpty() && validHorizons != next.selectedHorizons) {
                                val optH = if (next.optimizerHorizonDays in validHorizons) next.optimizerHorizonDays
                                else validHorizons.last()
                                next = next.copy(selectedHorizons = validHorizons, optimizerHorizonDays = optH)
                                configApplied = true
                            }
                        }
                        if (!userChangedIndicators) {
                            val validIndicators = loadedPrefs.indicators
                            if (validIndicators.isNotEmpty() && validIndicators != next.selectedIndicators) {
                                next = next.copy(selectedIndicators = validIndicators)
                                configApplied = true
                            }
                        }
                        if (!userChangedTarget) {
                            val validTarget = loadedPrefs.targetPct
                                .takeIf { it.isFinite() && it in Presets.MIN_TARGET_PCT..Presets.MAX_TARGET_PCT }
                                ?: 5.0
                            val isPreset = Presets.targets.any { abs(it - validTarget) < 1e-6 }
                            if (abs(validTarget - next.targetPct) >= 1e-6 || (!isPreset && next.customTargetInput.isEmpty())) {
                                next = next.copy(
                                    targetPct = validTarget,
                                    lastPresetTargetPct = if (isPreset) validTarget else next.lastPresetTargetPct,
                                    customTargetInput = if (isPreset) "" else formatCleanDouble(validTarget),
                                    customTargetError = null,
                                )
                                configApplied = true
                            }
                        }
                    }
                    if (configApplied && next.step != Step.RESULT) {
                        next = next.copy(analysis = null, optimizationReport = null)
                    }
                    next
                }
                syncBackgroundSchedule()
                if (configApplied && _state.value.step == Step.RESULT && _state.value.history != null) {
                    recomputeFromHistory()
                }
            }
        }
    }

    fun onQueryChange(newQuery: String) {
        val local = SymbolCatalog.filterLocal(newQuery)
        _state.update {
            it.copy(
                query = newQuery,
                rawSearchResults = local,
                searchResults = filterByMarket(local, it.selectedMarket),
            )
        }
        cancelTokenOffMain(searchToken)
        searchToken = null
        searchJob?.cancel()
        val trimmed = newQuery.trim()
        if (trimmed.length < 2) {
            _state.update { it.copy(searching = false) }
            return
        }
        val token = CancelToken()
        searchToken = token
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            try {
                delay(searchDebounceMs)
                val results = withContext(ioDispatcher) { repository.searchSymbols(trimmed, token) }
                _state.update { cur ->
                    if (cur.query.trim() != trimmed) cur
                    else cur.copy(
                        rawSearchResults = results,
                        searchResults = filterByMarket(results, cur.selectedMarket),
                    )
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                // ignore cancelled search
            } catch (_: Throwable) {
                // 로컬 결과 유지
            } finally {
                _state.update { cur ->
                    if (cur.query.trim() == trimmed) cur.copy(searching = false) else cur
                }
            }
        }
    }

    fun onMarketFilter(market: Market?) {
        _state.update { cur ->
            cur.copy(
                selectedMarket = market,
                searchResults = filterByMarket(cur.rawSearchResults, market),
            )
        }
    }

    /** Step 1 → Step 2(또는 즐겨찾기 1탭 즉시 Step 3): 검색어를 비우고 진행 중 요청을 항상 취소한다. */
    fun selectSymbol(item: SymbolItem, openResultImmediately: Boolean = false) {
        if (openResultImmediately) {
            dismissCustomTargetError()
        }
        cancelTokenOffMain(searchToken)
        searchToken = null
        searchJob?.cancel()

        cancelTokenOffMain(fetchToken)
        fetchToken = null
        fetchJob?.cancel()
        fetchJob = null
        optimizeJob?.cancel()
        optimizeJob = null
        cancelTokenOffMain(benchmarkToken)
        benchmarkToken = null
        benchmarkJob?.cancel()
        benchmarkJob = null
        cancelTokenOffMain(etfBenchToken)
        etfBenchToken = null
        etfBenchJob?.cancel()
        etfBenchJob = null
        cancelTokenOffMain(aiOpinionToken)
        aiOpinionToken = null
        aiOpinionJob?.cancel()
        aiOpinionJob = null
        cancelTokenOffMain(peerToken)
        peerToken = null
        peerJob?.cancel()
        peerJob = null
        ++fetchSeq
        ++optimizeSeq
        ++benchmarkSeq
        ++etfBenchSeq
        ++aiOpinionSeq
        ++peerSeq
        _state.update {
            it.copy(
                resultTab = ResultTab.TODAY,
                diagnostics = null,
                fitnessReport = null,
                loadingBenchmark = false,
                diagnosticsHorizonDays = null,
                etfBenchmarks = emptyList(),
                loadingEtfBenchmarks = false,
                loadingAiOpinion = false,
                aiOpinion = null,
                aiOpinionError = null,
                loadingPeerComparison = false,
                peerProgressText = "",
                peerComparison = null,
                peerComparisonError = null,
            )
        }

        val normKey = SymbolCatalog.normalizeSymbol(item.symbol)
        val memCached = readFreshMemoryCache(normKey)
        val targetStep = if (openResultImmediately) Step.RESULT else Step.CONFIG

        val seqForRecent = ++recentSeq
        _state.update { cur ->
            val updatedRecent = (listOf(item) + cur.recentSymbols.filterNot {
                it.symbol.equals(item.symbol, ignoreCase = true)
            }).take(8)
            val freshCatalog = SymbolCatalog.popular
            val optH = if (cur.optimizerHorizonDays in cur.selectedHorizons) cur.optimizerHorizonDays
            else cur.selectedHorizons.lastOrNull() ?: Analyzer.MONTH
            cur.copy(
                step = targetStep,
                enteredResultDirectly = openResultImmediately,
                showAlertsSheet = false,
                showPositionsSheet = false,
                showSettingsSheet = false,
                query = "",
                searching = false,
                rawSearchResults = freshCatalog,
                searchResults = filterByMarket(freshCatalog, cur.selectedMarket),
                selectedSymbol = item,
                recentSymbols = updatedRecent,
                loadingHistory = false,
                history = memCached,
                analysis = null,
                optimizing = false,
                optimizationReport = null,
                optimizerHorizonDays = optH,
                errorMessage = null,
                errorKind = null,
                horizonHint = null,
                indicatorHint = null,
            )
        }
        if (recentStore != null) {
            viewModelScope.launch {
                val persisted = recentMutex.withLock {
                    withContext(ioDispatcher) { recentStore.record(item) }
                }
                if (seqForRecent == recentSeq) {
                    _state.update { it.copy(recentSymbols = persisted) }
                }
            }
        }
        if (memCached != null) {
            if (targetStep == Step.RESULT) recomputeFromHistory(memCached)
        } else {
            loadHistory(item.symbol, forceRefresh = false)
        }
    }

    fun toggleFavorite(item: SymbolItem) {
        userChangedFavorites = true
        _state.update { cur ->
            val exists = cur.isFavorite(item.symbol)
            val nextFavs = if (exists) {
                cur.favoriteSymbols.filterNot { it.symbol.equals(item.symbol, ignoreCase = true) }
            } else {
                (listOf(item) + cur.favoriteSymbols).take(12)
            }
            cur.copy(favoriteSymbols = nextFavs)
        }
        persistPrefs()
    }

    fun selectRawTicker(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        selectSymbol(SymbolCatalog.findOrCreate(trimmed))
    }

    fun submitSearch() {
        val cur = _state.value
        val trimmed = cur.query.trim()
        if (trimmed.isEmpty()) return
        cur.searchResults.firstOrNull()?.let {
            selectSymbol(it)
            return
        }
        if (SymbolCatalog.isTickerLike(trimmed)) {
            selectRawTicker(trimmed)
        }
    }

    fun selectMonths(months: Int) {
        userChangedMonths = true
        _state.update { cur ->
            cur.copy(
                months = months,
                analysis = if (cur.step == Step.RESULT) cur.analysis else null,
            )
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    /** 보유 기간(거래일) 칩 토글: 최소 1개 ~ 최대 4개 동시 비교. */
    fun toggleHorizon(days: Int) {
        if (days !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) return
        val cur = _state.value
        val exists = days in cur.selectedHorizons
        if (exists) {
            if (cur.selectedHorizons.size <= 1) {
                _state.update { it.copy(horizonHint = "최소 1개 시점은 선택되어 있어야 해요.") }
                return
            }
            userChangedHorizons = true
            val next = cur.selectedHorizons.filterNot { it == days }
            _state.update {
                it.copy(
                    selectedHorizons = next,
                    horizonHint = null,
                    customHorizonError = null,
                    analysis = if (it.step == Step.RESULT) it.analysis else null,
                )
            }
        } else {
            if (cur.selectedHorizons.size >= Presets.MAX_SELECTED_HORIZONS) {
                _state.update {
                    it.copy(horizonHint = "최대 ${Presets.MAX_SELECTED_HORIZONS}개까지 동시에 비교할 수 있어요. 기존 시점을 해제하고 선택해 주세요.")
                }
                return
            }
            userChangedHorizons = true
            val next = (cur.selectedHorizons + days).distinct().sorted()
            _state.update {
                it.copy(
                    selectedHorizons = next,
                    horizonHint = null,
                    customHorizonError = null,
                    analysis = if (it.step == Step.RESULT) it.analysis else null,
                )
            }
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
    }

    fun onCustomHorizonChange(text: String) {
        val digitsOnly = text.filter { it.isDigit() }.take(4)
        _state.update { it.copy(customHorizonInput = digitsOnly, customHorizonError = null) }
    }

    /** 사용자 직접 입력 거래일(1~365) 추가. 성공 시 true 반환. */
    fun addCustomHorizon(): Boolean {
        val cur = _state.value
        val parsed = cur.customHorizonInput.trim().toIntOrNull()
        when {
            parsed == null -> {
                _state.update { it.copy(customHorizonError = "거래일 숫자를 입력해 주세요 (예: 15)") }
                return false
            }
            parsed !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS -> {
                _state.update {
                    it.copy(customHorizonError = "${Analyzer.MIN_HORIZON_DAYS} ~ ${Analyzer.MAX_HORIZON_DAYS}거래일 사이로 입력해 주세요")
                }
                return false
            }
            parsed in cur.selectedHorizons -> {
                _state.update {
                    it.copy(customHorizonInput = "", customHorizonError = null, horizonHint = "이미 선택된 시점이에요.")
                }
                return true
            }
            cur.selectedHorizons.size >= Presets.MAX_SELECTED_HORIZONS -> {
                _state.update {
                    it.copy(
                        customHorizonError = "최대 ${Presets.MAX_SELECTED_HORIZONS}개까지 선택할 수 있어요. 기존 시점을 하나 해제해 주세요.",
                    )
                }
                return false
            }
            else -> {
                userChangedHorizons = true
                val next = (cur.selectedHorizons + parsed).distinct().sorted()
                _state.update {
                    it.copy(
                        selectedHorizons = next,
                        customHorizonInput = "",
                        customHorizonError = null,
                        horizonHint = null,
                        analysis = if (it.step == Step.RESULT) it.analysis else null,
                    )
                }
                persistPrefs()
                if (_state.value.step == Step.RESULT) {
                    recomputeFromHistory()
                }
                return true
            }
        }
    }

    fun clearCustomHorizonInput() {
        _state.update { it.copy(customHorizonInput = "", customHorizonError = null) }
    }

    fun selectTargetPreset(targetPct: Double) {
        userChangedTarget = true
        _state.update { cur ->
            cur.copy(
                targetPct = targetPct,
                lastPresetTargetPct = targetPct,
                customTargetInput = "",
                customTargetError = null,
                analysis = if (cur.step == Step.RESULT) cur.analysis else null,
            )
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    /** 숫자 키패드와 함께 쓰는 부호(±) 토글. 입력 중 음수 전환을 한 탭으로 처리한다. */
    fun toggleCustomTargetSign() {
        val cur = _state.value.customTargetInput.trim()
        val toggled = when {
            cur.isEmpty() -> "-"
            cur.startsWith("-") -> cur.removePrefix("-")
            cur.startsWith("+") -> "-" + cur.removePrefix("+")
            else -> "-$cur"
        }
        onCustomTargetChange(toggled)
    }

    fun onCustomTargetChange(text: String) {
        userChangedTarget = true
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            _state.update { cur ->
                cur.copy(
                    customTargetInput = "",
                    customTargetError = null,
                    targetPct = cur.lastPresetTargetPct,
                    analysis = if (cur.step == Step.RESULT) cur.analysis else null,
                )
            }
            persistPrefs()
            if (_state.value.step == Step.RESULT) {
                recomputeFromHistory()
            }
            return
        }
        if (trimmed == "-" || trimmed == "+" || trimmed == "." || trimmed == "-." || trimmed == "+.") {
            _state.update {
                it.copy(customTargetInput = text, customTargetError = null)
            }
            return
        }
        val parsed = trimmed.toDoubleOrNull()
        when {
            parsed == null || !parsed.isFinite() -> {
                _state.update {
                    it.copy(customTargetInput = text, customTargetError = "숫자만 입력해 주세요 (예: 7.5, -5)")
                }
            }
            parsed < Presets.MIN_TARGET_PCT || parsed > Presets.MAX_TARGET_PCT -> {
                _state.update {
                    it.copy(
                        customTargetInput = text,
                        customTargetError = "${Presets.MIN_TARGET_PCT.toInt()}% ~ ${Presets.MAX_TARGET_PCT.toInt()}% 사이로 입력해 주세요",
                    )
                }
            }
            else -> {
                val normalized = if (parsed == 0.0) 0.0 else parsed
                _state.update { cur ->
                    cur.copy(
                        customTargetInput = text,
                        targetPct = normalized,
                        customTargetError = null,
                        analysis = if (cur.step == Step.RESULT) cur.analysis else null,
                    )
                }
                persistPrefs()
                if (_state.value.step == Step.RESULT) {
                    recomputeFromHistory()
                }
            }
        }
    }

    /** 직접 입력 오류·미완료 문자열이 남아 다른 흐름을 막지 않도록 마지막 유효 값으로 정리한다. */
    fun dismissCustomTargetError() {
        _state.update { cur ->
            if (cur.customTargetError == null && !cur.isCustomTargetIncomplete) return@update cur
            val matchesPreset = Presets.targets.any { abs(it - cur.targetPct) < 1e-6 }
            val cleanInput = if (matchesPreset) "" else formatCleanDouble(cur.targetPct)
            cur.copy(customTargetInput = cleanInput, customTargetError = null)
        }
    }

    /** 지표 ON/OFF 토글: 최소 1개 이상 선택 유지. */
    fun toggleIndicator(indicator: IndicatorType) {
        val cur = _state.value
        val exists = indicator in cur.selectedIndicators
        if (exists) {
            if (cur.selectedIndicators.size <= 1) {
                _state.update { it.copy(indicatorHint = "최소 1개 지표는 선택되어 있어야 해요.") }
                return
            }
            userChangedIndicators = true
            val next = cur.selectedIndicators - indicator
            _state.update {
                it.copy(
                    selectedIndicators = next,
                    indicatorHint = null,
                    analysis = if (it.step == Step.RESULT) it.analysis else null,
                )
            }
        } else {
            userChangedIndicators = true
            val next = cur.selectedIndicators + indicator
            _state.update {
                it.copy(
                    selectedIndicators = next,
                    indicatorHint = null,
                    analysis = if (it.step == Step.RESULT) it.analysis else null,
                )
            }
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    /** 거래량 데이터가 없는 종목에서 1탭으로 거래량 지표를 제외하고 즉시 재분석한다. */
    fun disableVolumeAndRecompute() {
        val cur = _state.value
        userChangedIndicators = true
        val withoutVol = (cur.selectedIndicators - IndicatorType.VOLUME)
            .ifEmpty { IndicatorType.DEFAULT_SET }
        _state.update {
            it.copy(
                selectedIndicators = withoutVol,
                indicatorHint = null,
                errorMessage = null,
                errorKind = null,
            )
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
    }

    /** 4개+ 지표 과다 선택 시 1탭으로 기본(이평선 + RSI) 조합으로 되돌린다. */
    fun resetIndicatorsToDefault() {
        userChangedIndicators = true
        _state.update {
            it.copy(
                selectedIndicators = IndicatorType.DEFAULT_SET,
                indicatorHint = null,
                analysis = if (it.step == Step.RESULT) it.analysis else null,
            )
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    /** 종목별 지표 적합도 진단의 추천 조합(또는 개별 지표)을 1탭으로 적용하고 즉시 재분석한다. */
    fun applyIndicators(indicators: Set<IndicatorType>, switchToTodayTab: Boolean = true) {
        val ordered = IndicatorType.ordered(indicators)
        if (ordered.isEmpty()) return
        val nextSet = ordered.toSet()
        userChangedIndicators = true
        _state.update { cur ->
            cur.copy(
                selectedIndicators = nextSet,
                indicatorHint = null,
                errorMessage = null,
                errorKind = null,
                resultTab = if (switchToTodayTab && cur.step == Step.RESULT) ResultTab.TODAY else cur.resultTab,
                analysis = if (cur.step == Step.RESULT) cur.analysis else null,
            )
        }
        persistPrefs()
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    /** Step 2 → Step 3 */
    fun calculate() {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        if (!cur.canSubmitTarget) return
        _state.update {
            it.copy(
                step = Step.RESULT,
                errorMessage = null,
                errorKind = null,
                horizonHint = null,
                indicatorHint = null,
            )
        }
        if (cur.history != null && !cur.loadingHistory) {
            recomputeFromHistory()
        } else if (!cur.loadingHistory) {
            loadHistory(sym.symbol, forceRefresh = false)
        }
    }

    fun refresh() {
        val sym = _state.value.selectedSymbol ?: return
        synchronized(memoryCache) {
            memoryCache.remove(SymbolCatalog.normalizeSymbol(sym.symbol))
        }
        loadHistory(sym.symbol, forceRefresh = true)
    }

    fun goToStep(step: Step) {
        when (step) {
            Step.SYMBOL -> {
                dismissCustomTargetError()
                clearCustomHorizonInput()
                _state.update {
                    it.copy(step = Step.SYMBOL, enteredResultDirectly = false, horizonHint = null, indicatorHint = null)
                }
            }
            Step.CONFIG -> {
                if (_state.value.selectedSymbol == null) return
                _state.update {
                    it.copy(step = Step.CONFIG, enteredResultDirectly = false, horizonHint = null, indicatorHint = null)
                }
            }
            Step.RESULT -> calculate()
        }
    }

    /** 시스템 뒤로가기 처리. 설정·추적·알림·스크리너 패널이 열려 있으면 먼저 닫고, 즐겨찾기/스크리너 직행이면 Step 1로 복귀한다. */
    fun navigateBack(): Boolean {
        if (_state.value.showSettingsSheet) {
            closeSettingsSheet()
            return true
        }
        if (_state.value.showPositionsSheet) {
            closePositionsSheet()
            return true
        }
        if (_state.value.showAlertsSheet) {
            closeAlertsSheet()
            return true
        }
        if (_state.value.showScreenerSheet) {
            closeScreener()
            return true
        }
        return when (_state.value.step) {
            Step.RESULT -> {
                val dest = if (_state.value.enteredResultDirectly) Step.SYMBOL else Step.CONFIG
                if (dest == Step.SYMBOL) dismissCustomTargetError()
                clearCustomHorizonInput()
                _state.update {
                    it.copy(step = dest, enteredResultDirectly = false, horizonHint = null, indicatorHint = null)
                }
                true
            }
            Step.CONFIG -> {
                dismissCustomTargetError()
                clearCustomHorizonInput()
                _state.update {
                    it.copy(step = Step.SYMBOL, enteredResultDirectly = false, horizonHint = null, indicatorHint = null)
                }
                true
            }
            Step.SYMBOL -> false
        }
    }

    fun selectResultTab(tab: ResultTab) {
        _state.update { cur ->
            val optH = if (cur.optimizerHorizonDays in cur.selectedHorizons) cur.optimizerHorizonDays
            else cur.selectedHorizons.lastOrNull() ?: Analyzer.MONTH
            val diagH = cur.diagnosticsHorizonDays?.takeIf { it in cur.selectedHorizons }
                ?: cur.selectedHorizons.lastOrNull()
                ?: Analyzer.MONTH
            cur.copy(resultTab = tab, optimizerHorizonDays = optH, diagnosticsHorizonDays = diagH)
        }
        if (tab == ResultTab.DIAGNOSTICS && _state.value.history != null) {
            ensureBenchmarkLoaded()
            ensureEtfBenchmarksForDiagnostics()
        }
        if (tab == ResultTab.OPTIMIZER && _state.value.history != null) {
            val cur = _state.value
            val rep = cur.optimizationReport
            val stale = rep == null ||
                rep.months != cur.months ||
                rep.horizonDays != cur.optimizerHorizonDays ||
                abs(rep.targetPct - cur.targetPct) >= 1e-6
            if (stale) runOptimization()
        }
    }

    fun selectDiagnosticsHorizon(days: Int) {
        if (days !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) return
        val cur = _state.value
        val updatedFitness = cur.history?.let { hist ->
            runCatching {
                IndicatorFitness.evaluate(
                    rawCandles = hist.candles,
                    months = cur.months,
                    horizonDays = days,
                    targetPct = cur.targetPct,
                )
            }.getOrNull()
        }
        _state.update {
            it.copy(
                diagnosticsHorizonDays = days,
                fitnessReport = updatedFitness ?: it.fitnessReport,
            )
        }
        if (_state.value.step == Step.RESULT && _state.value.resultTab == ResultTab.DIAGNOSTICS) {
            ensureEtfBenchmarksForDiagnostics()
        }
    }

    /**
     * 개별 종목의 리스크·진단 탭에서 대표 ETF(SPY·QQQ·QLD, 한국 종목은 KODEX 200 포함)와
     * 동일 목표·기간·보유기간·지표 조건으로 직접 비교한다.
     */
    private fun ensureEtfBenchmarksForDiagnostics() {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        val horizonDays = cur.diagnosticsHorizonDays ?: cur.selectedHorizons.lastOrNull() ?: Analyzer.MONTH
        val months = cur.months
        val targetPct = cur.targetPct
        val indicators = cur.selectedIndicators
        val etfs = if (sym.market == Market.KR) {
            listOf(MarketUniverses.krBenchmarkEtf) + MarketUniverses.usBenchmarkEtfs
        } else {
            MarketUniverses.usBenchmarkEtfs
        }

        val allCached = etfs.all { screenerCandleCache.containsKey(it.symbol) }
        if (allCached) {
            val stats = etfs.mapNotNull { etf ->
                val candles = screenerCandleCache[etf.symbol] ?: return@mapNotNull null
                MarketScreener.evaluateEtfBenchmark(etf, candles, months, horizonDays, targetPct, indicators)
            }
            _state.update { it.copy(etfBenchmarks = stats, loadingEtfBenchmarks = false) }
            return
        }

        cancelTokenOffMain(etfBenchToken)
        etfBenchJob?.cancel()
        val seq = ++etfBenchSeq
        val token = CancelToken()
        etfBenchToken = token
        _state.update { it.copy(loadingEtfBenchmarks = true) }

        etfBenchJob = viewModelScope.launch {
            try {
                val sem = Semaphore(4)
                coroutineScope {
                    etfs.map { etf ->
                        async(ioDispatcher) {
                            if (screenerCandleCache.containsKey(etf.symbol)) return@async
                            sem.withPermit {
                                if (token.isCancelled) return@withPermit
                                runCatching {
                                    val res = repository.getHistory(etf.symbol, forceRefresh = false, cancelToken = token)
                                    screenerCandleCache[etf.symbol] = res.candles
                                    if (!res.stale) screenerFetchResultCache[etf.symbol] = res
                                }
                            }
                        }
                    }.awaitAll()
                }
                if (seq != etfBenchSeq) return@launch
                val stats = withContext(computeDispatcher) {
                    etfs.mapNotNull { etf ->
                        val candles = screenerCandleCache[etf.symbol] ?: return@mapNotNull null
                        MarketScreener.evaluateEtfBenchmark(etf, candles, months, horizonDays, targetPct, indicators)
                    }
                }
                if (seq != etfBenchSeq) return@launch
                _state.update { it.copy(etfBenchmarks = stats, loadingEtfBenchmarks = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (seq != etfBenchSeq) return@launch
                _state.update { it.copy(loadingEtfBenchmarks = false) }
            }
        }
    }

    /** 한국 Top 30 / 나스닥 Top 30 / 즐겨찾기 스크리너를 열고 현재 목표로 스캔한다. */
    fun openScreener(universe: ScreenerUniverse = _state.value.screenerUniverse) {
        _state.update { cur ->
            val h = if (cur.screenerHorizonDays in cur.selectedHorizons) cur.screenerHorizonDays
            else cur.selectedHorizons.lastOrNull() ?: Analyzer.MONTH
            cur.copy(
                showScreenerSheet = true,
                showAlertsSheet = false,
                showPositionsSheet = false,
                showSettingsSheet = false,
                screenerUniverse = universe,
                screenerHorizonDays = h,
            )
        }
        runScreenerScan(forceRefresh = false)
    }

    fun closeScreener() {
        cancelTokenOffMain(screenerToken)
        screenerToken = null
        screenerJob?.cancel()
        screenerJob = null
        ++screenerSeq
        _state.update { it.copy(showScreenerSheet = false, screenerScanning = false) }
    }

    fun selectScreenerUniverse(universe: ScreenerUniverse) {
        if (_state.value.screenerUniverse == universe && _state.value.screenerReport != null && !_state.value.screenerScanning) {
            return
        }
        _state.update { it.copy(screenerUniverse = universe) }
        runScreenerScan(forceRefresh = false)
    }

    fun selectScreenerHorizon(days: Int) {
        if (days !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) return
        _state.update { it.copy(screenerHorizonDays = days) }
        if (_state.value.showScreenerSheet && !_state.value.screenerScanning) {
            recomputeScreenerFromCache()
        }
    }

    fun rescanScreener() {
        runScreenerScan(forceRefresh = true)
    }

    /** 스크리너에서 종목을 탭하면 캐시된 시세를 즉시 물려받아 0ms로 결과 화면을 연다. */
    fun selectScreenerSymbol(item: SymbolItem) {
        val normKey = SymbolCatalog.normalizeSymbol(item.symbol)
        screenerFetchResultCache[item.symbol]?.let { cachedFetch ->
            if (!cachedFetch.stale) {
                synchronized(memoryCache) {
                    memoryCache[normKey] = MemoryCacheEntry(cachedFetch, nowMillis())
                }
            }
        }
        closeScreener()
        selectSymbol(item, openResultImmediately = true)
    }

    private fun runScreenerScan(forceRefresh: Boolean) {
        val cur = _state.value
        val universe = cur.screenerUniverse
        val universeSymbols = MarketUniverses.symbolsFor(universe, cur.favoriteSymbols)
        val etfSymbols = MarketUniverses.benchmarkEtfsFor(universe)
        val months = cur.months
        val horizonDays = cur.screenerHorizonDays
        val targetPct = cur.targetPct
        val indicators = cur.selectedIndicators

        cancelTokenOffMain(screenerToken)
        screenerJob?.cancel()
        val seq = ++screenerSeq

        if (universeSymbols.isEmpty()) {
            _state.update {
                it.copy(
                    screenerScanning = false,
                    screenerProgressDone = 0,
                    screenerProgressTotal = 0,
                    screenerCurrentName = "",
                    screenerReport = MarketScreener.rank(
                        universe = universe,
                        universeSymbols = emptyList(),
                        candlesBySymbol = emptyMap(),
                        etfSymbols = emptyList(),
                        months = months,
                        horizonDays = horizonDays,
                        targetPct = targetPct,
                        indicators = indicators,
                        summaryBuilder = ResultFormatters::formatTodaySummary,
                    ),
                )
            }
            return
        }

        val allToFetch = (etfSymbols + universeSymbols).distinctBy { it.symbol }
        val needFetch = if (forceRefresh) allToFetch else allToFetch.filterNot { screenerCandleCache.containsKey(it.symbol) }
        if (needFetch.isEmpty()) {
            recomputeScreenerFromCache()
            return
        }

        val token = CancelToken()
        screenerToken = token
        val doneCounter = AtomicInteger(allToFetch.size - needFetch.size)
        _state.update {
            it.copy(
                screenerScanning = true,
                screenerProgressDone = doneCounter.get(),
                screenerProgressTotal = allToFetch.size,
                screenerCurrentName = needFetch.first().name,
            )
        }

        screenerJob = viewModelScope.launch {
            try {
                val sem = Semaphore(4)
                coroutineScope {
                    needFetch.map { item ->
                        async(ioDispatcher) {
                            sem.withPermit {
                                if (token.isCancelled || seq != screenerSeq) return@withPermit
                                _state.update { s -> s.copy(screenerCurrentName = item.name) }
                                runCatching {
                                    val res = repository.getHistory(
                                        rawSymbol = item.symbol,
                                        forceRefresh = forceRefresh,
                                        cancelToken = token,
                                    )
                                    screenerCandleCache[item.symbol] = res.candles
                                    if (!res.stale) screenerFetchResultCache[item.symbol] = res
                                }
                                val done = doneCounter.incrementAndGet()
                                if (seq == screenerSeq) {
                                    _state.update { s -> s.copy(screenerProgressDone = done) }
                                }
                            }
                        }
                    }.awaitAll()
                }
                if (seq != screenerSeq) return@launch
                val snapshot = HashMap(screenerCandleCache)
                val latest = _state.value
                val report = withContext(computeDispatcher) {
                    MarketScreener.rank(
                        universe = universe,
                        universeSymbols = universeSymbols,
                        candlesBySymbol = snapshot,
                        etfSymbols = etfSymbols,
                        months = latest.months,
                        horizonDays = latest.screenerHorizonDays,
                        targetPct = latest.targetPct,
                        indicators = latest.selectedIndicators,
                        summaryBuilder = ResultFormatters::formatTodaySummary,
                    )
                }
                if (seq != screenerSeq) return@launch
                _state.update {
                    it.copy(
                        screenerScanning = false,
                        screenerProgressDone = allToFetch.size,
                        screenerProgressTotal = allToFetch.size,
                        screenerCurrentName = "",
                        screenerReport = report,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (seq != screenerSeq) return@launch
                _state.update { it.copy(screenerScanning = false) }
            }
        }
    }

    private fun recomputeScreenerFromCache() {
        val cur = _state.value
        val universe = cur.screenerUniverse
        val universeSymbols = MarketUniverses.symbolsFor(universe, cur.favoriteSymbols)
        val etfSymbols = MarketUniverses.benchmarkEtfsFor(universe)
        val snapshot = HashMap(screenerCandleCache)
        val seq = ++screenerSeq
        screenerJob?.cancel()
        screenerJob = viewModelScope.launch {
            val report = withContext(computeDispatcher) {
                MarketScreener.rank(
                    universe = universe,
                    universeSymbols = universeSymbols,
                    candlesBySymbol = snapshot,
                    etfSymbols = etfSymbols,
                    months = cur.months,
                    horizonDays = cur.screenerHorizonDays,
                    targetPct = cur.targetPct,
                    indicators = cur.selectedIndicators,
                    summaryBuilder = ResultFormatters::formatTodaySummary,
                )
            }
            if (seq != screenerSeq) return@launch
            _state.update { it.copy(screenerScanning = false, screenerReport = report) }
        }
    }

    private fun ensureBenchmarkLoaded(overrideHistory: FetchResult? = null) {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        val hist = overrideHistory ?: cur.history ?: return
        val bench = com.js9609.buynowodds.domain.Diagnostics.benchmarkFor(sym.symbol, sym.market) ?: return
        val (benchSym, benchName) = bench

        // 이미 상대강도가 계산되어 있고 벤치마크가 일치하면 재요청 생략
        if (cur.diagnostics?.relativeStrength?.benchmarkSymbol == benchSym) return

        val cachedBench = readFreshMemoryCache(benchSym)
        if (cachedBench != null) {
            val updated = com.js9609.buynowodds.domain.Diagnostics.analyzeStock(
                rawCandles = hist.candles,
                benchmarkCandles = cachedBench.candles,
                benchmarkSymbol = benchSym,
                benchmarkName = benchName,
            )
            _state.update { it.copy(diagnostics = updated, loadingBenchmark = false) }
            return
        }

        cancelTokenOffMain(benchmarkToken)
        benchmarkJob?.cancel()
        val seq = ++benchmarkSeq
        val token = CancelToken()
        benchmarkToken = token
        _state.update { it.copy(loadingBenchmark = true) }

        benchmarkJob = viewModelScope.launch {
            try {
                val benchFetch = withContext(ioDispatcher) {
                    repository.getHistory(benchSym, forceRefresh = false, cancelToken = token)
                }
                if (seq != benchmarkSeq) return@launch
                if (!benchFetch.stale) {
                    synchronized(memoryCache) {
                        memoryCache[benchSym] = MemoryCacheEntry(benchFetch, nowMillis())
                    }
                }
                val latestHist = _state.value.history ?: hist
                val updated = withContext(computeDispatcher) {
                    com.js9609.buynowodds.domain.Diagnostics.analyzeStock(
                        rawCandles = latestHist.candles,
                        benchmarkCandles = benchFetch.candles,
                        benchmarkSymbol = benchSym,
                        benchmarkName = benchName,
                    )
                }
                if (seq != benchmarkSeq) return@launch
                _state.update { it.copy(diagnostics = updated, loadingBenchmark = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (seq != benchmarkSeq) return@launch
                _state.update { it.copy(loadingBenchmark = false) }
            }
        }
    }

    fun selectOptimizerHorizon(days: Int) {
        if (days !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) return
        _state.update { it.copy(optimizerHorizonDays = days) }
        if (_state.value.step == Step.RESULT && _state.value.resultTab == ResultTab.OPTIMIZER && _state.value.history != null) {
            runOptimization()
        }
    }

    fun runOptimization(overrideHistory: FetchResult? = null) {
        val cur = _state.value
        val hist = overrideHistory ?: cur.history ?: return
        val months = cur.months
        val horizonDays = cur.optimizerHorizonDays
        val targetPct = cur.targetPct

        optimizeJob?.cancel()
        val seq = ++optimizeSeq
        _state.update { it.copy(optimizing = true) }
        optimizeJob = viewModelScope.launch {
            try {
                val report = withContext(computeDispatcher) {
                    StrategyOptimizer.optimize(
                        rawCandles = hist.candles,
                        months = months,
                        horizonDays = horizonDays,
                        targetPct = targetPct,
                    )
                }
                if (seq != optimizeSeq) return@launch
                _state.update { it.copy(optimizing = false, optimizationReport = report) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (seq != optimizeSeq) return@launch
                _state.update { it.copy(optimizing = false) }
            }
        }
    }

    /** 탐색된 최적 조건을 감시 알림 목록에 등록하거나 해제한다. 등록 시 true 반환. */
    fun toggleAlertRule(candidate: StrategyCandidate): Boolean =
        toggleAlertRuleInternal(
            rule = candidate.rule,
            expectedHitProb = candidate.total.hitProb,
            todayMatched = candidate.todayMatched,
            todayDetails = candidate.todayDetails.joinToString(" · "),
        )

    /** 일목균형표 대표 기법 등 사전 검증 규칙을 감시 알림에 등록하거나 해제한다. 등록 시 true 반환. */
    fun toggleAlertRuleForPreset(preset: com.js9609.buynowodds.domain.PresetSignalResult): Boolean =
        toggleAlertRuleInternal(
            rule = preset.rule,
            expectedHitProb = preset.performance.hitProb,
            todayMatched = preset.todayMatched,
            todayDetails = preset.todayDetail,
        )

    private fun toggleAlertRuleInternal(
        rule: com.js9609.buynowodds.domain.StrategyRule,
        expectedHitProb: Double,
        todayMatched: Boolean,
        todayDetails: String,
    ): Boolean {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return false
        val rep = cur.optimizationReport ?: return false
        val id = AlertRule.stableId(sym.symbol, rep.horizonDays, rep.targetPct, rule)
        val exists = cur.isAlertRegistered(id)
        userChangedAlerts = true

        val nextRules = if (exists) {
            removedAlertIds.add(id)
            cur.alertRules.filterNot { it.id == id }
        } else {
            val newRule = AlertRule(
                id = id,
                symbol = sym,
                rule = rule,
                horizonDays = rep.horizonDays,
                targetPct = rep.targetPct,
                expectedHitProb = expectedHitProb,
                enabled = true,
                lastCheckedDate = rep.asOf,
                lastMatched = todayMatched,
                lastDetails = todayDetails,
                createdAtMillis = nowMillis(),
            )
            (listOf(newRule) + cur.alertRules.filterNot { it.id == id }).take(20)
        }
        _state.update { it.copy(alertRules = nextRules) }
        persistAlerts(nextRules)
        return !exists
    }

    fun toggleAlertEnabled(id: String) {
        userChangedAlerts = true
        val next = _state.value.alertRules.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        _state.update { it.copy(alertRules = next) }
        persistAlerts(next)
    }

    fun removeAlertRule(id: String) {
        userChangedAlerts = true
        removedAlertIds.add(id)
        val next = _state.value.alertRules.filterNot { it.id == id }
        _state.update { it.copy(alertRules = next) }
        persistAlerts(next)
    }

    fun openAlertsSheet() {
        _state.update {
            it.copy(
                showAlertsSheet = true,
                showPositionsSheet = false,
                showSettingsSheet = false,
                alertCheckStatus = null,
            )
        }
    }

    fun closeAlertsSheet() {
        _state.update { it.copy(showAlertsSheet = false, alertCheckStatus = null) }
    }

    /** 사용자가 알림 목록에서 '지금 조건 확인'을 눌렀을 때 즉시 최신 일봉을 조회해 판정한다. */
    fun checkAlertsNow(onTriggered: (List<TriggeredAlert>) -> Unit = {}) {
        val store = alertStore ?: return
        if (_state.value.alertRules.none { it.enabled }) {
            _state.update { it.copy(alertCheckStatus = "켜져 있는 알림 조건이 없어요.") }
            return
        }
        cancelTokenOffMain(alertCheckToken)
        alertCheckJob?.cancel()
        val token = CancelToken()
        alertCheckToken = token
        _state.update { it.copy(checkingAlerts = true, alertCheckStatus = null) }
        alertCheckJob = viewModelScope.launch {
            try {
                initJob?.join()
                val summary = alertMutex.withLock {
                    withContext(ioDispatcher) {
                        // 현재 메모리의 최신 목록이 저장소에 반영되도록 동기화 후 평가
                        store.saveAll(_state.value.alertRules)
                        AlertEvaluator(repository, store).evaluateAll(forceRefresh = true, cancelToken = token)
                    }
                }
                val matchedCount = summary.updatedRules.count { it.enabled && it.lastMatched == true }
                val msg = buildString {
                    when {
                        summary.newlyTriggered.isNotEmpty() ->
                            append("${summary.newlyTriggered.size}개 조건이 오늘 충족됐어요!")
                        matchedCount > 0 ->
                            append("확인 완료 · 현재 ${matchedCount}개 조건 충족 중")
                        summary.checkedCount > 0 ->
                            append("확인 완료 · 현재 충족된 조건 없음")
                        else ->
                            append("네트워크를 확인해 주세요")
                    }
                    if (summary.failedSymbols.isNotEmpty()) {
                        append(" (${summary.failedSymbols.size}개 종목 조회 실패)")
                    }
                }
                _state.update {
                    it.copy(
                        checkingAlerts = false,
                        alertRules = summary.updatedRules,
                        alertCheckStatus = msg,
                    )
                }
                if (summary.newlyTriggered.isNotEmpty()) {
                    onTriggered(summary.newlyTriggered)
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                _state.update { it.copy(checkingAlerts = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checkingAlerts = false,
                        alertCheckStatus = "확인 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    )
                }
            }
        }
    }

    private fun syncBackgroundSchedule() {
        val cur = _state.value
        alertScheduler?.syncSchedule(cur.enabledAlertCount > 0 || cur.enabledPositionMonitorCount > 0)
    }

    private fun persistAlerts(@Suppress("UNUSED_PARAMETER") snapshot: List<AlertRule>) {
        syncBackgroundSchedule()
        val store = alertStore ?: return
        viewModelScope.launch {
            initJob?.join()
            alertMutex.withLock {
                withContext(ioDispatcher) { store.saveAll(_state.value.alertRules) }
            }
        }
    }

    // ── 가상 보유('지금 샀다고 가정하기') 매일 추적 & 유지 점검 ──

    /**
     * 현재 보고 있는 Step 3 종목을 '지금 샀다고 가정'해 1탭으로 추적 목록에 등록한다.
     * 진입 당시 가격·목표%·보유기간·지표·과거 평균/최악 낙폭(MAE)·추세 상태를 스냅샷한다.
     */
    fun trackCurrentAsBought(
        horizonDays: Int? = null,
        customEntryPrice: Double? = null,
    ): TrackedPosition? {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return null
        val analysis = cur.analysis ?: return null
        val hist = cur.history ?: return null
        val targetH = horizonDays?.takeIf { d -> analysis.horizons.any { it.horizonDays == d } }
            ?: cur.diagnosticsHorizonDays?.takeIf { d -> analysis.horizons.any { it.horizonDays == d } }
            ?: analysis.horizons.last().horizonDays

        val entrySummary = ResultFormatters.formatTodaySummary(analysis.today, analysis.indicators)
        val created = PositionMonitor.createSnapshot(
            symbol = sym,
            analysis = analysis,
            diagnostics = cur.diagnostics,
            horizonDays = targetH,
            entrySummary = entrySummary,
            customEntryPrice = customEntryPrice,
            createdAtMillis = nowMillis(),
        )
        val eval = PositionMonitor.evaluate(created, hist.candles, ResultFormatters::formatTodaySummary)
        val ready = if (eval != null) {
            created.copy(
                lastCheckedDate = eval.asOf,
                lastStatus = eval.status,
                lastReturnPct = eval.returnPct,
                lastHeadline = eval.headline,
            )
        } else created

        userChangedPositions = true
        _state.update { s ->
            val nextList = (listOf(ready) + s.trackedPositions.filterNot { it.id == ready.id }).take(20)
            val nextEvals = if (eval != null) s.positionEvaluations + (ready.id to eval) else s.positionEvaluations
            s.copy(
                trackedPositions = nextList,
                positionEvaluations = nextEvals,
            )
        }
        persistPositions()
        return ready
    }

    /** 매수가·목표%·보유기간 수정(이미 보유 중인 실제 평단가로 맞추고 싶을 때). */
    fun updateTrackedPosition(
        id: String,
        entryPrice: Double,
        targetPct: Double,
        horizonDays: Int,
    ): Boolean {
        if (!entryPrice.isFinite() || entryPrice <= 0.0) return false
        if (!targetPct.isFinite() || targetPct !in Presets.MIN_TARGET_PCT..Presets.MAX_TARGET_PCT) return false
        if (horizonDays !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS) return false

        val cur = _state.value
        val existing = cur.trackedPositions.firstOrNull { it.id == id } ?: return false
        val updatedBase = existing.copy(
            entryPrice = entryPrice,
            targetPct = targetPct,
            horizonDays = horizonDays,
            lastNotifiedDate = null,
            lastNotifiedStatus = null,
        )
        val normKey = SymbolCatalog.normalizeSymbol(existing.symbol.symbol)
        val cachedCandles = readFreshMemoryCache(normKey)?.candles
            ?: screenerCandleCache[existing.symbol.symbol]
            ?: if (cur.selectedSymbol?.symbol.equals(existing.symbol.symbol, ignoreCase = true)) cur.history?.candles else null

        val eval = cachedCandles?.let {
            PositionMonitor.evaluate(updatedBase, it, ResultFormatters::formatTodaySummary)
        }
        val finalPos = if (eval != null) {
            updatedBase.copy(
                lastCheckedDate = eval.asOf,
                lastStatus = eval.status,
                lastReturnPct = eval.returnPct,
                lastHeadline = eval.headline,
            )
        } else updatedBase

        userChangedPositions = true
        _state.update { s ->
            val nextList = s.trackedPositions.map { if (it.id == id) finalPos else it }
            val nextEvals = if (eval != null) s.positionEvaluations + (id to eval) else s.positionEvaluations - id
            s.copy(
                trackedPositions = nextList,
                positionEvaluations = nextEvals,
            )
        }
        persistPositions()
        if (eval == null && _state.value.showPositionsSheet) {
            checkPositionsNow(forceRefresh = false)
        }
        return true
    }

    fun togglePositionDailyMonitor(id: String) {
        userChangedPositions = true
        _state.update { cur ->
            val next = cur.trackedPositions.map {
                if (it.id == id) it.copy(dailyMonitorEnabled = !it.dailyMonitorEnabled) else it
            }
            cur.copy(trackedPositions = next)
        }
        persistPositions()
    }

    fun removeTrackedPosition(id: String) {
        userChangedPositions = true
        removedPositionIds.add(id)
        _state.update { cur ->
            cur.copy(
                trackedPositions = cur.trackedPositions.filterNot { it.id == id },
                positionEvaluations = cur.positionEvaluations - id,
            )
        }
        persistPositions()
    }

    fun openPositionsSheet() {
        _state.update {
            it.copy(
                showPositionsSheet = true,
                showAlertsSheet = false,
                showScreenerSheet = false,
                showSettingsSheet = false,
                positionCheckStatus = null,
            )
        }
        val cur = _state.value
        val needsEval = cur.trackedPositions.any { it.id !in cur.positionEvaluations }
        if (cur.trackedPositions.isNotEmpty() && needsEval && !cur.checkingPositions) {
            checkPositionsNow(forceRefresh = false)
        }
    }

    fun closePositionsSheet() {
        _state.update { it.copy(showPositionsSheet = false, positionCheckStatus = null) }
    }

    fun openPositionSymbol(position: TrackedPosition) {
        closePositionsSheet()
        selectSymbol(position.symbol, openResultImmediately = true)
    }

    /** 등록된 가상 보유 포지션 전체를 최신 일봉으로 일괄 점검해 목표 도달·흐름 이탈·유지 체크를 갱신한다. */
    fun checkPositionsNow(
        forceRefresh: Boolean = true,
        onTriggered: (List<TriggeredPositionAlert>) -> Unit = {},
    ) {
        val snapshot = _state.value.trackedPositions
        if (snapshot.isEmpty()) {
            _state.update { it.copy(positionCheckStatus = "추적 중인 가상 보유 종목이 없어요.") }
            return
        }
        cancelTokenOffMain(positionCheckToken)
        positionCheckJob?.cancel()
        val token = CancelToken()
        positionCheckToken = token
        _state.update { it.copy(checkingPositions = true, positionCheckStatus = null) }

        positionCheckJob = viewModelScope.launch {
            try {
                initJob?.join()
                val currentList = _state.value.trackedPositions
                if (currentList.isEmpty()) {
                    _state.update { it.copy(checkingPositions = false) }
                    return@launch
                }

                val bySymbol = currentList.groupBy { SymbolCatalog.normalizeSymbol(it.symbol.symbol) }
                val fetchedByNorm = ConcurrentHashMap<String, FetchResult>()
                val failed = ArrayList<String>()

                val sem = Semaphore(4)
                coroutineScope {
                    bySymbol.keys.map { normSym ->
                        async(ioDispatcher) {
                            sem.withPermit {
                                if (token.isCancelled) return@withPermit
                                val cached = if (!forceRefresh) readFreshMemoryCache(normSym) else null
                                if (cached != null) {
                                    fetchedByNorm[normSym] = cached
                                    return@withPermit
                                }
                                val res = runCatching {
                                    repository.getHistory(normSym, forceRefresh = forceRefresh, cancelToken = token)
                                }.getOrNull()
                                if (res != null) {
                                    fetchedByNorm[normSym] = res
                                    if (!res.stale) {
                                        synchronized(memoryCache) {
                                            memoryCache[normSym] = MemoryCacheEntry(res, nowMillis())
                                        }
                                    }
                                } else {
                                    synchronized(failed) { failed.add(normSym) }
                                }
                            }
                        }
                    }.awaitAll()
                }
                if (token.isCancelled) return@launch

                val evaluated = withContext(computeDispatcher) {
                    val evals = LinkedHashMap<String, PositionEvaluation>()
                    val updatedById = HashMap<String, TrackedPosition>()
                    val triggered = ArrayList<TriggeredPositionAlert>()
                    for (pos in currentList) {
                        val normSym = SymbolCatalog.normalizeSymbol(pos.symbol.symbol)
                        val hist = fetchedByNorm[normSym] ?: continue
                        val eval = PositionMonitor.evaluate(
                            position = pos,
                            rawCandles = hist.candles,
                            summaryBuilder = ResultFormatters::formatTodaySummary,
                        ) ?: continue
                        evals[pos.id] = eval
                        val shouldNotify = PositionMonitor.shouldNotifyNow(pos, eval)
                        val upd = pos.copy(
                            lastCheckedDate = eval.asOf,
                            lastStatus = eval.status,
                            lastReturnPct = eval.returnPct,
                            lastHeadline = eval.headline,
                            lastNotifiedDate = if (shouldNotify) eval.asOf else pos.lastNotifiedDate,
                            lastNotifiedStatus = if (shouldNotify) eval.status else pos.lastNotifiedStatus,
                        )
                        updatedById[pos.id] = upd
                        if (shouldNotify) {
                            triggered.add(TriggeredPositionAlert(upd, eval))
                        }
                    }
                    Triple(evals, updatedById, triggered)
                }

                val (evalMap, updatedById, triggered) = evaluated
                val latestList = _state.value.trackedPositions.map { updatedById[it.id] ?: it }
                val targetHits = evalMap.values.count { it.status == PositionStatus.TARGET_REACHED }
                val flowBroken = evalMap.values.count { it.status == PositionStatus.FLOW_CHANGED }
                val watchCount = evalMap.values.count { it.status == PositionStatus.WATCH_CLOSELY }

                val msg = buildString {
                    when {
                        evalMap.isEmpty() -> append("네트워크를 확인해 주세요")
                        targetHits > 0 && flowBroken > 0 ->
                            append("점검 완료 · 🎯 목표 달성 ${targetHits}건 · 🚨 흐름 이탈 ${flowBroken}건")
                        targetHits > 0 ->
                            append("점검 완료 · 🎯 목표 달성 ${targetHits}건!")
                        flowBroken > 0 ->
                            append("점검 완료 · 🚨 흐름 이탈 ${flowBroken}건 확인 필요")
                        watchCount > 0 ->
                            append("점검 완료 · ⚠️ 주의 관찰 ${watchCount}건")
                        else ->
                            append("점검 완료 · ${evalMap.size}종목 모두 예상 흐름 유지 중")
                    }
                    if (failed.isNotEmpty()) append(" (${failed.size}개 종목 조회 실패)")
                }

                _state.update { cur ->
                    cur.copy(
                        checkingPositions = false,
                        trackedPositions = latestList,
                        positionEvaluations = cur.positionEvaluations + evalMap,
                        positionCheckStatus = msg,
                    )
                }
                persistPositions()
                if (triggered.isNotEmpty()) {
                    onTriggered(triggered)
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                _state.update { it.copy(checkingPositions = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checkingPositions = false,
                        positionCheckStatus = "점검 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    )
                }
            }
        }
    }

    private fun persistPositions() {
        syncBackgroundSchedule()
        val store = positionStore ?: return
        viewModelScope.launch {
            initJob?.join()
            positionMutex.withLock {
                withContext(ioDispatcher) { store.saveAll(_state.value.trackedPositions) }
            }
        }
    }

    // ── Gemini API 설정 · AI 종합 브리핑 · 유사 사업(코스피·나스닥) 피어 비교 ──

    fun openSettingsSheet() {
        _state.update {
            it.copy(
                showSettingsSheet = true,
                showAlertsSheet = false,
                showPositionsSheet = false,
                showScreenerSheet = false,
                geminiTestMessage = null,
                geminiTestSuccess = null,
            )
        }
    }

    fun closeSettingsSheet() {
        cancelTokenOffMain(geminiTestToken)
        geminiTestToken = null
        geminiTestJob?.cancel()
        geminiTestJob = null
        _state.update {
            it.copy(
                showSettingsSheet = false,
                testingGeminiKey = false,
                geminiTestMessage = null,
                geminiTestSuccess = null,
            )
        }
    }

    fun saveGeminiSettings(apiKey: String, model: String) {
        val clean = GeminiSettings(
            apiKey = apiKey.trim(),
            model = model.trim().ifBlank { com.js9609.buynowodds.data.GeminiModels.DEFAULT_MODEL },
        )
        userChangedGeminiSettings = true
        _state.update {
            it.copy(
                geminiSettings = clean,
                geminiTestMessage = if (clean.hasApiKey) "저장 완료 · 연결 테스트로 키를 확인해 보세요." else "API 키가 삭제되었어요.",
                geminiTestSuccess = if (clean.hasApiKey) true else null,
                aiOpinionError = null,
                peerComparisonError = null,
            )
        }
        persistGeminiSettings(clean)
    }

    fun clearGeminiApiKey() {
        val curModel = _state.value.geminiSettings.model
        saveGeminiSettings(apiKey = "", model = curModel)
    }

    fun fetchAvailableGeminiModels(apiKey: String = _state.value.geminiSettings.apiKey) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            _state.update {
                it.copy(
                    loadingGeminiModels = false,
                    geminiTestMessage = "먼저 Gemini API 키를 입력해 주세요.",
                    geminiTestSuccess = false,
                )
            }
            return
        }
        cancelTokenOffMain(geminiTestToken)
        geminiTestJob?.cancel()
        val token = CancelToken()
        geminiTestToken = token
        _state.update { it.copy(loadingGeminiModels = true) }
        geminiTestJob = viewModelScope.launch {
            try {
                val models = withContext(ioDispatcher) {
                    geminiClient.listAvailableModels(apiKey = cleanKey, cancelToken = token)
                }
                if (token.isCancelled) return@launch
                _state.update { cur ->
                    val msg = if (models.isNotEmpty()) {
                        "내 키로 사용 가능한 모델 ${models.size}개를 불러왔어요."
                    } else {
                        "호출 가능한 텍스트 모델을 찾지 못했어요. API 키 권한을 확인해 주세요."
                    }
                    cur.copy(
                        loadingGeminiModels = false,
                        availableGeminiModels = models,
                        geminiTestMessage = msg,
                        geminiTestSuccess = models.isNotEmpty(),
                    )
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                _state.update { it.copy(loadingGeminiModels = false) }
            } catch (e: GeminiException) {
                _state.update {
                    it.copy(
                        loadingGeminiModels = false,
                        geminiTestMessage = e.message,
                        geminiTestSuccess = false,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loadingGeminiModels = false,
                        geminiTestMessage = "모델 목록 조회 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                        geminiTestSuccess = false,
                    )
                }
            }
        }
    }

    fun testGeminiConnection(apiKey: String, model: String) {
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim().ifBlank { com.js9609.buynowodds.data.GeminiModels.DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            _state.update {
                it.copy(
                    testingGeminiKey = false,
                    geminiTestMessage = "먼저 Gemini API 키를 입력해 주세요.",
                    geminiTestSuccess = false,
                )
            }
            return
        }
        cancelTokenOffMain(geminiTestToken)
        geminiTestJob?.cancel()
        val token = CancelToken()
        geminiTestToken = token
        _state.update { it.copy(testingGeminiKey = true, geminiTestMessage = null, geminiTestSuccess = null) }
        geminiTestJob = viewModelScope.launch {
            try {
                val res = withContext(ioDispatcher) {
                    geminiClient.testConnectionWithDiscovery(
                        apiKey = cleanKey,
                        preferredModel = cleanModel,
                        cancelToken = token,
                    )
                }
                if (token.isCancelled) return@launch
                // 연결 테스트 성공 시(404 자동 폴백 포함) 실제 동작한 키·모델을 자동 저장한다.
                val clean = GeminiSettings(apiKey = cleanKey, model = res.resolvedModel)
                userChangedGeminiSettings = true
                _state.update { cur ->
                    cur.copy(
                        geminiSettings = clean,
                        testingGeminiKey = false,
                        availableGeminiModels = res.availableModels.ifEmpty { cur.availableGeminiModels },
                        geminiTestMessage = res.message,
                        geminiTestSuccess = true,
                        aiOpinionError = null,
                        peerComparisonError = null,
                    )
                }
                persistGeminiSettings(clean)
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                _state.update { it.copy(testingGeminiKey = false) }
            } catch (e: GeminiException) {
                _state.update {
                    it.copy(
                        testingGeminiKey = false,
                        geminiTestMessage = e.message,
                        geminiTestSuccess = false,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        testingGeminiKey = false,
                        geminiTestMessage = "연결 확인 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                        geminiTestSuccess = false,
                    )
                }
            }
        }
    }

    /**
     * 현재 종목의 모든 계산 지표(확률·손익비·MAE·52주·RS·ETF·적합도·대가 합의)를
     * Gemini에 전달해 한국어 종합 브리핑을 생성한다. 동일 종목/기준일/조건은 세션 캐시 재사용.
     */
    fun requestAiOpinion(forceRefresh: Boolean = false) {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        val analysis = cur.analysis ?: return
        if (!cur.geminiSettings.hasApiKey) {
            openSettingsSheet()
            return
        }

        val model = cur.geminiSettings.model
        val apiKey = cur.geminiSettings.apiKey
        val cacheKeyPrefix = buildString {
            append(SymbolCatalog.normalizeSymbol(sym.symbol))
            append('|').append(analysis.asOf)
            append('|').append(analysis.months)
            append('|').append(formatCleanDouble(analysis.targetPct))
            append('|').append(analysis.horizons.joinToString(",") { it.horizonDays.toString() })
            append('|').append(IndicatorType.ordered(analysis.indicators).joinToString(",") { it.name })
            append('|')
        }
        val cacheKey = cacheKeyPrefix + model
        if (!forceRefresh) {
            aiOpinionCache[cacheKey]?.let { cached ->
                _state.update { it.copy(aiOpinion = cached, aiOpinionError = null, loadingAiOpinion = false) }
                return
            }
        }

        cancelTokenOffMain(aiOpinionToken)
        aiOpinionJob?.cancel()
        val seq = ++aiOpinionSeq
        val token = CancelToken()
        aiOpinionToken = token
        _state.update { it.copy(loadingAiOpinion = true, aiOpinionError = null) }

        val prompt = AiAdvisor.buildOpinionPrompt(
            symbol = sym,
            analysis = analysis,
            diagnostics = cur.diagnostics,
            fitness = cur.fitnessReport,
            etfBenchmarks = cur.etfBenchmarks,
            optimization = cur.optimizationReport,
        )

        aiOpinionJob = viewModelScope.launch {
            try {
                val opinion = withContext(ioDispatcher) {
                    geminiClient.generateStockOpinion(
                        apiKey = apiKey,
                        model = model,
                        symbol = sym.symbol,
                        asOf = analysis.asOf,
                        prompt = prompt,
                        cancelToken = token,
                    )
                }
                if (seq != aiOpinionSeq) return@launch
                aiOpinionCache[cacheKeyPrefix + opinion.model] = opinion
                val switched = opinion.model != model
                if (switched) {
                    val updatedSettings = GeminiSettings(apiKey = apiKey, model = opinion.model)
                    userChangedGeminiSettings = true
                    _state.update {
                        it.copy(
                            geminiSettings = updatedSettings,
                            loadingAiOpinion = false,
                            aiOpinion = opinion,
                            aiOpinionError = null,
                        )
                    }
                    persistGeminiSettings(updatedSettings)
                } else {
                    _state.update {
                        it.copy(
                            loadingAiOpinion = false,
                            aiOpinion = opinion,
                            aiOpinionError = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                if (seq == aiOpinionSeq) _state.update { it.copy(loadingAiOpinion = false) }
            } catch (e: GeminiException) {
                if (seq != aiOpinionSeq) return@launch
                _state.update { it.copy(loadingAiOpinion = false, aiOpinionError = e.message) }
            } catch (e: Exception) {
                if (seq != aiOpinionSeq) return@launch
                _state.update {
                    it.copy(
                        loadingAiOpinion = false,
                        aiOpinionError = "AI 종합 브리핑 생성 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    )
                }
            }
        }
    }

    /**
     * Gemini가 현재 종목과 유사한 사업을 영위하는 코스피·나스닥 피어 후보를 고르고,
     * 앱이 실존 티커 검증 + 일봉 조회 후 동일 목표·보유기간·지표로 직접 확률 비교표를 만든다.
     */
    fun requestPeerComparison(forceRefresh: Boolean = false) {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        val hist = cur.history ?: return
        if (!cur.geminiSettings.hasApiKey) {
            openSettingsSheet()
            return
        }

        val model = cur.geminiSettings.model
        val apiKey = cur.geminiSettings.apiKey
        val normSym = SymbolCatalog.normalizeSymbol(sym.symbol)
        val peerCacheKey = "$normSym|$model"
        val horizonDays = cur.diagnosticsHorizonDays?.takeIf { it in cur.selectedHorizons }
            ?: cur.selectedHorizons.lastOrNull()
            ?: Analyzer.MONTH

        if (!forceRefresh) {
            val cached = aiPeerCache[peerCacheKey]
            if (cached != null && cached.verifiedPeers.all { screenerCandleCache.containsKey(it.second.symbol) }) {
                recomputePeerComparisonFromCache(sym, hist, cached, horizonDays)
                return
            }
        }

        cancelTokenOffMain(peerToken)
        peerJob?.cancel()
        val seq = ++peerSeq
        val token = CancelToken()
        peerToken = token
        _state.update {
            it.copy(
                loadingPeerComparison = true,
                peerProgressText = "Gemini가 ${sym.name}의 동종 업계(코스피·나스닥) 종목을 찾는 중...",
                peerComparisonError = null,
            )
        }

        peerJob = viewModelScope.launch {
            try {
                val (usedModel, suggestion) = withContext(ioDispatcher) {
                    geminiClient.suggestSimilarPeers(
                        apiKey = apiKey,
                        model = model,
                        symbol = sym,
                        cancelToken = token,
                    )
                }
                if (seq != peerSeq) return@launch
                if (usedModel != model) {
                    val updatedSettings = GeminiSettings(apiKey = apiKey, model = usedModel)
                    userChangedGeminiSettings = true
                    _state.update { it.copy(geminiSettings = updatedSettings) }
                    persistGeminiSettings(updatedSettings)
                }
                if (suggestion.peers.isEmpty()) {
                    _state.update {
                        it.copy(
                            loadingPeerComparison = false,
                            peerProgressText = "",
                            peerComparisonError = "유사 사업 종목 후보를 찾지 못했어요. 다시 시도해 주세요.",
                        )
                    }
                    return@launch
                }

                _state.update {
                    it.copy(peerProgressText = "유사 종목 ${suggestion.peers.size}개 시세 검증 및 동일 조건 분석 중...")
                }

                val verified = ArrayList<Pair<AiPeerCandidate, Pair<SymbolItem, List<Candle>>>>()
                val failed = ArrayList<String>()
                val sem = Semaphore(4)

                val resolved = coroutineScope {
                    suggestion.peers.map { cand ->
                        async(ioDispatcher) {
                            sem.withPermit {
                                if (token.isCancelled || seq != peerSeq) return@withPermit null
                                resolveAndFetchPeer(cand, token)
                            }
                        }
                    }.awaitAll()
                }
                if (seq != peerSeq) return@launch

                for (idx in suggestion.peers.indices) {
                    val cand = suggestion.peers[idx]
                    val pair = resolved[idx]
                    if (pair != null) {
                        verified.add(cand to pair)
                    } else {
                        failed.add("${cand.name}(${cand.ticker})")
                    }
                }

                val cachedSet = CachedPeerSet(
                    suggestion = suggestion,
                    verifiedPeers = verified.map { it.first to it.second.first },
                    failedPeers = failed,
                    model = usedModel,
                )
                aiPeerCache["$normSym|$usedModel"] = cachedSet

                val latest = _state.value
                val latestH = latest.diagnosticsHorizonDays?.takeIf { it in latest.selectedHorizons }
                    ?: latest.selectedHorizons.lastOrNull()
                    ?: horizonDays
                val report = withContext(computeDispatcher) {
                    AiAdvisor.rankPeers(
                        targetSymbol = sym,
                        targetCandles = hist.candles,
                        businessSummary = suggestion.businessSummary,
                        model = usedModel,
                        verifiedPeers = verified,
                        failedPeers = failed,
                        months = latest.months,
                        horizonDays = latestH,
                        targetPct = latest.targetPct,
                        indicators = latest.selectedIndicators,
                        summaryBuilder = ResultFormatters::formatTodaySummary,
                    )
                }
                if (seq != peerSeq) return@launch
                _state.update {
                    it.copy(
                        loadingPeerComparison = false,
                        peerProgressText = "",
                        peerComparison = report,
                        peerComparisonError = null,
                    )
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                if (seq == peerSeq) _state.update { it.copy(loadingPeerComparison = false, peerProgressText = "") }
            } catch (e: GeminiException) {
                if (seq != peerSeq) return@launch
                _state.update {
                    it.copy(
                        loadingPeerComparison = false,
                        peerProgressText = "",
                        peerComparisonError = e.message,
                    )
                }
            } catch (e: Exception) {
                if (seq != peerSeq) return@launch
                _state.update {
                    it.copy(
                        loadingPeerComparison = false,
                        peerProgressText = "",
                        peerComparisonError = "유사 종목 비교 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    )
                }
            }
        }
    }

    /** 피어 비교표에서 종목을 탭하면 이미 불러온 시세를 물려받아 0ms로 해당 종목 상세 분석을 연다. */
    fun selectPeerSymbol(item: SymbolItem) {
        val normKey = SymbolCatalog.normalizeSymbol(item.symbol)
        screenerFetchResultCache[item.symbol]?.let { cachedFetch ->
            if (!cachedFetch.stale) {
                synchronized(memoryCache) {
                    memoryCache[normKey] = MemoryCacheEntry(cachedFetch, nowMillis())
                }
            }
        }
        selectSymbol(item, openResultImmediately = true)
    }

    private fun resolveAndFetchPeer(
        cand: AiPeerCandidate,
        token: CancelToken,
    ): Pair<SymbolItem, List<Candle>>? {
        val tryTickers = ArrayList<String>(3)
        val norm = SymbolCatalog.normalizeSymbol(cand.ticker)
        tryTickers.add(norm)
        if (cand.market == Market.KR) {
            if (norm.endsWith(".KS")) tryTickers.add(norm.removeSuffix(".KS") + ".KQ")
            else if (norm.endsWith(".KQ")) tryTickers.add(norm.removeSuffix(".KQ") + ".KS")
        }

        for (t in tryTickers.distinct()) {
            if (token.isCancelled) return null
            screenerCandleCache[t]?.let { cached ->
                val symItem = SymbolItem(t, cand.name, cand.market)
                return symItem to cached
            }
            val fetched = runCatching {
                repository.getHistory(t, forceRefresh = false, cancelToken = token)
            }.getOrNull()
            if (fetched != null && fetched.candles.size >= 40) {
                screenerCandleCache[t] = fetched.candles
                if (!fetched.stale) screenerFetchResultCache[t] = fetched
                return SymbolItem(t, cand.name, cand.market) to fetched.candles
            }
        }

        // 티커 직접 조회 실패 시 종목명 검색으로 실제 상장 티커 보정(할루시네이션 티커 방어)
        if (token.isCancelled) return null
        val searched = runCatching { repository.searchSymbols(cand.name, token) }.getOrNull().orEmpty()
        val bestMatch = searched.firstOrNull { it.market == cand.market } ?: searched.firstOrNull()
        if (bestMatch != null) {
            val fetched = runCatching {
                repository.getHistory(bestMatch.symbol, forceRefresh = false, cancelToken = token)
            }.getOrNull()
            if (fetched != null && fetched.candles.size >= 40) {
                screenerCandleCache[bestMatch.symbol] = fetched.candles
                if (!fetched.stale) screenerFetchResultCache[bestMatch.symbol] = fetched
                return bestMatch to fetched.candles
            }
        }
        return null
    }

    private fun recomputePeerComparisonFromCache(
        sym: SymbolItem,
        hist: FetchResult,
        cached: CachedPeerSet,
        horizonDays: Int,
    ) {
        val cur = _state.value
        val verifiedWithCandles = cached.verifiedPeers.mapNotNull { (cand, peerSym) ->
            val candles = screenerCandleCache[peerSym.symbol] ?: return@mapNotNull null
            cand to (peerSym to candles)
        }
        val report = AiAdvisor.rankPeers(
            targetSymbol = sym,
            targetCandles = hist.candles,
            businessSummary = cached.suggestion.businessSummary,
            model = cached.model,
            verifiedPeers = verifiedWithCandles,
            failedPeers = cached.failedPeers,
            months = cur.months,
            horizonDays = horizonDays,
            targetPct = cur.targetPct,
            indicators = cur.selectedIndicators,
            summaryBuilder = ResultFormatters::formatTodaySummary,
        )
        _state.update {
            it.copy(
                loadingPeerComparison = false,
                peerProgressText = "",
                peerComparison = report,
                peerComparisonError = null,
            )
        }
    }

    private fun persistGeminiSettings(settings: GeminiSettings) {
        val store = geminiSettingsStore ?: return
        viewModelScope.launch {
            initJob?.join()
            geminiMutex.withLock {
                withContext(ioDispatcher) { store.save(settings) }
            }
        }
    }

    private fun readFreshMemoryCache(normKey: String): FetchResult? = synchronized(memoryCache) {
        val entry = memoryCache[normKey] ?: return@synchronized null
        val age = nowMillis() - entry.cachedAtMillis
        if (age in 0..memoryCacheTtlMillis) {
            entry.result
        } else {
            memoryCache.remove(normKey)
            null
        }
    }

    private fun loadHistory(symbol: String, forceRefresh: Boolean) {
        cancelTokenOffMain(fetchToken)
        fetchJob?.cancel()
        optimizeJob?.cancel()
        val seq = ++fetchSeq
        ++optimizeSeq
        val token = CancelToken()
        fetchToken = token
        val normKey = SymbolCatalog.normalizeSymbol(symbol)
        _state.update {
            it.copy(
                loadingHistory = true,
                errorMessage = null,
                errorKind = null,
                optimizationReport = null,
                fitnessReport = null,
            )
        }
        fetchJob = viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    repository.getHistory(symbol, forceRefresh = forceRefresh, cancelToken = token)
                }
                if (seq != fetchSeq) return@launch
                synchronized(memoryCache) {
                    if (result.stale) {
                        memoryCache.remove(normKey)
                    } else {
                        memoryCache[normKey] = MemoryCacheEntry(result, nowMillis())
                    }
                }
                _state.update { it.copy(loadingHistory = false, history = result) }
                if (_state.value.step == Step.RESULT) {
                    recomputeFromHistory(result)
                }
            } catch (e: CancellationException) {
                cancelTokenOffMain(token)
                throw e
            } catch (_: RequestCancelledException) {
                // 최신 요청으로 대체됨
            } catch (e: DataFetchException) {
                if (seq != fetchSeq) return@launch
                _state.update {
                    it.copy(
                        loadingHistory = false,
                        history = null,
                        analysis = null,
                        fitnessReport = null,
                        optimizationReport = null,
                        errorMessage = e.message,
                        errorKind = ErrorKind.NETWORK,
                    )
                }
            } catch (e: Exception) {
                if (seq != fetchSeq) return@launch
                _state.update {
                    it.copy(
                        loadingHistory = false,
                        history = null,
                        analysis = null,
                        fitnessReport = null,
                        optimizationReport = null,
                        errorMessage = "데이터 처리 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                        errorKind = ErrorKind.NETWORK,
                    )
                }
            }
        }
    }

    private fun recomputeFromHistory(overrideHistory: FetchResult? = null) {
        val cur = _state.value
        val hist = overrideHistory ?: cur.history ?: return
        val sym = cur.selectedSymbol
        val benchInfo = sym?.let { com.js9609.buynowodds.domain.Diagnostics.benchmarkFor(it.symbol, it.market) }
        val cachedBench = benchInfo?.let { readFreshMemoryCache(it.first) }
        val diagnostics = runCatching {
            com.js9609.buynowodds.domain.Diagnostics.analyzeStock(
                rawCandles = hist.candles,
                benchmarkCandles = cachedBench?.candles,
                benchmarkSymbol = benchInfo?.first,
                benchmarkName = benchInfo?.second,
            )
        }.getOrNull()

        val diagH = cur.diagnosticsHorizonDays?.takeIf { d -> d in cur.selectedHorizons }
            ?: cur.selectedHorizons.lastOrNull()
            ?: Analyzer.MONTH
        val existingFit = cur.fitnessReport
        val canReuseFitness = overrideHistory == null &&
            existingFit != null &&
            existingFit.months == cur.months &&
            existingFit.horizonDays == diagH &&
            abs(existingFit.targetPct - cur.targetPct) < 1e-6
        val fitnessReport = if (canReuseFitness) {
            existingFit
        } else {
            runCatching {
                IndicatorFitness.evaluate(
                    rawCandles = hist.candles,
                    months = cur.months,
                    horizonDays = diagH,
                    targetPct = cur.targetPct,
                )
            }.getOrNull()
        }

        // 현재 보고 있는 종목이 가상 보유 추적 중이면 최신 일봉으로 유지 점검 상태를 즉시 갱신(추가 네트워크 0회)
        val matchingPositions = if (sym != null) {
            cur.trackedPositions.filter { it.symbol.symbol.equals(sym.symbol, ignoreCase = true) }
        } else emptyList()
        val livePosEvals = if (matchingPositions.isNotEmpty()) {
            val map = LinkedHashMap<String, PositionEvaluation>(matchingPositions.size)
            for (pos in matchingPositions) {
                runCatching {
                    PositionMonitor.evaluate(pos, hist.candles, ResultFormatters::formatTodaySummary)
                }.getOrNull()?.let { map[pos.id] = it }
            }
            map
        } else emptyMap()

        try {
            val analysis = Analyzer.analyze(
                rawCandles = hist.candles,
                months = cur.months,
                targetPct = cur.targetPct,
                horizonDays = cur.selectedHorizons,
                indicators = cur.selectedIndicators,
            )
            _state.update { s ->
                val nextPositions = if (livePosEvals.isEmpty()) s.trackedPositions else s.trackedPositions.map { pos ->
                    val ev = livePosEvals[pos.id]
                    if (ev != null) {
                        pos.copy(
                            lastCheckedDate = ev.asOf,
                            lastStatus = ev.status,
                            lastReturnPct = ev.returnPct,
                            lastHeadline = ev.headline,
                        )
                    } else pos
                }
                s.copy(
                    analysis = analysis,
                    diagnostics = diagnostics,
                    fitnessReport = fitnessReport,
                    diagnosticsHorizonDays = diagH,
                    trackedPositions = nextPositions,
                    positionEvaluations = if (livePosEvals.isEmpty()) s.positionEvaluations else s.positionEvaluations + livePosEvals,
                    errorMessage = null,
                    errorKind = null,
                )
            }
        } catch (e: InsufficientDataException) {
            val kind = when {
                e.missingVolume -> ErrorKind.MISSING_VOLUME
                e.emptyWindow -> ErrorKind.EMPTY_WINDOW
                else -> ErrorKind.INSUFFICIENT_HISTORY
            }
            _state.update { s ->
                s.copy(
                    analysis = null,
                    diagnostics = diagnostics,
                    fitnessReport = fitnessReport,
                    diagnosticsHorizonDays = diagH,
                    positionEvaluations = if (livePosEvals.isEmpty()) s.positionEvaluations else s.positionEvaluations + livePosEvals,
                    errorMessage = e.message,
                    errorKind = kind,
                )
            }
        } catch (e: Exception) {
            _state.update { s ->
                s.copy(
                    analysis = null,
                    diagnostics = diagnostics,
                    fitnessReport = fitnessReport,
                    diagnosticsHorizonDays = diagH,
                    positionEvaluations = if (livePosEvals.isEmpty()) s.positionEvaluations else s.positionEvaluations + livePosEvals,
                    errorMessage = "분석 계산 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    errorKind = ErrorKind.NETWORK,
                )
            }
        }
        if (livePosEvals.isNotEmpty()) {
            persistPositions()
        }
        // 기간·목표·보유기간·지표 변경 시 AI 브리핑 캐시 동기화 및 이미 열려있는 유사 피어 비교표 0ms 재계산
        val latestState = _state.value
        if (sym != null && latestState.analysis != null) {
            val a = latestState.analysis
            val model = latestState.geminiSettings.model
            val opinionKey = buildString {
                append(SymbolCatalog.normalizeSymbol(sym.symbol))
                append('|').append(a.asOf)
                append('|').append(a.months)
                append('|').append(formatCleanDouble(a.targetPct))
                append('|').append(a.horizons.joinToString(",") { it.horizonDays.toString() })
                append('|').append(IndicatorType.ordered(a.indicators).joinToString(",") { it.name })
                append('|').append(model)
            }
            val cachedOpinion = aiOpinionCache[opinionKey]
            if (cachedOpinion != latestState.aiOpinion) {
                _state.update { it.copy(aiOpinion = cachedOpinion) }
            }
            if (latestState.peerComparison != null && !latestState.loadingPeerComparison) {
                val peerKey = "${SymbolCatalog.normalizeSymbol(sym.symbol)}|$model"
                val cachedPeers = aiPeerCache[peerKey]
                if (cachedPeers != null) {
                    recomputePeerComparisonFromCache(sym, hist, cachedPeers, diagH)
                }
            }
        }
        if (_state.value.step == Step.RESULT && _state.value.resultTab == ResultTab.DIAGNOSTICS) {
            ensureBenchmarkLoaded(hist)
            ensureEtfBenchmarksForDiagnostics()
        }
        // 최적 조건 탭이 열려 있으면 기간/목표/보유기간 변경 시 즉시 재탐색
        if (_state.value.step == Step.RESULT && _state.value.resultTab == ResultTab.OPTIMIZER) {
            val optH = if (_state.value.optimizerHorizonDays in _state.value.selectedHorizons) {
                _state.value.optimizerHorizonDays
            } else {
                _state.value.selectedHorizons.lastOrNull() ?: Analyzer.MONTH
            }
            if (optH != _state.value.optimizerHorizonDays) {
                _state.update { it.copy(optimizerHorizonDays = optH) }
            }
            runOptimization(hist)
        } else {
            _state.update { it.copy(optimizationReport = null) }
        }
    }

    private fun persistPrefs() {
        val store = prefsStore ?: return
        viewModelScope.launch {
            initJob?.join()
            prefsMutex.withLock {
                val cur = _state.value
                val snapshot = UserPrefs(
                    months = cur.months,
                    targetPct = cur.targetPct,
                    horizons = cur.selectedHorizons,
                    indicators = cur.selectedIndicators,
                    favorites = cur.favoriteSymbols,
                )
                withContext(ioDispatcher) { store.save(snapshot) }
            }
        }
    }

    private fun filterByMarket(list: List<SymbolItem>, market: Market?): List<SymbolItem> =
        if (market == null) list else list.filter { it.market == market }

    private fun formatCleanDouble(v: Double): String {
        val clean = if (abs(v) < 1e-12) 0.0 else v
        return BigDecimal.valueOf(clean).stripTrailingZeros().toPlainString()
    }

    class Factory(
        private val repository: PriceRepository,
        private val recentStore: RecentSymbolsStore,
        private val prefsStore: UserPrefsStore,
        private val alertStore: AlertStore? = null,
        private val positionStore: PositionStore? = null,
        private val geminiSettingsStore: GeminiSettingsStore? = null,
        private val alertScheduler: AlertScheduleBridge? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MainViewModel(
                repository = repository,
                recentStore = recentStore,
                prefsStore = prefsStore,
                alertStore = alertStore,
                alertScheduler = alertScheduler,
                positionStore = positionStore,
                geminiSettingsStore = geminiSettingsStore,
            ) as T
        }
    }
}
