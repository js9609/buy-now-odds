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
import com.js9609.buynowodds.domain.Analyzer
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
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

class MainViewModel(
    private val repository: PriceRepository,
    private val recentStore: RecentSymbolsStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val searchDebounceMs: Long = 300L,
) : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var searchToken: CancelToken? = null
    private var fetchJob: Job? = null
    private var fetchToken: CancelToken? = null
    private var fetchSeq = 0L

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
        if (recentStore != null) {
            viewModelScope.launch {
                val loaded = withContext(ioDispatcher) { recentStore.load() }
                _state.update { cur ->
                    if (cur.recentSymbols.isEmpty()) cur.copy(recentSymbols = loaded) else cur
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

    /** Step 1 → Step 2: 종목 선택 즉시 백그라운드에서 과거 일봉을 미리 불러온다. */
    fun selectSymbol(item: SymbolItem) {
        val sameSymbol = _state.value.selectedSymbol?.symbol.equals(item.symbol, ignoreCase = true)
        _state.update { cur ->
            val updatedRecent = (listOf(item) + cur.recentSymbols.filterNot {
                it.symbol.equals(item.symbol, ignoreCase = true)
            }).take(8)
            cur.copy(
                step = Step.CONFIG,
                selectedSymbol = item,
                recentSymbols = updatedRecent,
                history = if (sameSymbol) cur.history else null,
                analysis = null,
                errorMessage = null,
            )
        }
        if (recentStore != null) {
            viewModelScope.launch {
                val persisted = withContext(ioDispatcher) { recentStore.record(item) }
                _state.update { it.copy(recentSymbols = persisted) }
            }
        }
        if (!sameSymbol || _state.value.history == null) {
            loadHistory(item.symbol, forceRefresh = false)
        }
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
        // 검색 결과가 있으면 첫 번째 매칭 종목을 우선 선택(한글명 검색 오류 방지)
        cur.searchResults.firstOrNull()?.let {
            selectSymbol(it)
            return
        }
        if (SymbolCatalog.isTickerLike(trimmed)) {
            selectRawTicker(trimmed)
        }
    }

    fun selectMonths(months: Int) {
        _state.update { cur ->
            cur.copy(
                months = months,
                analysis = if (cur.step == Step.RESULT) cur.analysis else null,
            )
        }
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
    }

    fun selectTargetPreset(targetPct: Double) {
        _state.update { cur ->
            cur.copy(
                targetPct = targetPct,
                lastPresetTargetPct = targetPct,
                customTargetInput = "",
                customTargetError = null,
                analysis = if (cur.step == Step.RESULT) cur.analysis else null,
            )
        }
        if (_state.value.step == Step.RESULT) {
            recomputeFromHistory()
        }
    }

    fun onCustomTargetChange(text: String) {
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
            if (_state.value.step == Step.RESULT) {
                recomputeFromHistory()
            }
            return
        }
        if (trimmed == "-" || trimmed == "+" || trimmed == "." || trimmed == "-." || trimmed == "+.") {
            _state.update {
                it.copy(customTargetInput = text, customTargetError = "숫자를 마저 입력해 주세요")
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
                _state.update { cur ->
                    cur.copy(
                        customTargetInput = text,
                        targetPct = parsed,
                        customTargetError = null,
                        analysis = if (cur.step == Step.RESULT) cur.analysis else null,
                    )
                }
                if (_state.value.step == Step.RESULT) {
                    recomputeFromHistory()
                }
            }
        }
    }

    /** Step 3에서 직접 입력창을 닫을 때 미완료/오류 문자열이 남아 CTA를 막지 않도록 정리한다. */
    fun dismissCustomTargetError() {
        _state.update { cur ->
            if (cur.customTargetError == null) return@update cur
            val matchesPreset = Presets.targets.any { abs(it - cur.targetPct) < 1e-6 }
            val cleanInput = if (matchesPreset) "" else String.format(Locale.US, "%.1f", cur.targetPct)
                .removeSuffix(".0")
            cur.copy(customTargetInput = cleanInput, customTargetError = null)
        }
    }

    /** Step 2 → Step 3 */
    fun calculate() {
        val cur = _state.value
        val sym = cur.selectedSymbol ?: return
        if (cur.customTargetError != null) return
        _state.update { it.copy(step = Step.RESULT, errorMessage = null) }
        if (cur.history != null && !cur.loadingHistory) {
            recomputeFromHistory()
        } else if (!cur.loadingHistory) {
            loadHistory(sym.symbol, forceRefresh = false)
        }
    }

    fun refresh() {
        val sym = _state.value.selectedSymbol ?: return
        loadHistory(sym.symbol, forceRefresh = true)
    }

    fun goToStep(step: Step) {
        when (step) {
            Step.SYMBOL -> _state.update { it.copy(step = Step.SYMBOL) }
            Step.CONFIG -> {
                if (_state.value.selectedSymbol == null) return
                _state.update { it.copy(step = Step.CONFIG) }
            }
            Step.RESULT -> calculate()
        }
    }

    /** 시스템 뒤로가기 처리. Step 1이면 false 반환(앱 종료). */
    fun navigateBack(): Boolean = when (_state.value.step) {
        Step.RESULT -> { _state.update { it.copy(step = Step.CONFIG) }; true }
        Step.CONFIG -> { _state.update { it.copy(step = Step.SYMBOL) }; true }
        Step.SYMBOL -> false
    }

    private fun loadHistory(symbol: String, forceRefresh: Boolean) {
        cancelTokenOffMain(fetchToken)
        fetchJob?.cancel()
        val seq = ++fetchSeq
        val token = CancelToken()
        fetchToken = token
        _state.update { it.copy(loadingHistory = true, errorMessage = null) }
        fetchJob = viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    repository.getHistory(symbol, forceRefresh = forceRefresh, cancelToken = token)
                }
                if (seq != fetchSeq) return@launch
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
                    it.copy(loadingHistory = false, history = null, analysis = null, errorMessage = e.message)
                }
            } catch (e: Exception) {
                if (seq != fetchSeq) return@launch
                _state.update {
                    it.copy(
                        loadingHistory = false,
                        history = null,
                        analysis = null,
                        errorMessage = "데이터 처리 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}",
                    )
                }
            }
        }
    }

    private fun recomputeFromHistory(overrideHistory: FetchResult? = null) {
        val cur = _state.value
        val hist = overrideHistory ?: cur.history ?: return
        try {
            val analysis = Analyzer.analyze(hist.candles, cur.months, cur.targetPct)
            _state.update { it.copy(analysis = analysis, errorMessage = null) }
        } catch (e: InsufficientDataException) {
            _state.update { it.copy(analysis = null, errorMessage = e.message) }
        } catch (e: Exception) {
            _state.update {
                it.copy(analysis = null, errorMessage = "분석 계산 중 오류가 발생했어요: ${e.message ?: "알 수 없는 오류"}")
            }
        }
    }

    private fun filterByMarket(list: List<SymbolItem>, market: Market?): List<SymbolItem> =
        if (market == null) list else list.filter { it.market == market }

    class Factory(
        private val repository: PriceRepository,
        private val recentStore: RecentSymbolsStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MainViewModel(repository, recentStore) as T
        }
    }
}
