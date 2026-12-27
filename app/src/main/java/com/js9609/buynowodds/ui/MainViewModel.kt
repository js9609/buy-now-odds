package com.js9609.buynowodds.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.js9609.buynowodds.data.CancelToken
import com.js9609.buynowodds.data.DataFetchException
import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.RecentSymbolsStore
import com.js9609.buynowodds.data.RequestCancelledException
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.data.UserPrefs
import com.js9609.buynowodds.data.UserPrefsStore
import com.js9609.buynowodds.domain.Analyzer
import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.InsufficientDataException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.math.abs

class MainViewModel(
    private val repository: PriceRepository,
    private val recentStore: RecentSymbolsStore? = null,
    private val prefsStore: UserPrefsStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val searchDebounceMs: Long = 300L,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val memoryCacheTtlMillis: Long = 6L * 60 * 60 * 1000,
) : ViewModel() {

    private data class MemoryCacheEntry(val result: FetchResult, val cachedAtMillis: Long)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // 세션 내 종목 재방문 시 0ms 즉시 전환을 위한 TTL 기반 메모리 LRU 캐시(최대 8종목, stale 제외)
    private val memoryCache = object : LinkedHashMap<String, MemoryCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemoryCacheEntry>?): Boolean =
            size > 8
    }

    private val prefsMutex = Mutex()
    private val recentMutex = Mutex()

    private var initJob: Job? = null
    private var searchJob: Job? = null
    private var searchToken: CancelToken? = null
    private var fetchJob: Job? = null
    private var fetchToken: CancelToken? = null
    private var fetchSeq = 0L
    private var recentSeq = 0L

    private var userChangedMonths = false
    private var userChangedTarget = false
    private var userChangedHorizons = false
    private var userChangedIndicators = false
    private var userChangedFavorites = false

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
        super.onCleared()
    }

    init {
        if (recentStore != null || prefsStore != null) {
            initJob = viewModelScope.launch {
                val loadedRecent = recentStore?.let { withContext(ioDispatcher) { it.load() } }
                val loadedPrefs = prefsStore?.let { withContext(ioDispatcher) { it.load() } }
                var configApplied = false
                _state.update { cur ->
                    var next = cur
                    if (loadedRecent != null && recentSeq == 0L && cur.recentSymbols.isEmpty()) {
                        next = next.copy(recentSymbols = loadedRecent)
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
                                next = next.copy(selectedHorizons = validHorizons)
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
                        next = next.copy(analysis = null)
                    }
                    next
                }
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
        ++fetchSeq

        val normKey = SymbolCatalog.normalizeSymbol(item.symbol)
        val memCached = readFreshMemoryCache(normKey)
        val targetStep = if (openResultImmediately) Step.RESULT else Step.CONFIG

        val seqForRecent = ++recentSeq
        _state.update { cur ->
            val updatedRecent = (listOf(item) + cur.recentSymbols.filterNot {
                it.symbol.equals(item.symbol, ignoreCase = true)
            }).take(8)
            val freshCatalog = SymbolCatalog.popular
            cur.copy(
                step = targetStep,
                enteredResultDirectly = openResultImmediately,
                query = "",
                searching = false,
                rawSearchResults = freshCatalog,
                searchResults = filterByMarket(freshCatalog, cur.selectedMarket),
                selectedSymbol = item,
                recentSymbols = updatedRecent,
                loadingHistory = false,
                history = memCached,
                analysis = null,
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
        memoryCache.remove(SymbolCatalog.normalizeSymbol(sym.symbol))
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

    /** 시스템 뒤로가기 처리. 즐겨찾기 1탭으로 바로 결과에 왔으면 Step 1로 복귀한다. */
    fun navigateBack(): Boolean = when (_state.value.step) {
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

    private fun readFreshMemoryCache(normKey: String): FetchResult? {
        val entry = memoryCache[normKey] ?: return null
        val age = nowMillis() - entry.cachedAtMillis
        return if (age in 0..memoryCacheTtlMillis) {
            entry.result
        } else {
            memoryCache.remove(normKey)
            null
        }
    }

    private fun loadHistory(symbol: String, forceRefresh: Boolean) {
        cancelTokenOffMain(fetchToken)
        fetchJob?.cancel()
        val seq = ++fetchSeq
        val token = CancelToken()
        fetchToken = token
        val normKey = SymbolCatalog.normalizeSymbol(symbol)
        _state.update { it.copy(loadingHistory = true, errorMessage = null, errorKind = null) }
        fetchJob = viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    repository.getHistory(symbol, forceRefresh = forceRefresh, cancelToken = token)
                }
                if (seq != fetchSeq) return@launch
                if (result.stale) {
                    memoryCache.remove(normKey)
                } else {
                    memoryCache[normKey] = MemoryCacheEntry(result, nowMillis())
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
        try {
            val analysis = Analyzer.analyze(
                rawCandles = hist.candles,
                months = cur.months,
                targetPct = cur.targetPct,
                horizonDays = cur.selectedHorizons,
                indicators = cur.selectedIndicators,
            )
            _state.update { it.copy(analysis = analysis, errorMessage = null, errorKind = null) }
        } catch (e: InsufficientDataException) {
            val kind = when {
                e.missingVolume -> ErrorKind.MISSING_VOLUME
                e.emptyWindow -> ErrorKind.EMPTY_WINDOW
                else -> ErrorKind.INSUFFICIENT_HISTORY
            }
            _state.update { it.copy(analysis = null, errorMessage = e.message, errorKind = kind) }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    analysis = null,
                    errorMessage = "분석 계산 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    errorKind = ErrorKind.NETWORK,
                )
            }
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
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MainViewModel(repository, recentStore, prefsStore) as T
        }
    }
}
