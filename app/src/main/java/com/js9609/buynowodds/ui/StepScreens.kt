package com.js9609.buynowodds.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.BollingerState
import com.js9609.buynowodds.domain.HorizonStats
import com.js9609.buynowodds.domain.IchimokuState
import com.js9609.buynowodds.domain.IndicatorType
import com.js9609.buynowodds.domain.MacdState
import com.js9609.buynowodds.domain.MarketState
import com.js9609.buynowodds.domain.MatchMode
import com.js9609.buynowodds.domain.SampleDay
import com.js9609.buynowodds.domain.VolumeState
import com.js9609.buynowodds.ui.ResultFormatters.EDGE_THRESHOLD_PP
import com.js9609.buynowodds.ui.ResultFormatters.buildShareText
import com.js9609.buynowodds.ui.ResultFormatters.buildTakeawaySentence
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonListShort
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonTitle
import com.js9609.buynowodds.ui.ResultFormatters.formatIndicatorListShort
import com.js9609.buynowodds.ui.ResultFormatters.formatLooseCriteria
import com.js9609.buynowodds.ui.ResultFormatters.formatMonths
import com.js9609.buynowodds.ui.ResultFormatters.formatMonthsShort
import com.js9609.buynowodds.ui.ResultFormatters.formatNum
import com.js9609.buynowodds.ui.ResultFormatters.formatPct0
import com.js9609.buynowodds.ui.ResultFormatters.formatPct1
import com.js9609.buynowodds.ui.ResultFormatters.formatPrice
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedNumber
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedPct
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct
import com.js9609.buynowodds.ui.ResultFormatters.formatVolumeCompact
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

@Composable
fun BuyNowOddsApp(
    state: UiState,
    vm: MainViewModel,
) {
    Scaffold(
        topBar = {
            StepIndicatorBar(
                current = state.step,
                canGoConfig = state.selectedSymbol != null,
                canGoResult = state.selectedSymbol != null && state.canSubmitTarget,
                enabledAlertCount = state.enabledAlertCount,
                showingAlerts = state.showAlertsSheet,
                trackedPositionCount = state.trackedPositions.size,
                attentionPositionCount = state.attentionPositionCount,
                showingPositions = state.showPositionsSheet,
                hasGeminiKey = state.geminiSettings.hasApiKey,
                showingSettings = state.showSettingsSheet,
                onSelectStep = {
                    vm.closeSettingsSheet()
                    vm.closeAlertsSheet()
                    vm.closePositionsSheet()
                    vm.closeScreener()
                    vm.goToStep(it)
                },
                onTogglePositions = {
                    vm.closeSettingsSheet()
                    vm.closeAlertsSheet()
                    vm.closeScreener()
                    if (state.showPositionsSheet) vm.closePositionsSheet() else vm.openPositionsSheet()
                },
                onToggleAlerts = {
                    vm.closeSettingsSheet()
                    vm.closePositionsSheet()
                    vm.closeScreener()
                    if (state.showAlertsSheet) vm.closeAlertsSheet() else vm.openAlertsSheet()
                },
                onToggleSettings = {
                    vm.closeAlertsSheet()
                    vm.closePositionsSheet()
                    vm.closeScreener()
                    if (state.showSettingsSheet) vm.closeSettingsSheet() else vm.openSettingsSheet()
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            when {
                state.showSettingsSheet -> SettingsOverlayScreen(state = state, vm = vm)
                state.showPositionsSheet -> PositionsOverlayScreen(state = state, vm = vm)
                state.showAlertsSheet -> AlertsOverlayScreen(state = state, vm = vm)
                state.showScreenerSheet -> MarketScreenerScreen(state = state, vm = vm)
                else -> when (state.step) {
                    Step.SYMBOL -> SymbolSelectScreen(state, vm)
                    Step.CONFIG -> ConfigScreen(state, vm)
                    Step.RESULT -> ResultScreen(state, vm)
                }
            }
        }
    }
}

@Composable
private fun StepIndicatorBar(
    current: Step,
    canGoConfig: Boolean,
    canGoResult: Boolean,
    enabledAlertCount: Int,
    showingAlerts: Boolean,
    trackedPositionCount: Int,
    attentionPositionCount: Int,
    showingPositions: Boolean,
    hasGeminiKey: Boolean,
    showingSettings: Boolean,
    onSelectStep: (Step) -> Unit,
    onTogglePositions: () -> Unit,
    onToggleAlerts: () -> Unit,
    onToggleSettings: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Surface(tonalElevation = 2.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "지금 사면?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val posBg = when {
                        showingPositions -> MaterialTheme.colorScheme.primary
                        attentionPositionCount > 0 -> oddsColors.warningContainer
                        trackedPositionCount > 0 -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val posFg = when {
                        showingPositions -> MaterialTheme.colorScheme.onPrimary
                        attentionPositionCount > 0 -> oddsColors.warning
                        trackedPositionCount > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = posBg,
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onTogglePositions),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (trackedPositionCount > 0) "📌 추적 $trackedPositionCount" else "📌 추적",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = posFg,
                                maxLines = 1,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = when {
                            showingAlerts -> MaterialTheme.colorScheme.primary
                            enabledAlertCount > 0 -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onToggleAlerts),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (enabledAlertCount > 0) "🔔 알림 $enabledAlertCount" else "🔔 알림",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    showingAlerts -> MaterialTheme.colorScheme.onPrimary
                                    enabledAlertCount > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = when {
                            showingSettings -> MaterialTheme.colorScheme.primary
                            hasGeminiKey -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onToggleSettings)
                            .semantics { contentDescription = "Gemini AI 설정" },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (hasGeminiKey) "⚙️ AI" else "⚙️",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    showingSettings -> MaterialTheme.colorScheme.onPrimary
                                    hasGeminiKey -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Step.entries.forEach { step ->
                    val active = !showingAlerts && !showingPositions && !showingSettings && step == current
                    val enabled = when (step) {
                        Step.SYMBOL -> true
                        Step.CONFIG -> canGoConfig
                        Step.RESULT -> canGoResult
                    }
                    val bg = if (active) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                    val fg = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .alpha(if (active || enabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bg)
                            .clickable(enabled = enabled && !active) { onSelectStep(step) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${step.index}. ${step.label}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SymbolSelectScreen(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val trimmed = state.query.trim()
    val isSixDigit = SymbolCatalog.isSixDigitKrCode(trimmed)
    val isTicker = SymbolCatalog.isTickerLike(trimmed)
    val recentExcludingFavorites = remember(state.recentSymbols, state.favoriteSymbols) {
        state.recentSymbols.filterNot { state.isFavorite(it.symbol) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = "어떤 종목을 볼까요?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.query,
            onValueChange = vm::onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = {
                Text(
                    text = "종목명 검색 (예: 한화에어로, 팔란티어, 삼성전자)",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                if (state.searching || state.query.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.searching) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                        if (state.query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .clickable { vm.onQueryChange("") }
                                    .semantics { contentDescription = "검색어 지우기" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "✕",
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    focusManager.clearFocus()
                    vm.submitSearch()
                },
            ),
        )

        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            if (state.query.isBlank()) {
                item(key = "screener_launcher_section") {
                    val primaryH = state.selectedHorizons.lastOrNull() ?: com.js9609.buynowodds.domain.Analyzer.MONTH
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f),
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "🏆 내 목표에 맞는 Top 30 종목 골라보기 · ETF 비교",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = "목표(${formatMonthsShort(state.months)} · ${formatHorizonShort(primaryH)} 뒤 · ${formatTargetPct(state.targetPct)}) 기준 · SPY·QQQ·QLD와 직접 비교",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                com.js9609.buynowodds.data.ScreenerUniverse.entries.forEach { u ->
                                    OutlinedButton(
                                        onClick = {
                                            keyboard?.hide()
                                            focusManager.clearFocus()
                                            vm.openScreener(u)
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                    ) {
                                        Text(
                                            text = u.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (state.trackedPositions.isNotEmpty()) {
                    item(key = "tracked_positions_home_section") {
                        HomeTrackedPositionsCard(
                            positions = state.trackedPositions,
                            evaluations = state.positionEvaluations,
                            onOpenPositions = vm::openPositionsSheet,
                        )
                    }
                }
            }

            if (state.favoriteSymbols.isNotEmpty() && state.query.isBlank()) {
                item(key = "favorites_section") {
                    Column(modifier = Modifier.padding(bottom = 6.dp)) {
                        val indSuffix = if (state.selectedIndicators != IndicatorType.DEFAULT_SET) {
                            " · ${formatIndicatorListShort(state.selectedIndicators)}"
                        } else ""
                        Text(
                            text = "★ 즐겨찾기 · 1탭 바로 결과 (${formatMonthsShort(state.months)} · ${formatHorizonListShort(state.selectedHorizons)} · ${formatTargetPct(state.targetPct)}$indSuffix)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.favoriteSymbols.forEach { item ->
                                AssistChip(
                                    onClick = {
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                        vm.selectSymbol(item, openResultImmediately = true)
                                    },
                                    label = {
                                        Text(
                                            text = "★ ${if (item.name == item.symbol) item.symbol else item.name} →",
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (recentExcludingFavorites.isNotEmpty() && state.query.isBlank()) {
                item(key = "recent_section") {
                    Column(modifier = Modifier.padding(bottom = 6.dp)) {
                        Text(
                            text = "최근 본 종목",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recentExcludingFavorites.forEach { item ->
                                AssistChip(
                                    onClick = {
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                        vm.selectSymbol(item)
                                    },
                                    label = {
                                        Text(
                                            text = if (item.name == item.symbol) item.symbol else item.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "market_filter") {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = state.selectedMarket == null,
                        onClick = { vm.onMarketFilter(null) },
                        label = { Text("전체") },
                    )
                    Market.entries.forEach { m ->
                        FilterChip(
                            selected = state.selectedMarket == m,
                            onClick = { vm.onMarketFilter(m) },
                            label = { Text(m.label) },
                        )
                    }
                }
            }

            if (trimmed.isNotEmpty() && state.selectedMarket != null &&
                state.rawSearchResults.isNotEmpty() && state.searchResults.isEmpty()
            ) {
                item(key = "filter_hidden_hint") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "현재 '${state.selectedMarket.label}' 필터가 켜져 있어요 (${state.rawSearchResults.size}건 숨김).",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            TextButton(onClick = { vm.onMarketFilter(null) }) {
                                Text("전체에서 보기", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            items(state.searchResults, key = { it.symbol }) { item ->
                SymbolRow(
                    item = item,
                    isFavorite = state.isFavorite(item.symbol),
                    onToggleFavorite = { vm.toggleFavorite(item) },
                    onClick = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        vm.selectSymbol(item)
                    },
                )
            }

            if (state.searching && state.searchResults.isEmpty()) {
                item(key = "searching_row") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "'$trimmed' 종목을 찾는 중...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (isSixDigit) {
                val ks = "$trimmed.KS"
                val kq = "$trimmed.KQ"
                if (state.searchResults.none { it.symbol.equals(ks, ignoreCase = true) }) {
                    item(key = "direct_ks") {
                        DirectTickerCard(
                            label = "코스피 '$ks' 티커로 바로 분석 →",
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.selectRawTicker(ks)
                            },
                        )
                    }
                }
                if (state.searchResults.none { it.symbol.equals(kq, ignoreCase = true) }) {
                    item(key = "direct_kq") {
                        DirectTickerCard(
                            label = "코스닥 '$kq' 티커로 바로 분석 →",
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.selectRawTicker(kq)
                            },
                        )
                    }
                }
            } else if (isTicker) {
                val normalized = SymbolCatalog.normalizeSymbol(trimmed)
                val exactInList = state.searchResults.any { it.symbol.equals(normalized, ignoreCase = true) }
                if (!exactInList) {
                    item(key = "direct_input") {
                        DirectTickerCard(
                            label = "'$normalized' 티커로 바로 분석하기 →",
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.selectRawTicker(normalized)
                            },
                        )
                    }
                }
            }

            if (trimmed.length == 1 && !isTicker && state.searchResults.isEmpty()) {
                item(key = "short_query_hint") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "2글자 이상 입력하면 국내·해외 전체 종목을 검색해요.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (trimmed.length >= 2 && state.searchResults.isEmpty() &&
                state.rawSearchResults.isEmpty() && !state.searching
            ) {
                item(key = "empty_hint") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "검색 결과가 없어요. 네트워크 상태를 확인하거나 정확한 종목명·영문 티커·6자리 코드로 다시 입력해 보세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    val encoded = URLEncoder.encode("$trimmed 주가 티커", "UTF-8")
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://www.google.com/search?q=$encoded"),
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                            ) {
                                Text("구글에서 '$trimmed' 티커 찾기")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectTickerCard(label: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun SymbolRow(
    item: SymbolItem,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.symbol,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = item.market.label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            FavoriteStarButton(
                isFavorite = isFavorite,
                itemName = item.name,
                onClick = onToggleFavorite,
            )
        }
    }
}

@Composable
private fun FavoriteStarButton(
    isFavorite: Boolean,
    itemName: String,
    onClick: () -> Unit,
    tint: Color = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = if (isFavorite) "$itemName 즐겨찾기 해제" else "$itemName 즐겨찾기 추가"
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isFavorite) "★" else "☆",
            fontSize = 22.sp,
            color = tint,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigScreen(state: UiState, vm: MainViewModel) {
    val symbol = state.selectedSymbol ?: return
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val isFav = state.isFavorite(symbol.symbol)
    var showCustomHorizon by remember { mutableStateOf(false) }
    val customHorizonFocus = remember { FocusRequester() }
    val customSelectedHorizons = remember(state.selectedHorizons) {
        state.selectedHorizons.filter { it !in Presets.horizons }
    }

    LaunchedEffect(showCustomHorizon) {
        if (showCustomHorizon) {
            runCatching { customHorizonFocus.requestFocus() }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = symbol.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(symbol.symbol)
                                if (state.loadingHistory) append(" · 데이터 불러오는 중...")
                                else if (state.history != null) append(" · 과거 데이터 준비됨")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FavoriteStarButton(
                            isFavorite = isFav,
                            itemName = symbol.name,
                            onClick = { vm.toggleFavorite(symbol) },
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        TextButton(
                            onClick = { vm.goToStep(Step.SYMBOL) },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            Text("변경", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "얼마 동안의 과거 데이터를 볼까요?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "선택한 기간 안에서 오늘과 비슷한 날만 찾아요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Presets.months.forEach { m ->
                        FilterChip(
                            selected = state.months == m,
                            onClick = { vm.selectMonths(m) },
                            label = { Text(formatMonths(m)) },
                        )
                    }
                }
            }

            // 사용자 설정 보유 기간(확인 시점): 최대 4개 + 직접 거래일 추가
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "며칠 뒤 결과를 볼까요? (1~${Presets.MAX_SELECTED_HORIZONS}개)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "기본 1주일·1달 외에 3일·2주일·3달·1년이나 원하는 거래일을 고를 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Presets.horizons.forEach { days ->
                        FilterChip(
                            selected = days in state.selectedHorizons,
                            onClick = { vm.toggleHorizon(days) },
                            label = { Text("${formatHorizonShort(days)} 뒤") },
                        )
                    }
                    customSelectedHorizons.forEach { days ->
                        FilterChip(
                            selected = true,
                            onClick = { vm.toggleHorizon(days) },
                            label = { Text("${days}거래일 ✕") },
                        )
                    }
                    FilterChip(
                        selected = showCustomHorizon,
                        onClick = {
                            showCustomHorizon = !showCustomHorizon
                            if (!showCustomHorizon) vm.clearCustomHorizonInput()
                        },
                        label = { Text("+ 직접") },
                    )
                }
                state.horizonHint?.let { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (showCustomHorizon) {
                    CustomHorizonTextField(
                        value = state.customHorizonInput,
                        error = state.customHorizonError,
                        onValueChange = vm::onCustomHorizonChange,
                        onAdd = {
                            if (vm.addCustomHorizon()) {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                showCustomHorizon = false
                            }
                        },
                        modifier = Modifier.focusRequester(customHorizonFocus),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "목표 수익률은 몇 %인가요?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Presets.targets.forEach { t ->
                        val selected = state.customTargetInput.isEmpty() && abs(state.targetPct - t) < 1e-6
                        FilterChip(
                            selected = selected,
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.selectTargetPreset(t)
                            },
                            label = { Text("+${formatNum(t)}%") },
                        )
                    }
                }
                CustomTargetTextField(
                    value = state.customTargetInput,
                    error = state.customTargetError,
                    incomplete = state.isCustomTargetIncomplete,
                    onValueChange = vm::onCustomTargetChange,
                    onToggleSign = vm::toggleCustomTargetSign,
                    onDone = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        if (state.canSubmitTarget) vm.calculate()
                    },
                )
            }

            // 사용할 기술적 지표 선택 (기본: 이평선 + RSI, 자유 ON/OFF)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val oddsColors = LocalOddsColors.current
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "어떤 지표로 비슷한 날을 찾을까요?",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (state.tooManyIndicators) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = oddsColors.warningContainer,
                        ) {
                            Text(
                                text = "${state.selectedIndicators.size}개 · 권장 초과",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = oddsColors.warning,
                            )
                        }
                    }
                }
                Text(
                    text = "기본은 이평선 + RSI예요. 원하는 지표를 자유롭게 켜고 끌 수 있어요 (1~${IndicatorType.RECOMMENDED_MAX}개 권장).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.tooManyIndicators) {
                    InfoBanner(
                        text = "지표를 ${state.selectedIndicators.size}개 동시에 켜면 조건이 까다로워 과거 비슷한 날이 거의 없을 수 있어요 (1~${IndicatorType.RECOMMENDED_MAX}개 권장).",
                        containerColor = oddsColors.warningContainer,
                        contentColor = oddsColors.warning,
                        actionLabel = "기본(이평선·RSI)으로",
                        onAction = vm::resetIndicatorsToDefault,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Presets.indicators.forEach { ind ->
                        FilterChip(
                            selected = ind in state.selectedIndicators,
                            onClick = { vm.toggleIndicator(ind) },
                            label = { Text(ind.shortLabel) },
                        )
                    }
                }
                state.indicatorHint?.let { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = Presets.indicators.joinToString(" · ") { "${it.shortLabel}(${it.summary})" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(tonalElevation = 3.dp, shadowElevation = 4.dp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        if (state.customHorizonInput.isNotBlank()) {
                            vm.addCustomHorizon()
                        }
                        vm.calculate()
                    },
                    enabled = state.canSubmitTarget,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "확률 보기",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        val indText = if (state.selectedIndicators != IndicatorType.DEFAULT_SET) {
                            " · ${formatIndicatorListShort(state.selectedIndicators)}"
                        } else ""
                        Text(
                            text = "${formatMonthsShort(state.months)} · ${formatHorizonListShort(state.selectedHorizons)} 뒤 · 목표 ${formatTargetPct(state.targetPct)}$indText",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomHorizonTextField(
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("확인할 시점 직접 추가 (거래일)") },
        placeholder = { Text("예: 15 (1~365거래일, 1주≈5일 · 1달≈21일)") },
        isError = error != null,
        supportingText = error?.let { err -> { Text(err) } },
        trailingIcon = {
            TextButton(onClick = onAdd, enabled = value.isNotBlank()) {
                Text("추가", fontWeight = FontWeight.Bold)
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onAdd() }),
    )
}

@Composable
private fun CustomTargetTextField(
    value: String,
    error: String?,
    incomplete: Boolean,
    onValueChange: (String) -> Unit,
    onToggleSign: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    showApplyButton: Boolean = false,
    canApply: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("직접 입력 (%)") },
        placeholder = { Text("예: 7.5 (음수는 ± 버튼)") },
        isError = error != null,
        supportingText = when {
            error != null -> ({ Text(error) })
            incomplete -> ({ Text("숫자를 마저 입력해 주세요") })
            else -> null
        },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleSign)
                    .semantics { contentDescription = "플러스 마이너스 부호 전환" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "±",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        trailingIcon = if (showApplyButton) {
            {
                TextButton(onClick = onDone, enabled = canApply) {
                    Text("적용", fontWeight = FontWeight.Bold)
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun ResultScreen(state: UiState, vm: MainViewModel) {
    val symbol = state.selectedSymbol ?: return
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var showCustomTarget by remember(symbol.symbol) { mutableStateOf(false) }
    var showCustomHorizon by remember(symbol.symbol) { mutableStateOf(false) }
    val customFocusRequester = remember { FocusRequester() }
    val customHorizonFocus = remember { FocusRequester() }
    val hasCustomActive = state.customTargetInput.isNotEmpty() && state.canSubmitTarget
    val isFav = state.isFavorite(symbol.symbol)
    val customSelectedHorizons = remember(state.selectedHorizons) {
        state.selectedHorizons.filter { it !in Presets.horizons }
    }

    val monthListState = rememberLazyListState()
    val targetListState = rememberLazyListState()
    val horizonListState = rememberLazyListState()
    val indicatorListState = rememberLazyListState()

    LaunchedEffect(state.months) {
        val idx = Presets.months.indexOf(state.months)
        if (idx >= 0 && monthListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            monthListState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(state.targetPct, hasCustomActive) {
        val idx = if (hasCustomActive) {
            Presets.targets.size
        } else {
            Presets.targets.indexOfFirst { abs(it - state.targetPct) < 1e-6 }
        }
        if (idx >= 0 && targetListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            targetListState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(state.selectedHorizons) {
        val lastSel = state.selectedHorizons.lastOrNull() ?: return@LaunchedEffect
        val idx = Presets.horizons.indexOf(lastSel).let { presetIdx ->
            if (presetIdx >= 0) presetIdx
            else Presets.horizons.size + customSelectedHorizons.indexOf(lastSel).coerceAtLeast(0)
        }
        if (idx >= 0 && horizonListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            horizonListState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(state.selectedIndicators) {
        val lastInd = IndicatorType.ordered(state.selectedIndicators).lastOrNull() ?: return@LaunchedEffect
        val idx = Presets.indicators.indexOf(lastInd)
        if (idx >= 0 && indicatorListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
            indicatorListState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(showCustomTarget) {
        if (showCustomTarget) {
            runCatching { customFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(showCustomHorizon) {
        if (showCustomHorizon) {
            runCatching { customHorizonFocus.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = symbol.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(symbol.symbol)
                        state.analysis?.let {
                            append(" · ")
                            append(formatPrice(it.today.close, symbol.market))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FavoriteStarButton(
                isFavorite = isFav,
                itemName = symbol.name,
                onClick = { vm.toggleFavorite(symbol) },
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !state.loadingHistory) { vm.refresh() }
                    .semantics { contentDescription = "시세 새로고침" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "↻",
                    fontSize = 21.sp,
                    color = if (state.loadingHistory) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.analysis != null) {
                TextButton(
                    onClick = {
                        val text = buildShareText(symbol, state.analysis)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(sendIntent, "확률 결과 공유"))
                        }
                    },
                ) { Text("공유", fontWeight = FontWeight.SemiBold) }
            }
        }

        if (state.loadingHistory && state.analysis != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        ResultTabSwitch(
            selected = state.resultTab,
            onSelect = vm::selectResultTab,
        )

        // M3 FilterChip 자체 상하 터치 패딩(8dp)을 활용해 조건 칩 행을 밀도 있게 묶어 히어로 카드를 첫 화면에 노출
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            // 1) 과거 분석 기간 칩 (단일 선택)
            LabeledChipRow(label = "과거") {
                LazyRow(
                    state = monthListState,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(Presets.months) { _, m ->
                        FilterChip(
                            selected = state.months == m,
                            onClick = { vm.selectMonths(m) },
                            label = { Text(formatMonthsShort(m)) },
                        )
                    }
                }
            }

            // 2) 목표 수익률% 칩 (단일 선택)
            LabeledChipRow(label = "목표") {
                LazyRow(
                    state = targetListState,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(Presets.targets) { t ->
                        val selected = state.customTargetInput.isEmpty() && abs(state.targetPct - t) < 1e-6
                        FilterChip(
                            selected = selected,
                            onClick = {
                                showCustomTarget = false
                                keyboard?.hide()
                                focusManager.clearFocus()
                                vm.selectTargetPreset(t)
                            },
                            label = { Text("+${formatNum(t)}%") },
                        )
                    }
                    item(key = "custom_target_chip") {
                        FilterChip(
                            selected = showCustomTarget || hasCustomActive,
                            onClick = {
                                if (showCustomTarget) {
                                    showCustomTarget = false
                                    keyboard?.hide()
                                    focusManager.clearFocus()
                                    vm.dismissCustomTargetError()
                                } else {
                                    showCustomHorizon = false
                                    showCustomTarget = true
                                }
                            },
                            label = {
                                Text(
                                    if (hasCustomActive) "직접 (${formatTargetPct(state.targetPct)})" else "직접",
                                )
                            },
                        )
                    }
                }
            }

            if (showCustomTarget) {
                CustomTargetTextField(
                    value = state.customTargetInput,
                    error = state.customTargetError,
                    incomplete = state.isCustomTargetIncomplete,
                    onValueChange = vm::onCustomTargetChange,
                    onToggleSign = vm::toggleCustomTargetSign,
                    onDone = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        if (state.canSubmitTarget) {
                            showCustomTarget = false
                        } else {
                            vm.dismissCustomTargetError()
                        }
                    },
                    modifier = Modifier.focusRequester(customFocusRequester).padding(vertical = 4.dp),
                    showApplyButton = true,
                    canApply = state.canSubmitTarget,
                )
            }

            if (state.resultTab == ResultTab.TODAY) {
                // 3) 확인할 시점(보유 기간) 칩 (복수 선택 1~4개)
                LabeledChipRow(label = "보유") {
                    LazyRow(
                        state = horizonListState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(Presets.horizons, key = { "h_$it" }) { days ->
                            FilterChip(
                                selected = days in state.selectedHorizons,
                                onClick = { vm.toggleHorizon(days) },
                                label = { Text("${formatHorizonShort(days)} 뒤") },
                            )
                        }
                        items(customSelectedHorizons, key = { "ch_$it" }) { days ->
                            FilterChip(
                                selected = true,
                                onClick = { vm.toggleHorizon(days) },
                                label = { Text("${days}거래일 ✕") },
                            )
                        }
                        item(key = "custom_horizon_chip") {
                            FilterChip(
                                selected = showCustomHorizon,
                                onClick = {
                                    if (showCustomHorizon) {
                                        showCustomHorizon = false
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                        vm.clearCustomHorizonInput()
                                    } else {
                                        showCustomTarget = false
                                        showCustomHorizon = true
                                    }
                                },
                                label = { Text("+ 시점") },
                            )
                        }
                    }
                }

                state.horizonHint?.let { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (showCustomHorizon) {
                    CustomHorizonTextField(
                        value = state.customHorizonInput,
                        error = state.customHorizonError,
                        onValueChange = vm::onCustomHorizonChange,
                        onAdd = {
                            if (vm.addCustomHorizon()) {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                showCustomHorizon = false
                            }
                        },
                        modifier = Modifier.focusRequester(customHorizonFocus).padding(vertical = 4.dp),
                    )
                }

                // 4) 사용할 기술적 지표 칩 (복수 선택, 최소 1개)
                LabeledChipRow(label = "지표") {
                    LazyRow(
                        state = indicatorListState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(Presets.indicators, key = { "ind_${it.name}" }) { ind ->
                            FilterChip(
                                selected = ind in state.selectedIndicators,
                                onClick = { vm.toggleIndicator(ind) },
                                label = { Text(ind.shortLabel) },
                            )
                        }
                    }
                }
            }
        }

        if (state.resultTab == ResultTab.TODAY) {
            state.fitnessReport?.let { fitness ->
                IndicatorFitnessTeaserStrip(
                    report = fitness,
                    selectedIndicators = state.selectedIndicators,
                    onApplyRecommended = { inds -> vm.applyIndicators(inds, switchToTodayTab = true) },
                    onOpenDiagnostics = { vm.selectResultTab(ResultTab.DIAGNOSTICS) },
                )
            }

            state.indicatorHint?.let { hint ->
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (state.tooManyIndicators) {
                val oddsColors = LocalOddsColors.current
                InfoBanner(
                    text = "지표 ${state.selectedIndicators.size}개 동시 적용 중 — 조건이 까다로워 표본이 크게 줄 수 있어요 (1~${IndicatorType.RECOMMENDED_MAX}개 권장).",
                    containerColor = oddsColors.warningContainer,
                    contentColor = oddsColors.warning,
                    actionLabel = "기본(이평선·RSI)으로",
                    onAction = vm::resetIndicatorsToDefault,
                )
            }
        }

        val nextMonths = Presets.nextWiderMonths(state.months)

        when {
            state.loadingHistory && state.history == null -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("${symbol.name} 과거 일봉을 불러오는 중...")
                    }
                }
            }
            state.errorMessage != null && (state.history == null || state.resultTab == ResultTab.TODAY) -> {
                ErrorCard(
                    message = state.errorMessage,
                    kind = state.errorKind ?: ErrorKind.NETWORK,
                    nextWiderMonths = nextMonths,
                    isVolumeOnly = state.selectedIndicators == setOf(IndicatorType.VOLUME),
                    onRetry = vm::refresh,
                    onWidenPeriod = { nextMonths?.let(vm::selectMonths) },
                    onDisableVolume = vm::disableVolumeAndRecompute,
                    onChangeSymbol = { vm.goToStep(Step.SYMBOL) },
                )
            }
            state.resultTab == ResultTab.DIAGNOSTICS && state.history != null -> {
                DiagnosticsTabContent(
                    symbol = symbol,
                    state = state,
                    vm = vm,
                )
            }
            state.resultTab == ResultTab.OPTIMIZER && state.history != null -> {
                OptimizerTabContent(
                    symbol = symbol,
                    state = state,
                    vm = vm,
                )
            }
            state.analysis != null -> {
                val tracked = state.positionForSymbol(symbol.symbol)
                val trackedEval = tracked?.let { state.positionEvaluations[it.id] }
                val trackHorizon = state.diagnosticsHorizonDays?.takeIf { d ->
                    state.analysis.horizons.any { it.horizonDays == d }
                } ?: state.analysis.horizons.last().horizonDays
                AnalysisContent(
                    symbol = symbol,
                    analysis = state.analysis,
                    fetch = state.history,
                    tracked = tracked,
                    trackedEval = trackedEval,
                    trackHorizonDays = trackHorizon,
                    nextWiderMonths = nextMonths,
                    onTrackNow = { vm.trackCurrentAsBought(horizonDays = trackHorizon) },
                    onOpenPositions = vm::openPositionsSheet,
                    onWidenPeriod = { nextMonths?.let(vm::selectMonths) },
                    onOpenDiagnostics = { days ->
                        vm.selectDiagnosticsHorizon(days)
                        vm.selectResultTab(ResultTab.DIAGNOSTICS)
                    },
                    aiAndPeerSlot = {
                        AiAndPeerSection(symbol = symbol, state = state, vm = vm)
                    },
                )
            }
        }

        DisclaimerBanner()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AnalysisContent(
    symbol: SymbolItem,
    analysis: Analysis,
    fetch: FetchResult?,
    tracked: com.js9609.buynowodds.domain.TrackedPosition?,
    trackedEval: com.js9609.buynowodds.domain.PositionEvaluation?,
    trackHorizonDays: Int,
    nextWiderMonths: Int?,
    onTrackNow: () -> Unit,
    onOpenPositions: () -> Unit,
    onWidenPeriod: () -> Unit,
    onOpenDiagnostics: (Int) -> Unit,
    aiAndPeerSlot: @Composable () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val looseMessage = remember(analysis) { formatLooseCriteria(analysis) }
    val tooManyIndicators = analysis.indicators.size > IndicatorType.RECOMMENDED_MAX
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (fetch?.stale == true) {
            InfoBanner(
                text = "네트워크 연결이 원활하지 않아 저장된 캐시 데이터를 보여주고 있어요.",
                containerColor = oddsColors.warningContainer,
                contentColor = oddsColors.warning,
            )
        }

        HeroOddsSummaryCard(analysis = analysis)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ) {
            Text(
                text = buildTakeawaySentence(analysis),
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        ResultTrackPositionStrip(
            tracked = tracked,
            evaluation = trackedEval,
            horizonDays = trackHorizonDays,
            targetPct = analysis.targetPct,
            onTrackNow = onTrackNow,
            onOpenMonitor = onOpenPositions,
        )

        analysis.horizons.forEach { stats ->
            HorizonCard(
                symbolKey = symbol.symbol,
                title = formatHorizonTitle(stats.horizonDays),
                market = symbol.market,
                targetPct = analysis.targetPct,
                stats = stats,
                looseMessage = looseMessage,
                tooManyIndicators = tooManyIndicators,
                nextWiderMonths = nextWiderMonths,
                onWidenPeriod = onWidenPeriod,
                onOpenDiagnostics = { onOpenDiagnostics(stats.horizonDays) },
            )
        }

        aiAndPeerSlot()

        TodayStateCard(symbol = symbol, analysis = analysis, fetch = fetch)
    }
}

@Composable
private fun LabeledChipRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.widthIn(min = 28.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun HeroOddsSummaryCard(analysis: Analysis) {
    val canWiden = Presets.nextWiderMonths(analysis.months) != null
    val tooManyIndicators = analysis.indicators.size > IndicatorType.RECOMMENDED_MAX
    val rows = remember(analysis.horizons) { analysis.horizons.chunked(2) }
    val subtitle = if (analysis.indicators == IndicatorType.DEFAULT_SET) {
        "최근 ${formatMonthsShort(analysis.months)} 기준"
    } else {
        "최근 ${formatMonthsShort(analysis.months)} · ${formatIndicatorListShort(analysis.indicators)}"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "목표 ${formatTargetPct(analysis.targetPct)} 달성 확률",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            rows.forEachIndexed { rowIdx, pair ->
                if (rowIdx > 0) HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Top,
                ) {
                    HeroHorizonColumn(
                        label = "${formatHorizonShort(pair[0].horizonDays)} 뒤",
                        stats = pair[0],
                        canWiden = canWiden,
                        tooManyIndicators = tooManyIndicators,
                        modifier = Modifier.weight(1f),
                    )
                    if (pair.size > 1) {
                        VerticalDivider(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 10.dp),
                        )
                        HeroHorizonColumn(
                            label = "${formatHorizonShort(pair[1].horizonDays)} 뒤",
                            stats = pair[1],
                            canWiden = canWiden,
                            tooManyIndicators = tooManyIndicators,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroHorizonColumn(
    label: String,
    stats: HorizonStats,
    canWiden: Boolean,
    tooManyIndicators: Boolean,
    modifier: Modifier = Modifier,
) {
    val oddsColors = LocalOddsColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (stats.n == 0) {
            Text(
                text = "표본 없음",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when {
                    stats.baselineN == 0 && !canWiden -> "데이터 기간 부족"
                    tooManyIndicators && !canWiden -> "지표를 줄여 보세요"
                    canWiden -> "기간을 넓혀 보세요"
                    else -> "비슷한 과거 날 없음"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = formatPct1(stats.hitProb * 100),
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val edgePp = stats.edge?.times(100.0)
            if (edgePp != null) {
                val (bg, fg) = edgeBadgeColors(edgePp, oddsColors)
                Surface(shape = RoundedCornerShape(6.dp), color = bg) {
                    Text(
                        text = "평소 ${formatEdgePp(edgePp)}",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "${stats.hits}/${stats.n}일${if (stats.lowSample) " · 표본 적음" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HorizonCard(
    symbolKey: String,
    title: String,
    market: Market,
    targetPct: Double,
    stats: HorizonStats,
    looseMessage: String,
    tooManyIndicators: Boolean,
    nextWiderMonths: Int?,
    onWidenPeriod: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
) {
    val oddsColors = LocalOddsColors.current
    var showSamples by remember(symbolKey, stats.horizonDays, stats.n, stats.mode) { mutableStateOf(false) }
    var visibleCount by remember(symbolKey, stats.horizonDays, stats.n, stats.mode) { mutableIntStateOf(15) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "목표 ${formatTargetPct(targetPct)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (stats.n == 0) {
                Text(
                    text = when {
                        stats.baselineN == 0 ->
                            "선택한 기간이 짧아 ${stats.horizonDays}거래일 뒤 결과를 잴 수 있는 날이 없어요."
                        tooManyIndicators ->
                            "선택한 기간에 모든 지표 조건이 겹치는 과거 날이 없었어요. 상단 지표 수를 줄이거나 기간을 넓혀 보세요."
                        else ->
                            "선택한 기간에 오늘과 비슷한 과거 날이 없었어요."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (nextWiderMonths != null) {
                    OutlinedButton(onClick = onWidenPeriod) {
                        Text("${formatMonths(nextWiderMonths)}로 넓혀서 보기")
                    }
                }
                return@Column
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column {
                    Text(
                        text = formatPct1(stats.hitProb * 100),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "${stats.n}번 중 ${stats.hits}번 달성",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                stats.edge?.let { edge ->
                    EdgeBadge(edgePctPoints = edge * 100)
                }
            }

            ProbabilityComparisonBars(
                hitProb = stats.hitProb,
                baselineProb = stats.baselineHitProb,
                hasBaseline = stats.baselineN > 0,
            )

            if (stats.mode == MatchMode.LOOSE) {
                InfoBanner(
                    text = looseMessage,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            if (stats.lowSample || stats.clusters <= 3) {
                val msg = if (stats.lowSample) {
                    "표본이 적어요 (${stats.n}일, 서로 다른 시기 ${stats.clusters}번). 우연일 수 있으니 기간을 늘려 참고하세요."
                } else {
                    "연속된 비슷한 날짜가 몰려 있어요 (표본 ${stats.n}일 중 서로 다른 시기 ${stats.clusters}번). 기간을 늘려 확인해 보세요."
                }
                InfoBanner(
                    text = msg,
                    containerColor = oddsColors.warningContainer,
                    contentColor = oddsColors.warning,
                    actionLabel = nextWiderMonths?.let { "${formatMonthsShort(it)}로 넓혀 보기" },
                    onAction = if (nextWiderMonths != null) onWidenPeriod else null,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiniMetric("단순 상승", formatPct1(stats.upProb * 100), Modifier.weight(1f))
                MiniMetric("기간 내 1회 도달(종가)", formatPct1(stats.touchProb * 100), Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiniMetric("중앙 수익률", formatSignedPct(stats.median * 100), Modifier.weight(1f))
                MiniMetric("평균 수익률", formatSignedPct(stats.mean * 100), Modifier.weight(1f))
            }

            MiniMetric(
                label = "최저 / 최고 수익률",
                value = "${formatSignedPct(stats.min * 100)}  /  ${formatSignedPct(stats.max * 100)}",
                modifier = Modifier.fillMaxWidth(),
            )

            stats.risk?.let { r ->
                val payoffTxt = r.payoffRatio?.let { "손익비 ${String.format(Locale.US, "%.2f", it)}:1" } ?: "손익비 -"
                val maeTxt = "평균 최대낙폭 ${formatSignedPct(r.avgMae * 100)}"
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenDiagnostics),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$payoffTxt · $maeTxt",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "리스크·진단 →",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Text(
                text = "표본 ${stats.n}일 (서로 다른 시기 ${stats.clusters}번) · 오차범위(95%) ${formatPct0(stats.ciLow * 100)}~${formatPct0(stats.ciHigh * 100)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (stats.samples.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showSamples = !showSamples },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "과거 유사일 내역 ${stats.samples.size}건 (최신순) ${if (showSamples) "접기" else "보기"}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (showSamples) "▴" else "▾",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                AnimatedVisibility(visible = showSamples) {
                    val limit = minOf(visibleCount, stats.samples.size)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (idx in 0 until limit) {
                            SampleDayRow(sample = stats.samples[idx], market = market)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (limit < stats.samples.size) {
                                val nextStep = minOf(30, stats.samples.size - limit)
                                TextButton(onClick = { visibleCount += 30 }) {
                                    Text("${nextStep}건 더 보기 (${limit}/${stats.samples.size})")
                                }
                            }
                            TextButton(onClick = { showSamples = false }) {
                                Text("내역 접기")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbabilityComparisonBars(
    hitProb: Double,
    baselineProb: Double,
    hasBaseline: Boolean,
) {
    val oddsColors = LocalOddsColors.current
    val hitAnim by animateFloatAsState(
        targetValue = hitProb.coerceIn(0.0, 1.0).toFloat(),
        label = "hitProbBar",
    )
    val baseAnim by animateFloatAsState(
        targetValue = baselineProb.coerceIn(0.0, 1.0).toFloat(),
        label = "baseProbBar",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ComparisonBarRow(
            label = "오늘 같은 날",
            fraction = hitAnim,
            pctText = formatPct1(hitProb * 100),
            barColor = MaterialTheme.colorScheme.primary,
            bold = true,
        )
        if (hasBaseline) {
            ComparisonBarRow(
                label = "같은 기간 평소",
                fraction = baseAnim,
                pctText = formatPct1(baselineProb * 100),
                barColor = oddsColors.neutral,
                bold = false,
            )
        }
    }
}

@Composable
private fun ComparisonBarRow(
    label: String,
    fraction: Float,
    pctText: String,
    barColor: Color,
    bold: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.widthIn(min = 84.dp, max = 112.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceAtLeast(0.02f))
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(barColor),
                )
            }
        }
        Text(
            text = pctText,
            modifier = Modifier.widthIn(min = 48.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun SampleDayRow(sample: SampleDay, market: Market) {
    val oddsColors = LocalOddsColors.current
    val pct = sample.returnRatio * 100.0
    val (bg, fg) = when {
        sample.hit -> oddsColors.positiveContainer to oddsColors.positive
        pct < 0 -> oddsColors.negativeContainer to oddsColors.negative
        else -> oddsColors.neutralContainer to oddsColors.neutral
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${sample.date} → ${sample.exitDate}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatPrice(sample.entryClose, market)} → ${formatPrice(sample.exitClose, market)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(shape = RoundedCornerShape(6.dp), color = bg) {
            Text(
                text = "${formatSignedPct(pct)}${if (sample.hit) " ✓" else ""}",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

private fun edgeBadgeColors(edgePctPoints: Double, oddsColors: OddsColorPalette): Pair<Color, Color> = when {
    edgePctPoints >= EDGE_THRESHOLD_PP -> oddsColors.positiveContainer to oddsColors.positive
    edgePctPoints <= -EDGE_THRESHOLD_PP -> oddsColors.negativeContainer to oddsColors.negative
    else -> oddsColors.neutralContainer to oddsColors.neutral
}

@Composable
private fun EdgeBadge(edgePctPoints: Double) {
    val oddsColors = LocalOddsColors.current
    val (bg, fg) = edgeBadgeColors(edgePctPoints, oddsColors)
    Surface(shape = RoundedCornerShape(8.dp), color = bg) {
        Text(
            text = "평소보다 ${formatEdgePp(edgePctPoints)}",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun MiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TodayStateCard(symbol: SymbolItem, analysis: Analysis, fetch: FetchResult?) {
    val today: MarketState = analysis.today
    val active = remember(analysis.indicators) { IndicatorType.ordered(analysis.indicators) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "오늘의 지표 상태",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "기준일 ${analysis.asOf}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "적용 지표: ${formatIndicatorListShort(analysis.indicators)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            active.forEachIndexed { idx, ind ->
                if (idx > 0) HorizontalDivider()
                when (ind) {
                    IndicatorType.MA -> if (today.hasMa) {
                        MaLadderSection(today = today, market = symbol.market)
                    }
                    IndicatorType.RSI -> if (today.hasRsi) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "RSI(14): ${String.format(Locale.US, "%.1f", today.rsi)} · ${today.rsiLabel}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            RsiGauge(rsi = today.rsi)
                        }
                    }
                    IndicatorType.MACD -> today.macd?.let { MacdStateSection(it) }
                    IndicatorType.BOLLINGER -> today.bollinger?.let { BollingerStateSection(it, symbol.market) }
                    IndicatorType.VOLUME -> today.volume?.let { VolumeStateSection(it) }
                    IndicatorType.ICHIMOKU -> today.ichimoku?.let { IchimokuStateSection(today.close, it, symbol.market) }
                }
            }

            Text(
                text = buildString {
                    append("분석 구간: ${analysis.windowStart} ~ ${analysis.asOf}")
                    if (fetch != null) {
                        append(" · 출처 ${fetch.source}")
                        if (fetch.fromCache) append(" (캐시)")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MaLadderSection(today: MarketState, market: Market) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "이평선 배열: ${today.trend}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "지표",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "가격",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "현재가 대비",
                modifier = Modifier.widthIn(min = 64.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        today.maLadder().forEach { (rawLabel, value) ->
            val isClose = rawLabel == "종가"
            val friendlyLabel = when (rawLabel) {
                "종가" -> "현재 종가"
                "MA5" -> "5일선 (MA5)"
                "MA20" -> "20일선 (MA20)"
                "MA60" -> "60일선 (MA60)"
                "MA120" -> "120일선 (MA120)"
                else -> rawLabel
            }
            val gapPct = if (today.close > 0.0) (value - today.close) / today.close * 100.0 else 0.0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (isClose) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        else Color.Transparent,
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = friendlyLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isClose) FontWeight.Bold else FontWeight.Medium,
                    color = if (isClose) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatPrice(value, market),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isClose) FontWeight.Bold else FontWeight.Normal,
                    color = if (isClose) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isClose) "기준" else formatSignedPct(gapPct),
                    modifier = Modifier.widthIn(min = 64.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isClose) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MacdStateSection(macd: MacdState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "MACD(12, 26, 9): ${macd.label}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniMetric("MACD선", formatSignedNumber(macd.macd), Modifier.weight(1f))
            MiniMetric("시그널선", formatSignedNumber(macd.signal), Modifier.weight(1f))
            MiniMetric("히스토그램", formatSignedNumber(macd.histogram), Modifier.weight(1f))
        }
        Text(
            text = "구간 분류: 하락 강화 · 하락 반등 · 상승 둔화 · 상승 강화",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BollingerStateSection(bb: BollingerState, market: Market) {
    val oddsColors = LocalOddsColors.current
    val pctBFraction = bb.percentB.coerceIn(0.0, 1.0).toFloat()
    val isBelowLower = bb.percentB < 0.0
    val isAboveUpper = bb.percentB >= 1.0
    val barColor = when {
        isBelowLower -> oddsColors.negative
        isAboveUpper -> oddsColors.warning
        else -> MaterialTheme.colorScheme.primary
    }
    val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "볼린저밴드(20, ±2σ): ${bb.label} (밴드 위치 ${formatPct0(bb.percentB * 100)})",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val totalWidth = maxWidth
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                ) {
                    val fillFraction = when {
                        isBelowLower -> 0.04f // 하단 이탈도 시각 마커로 명확히 표시
                        else -> pctBFraction.coerceAtLeast(0.03f)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fillFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(barColor),
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = totalWidth * 0.50f)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(dividerColor),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MiniMetric("하단 (-2σ)", formatPrice(bb.lower, market), Modifier.weight(1f))
                    MiniMetric("중앙 (20일)", formatPrice(bb.middle, market), Modifier.weight(1f))
                    MiniMetric("상단 (+2σ)", formatPrice(bb.upper, market), Modifier.weight(1f))
                }
            }
        }
        Text(
            text = "구간 분류: 하단 이탈(<0%) · 하단~중앙 · 중앙~상단 · 상단 돌파(≥100%)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VolumeStateSection(vol: VolumeState) {
    // 0.0x ~ 2.5x 스케일에 0.7x(0.28), 1.0x(0.40), 1.5x(0.60) 경계선과 눈금 라벨을 실비율 배치
    val scaleMax = 2.5
    val fraction = (vol.ratio / scaleMax).coerceIn(0.0, 1.0).toFloat()
    val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "거래량 비율(20일 평균): ${String.format(Locale.US, "%.2f", vol.ratio)}배 · ${vol.label}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val totalWidth = maxWidth
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    listOf(0.7f / 2.5f, 1.0f / 2.5f, 1.5f / 2.5f).forEach { mark ->
                        Box(
                            modifier = Modifier
                                .offset(x = totalWidth * mark)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(dividerColor),
                        )
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp)) {
                    Text(
                        text = "0",
                        modifier = Modifier.align(Alignment.CenterStart),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "0.7x",
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (totalWidth * (0.7f / 2.5f) - 10.dp).coerceAtLeast(10.dp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "1.0x",
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (totalWidth * (1.0f / 2.5f) - 10.dp).coerceAtLeast(0.dp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "1.5x",
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (totalWidth * (1.5f / 2.5f) - 10.dp).coerceAtLeast(0.dp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "2.5x+",
                        modifier = Modifier.align(Alignment.CenterEnd),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "오늘 ${formatVolumeCompact(vol.volume)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "20일 평균 ${formatVolumeCompact(vol.avg20)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            text = "구간 분류: 침체(<0.7배) · 평균 미만(0.7~1배) · 평균 이상(1~1.5배) · 급증(≥1.5배)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IchimokuStateSection(close: Double, ichi: IchimokuState, market: Market) {
    val oddsColors = LocalOddsColors.current
    val cloudSpan = (ichi.cloudTop - ichi.cloudBottom).coerceAtLeast(1e-9)
    // 3구간 시각 바: [0..0.30] 구름 아래, [0.30..0.70] 구름 안, [0.70..1.00] 구름 위
    val markerFraction = when {
        close < ichi.cloudBottom -> {
            val belowRatio = ((ichi.cloudBottom - close) / maxOf(cloudSpan, ichi.cloudBottom * 0.05)).coerceIn(0.0, 1.0)
            (0.28 - belowRatio * 0.24).toFloat()
        }
        close <= ichi.cloudTop -> {
            val inRatio = ((close - ichi.cloudBottom) / cloudSpan).coerceIn(0.0, 1.0)
            (0.30 + inRatio * 0.40).toFloat()
        }
        else -> {
            val aboveRatio = ((close - ichi.cloudTop) / maxOf(cloudSpan, ichi.cloudTop * 0.05)).coerceIn(0.0, 1.0)
            (0.72 + aboveRatio * 0.24).toFloat()
        }
    }
    val cloudColor = if (ichi.bullishCloud) oddsColors.positiveContainer else oddsColors.negativeContainer
    val markerColor = when (ichi.bucket) {
        0 -> oddsColors.negative
        1 -> oddsColors.warning
        else -> oddsColors.positive
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "일목균형표(9·26·52): ${ichi.label}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (ichi.bullishCloud) oddsColors.positiveContainer else oddsColors.negativeContainer,
            ) {
                Text(
                    text = ichi.cloudTypeLabel,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (ichi.bullishCloud) oddsColors.positive else oddsColors.negative,
                )
            }
            if (ichi.tripleBullish) {
                Surface(shape = RoundedCornerShape(6.dp), color = oddsColors.positiveContainer) {
                    Text(
                        text = "삼역호전",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = oddsColors.positive,
                    )
                }
            } else if (ichi.tripleBearish) {
                Surface(shape = RoundedCornerShape(6.dp), color = oddsColors.negativeContainer) {
                    Text(
                        text = "삼역역전",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = oddsColors.negative,
                    )
                }
            }
        }

        // 구름대 대비 현재가 위치 시각화 바
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val totalWidth = maxWidth
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                ) {
                    // 중앙 구름대(30%~70%) 강조 영역
                    Box(
                        modifier = Modifier
                            .offset(x = totalWidth * 0.30f)
                            .width(totalWidth * 0.40f)
                            .fillMaxHeight()
                            .background(cloudColor),
                    )
                    // 현재가 위치 마커
                    Box(
                        modifier = Modifier
                            .offset(x = (totalWidth * markerFraction - 5.dp).coerceIn(0.dp, (totalWidth - 10.dp).coerceAtLeast(0.dp)))
                            .align(Alignment.CenterStart)
                            .size(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(markerColor),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("구름 아래", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("구름대 (${ichi.cloudTypeLabel})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("구름 위", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MiniMetric("구름 상단", formatPrice(ichi.cloudTop, market), Modifier.weight(1f))
            MiniMetric("구름 하단", formatPrice(ichi.cloudBottom, market), Modifier.weight(1f))
            MiniMetric(
                "전환/기준",
                if (ichi.tenkanAboveKijun) "호전(↑)" else "역전(↓)",
                Modifier.weight(1f),
            )
        }

        Text(
            text = "전환(9) ${formatPrice(ichi.tenkan, market)} · 기준(26) ${formatPrice(ichi.kijun, market)} · 후행스팬 ${if (ichi.chikouBullish) "호전" else "약세"} · ${ichi.futureCloudLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "구간 분류: 구름 아래 · 구름 안 · 구름 돌파(5일 내) · 구름 위",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RsiGauge(rsi: Double) {
    val fraction = (rsi / 100.0).coerceIn(0.0, 1.0).toFloat()
    val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val totalWidth = maxWidth
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    listOf(0.30f, 0.50f, 0.70f).forEach { mark ->
                        Box(
                            modifier = Modifier
                                .offset(x = totalWidth * mark)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(dividerColor),
                        )
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp)) {
                    Text(
                        text = "0",
                        modifier = Modifier.align(Alignment.CenterStart),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "30",
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (totalWidth * 0.30f - 8.dp).coerceAtLeast(0.dp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "50",
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "70",
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = (totalWidth * 0.70f - 8.dp).coerceAtLeast(0.dp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "100",
                        modifier = Modifier.align(Alignment.CenterEnd),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            text = "구간 분류: 30 미만(과매도) · 30~50 · 50~70 · 70 이상(과매수)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErrorCard(
    message: String,
    kind: ErrorKind,
    nextWiderMonths: Int?,
    isVolumeOnly: Boolean,
    onRetry: () -> Unit,
    onWidenPeriod: () -> Unit,
    onDisableVolume: () -> Unit,
    onChangeSymbol: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = oddsColors.negativeContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = oddsColors.negative,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (kind) {
                    ErrorKind.NETWORK -> {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = oddsColors.negative,
                                contentColor = oddsColors.negativeContainer,
                            ),
                        ) { Text("다시 시도") }
                        OutlinedButton(
                            onClick = onChangeSymbol,
                            border = BorderStroke(1.dp, oddsColors.negative),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = oddsColors.negative),
                        ) { Text("종목 바꾸기") }
                    }
                    ErrorKind.INSUFFICIENT_HISTORY -> {
                        Button(
                            onClick = onChangeSymbol,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = oddsColors.negative,
                                contentColor = oddsColors.negativeContainer,
                            ),
                        ) { Text("다른 종목 고르기") }
                    }
                    ErrorKind.EMPTY_WINDOW -> {
                        if (nextWiderMonths != null) {
                            Button(
                                onClick = onWidenPeriod,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = oddsColors.negative,
                                    contentColor = oddsColors.negativeContainer,
                                ),
                            ) { Text("${formatMonths(nextWiderMonths)}로 넓혀 보기") }
                        }
                        OutlinedButton(
                            onClick = onChangeSymbol,
                            border = BorderStroke(1.dp, oddsColors.negative),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = oddsColors.negative),
                        ) { Text("종목 바꾸기") }
                    }
                    ErrorKind.MISSING_VOLUME -> {
                        Button(
                            onClick = onDisableVolume,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = oddsColors.negative,
                                contentColor = oddsColors.negativeContainer,
                            ),
                        ) {
                            Text(if (isVolumeOnly) "기본(이평선·RSI)으로 보기" else "거래량 지표 빼고 보기")
                        }
                        OutlinedButton(
                            onClick = onRetry,
                            border = BorderStroke(1.dp, oddsColors.negative),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = oddsColors.negative),
                        ) { Text("시세 새로고침") }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBanner(
    text: String,
    containerColor: Color,
    contentColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
            if (actionLabel != null && onAction != null) {
                OutlinedButton(
                    onClick = onAction,
                    border = BorderStroke(1.dp, contentColor.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DisclaimerBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Text(
            text = "⚠️ 과거 데이터 기반의 단순 통계이며, 미래 수익을 보장하거나 투자를 권유하지 않습니다.",
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
