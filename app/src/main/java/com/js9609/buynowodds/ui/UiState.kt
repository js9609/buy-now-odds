package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis

enum class Step(val index: Int, val label: String) {
    SYMBOL(1, "종목"),
    CONFIG(2, "기간·목표"),
    RESULT(3, "결과"),
}

enum class ErrorKind {
    NETWORK,
    INSUFFICIENT_HISTORY,
    EMPTY_WINDOW,
}

object Presets {
    val months = listOf(1, 3, 6, 12, 60, 120)
    val targets = listOf(1.0, 3.0, 5.0, 10.0, 20.0)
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
    val targetPct: Double = 5.0,
    val lastPresetTargetPct: Double = 5.0,
    val customTargetInput: String = "",
    val customTargetError: String? = null,
    // Data & Step 3
    val loadingHistory: Boolean = false,
    val history: FetchResult? = null,
    val analysis: Analysis? = null,
    val errorMessage: String? = null,
    val errorKind: ErrorKind? = null,
) {
    val isCustomTargetIncomplete: Boolean
        get() = customTargetInput.trim().let {
            it == "-" || it == "+" || it == "." || it == "-." || it == "+."
        }

    val canSubmitTarget: Boolean
        get() = customTargetError == null && !isCustomTargetIncomplete

    fun isFavorite(symbol: String): Boolean =
        favoriteSymbols.any { it.symbol.equals(symbol, ignoreCase = true) }
}
