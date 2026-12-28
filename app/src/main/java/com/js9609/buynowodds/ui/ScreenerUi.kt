package com.js9609.buynowodds.ui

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.js9609.buynowodds.data.ScreenerUniverse
import com.js9609.buynowodds.domain.EtfBenchmarkStat
import com.js9609.buynowodds.domain.EtfComparisonVerdict
import com.js9609.buynowodds.domain.ScreenerReport
import com.js9609.buynowodds.domain.ScreenerStockResult
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatMonthsShort
import com.js9609.buynowodds.ui.ResultFormatters.formatNum
import com.js9609.buynowodds.ui.ResultFormatters.formatPct1
import com.js9609.buynowodds.ui.ResultFormatters.formatPrice
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedPct
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun MarketScreenerScreen(
    state: UiState,
    vm: MainViewModel,
) {
    val oddsColors = LocalOddsColors.current
    val report: ScreenerReport? = state.screenerReport

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 상단 바
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🏆 목표 적합 종목 · ETF 비교",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = state.screenerUniverse.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = vm::rescanScreener,
                        enabled = !state.screenerScanning,
                    ) {
                        Text("↻ 재스캔", fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = vm::closeScreener) {
                        Text("닫기", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 유니버스 선택 스위치: 한국 Top 30 | 나스닥 Top 30 | ★ 즐겨찾기
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ScreenerUniverse.entries.forEach { u ->
                        val active = state.screenerUniverse == u
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                )
                                .clickable { vm.selectScreenerUniverse(u) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = u.shortLabel,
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

            // 컴팩트 목표 조건 바 (캐시 완료 후 변경 시 0ms 즉시 재순위화)
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                ScreenerChipRow(label = "과거") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Presets.months) { m ->
                            FilterChip(
                                selected = state.months == m,
                                onClick = { vm.selectMonths(m) },
                                label = { Text(formatMonthsShort(m)) },
                            )
                        }
                    }
                }
                ScreenerChipRow(label = "시점") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Presets.horizons) { days ->
                            FilterChip(
                                selected = state.screenerHorizonDays == days,
                                onClick = { vm.selectScreenerHorizon(days) },
                                label = { Text("${formatHorizonShort(days)} 뒤") },
                            )
                        }
                    }
                }
                ScreenerChipRow(label = "목표") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Presets.targets) { t ->
                            val selected = abs(state.targetPct - t) < 1e-6
                            FilterChip(
                                selected = selected,
                                onClick = { vm.selectTargetPreset(t) },
                                label = { Text("+${formatNum(t)}%") },
                            )
                        }
                    }
                }
                ScreenerChipRow(label = "지표") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(Presets.indicators) { ind ->
                            FilterChip(
                                selected = ind in state.selectedIndicators,
                                onClick = { vm.toggleIndicator(ind) },
                                label = { Text(ind.shortLabel) },
                            )
                        }
                    }
                }
            }

            if (state.screenerScanning) {
                val total = state.screenerProgressTotal.coerceAtLeast(1)
                val progress = (state.screenerProgressDone.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "${state.screenerUniverse.shortLabel} + 대표 ETF 스캔 중... (${state.screenerProgressDone}/${state.screenerProgressTotal})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "조회 중: ${state.screenerCurrentName} · 첫 스캔 후 6시간 캐시로 조건 변경은 즉시 반영돼요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                return@Column
            }

            if (report == null) return@Column

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                // 1) 대표 ETF 벤치마크 기준표 (SPY · QQQ · QLD · KODEX 200)
                if (report.etfBenchmarks.isNotEmpty()) {
                    item(key = "etf_benchmark_section") {
                        EtfBenchmarkSummaryCard(
                            benchmarks = report.etfBenchmarks,
                            months = report.months,
                            horizonDays = report.horizonDays,
                            targetPct = report.targetPct,
                        )
                    }
                }

                // 2) 스캔 요약 배너
                item(key = "screener_summary") {
                    val hasQqq = report.etfBenchmarks.any { it.symbol.symbol.equals("QQQ", true) }
                    val qqqPct = report.etfBenchmarks.firstOrNull { it.symbol.symbol.equals("QQQ", true) }
                        ?.let { formatPct1(it.referenceHitProb * 100.0) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${report.universe.title} 분석 완료 (${report.analyzedCount}/${report.totalRequested}종목)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = if (hasQqq && qqqPct != null) {
                                    "신뢰 표본(10일↑·3시기↑) 중 QQQ($qqqPct) 상회 ${report.reliableBeatsQqqCount}개 · QLD까지 상회 ${report.reliableBeatsQldCount}개"
                                } else {
                                    "신뢰 표본(10일↑·3시기↑)을 상단에, 보수적 신뢰 하한 + 평소 우위 순으로 정렬했어요."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                            )
                        }
                    }
                }

                if (report.rankedStocks.isEmpty()) {
                    item(key = "screener_empty") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (report.universe == ScreenerUniverse.FAVORITES) {
                                        "즐겨찾기한 종목이 없어요. 종목 검색 화면에서 ★ 별표를 눌러 관심종목을 추가해 보세요."
                                    } else {
                                        "분석 가능한 종목 데이터가 없어요. 네트워크를 확인하거나 기간을 넓혀 다시 스캔해 보세요."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (report.universe != ScreenerUniverse.FAVORITES) {
                                    OutlinedButton(onClick = vm::rescanScreener) {
                                        Text("다시 스캔하기")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = report.rankedStocks,
                        key = { _, item -> item.symbol.symbol },
                    ) { idx, item ->
                        ScreenerStockCard(
                            rank = idx + 1,
                            item = item,
                            onClick = { vm.selectScreenerSymbol(item.symbol) },
                        )
                    }
                }

                item(key = "screener_disclaimer") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = oddsColors.warningContainer,
                    ) {
                        Text(
                            text = "※ 대표 시총 상위 30종목 기준 과거 일봉 통계이며 투자 권유가 아닙니다. 개별 종목은 ETF보다 변동성·실적 리스크가 크므로 손익비와 낙폭(MAE·MDD)을 함께 확인하세요.",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = oddsColors.warning,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenerChipRow(
    label: String,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(30.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
internal fun EtfBenchmarkSummaryCard(
    benchmarks: List<EtfBenchmarkStat>,
    months: Int,
    horizonDays: Int,
    targetPct: Double,
    stockHitProb: Double? = null,
    stockName: String? = null,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (stockName != null) {
                    "📊 대표 ETF와 직접 비교 (${formatMonthsShort(months)} · ${formatHorizonShort(horizonDays)} 뒤 · ${formatTargetPct(targetPct)})"
                } else {
                    "📊 대표 ETF 기준표 (${formatMonthsShort(months)} · ${formatHorizonShort(horizonDays)} 뒤 · ${formatTargetPct(targetPct)})"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (stockName != null) {
                    "$stockName 오늘 기준 확률과 대표 ETF의 같은 기간 평균(무조건 매수) 달성률을 비교해요."
                } else {
                    "개별 종목 대신 대표 ETF를 같은 기간 아무 날이나 샀을 때의 목표 달성률과 낙폭이에요."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            benchmarks.forEach { etf ->
                val diffPp = stockHitProb?.let { (it - etf.referenceHitProb) * 100.0 }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = etf.symbol.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (etf.isLeveraged) {
                                Surface(shape = RoundedCornerShape(4.dp), color = oddsColors.warningContainer) {
                                    Text(
                                        text = "2× 레버리지",
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = oddsColors.warning,
                                    )
                                }
                            }
                        }
                        val mddTxt = etf.mdd1y?.let { "1년 MDD ${formatSignedPct(it * 100.0)}" } ?: ""
                        val maeTxt = etf.avgMae?.let { "평균낙폭 ${formatSignedPct(it * 100.0)}" } ?: ""
                        val sub = listOf(
                            "평균 ${formatSignedPct(etf.baselineMeanReturn * 100.0)}",
                            maeTxt,
                            mddTxt,
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatPct1(etf.referenceHitProb * 100.0),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        if (diffPp != null) {
                            val color = when {
                                diffPp >= 3.0 -> oddsColors.positive
                                diffPp <= -3.0 -> oddsColors.negative
                                else -> oddsColors.neutral
                            }
                            Text(
                                text = "종목 ${formatEdgePp(diffPp)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = color,
                            )
                        } else if (etf.todayN > 0) {
                            Text(
                                text = "오늘 ${formatPct1(etf.todayHitProb * 100.0)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (benchmarks.any { it.isLeveraged }) {
                Text(
                    text = "※ QLD는 나스닥 2배 레버리지 ETF로 목표 달성률은 높지만 하락 시 손실·MDD도 약 2배 커집니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenerStockCard(
    rank: Int,
    item: ScreenerStockResult,
    onClick: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val (verdictBg, verdictFg) = when (item.etfVerdict) {
        EtfComparisonVerdict.BEATS_ALL_INCL_QLD -> oddsColors.positiveContainer to oddsColors.positive
        EtfComparisonVerdict.BEATS_SPY_QQQ -> oddsColors.positiveContainer to oddsColors.positive
        EtfComparisonVerdict.BEATS_SPY_ONLY -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        EtfComparisonVerdict.BELOW_BENCHMARK -> oddsColors.neutralContainer to oddsColors.neutral
        EtfComparisonVerdict.LOW_SAMPLE -> oddsColors.warningContainer to oddsColors.warning
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (item.reliable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "#$rank",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (item.reliable) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.symbol.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${item.symbol.symbol} · ${formatPrice(item.close, item.symbol.market)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (item.stats.n == 0) "-" else formatPct1(item.stats.hitProb * 100.0),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (item.reliable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    item.stats.edge?.let { e ->
                        val ePp = e * 100.0
                        Text(
                            text = "평소 ${formatEdgePp(ePp)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                ePp >= 3.0 -> oddsColors.positive
                                ePp <= -3.0 -> oddsColors.negative
                                else -> oddsColors.neutral
                            },
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = verdictBg) {
                    Text(
                        text = item.etfVerdict.label,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = verdictFg,
                    )
                }
                item.vsKodexPp?.let { EtfDeltaChip("vs KODEX200", it) }
                item.vsSpyPp?.let { EtfDeltaChip("vs SPY", it) }
                item.vsQqqPp?.let { EtfDeltaChip("vs QQQ", it) }
                item.vsQldPp?.let { EtfDeltaChip("vs QLD", it) }
            }

            val risk = item.stats.risk
            val payoffStr = risk?.payoffRatio?.let { String.format(Locale.US, "손익비 %.2f:1", it) } ?: "손익비 -"
            val maeStr = risk?.let { "평균낙폭 ${formatSignedPct(it.avgMae * 100.0)}" } ?: ""
            val mddStr = item.mdd1y?.let { "1년 MDD ${formatSignedPct(it * 100.0)}" } ?: ""
            val metaLine = listOf(
                "표본 ${item.stats.hits}/${item.stats.n}일(시기 ${item.stats.clusters}번)",
                "평균 ${formatSignedPct(item.stats.mean * 100.0)}",
                payoffStr,
                maeStr,
                mddStr,
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "오늘: ${item.todaySummary}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "상세 분석 →",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun EtfDeltaChip(label: String, deltaPp: Double) {
    val oddsColors = LocalOddsColors.current
    val (bg, fg) = when {
        deltaPp >= 2.0 -> oddsColors.positiveContainer.copy(alpha = 0.7f) to oddsColors.positive
        deltaPp <= -2.0 -> oddsColors.negativeContainer.copy(alpha = 0.7f) to oddsColors.negative
        else -> oddsColors.neutralContainer to oddsColors.neutral
    }
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(
            text = "$label ${formatEdgePp(deltaPp)}",
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}
