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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.js9609.buynowodds.alerts.AlertNotifier
import com.js9609.buynowodds.domain.Analyzer
import com.js9609.buynowodds.domain.CheckSeverity
import com.js9609.buynowodds.domain.FlowCheckItem
import com.js9609.buynowodds.domain.PositionEvaluation
import com.js9609.buynowodds.domain.PositionStatus
import com.js9609.buynowodds.domain.TrackedPosition
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatPct0
import com.js9609.buynowodds.ui.ResultFormatters.formatPrice
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedPct
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct
import java.math.BigDecimal
import kotlin.math.abs

/** Step 1 홈 화면: 추적 중인 가상 보유 종목이 있을 때 1탭 요약 카드를 보여준다. */
@Composable
internal fun HomeTrackedPositionsCard(
    positions: List<TrackedPosition>,
    evaluations: Map<String, PositionEvaluation>,
    onOpenPositions: () -> Unit,
) {
    if (positions.isEmpty()) return
    val oddsColors = LocalOddsColors.current
    val statuses = positions.map { evaluations[it.id]?.status ?: it.lastStatus ?: PositionStatus.ON_TRACK }
    val reached = statuses.count { it == PositionStatus.TARGET_REACHED }
    val broken = statuses.count { it == PositionStatus.FLOW_CHANGED }
    val watch = statuses.count { it == PositionStatus.WATCH_CLOSELY }
    val onTrack = statuses.count { it == PositionStatus.ON_TRACK }

    val highlight = broken > 0 || reached > 0
    val containerColor = when {
        broken > 0 -> oddsColors.negativeContainer.copy(alpha = 0.65f)
        reached > 0 -> oddsColors.positiveContainer.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenPositions),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = if (highlight) {
            BorderStroke(1.dp, if (broken > 0) oddsColors.negative.copy(alpha = 0.45f) else oddsColors.positive.copy(alpha = 0.45f))
        } else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "📌 내 가상 보유 · 매일 추적 (${positions.size}종목)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val parts = buildList {
                    if (reached > 0) add("🎯 목표달성 $reached")
                    if (broken > 0) add("🚨 흐름이탈 $broken")
                    if (watch > 0) add("⚠️ 주의 $watch")
                    if (onTrack > 0) add("✅ 유지 $onTrack")
                }
                Text(
                    text = parts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "점검 →",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Step 3 '오늘 확률' 탭: 1탭 '지금 샀다고 가정하기' 또는 실시간 유지 점검 요약 배너. */
@Composable
internal fun ResultTrackPositionStrip(
    tracked: TrackedPosition?,
    evaluation: PositionEvaluation?,
    horizonDays: Int,
    targetPct: Double,
    onTrackNow: () -> Unit,
    onOpenMonitor: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val context = LocalContext.current
    var hasNotifPermission by remember { mutableStateOf(AlertNotifier.hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted || AlertNotifier.hasNotificationPermission(context)
    }

    if (tracked == null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "📌 지금 샀다고 가정하고 추적하기",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatHorizonShort(horizonDays)} · 목표 ${formatTargetPct(targetPct)} 달성·흐름 이탈을 매일 자동 점검해요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                }
                Button(
                    onClick = {
                        onTrackNow()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("추적 시작", fontWeight = FontWeight.Bold)
                }
            }
        }
    } else {
        val status = evaluation?.status ?: tracked.lastStatus ?: PositionStatus.ON_TRACK
        val retPct = evaluation?.returnPct ?: tracked.lastReturnPct
        val (bg, fg) = statusColors(status)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenMonitor),
            shape = RoundedCornerShape(12.dp),
            color = bg,
            border = BorderStroke(1.dp, fg.copy(alpha = 0.40f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${status.emoji} 가상 보유 추적 중 · ${status.label}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val retStr = retPct?.let { formatSignedPct(it) } ?: "-"
                    val daysStr = evaluation?.let { "${it.tradingDaysHeld}/${tracked.horizonDays}거래일" }
                        ?: "${tracked.horizonDays}거래일 목표"
                    Text(
                        text = "현재 $retStr (목표 ${formatTargetPct(tracked.targetPct)}) · $daysStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onOpenMonitor,
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text("유지 점검 →", fontWeight = FontWeight.ExtraBold, color = fg)
                }
            }
        }
    }
}

/** 전체 화면: 가상 보유('지금 샀다고 가정하기') 매일 추적 · 흐름 이탈 감지 · 유지 체크. */
@Composable
internal fun PositionsOverlayScreen(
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
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = AlertNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val sortedPositions = remember(state.trackedPositions, state.positionEvaluations) {
        state.trackedPositions.sortedWith(
            compareBy<TrackedPosition> { pos ->
                when (state.positionEvaluations[pos.id]?.status ?: pos.lastStatus) {
                    PositionStatus.TARGET_REACHED -> 0
                    PositionStatus.FLOW_CHANGED -> 1
                    PositionStatus.WATCH_CLOSELY -> 2
                    PositionStatus.ON_TRACK -> 3
                    null -> 4
                }
            }.thenByDescending { it.createdAtMillis },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "📌 가상 보유 · 매일 추적",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "목표 도달 · 과거 낙폭 이탈 · 추세 붕괴 · 유지 확률을 매일 점검해요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = vm::closePositionsSheet,
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text("닫기", fontWeight = FontWeight.Bold)
            }
        }

        if (!hasNotifPermission && state.enabledPositionMonitorCount > 0) {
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
                        text = "알림 권한이 꺼져 있어 백그라운드 목표 도달·흐름 이탈 푸시를 받을 수 없어요.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = oddsColors.warning,
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        TextButton(
                            onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("권한 켜기", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (sortedPositions.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "아직 추적 중인 가상 보유 종목이 없어요.",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "관심 종목의 결과 화면에서 '📌 지금 샀다고 가정하고 추적하기'를 누르면 진입 시점 가격·과거 흔들림(MAE)·추세선·확률을 기록하고, 매일 마감 일봉으로 목표 도달과 흐름 이탈을 자동 점검해 드려요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            vm.closePositionsSheet()
                            if (state.selectedSymbol == null) vm.goToStep(Step.SYMBOL)
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(if (state.selectedSymbol == null) "종목 고르러 가기" else "종목 결과로 돌아가기")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "추적 중 ${sortedPositions.size}종목 · 매일 알림 ${state.enabledPositionMonitorCount}개",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        vm.checkPositionsNow(forceRefresh = true) { triggered ->
                            for (ev in triggered) {
                                AlertNotifier.notifyPositionEvent(context, ev)
                            }
                        }
                    },
                    enabled = !state.checkingPositions,
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (state.checkingPositions) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(6.dp))
                        Text("점검 중...")
                    } else {
                        Text("지금 전체 점검", fontWeight = FontWeight.Bold)
                    }
                }
            }

            state.positionCheckStatus?.let { statusMsg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Text(
                        text = statusMsg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(sortedPositions, key = { it.id }) { pos ->
                    TrackedPositionCard(
                        position = pos,
                        evaluation = state.positionEvaluations[pos.id],
                        onToggleDaily = {
                            val turningOn = !pos.dailyMonitorEnabled
                            vm.togglePositionDailyMonitor(pos.id)
                            if (turningOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onUpdate = { price, target, horizon ->
                            vm.updateTrackedPosition(pos.id, price, target, horizon)
                        },
                        onOpenSymbol = { vm.openPositionSymbol(pos) },
                        onRemove = { vm.removeTrackedPosition(pos.id) },
                    )
                }
                item(key = "pos_disclaimer") {
                    Text(
                        text = "※ 과거 통계와 일봉 가격 흐름을 자동 점검해 드리는 도구이며, 매수·매도·보유 권유가 아닙니다. 백그라운드 점검은 네트워크 연결 시 약 12시간 간격으로 실행됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackedPositionCard(
    position: TrackedPosition,
    evaluation: PositionEvaluation?,
    onToggleDaily: () -> Unit,
    onUpdate: (Double, Double, Int) -> Boolean,
    onOpenSymbol: () -> Unit,
    onRemove: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val status = evaluation?.status ?: position.lastStatus ?: PositionStatus.ON_TRACK
    val (statusBg, statusFg) = statusColors(status)
    var editing by remember(position.id) { mutableStateOf(false) }
    var priceInput by remember(position.id, position.entryPrice) {
        mutableStateOf(formatCleanNumber(position.entryPrice))
    }
    var targetInput by remember(position.id, position.targetPct) {
        mutableStateOf(formatCleanNumber(position.targetPct))
    }
    var horizonInput by remember(position.id, position.horizonDays) {
        mutableStateOf(position.horizonDays.toString())
    }
    var editError by remember(position.id) { mutableStateOf<String?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = if (status == PositionStatus.TARGET_REACHED || status == PositionStatus.FLOW_CHANGED) {
            BorderStroke(1.2.dp, statusFg.copy(alpha = 0.55f))
        } else null,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1) 종목명 + 상태 배지 + 매일 알림 스위치
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = position.symbol.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(shape = RoundedCornerShape(6.dp), color = statusBg) {
                            Text(
                                text = "${status.emoji} ${status.label}",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = statusFg,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = "${position.symbol.symbol} · 진입일 ${position.entryDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "매일 점검",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(
                        checked = position.dailyMonitorEnabled,
                        onCheckedChange = { onToggleDaily() },
                    )
                }
            }

            // 2) 현재 수익률 & 목표 진행 바
            val retPct = evaluation?.returnPct ?: position.lastReturnPct
            val retColor = when {
                retPct == null -> MaterialTheme.colorScheme.onSurface
                retPct >= position.targetPct -> oddsColors.positive
                retPct > 0.0 -> oddsColors.positive
                retPct < 0.0 -> oddsColors.negative
                else -> MaterialTheme.colorScheme.onSurface
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column {
                            Text(
                                text = "현재 수익률",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = retPct?.let { formatSignedPct(it) } ?: "-",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = retColor,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "목표 ${formatTargetPct(position.targetPct)} (${formatPrice(position.targetPrice, position.symbol.market)})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = buildString {
                                    append("매수가 ")
                                    append(formatPrice(position.entryPrice, position.symbol.market))
                                    evaluation?.let {
                                        append(" → ")
                                        append(formatPrice(it.currentPrice, position.symbol.market))
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (retPct != null && position.targetPct > 0.0) {
                        val frac = (retPct / position.targetPct).coerceIn(0.0, 1.0).toFloat()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (retPct > 0.0) frac.coerceAtLeast(0.03f) else 0f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (retPct >= position.targetPct) oddsColors.positive else MaterialTheme.colorScheme.primary),
                            )
                        }
                    }

                    if (evaluation != null) {
                        Text(
                            text = "보유 ${evaluation.tradingDaysHeld}/${position.horizonDays}거래일 (남은 ${evaluation.remainingTradingDays}일) · 최고 ${formatSignedPct(evaluation.maxReturnPct)} / 최저 ${formatSignedPct(evaluation.minReturnPct)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 3) 유지해도 될까? 흐름 점검 요약 + 체크리스트
            if (evaluation != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = statusBg.copy(alpha = 0.65f),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "유지 점검: ${evaluation.headline}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = statusFg,
                        )
                        Text(
                            text = evaluation.holdGuidance,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    evaluation.checks.forEach { check ->
                        FlowCheckRow(item = check)
                    }
                }

                if (evaluation.freshHitProb != null || evaluation.remainingGoalHitProb != null) {
                    HorizontalDivider()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        position.entryHitProb?.let { ep ->
                            Text(
                                text = "진입 시 확률 ${formatPct0(ep * 100.0)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        evaluation.freshHitProb?.let { fp ->
                            val d = evaluation.probDeltaPp?.let { " (${formatEdgePp(it)})" }.orEmpty()
                            Text(
                                text = "오늘 기준 ${formatPct0(fp * 100.0)}$d",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (evaluation.remainingGoalHitProb != null && evaluation.remainingGoalSampleN >= 5) {
                            Text(
                                text = "남은 ${evaluation.remainingTradingDays}일 내 목표 도달 ${formatPct0(evaluation.remainingGoalHitProb * 100.0)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = position.lastHeadline.ifBlank { "상단 '지금 전체 점검'을 눌러 최신 일봉 흐름을 점검해 보세요." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 4) 선택적 인라인 수정 폼 (실제 매수 평단가·목표·기간 변경)
            if (editing) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "매수가 · 목표% · 보유 거래일 수정",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = priceInput,
                            onValueChange = { priceInput = it; editError = null },
                            label = { Text("매수가") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1.2f),
                        )
                        OutlinedTextField(
                            value = targetInput,
                            onValueChange = { targetInput = it; editError = null },
                            label = { Text("목표%") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(0.9f),
                        )
                        OutlinedTextField(
                            value = horizonInput,
                            onValueChange = { horizonInput = it.filter { ch -> ch.isDigit() }.take(3); editError = null },
                            label = { Text("거래일") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.9f),
                        )
                    }
                    editError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                editing = false
                                editError = null
                                priceInput = formatCleanNumber(position.entryPrice)
                                targetInput = formatCleanNumber(position.targetPct)
                                horizonInput = position.horizonDays.toString()
                            },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) { Text("취소") }
                        Button(
                            onClick = {
                                val p = priceInput.trim().toDoubleOrNull()
                                val t = targetInput.trim().toDoubleOrNull()
                                val h = horizonInput.trim().toIntOrNull()
                                when {
                                    p == null || !p.isFinite() || p <= 0.0 ->
                                        editError = "0보다 큰 매수가를 입력해 주세요."
                                    t == null || !t.isFinite() || t !in Presets.MIN_TARGET_PCT..Presets.MAX_TARGET_PCT ->
                                        editError = "목표%는 ${Presets.MIN_TARGET_PCT.toInt()}~${Presets.MAX_TARGET_PCT.toInt()} 사이로 입력해 주세요."
                                    h == null || h !in Analyzer.MIN_HORIZON_DAYS..Analyzer.MAX_HORIZON_DAYS ->
                                        editError = "보유 거래일은 1~365일 사이로 입력해 주세요."
                                    else -> {
                                        if (onUpdate(p, t, h)) {
                                            editing = false
                                            editError = null
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) { Text("저장", fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // 5) 하단 액션 바
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onOpenSymbol,
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("분석 보기", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        onClick = { editing = !editing },
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (editing) "수정 닫기" else "매수가 수정",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    TextButton(
                        onClick = onRemove,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "추적 종료",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowCheckRow(item: FlowCheckItem) {
    val oddsColors = LocalOddsColors.current
    val (icon, titleColor) = when (item.severity) {
        CheckSeverity.OK -> "✅" to MaterialTheme.colorScheme.onSurface
        CheckSeverity.CAUTION -> "⚠️" to oddsColors.warning
        CheckSeverity.BROKEN -> "🚨" to oddsColors.negative
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(text = icon, style = MaterialTheme.typography.labelMedium)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = titleColor,
            )
            Text(
                text = item.detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun statusColors(status: PositionStatus): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val oddsColors = LocalOddsColors.current
    return when (status) {
        PositionStatus.TARGET_REACHED -> oddsColors.positiveContainer to oddsColors.positive
        PositionStatus.FLOW_CHANGED -> oddsColors.negativeContainer to oddsColors.negative
        PositionStatus.WATCH_CLOSELY -> oddsColors.warningContainer to oddsColors.warning
        PositionStatus.ON_TRACK -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
}

private fun formatCleanNumber(v: Double): String {
    val clean = if (abs(v) < 1e-9) 0.0 else v
    return BigDecimal.valueOf(clean).stripTrailingZeros().toPlainString()
}
