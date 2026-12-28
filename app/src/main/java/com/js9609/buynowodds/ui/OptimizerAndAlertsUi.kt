package com.js9609.buynowodds.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.js9609.buynowodds.alerts.AlertNotifier
import com.js9609.buynowodds.data.AlertRule
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.OptimizationReport
import com.js9609.buynowodds.domain.PresetSignalResult
import com.js9609.buynowodds.domain.SplitPerformance
import com.js9609.buynowodds.domain.StrategyCandidate
import com.js9609.buynowodds.domain.ValidationVerdict
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatMonths
import com.js9609.buynowodds.ui.ResultFormatters.formatMonthsShort
import com.js9609.buynowodds.ui.ResultFormatters.formatPct0
import com.js9609.buynowodds.ui.ResultFormatters.formatPct1
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct

@Composable
internal fun ResultTabSwitch(
    selected: ResultTab,
    onSelect: (ResultTab) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ResultTab.entries.forEach { tab ->
                val active = tab == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                        )
                        .clickable { onSelect(tab) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OptimizerTabContent(
    symbol: SymbolItem,
    state: UiState,
    vm: MainViewModel,
) {
    val context = LocalContext.current
    val oddsColors = LocalOddsColors.current
    var hasNotifPermission by remember { mutableStateOf(AlertNotifier.hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted || AlertNotifier.hasNotificationPermission(context)
    }
    val lifecycleOwner0 = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner0) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = AlertNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner0.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner0.lifecycle.removeObserver(obs) }
    }

    val nextMonths = Presets.nextWiderMonths(state.months)
    val optimizerHorizons = remember(state.selectedHorizons) {
        (Presets.horizons + state.selectedHorizons).distinct().sorted()
    }
    var showMasterPresets by remember(symbol.symbol) { mutableStateOf(false) }
    var showIchimokuPresets by remember(symbol.symbol) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 탐색 대상 보유기간 선택(단일 선택으로 집중 탐색)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "탐색 시점",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(optimizerHorizons, key = { "opt_h_$it" }) { days ->
                    FilterChip(
                        selected = state.optimizerHorizonDays == days,
                        onClick = { vm.selectOptimizerHorizon(days) },
                        label = { Text("${formatHorizonShort(days)} 뒤") },
                    )
                }
            }
        }

        if (!hasNotifPermission && state.enabledAlertCount > 0) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = oddsColors.warningContainer,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "알림 권한이 꺼져 있어요. 상단 🔔 알림에서 권한을 켜야 푸시를 받을 수 있어요.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = oddsColors.warning,
                    )
                    TextButton(onClick = vm::openAlertsSheet) {
                        Text("알림 설정", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        when {
            state.optimizing -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "대가 전략·일목균형표 및 RSI·MACD·볼린저·거래량 변수를 탐색하는 중...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            state.optimizationReport == null -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "투자 대가 5대 전략·일목균형표 기법과 최소 20회 이상 검출된 고승률 조합을 찾아드려요.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = { vm.runOptimization() }) {
                            Text("최적 조건·대가 전략 탐색 시작")
                        }
                    }
                }
            }
            else -> {
                val report: OptimizationReport = state.optimizationReport
                val allPresets = report.masterPresets + report.ichimokuPresets
                val matchedPresets = allPresets.filter { it.todayMatched }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${formatMonthsShort(report.months)} · ${formatHorizonShort(report.horizonDays)} 뒤 목표 ${formatTargetPct(report.targetPct)} 전략 검증",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = buildString {
                                append("총 ${report.evaluatedRules}개 조합 탐색 · 최소 ${report.minSamples}회(독립 시기 ${report.minClusters}번)")
                                if (report.overallBaselineN > 0) {
                                    append(" · 평소 달성률 ${formatPct1(report.overallBaselineProb * 100)}")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                        )
                        if (report.trainStart != null && report.trainEnd != null && report.testStart != null && report.testEnd != null) {
                            Text(
                                text = "앞 70% 탐색(${report.trainStart} ~ ${report.trainEnd}) → 최근 30% 검증(${report.testStart} ~ ${report.testEnd})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                }

                // 오늘 대가·일목 대표 신호 합의 배너
                if (allPresets.isNotEmpty()) {
                    ConsensusBanner(totalCount = allPresets.size, matched = matchedPresets)
                }

                // 1) 1탭 투자 대가 5대 전략 스코어카드 & 알림
                if (report.masterPresets.isNotEmpty()) {
                    PresetGroupCard(
                        title = "🏆 투자 대가 5대 전략 스코어카드",
                        collapsedSubtitle = "미너비니·터틀(20/55)·래리 코너스 RSI(2)·와인스타인 승률·손익비 검증",
                        expandedSubtitle = "각 대가 전략의 과거 승률·손익비·최대낙폭(MAE) 확인 및 원탭 알림",
                        presets = report.masterPresets,
                        symbol = symbol,
                        report = report,
                        state = state,
                        expanded = showMasterPresets,
                        onToggleExpand = { showMasterPresets = !showMasterPresets },
                        onTogglePresetAlert = { preset ->
                            val added = vm.toggleAlertRuleForPreset(preset)
                            if (added && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                }

                // 2) 1탭 일목균형표 4대 기법 즉시 검증 & 알림 등록 카드
                if (report.ichimokuPresets.isNotEmpty()) {
                    PresetGroupCard(
                        title = "☁️ 일목균형표 4대 기법 바로 보기",
                        collapsedSubtitle = "구름 상단 돌파·골든크로스·삼역호전·양운 위 승률 확인 · 알림 등록",
                        expandedSubtitle = "구름 돌파·골든크로스·삼역호전·양운 추세 과거 통계 및 원탭 알림",
                        presets = report.ichimokuPresets,
                        symbol = symbol,
                        report = report,
                        state = state,
                        expanded = showIchimokuPresets,
                        onToggleExpand = { showIchimokuPresets = !showIchimokuPresets },
                        onTogglePresetAlert = { preset ->
                            val added = vm.toggleAlertRuleForPreset(preset)
                            if (added && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                }

                if (report.candidates.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = report.emptyReason ?: "조건을 만족하는 조합을 찾지 못했어요.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (nextMonths != null) {
                                OutlinedButton(onClick = { vm.selectMonths(nextMonths) }) {
                                    Text("${formatMonths(nextMonths)}로 기간 넓혀서 다시 탐색")
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = oddsColors.warningContainer,
                    ) {
                        Text(
                            text = "※ 다양한 변수를 역탐색한 과거 통계이므로 과최적화 위험이 있어요. 앞 70% 탐색뿐 아니라 보지 않은 최근 30% 실전 검증 승률과 독립 시기 수를 꼭 함께 확인하세요.",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = oddsColors.warning,
                        )
                    }

                    report.candidates.forEachIndexed { idx, cand ->
                        val alertId = AlertRule.stableId(symbol.symbol, report.horizonDays, report.targetPct, cand.rule)
                        val registered = state.isAlertRegistered(alertId)
                        StrategyCandidateCard(
                            rank = idx + 1,
                            candidate = cand,
                            registered = registered,
                            onToggleAlert = {
                                val added = vm.toggleAlertRule(cand)
                                if (added && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsensusBanner(
    totalCount: Int,
    matched: List<PresetSignalResult>,
) {
    val oddsColors = LocalOddsColors.current
    val hasMatches = matched.isNotEmpty()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (hasMatches) oddsColors.positiveContainer.copy(alpha = 0.65f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = if (hasMatches) {
                    "오늘 대표 기법 합의: ${totalCount}개 중 ${matched.size}개 충족"
                } else {
                    "오늘 대표 기법 합의: ${totalCount}개 중 충족 없음 (아래에서 알림 등록 가능)"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (hasMatches) oddsColors.positive else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasMatches) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    matched.forEach { p ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            Text(
                                text = "✓ ${p.title}",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = oddsColors.positive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetGroupCard(
    title: String,
    collapsedSubtitle: String,
    expandedSubtitle: String,
    presets: List<PresetSignalResult>,
    symbol: SymbolItem,
    report: OptimizationReport,
    state: UiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onTogglePresetAlert: (PresetSignalResult) -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val matchedCount = presets.count { it.todayMatched }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (matchedCount > 0) {
                            Surface(shape = RoundedCornerShape(6.dp), color = oddsColors.positiveContainer) {
                                Text(
                                    text = "오늘 ${matchedCount}개 충족",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = oddsColors.positive,
                                )
                            }
                        }
                    }
                    Text(
                        text = if (expanded) expandedSubtitle else collapsedSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (expanded) "접기 ▴" else "펼치기 ▾",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (expanded) {
                HorizontalDivider()
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    presets.forEachIndexed { idx, preset ->
                        if (idx > 0) HorizontalDivider()
                        val alertId = AlertRule.stableId(symbol.symbol, report.horizonDays, report.targetPct, preset.rule)
                        val registered = state.isAlertRegistered(alertId)
                        PresetSignalRow(
                            preset = preset,
                            registered = registered,
                            onToggleAlert = { onTogglePresetAlert(preset) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetSignalRow(
    preset: PresetSignalResult,
    registered: Boolean,
    onToggleAlert: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val perf = preset.performance
    val edgePp = perf.edge?.times(100.0)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = preset.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            if (preset.styleTag.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = preset.styleTag,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (preset.todayMatched) oddsColors.positiveContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = if (preset.todayMatched) "오늘 충족!" else "대기 중",
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (preset.todayMatched) oddsColors.positive
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (preset.lowSample) {
                Surface(shape = RoundedCornerShape(6.dp), color = oddsColors.warningContainer) {
                    Text(
                        text = "표본 적음 (${perf.n}회)",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = oddsColors.warning,
                    )
                }
            }
        }
        Text(
            text = if (preset.masterName.isNotBlank()) "${preset.masterName} · ${preset.description}" else preset.description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (perf.n == 0) {
            Text(
                text = "선택한 기간에 해당 신호가 없었어요 (기간을 5년~10년으로 넓혀 보세요).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val edgeText = edgePp?.let { " · 평소 대비 ${formatEdgePp(it)}" }.orEmpty()
            Text(
                text = "달성률 ${formatPct1(perf.hitProb * 100)} (${perf.hits}/${perf.n}회, 시기 ${perf.clusters}번)$edgeText · 평균 ${ResultFormatters.formatSignedPct(perf.meanReturn * 100)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    edgePp != null && edgePp >= 3.0 -> oddsColors.positive
                    edgePp != null && edgePp <= -3.0 -> oddsColors.negative
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            preset.risk?.let { r ->
                val payoffStr = r.payoffRatio?.let { String.format(java.util.Locale.US, "%.2f:1", it) } ?: "-"
                val maeStr = ResultFormatters.formatSignedPct(r.avgMae * 100.0)
                val mfeStr = ResultFormatters.formatSignedPct(r.avgMfe * 100.0)
                Text(
                    text = "손익비 $payoffStr · 보유 중 평균 낙폭 $maeStr / 최대상승 $mfeStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = "오늘: ${preset.todayDetail}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (registered) {
            OutlinedButton(
                onClick = onToggleAlert,
                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
            ) {
                Text("✓ 알림 등록됨 (탭하여 해제)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(
                onClick = onToggleAlert,
                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            ) {
                Text("🔔 ${preset.title} 오면 알림 받기", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyCandidateCard(
    rank: Int,
    candidate: StrategyCandidate,
    registered: Boolean,
    onToggleAlert: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val (verdictBg, verdictFg) = when (candidate.verdict) {
        ValidationVerdict.PASS -> oddsColors.positiveContainer to oddsColors.positive
        ValidationVerdict.HOLD -> oddsColors.neutralContainer to oddsColors.neutral
        ValidationVerdict.WEAK -> oddsColors.warningContainer to oddsColors.warning
        ValidationVerdict.INSUFFICIENT -> oddsColors.warningContainer to oddsColors.warning
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = "#$rank",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Surface(shape = RoundedCornerShape(6.dp), color = verdictBg) {
                    Text(
                        text = candidate.verdict.label,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = verdictFg,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (candidate.todayMatched) oddsColors.positiveContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = if (candidate.todayMatched) "오늘 충족!" else "대기 중",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (candidate.todayMatched) oddsColors.positive
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = candidate.rule.label(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SplitStatBox("전체", candidate.total, Modifier.weight(1f))
                SplitStatBox("앞 70%", candidate.train, Modifier.weight(1f))
                SplitStatBox("최근 30%", candidate.test, Modifier.weight(1f))
            }

            Text(
                text = "전체 ${candidate.total.hits}/${candidate.total.n}일 (독립 시기 ${candidate.total.clusters}번 · 검증 시기 ${candidate.test.clusters}번) · 95% 신뢰 하한 ${formatPct0(candidate.total.ciLow * 100)} · 평균 ${ResultFormatters.formatSignedPct(candidate.total.meanReturn * 100)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (candidate.todayDetails.isNotEmpty()) {
                Text(
                    text = "오늘 수치: ${candidate.todayDetails.joinToString(" · ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (registered) {
                OutlinedButton(
                    onClick = onToggleAlert,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text("✓ 알림 등록됨 (탭하여 해제)", fontWeight = FontWeight.SemiBold)
                }
            } else if (candidate.verdict == ValidationVerdict.WEAK) {
                OutlinedButton(
                    onClick = onToggleAlert,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text("🔔 이 조건 오면 알림 받기 (주의)", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = onToggleAlert,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text("🔔 이 조건 오면 알림 받기", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SplitStatBox(
    label: String,
    perf: SplitPerformance,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (perf.n == 0) "-" else formatPct1(perf.hitProb * 100),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Text(
                text = "${perf.n}일",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            val edgeStr = if (perf.n == 0) "-" else perf.edge?.let { "평소 ${formatEdgePp(it * 100)}" } ?: "-"
            Text(
                text = edgeStr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun AlertsOverlayScreen(
    state: UiState,
    vm: MainViewModel,
) {
    val context = LocalContext.current
    val oddsColors = LocalOddsColors.current
    var hasNotifPermission by remember { mutableStateOf(AlertNotifier.hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted || AlertNotifier.hasNotificationPermission(context)
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = AlertNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "조건 도달 알림 (${state.alertRules.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "하루 2회(12시간 간격) 최신 일봉 기준으로 자동 확인해요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = vm::closeAlertsSheet) {
                    Text("닫기", fontWeight = FontWeight.Bold)
                }
            }

            if (!hasNotifPermission) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = oddsColors.warningContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "알림 권한이 꺼져 있어 백그라운드 푸시가 표시되지 않아요.",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = oddsColors.warning,
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.POST_NOTIFICATIONS,
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                    (context as? android.app.Activity)?.let {
                                        androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                                            it, Manifest.permission.POST_NOTIFICATIONS,
                                        )
                                    } != false
                                ) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                            },
                            border = BorderStroke(1.dp, oddsColors.warning),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = oddsColors.warning),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("권한 허용", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (state.alertRules.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            vm.checkAlertsNow { triggeredList ->
                                for (t in triggeredList) {
                                    AlertNotifier.notifyTriggered(context, t)
                                }
                            }
                        },
                        enabled = !state.checkingAlerts,
                    ) {
                        if (state.checkingAlerts) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = androidx.compose.material3.LocalContentColor.current,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("확인 중...")
                        } else {
                            Text("지금 조건 확인")
                        }
                    }
                    state.alertCheckStatus?.let { status ->
                        Text(
                            text = status,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (state.alertRules.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "등록된 조건 알림이 아직 없어요.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "종목을 선택한 뒤 결과 화면의 [최적 조건 찾기] 탭에서 원하는 조건의 '알림 받기' 버튼을 누르면 매일 일봉 기준으로 조건 충족 여부를 알려드려요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(state.alertRules, key = { it.id }) { rule ->
                        AlertRuleCard(
                            rule = rule,
                            onToggleEnabled = { vm.toggleAlertEnabled(rule.id) },
                            onDelete = { vm.removeAlertRule(rule.id) },
                            onOpenSymbol = { vm.selectSymbol(rule.symbol, openResultImmediately = true) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertRuleCard(
    rule: AlertRule,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit,
    onOpenSymbol: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).clickable(onClick = onOpenSymbol)) {
                    Text(
                        text = "${rule.symbol.name} (${rule.symbol.symbol})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatHorizonShort(rule.horizonDays)} 뒤 목표 ${formatTargetPct(rule.targetPct)} · 과거 ${formatPct1(rule.expectedHitProb * 100)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { onToggleEnabled() },
                )
            }

            Text(
                text = rule.rule.label(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (badgeText, badgeBg, badgeFg) = when (rule.lastMatched) {
                    true -> Triple("조건 충족!", oddsColors.positiveContainer, oddsColors.positive)
                    false -> Triple("대기 중", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                    null -> Triple("미확인", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(
                            text = badgeText,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                        )
                    }
                    rule.lastCheckedDate?.let { d ->
                        Text(
                            text = "기준 $d",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onOpenSymbol, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("분석 보기", fontSize = 12.sp)
                    }
                    TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("삭제", fontSize = 12.sp, color = oddsColors.negative)
                    }
                }
            }

            if (rule.lastDetails.isNotBlank()) {
                HorizontalDivider()
                Text(
                    text = "최근 수치: ${rule.lastDetails}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
