package com.js9609.buynowodds.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.js9609.buynowodds.data.FetchResult
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolCatalog
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.Analysis
import com.js9609.buynowodds.domain.HorizonStats
import com.js9609.buynowodds.domain.MarketState
import com.js9609.buynowodds.domain.MatchMode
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
                canGoResult = state.selectedSymbol != null &&
                    (state.analysis != null || state.history != null) &&
                    state.customTargetError == null,
                onSelectStep = vm::goToStep,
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
            when (state.step) {
                Step.SYMBOL -> SymbolSelectScreen(state, vm)
                Step.CONFIG -> ConfigScreen(state, vm)
                Step.RESULT -> ResultScreen(state, vm)
            }
        }
    }
}

@Composable
private fun StepIndicatorBar(
    current: Step,
    canGoConfig: Boolean,
    canGoResult: Boolean,
    onSelectStep: (Step) -> Unit,
) {
    Surface(tonalElevation = 2.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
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
                )
                Text(
                    text = "이평선 · RSI 확률",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Step.entries.forEach { step ->
                    val active = step == current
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
                            .alpha(if (active || enabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bg)
                            .clickable(enabled = enabled && !active) { onSelectStep(step) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${step.index}. ${step.label}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SymbolSelectScreen(state: UiState, vm: MainViewModel) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val trimmed = state.query.trim()
    val isSixDigit = SymbolCatalog.isSixDigitKrCode(trimmed)
    val isTicker = SymbolCatalog.isTickerLike(trimmed)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
            placeholder = { Text("삼성전자, AAPL, BTC-USD, 005930") },
            trailingIcon = {
                if (state.searching) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else if (state.query.isNotEmpty()) {
                    TextButton(onClick = { vm.onQueryChange("") }) { Text("지움") }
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

        if (state.recentSymbols.isNotEmpty() && state.query.isBlank()) {
            Spacer(Modifier.height(12.dp))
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
                state.recentSymbols.forEach { item ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            keyboard?.hide()
                            vm.selectSymbol(item)
                        },
                        label = { Text(if (item.name == item.symbol) item.symbol else "${item.name} (${item.symbol})") },
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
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

        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.searchResults, key = { it.symbol }) { item ->
                SymbolRow(
                    item = item,
                    onClick = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        vm.selectSymbol(item)
                    },
                )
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
                                vm.selectRawTicker(normalized)
                            },
                        )
                    }
                }
            } else if (trimmed.isNotEmpty() && state.searchResults.isEmpty() && !state.searching) {
                item(key = "empty_hint") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "일치하는 종목이 없어요. 영문 티커(예: AAPL, NVDA)나 6자리 코드(예: 005930, 코스닥은 .KQ)로 검색해 보세요.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
private fun SymbolRow(item: SymbolItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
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
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigScreen(state: UiState, vm: MainViewModel) {
    val symbol = state.selectedSymbol ?: return
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = symbol.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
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
                TextButton(onClick = { vm.goToStep(Step.SYMBOL) }) {
                    Text("종목 변경")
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
                text = "선택한 기간 안에서 오늘과 비슷한 날만 찾습니다.",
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
            OutlinedTextField(
                value = state.customTargetInput,
                onValueChange = vm::onCustomTargetChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("직접 입력 (%)") },
                placeholder = { Text("예: 7.5 또는 -5") },
                isError = state.customTargetError != null,
                supportingText = state.customTargetError?.let { err -> { Text(err) } },
                // KeyboardType.Text를 사용해 안드로이드 키보드에서 음수(-)와 소수점(.)을 모두 입력 가능하게 함
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        if (state.customTargetError == null) vm.calculate()
                    },
                ),
            )
        }

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                keyboard?.hide()
                focusManager.clearFocus()
                vm.calculate()
            },
            enabled = state.customTargetError == null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = "${formatMonths(state.months)} · 목표 ${formatSignedPct(state.targetPct)} 확률 보기",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ResultScreen(state: UiState, vm: MainViewModel) {
    val symbol = state.selectedSymbol ?: return
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var showCustomTarget by remember { mutableStateOf(false) }
    val hasCustomActive = state.customTargetInput.isNotEmpty() && state.customTargetError == null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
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
                    text = symbol.symbol,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row {
                TextButton(onClick = vm::refresh, enabled = !state.loadingHistory) {
                    Text("새로고침")
                }
                TextButton(onClick = { vm.goToStep(Step.SYMBOL) }) {
                    Text("종목 변경")
                }
            }
        }

        // 기간 즉시 변경 칩
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Presets.months.forEach { m ->
                FilterChip(
                    selected = state.months == m,
                    onClick = { vm.selectMonths(m) },
                    label = { Text(formatMonths(m)) },
                )
            }
        }

        // 목표% 즉시 변경 칩
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Presets.targets.forEach { t ->
                val selected = state.customTargetInput.isEmpty() && abs(state.targetPct - t) < 1e-6
                FilterChip(
                    selected = selected,
                    onClick = {
                        showCustomTarget = false
                        keyboard?.hide()
                        focusManager.clearFocus()
                        vm.selectTargetPreset(t)
                    },
                    label = { Text("목표 +${formatNum(t)}%") },
                )
            }
            FilterChip(
                selected = showCustomTarget || hasCustomActive,
                onClick = {
                    if (showCustomTarget) {
                        showCustomTarget = false
                        keyboard?.hide()
                        focusManager.clearFocus()
                        vm.dismissCustomTargetError()
                    } else {
                        showCustomTarget = true
                    }
                },
                label = {
                    Text(
                        if (hasCustomActive) "직접 (${formatSignedPct(state.targetPct)})" else "직접",
                    )
                },
            )
        }

        if (showCustomTarget) {
            OutlinedTextField(
                value = state.customTargetInput,
                onValueChange = vm::onCustomTargetChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("목표 수익률 직접 입력 (%)") },
                placeholder = { Text("예: 7.5 또는 -5") },
                isError = state.customTargetError != null,
                supportingText = state.customTargetError?.let { err -> { Text(err) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        if (state.customTargetError == null) showCustomTarget = false
                    },
                ),
            )
        }

        when {
            state.loadingHistory -> {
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
            state.errorMessage != null -> {
                ErrorCard(
                    message = state.errorMessage,
                    onRetry = vm::refresh,
                    onChangeSymbol = { vm.goToStep(Step.SYMBOL) },
                )
            }
            state.analysis != null -> {
                val nextMonths = Presets.nextWiderMonths(state.months)
                AnalysisContent(
                    analysis = state.analysis,
                    fetch = state.history,
                    nextWiderMonths = nextMonths,
                    onWidenPeriod = { nextMonths?.let(vm::selectMonths) },
                )
            }
        }

        DisclaimerBanner()
    }
}

@Composable
private fun AnalysisContent(
    analysis: Analysis,
    fetch: FetchResult?,
    nextWiderMonths: Int?,
    onWidenPeriod: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (fetch?.stale == true) {
            InfoBanner(
                text = "네트워크 연결이 원활하지 않아 저장된 캐시 데이터를 표시 중입니다.",
                containerColor = oddsColors.warningContainer,
                contentColor = oddsColors.warning,
            )
        }

        HorizonCard(
            title = "1주일 뒤 (5거래일)",
            targetPct = analysis.targetPct,
            stats = analysis.week,
            today = analysis.today,
            nextWiderMonths = nextWiderMonths,
            onWidenPeriod = onWidenPeriod,
        )

        HorizonCard(
            title = "1달 뒤 (21거래일)",
            targetPct = analysis.targetPct,
            stats = analysis.month,
            today = analysis.today,
            nextWiderMonths = nextWiderMonths,
            onWidenPeriod = onWidenPeriod,
        )

        TodayStateCard(analysis = analysis, fetch = fetch)
    }
}

@Composable
private fun HorizonCard(
    title: String,
    targetPct: Double,
    stats: HorizonStats,
    today: MarketState,
    nextWiderMonths: Int?,
    onWidenPeriod: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "목표 ${formatSignedPct(targetPct)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (stats.n == 0) {
                Text(
                    text = if (stats.baselineN == 0) {
                        "선택한 기간이 짧아 ${stats.horizonDays}거래일 뒤 결과를 잴 수 있는 날이 없어요."
                    } else {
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatPct1(stats.hitProb * 100),
                        fontSize = 34.sp,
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
                    EdgeBadge(edgePctPoints = edge * 100, baselinePct = stats.baselineHitProb * 100)
                }
            }

            if (stats.mode == MatchMode.LOOSE) {
                InfoBanner(
                    text = "정확한 이평선 순서 표본이 적어, 큰 흐름(${today.trend}) + ${today.rsiLabel} 기준으로 넓혀 찾았어요.",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            if (stats.lowSample || stats.clusters <= 3) {
                val msg = if (stats.lowSample) {
                    "표본이 적어요 (${stats.n}일, 독립 구간 ${stats.clusters}회). 우연일 수 있으니 기간을 늘려 참고하세요."
                } else {
                    "연속된 비슷한 날짜가 몰려 있어요 (표본 ${stats.n}일 중 독립 구간 ${stats.clusters}회). 기간을 늘려 확인해 보세요."
                }
                InfoBanner(
                    text = msg,
                    containerColor = oddsColors.warningContainer,
                    contentColor = oddsColors.warning,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiniMetric("단순 상승", formatPct1(stats.upProb * 100), Modifier.weight(1f))
                MiniMetric("중간 도달(종가)", formatPct1(stats.touchProb * 100), Modifier.weight(1f))
                MiniMetric("중앙 수익률", formatSignedPct(stats.median * 100), Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiniMetric("평균 수익률", formatSignedPct(stats.mean * 100), Modifier.weight(1f))
                MiniMetric(
                    "최저 / 최고",
                    "${formatSignedPct(stats.min * 100)} / ${formatSignedPct(stats.max * 100)}",
                    Modifier.weight(2f),
                )
            }

            Text(
                text = "표본 ${stats.n}일 (독립 구간 ${stats.clusters}회) · 95% 신뢰구간 ${formatPct0(stats.ciLow * 100)}~${formatPct0(stats.ciHigh * 100)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EdgeBadge(edgePctPoints: Double, baselinePct: Double) {
    val oddsColors = LocalOddsColors.current
    val (bg, fg) = when {
        edgePctPoints >= 2.0 -> oddsColors.positiveContainer to oddsColors.positive
        edgePctPoints <= -2.0 -> oddsColors.negativeContainer to oddsColors.negative
        else -> oddsColors.neutralContainer to oddsColors.neutral
    }
    Column(horizontalAlignment = Alignment.End) {
        Surface(shape = RoundedCornerShape(8.dp), color = bg) {
            Text(
                text = "평소보다 ${if (edgePctPoints >= 0) "+" else ""}${String.format(Locale.US, "%.1f", edgePctPoints)}%p",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "같은 기간 전체 평균 ${formatPct1(baselinePct)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun TodayStateCard(analysis: Analysis, fetch: FetchResult?) {
    val today: MarketState = analysis.today
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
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
                text = "이평선 배열: ${today.trend} (${today.maOrder})",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "RSI(14): ${String.format(Locale.US, "%.1f", today.rsi)} · ${today.rsiLabel}",
                style = MaterialTheme.typography.bodyMedium,
            )
            RsiGauge(rsi = today.rsi)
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
private fun RsiGauge(rsi: Double) {
    val fraction = (rsi / 100.0).coerceIn(0.0, 1.0).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        ) {
            // 매매 신호 암시를 피하기 위해 중립 정보 색상 사용
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("0", "30", "50", "70", "100").forEach { tick ->
                Text(
                    text = tick,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = "구간 분류: 30 미만(과매도) · 30~50 · 50~70 · 70 이상(과매수)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorCard(
    message: String,
    onRetry: () -> Unit,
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        }
    }
}

@Composable
private fun InfoBanner(text: String, containerColor: Color, contentColor: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
        )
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

private fun formatMonths(months: Int): String = when {
    months >= 12 && months % 12 == 0 -> "${months}개월 (${months / 12}년)"
    else -> "${months}개월"
}

private fun formatNum(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString()
    else String.format(Locale.US, "%.1f", v)

private fun formatPct1(v: Double): String = "${String.format(Locale.US, "%.1f", v)}%"
private fun formatPct0(v: Double): String = "${String.format(Locale.US, "%.0f", v)}%"
private fun formatSignedPct(v: Double): String {
    val sign = if (v > 0) "+" else ""
    return "$sign${String.format(Locale.US, "%.1f", v)}%"
}
