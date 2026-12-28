package com.js9609.buynowodds.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.HorizonStats
import com.js9609.buynowodds.domain.RelativeStrengthPoint
import com.js9609.buynowodds.domain.RelativeStrengthReport
import com.js9609.buynowodds.domain.RiskMetrics
import com.js9609.buynowodds.domain.StockDiagnostics
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatPct0
import com.js9609.buynowodds.ui.ResultFormatters.formatPct1
import com.js9609.buynowodds.ui.ResultFormatters.formatPrice
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedPct
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun DiagnosticsTabContent(
    symbol: SymbolItem,
    state: UiState,
    vm: MainViewModel,
) {
    val analysis = state.analysis
    val diag = state.diagnostics

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1) 손익비·기대값·보유 중 흔들림(MAE/MFE)·국면별 승률 카드
        if (analysis != null && analysis.horizons.isNotEmpty()) {
            val activeHorizonDays = state.diagnosticsHorizonDays?.takeIf { d ->
                analysis.horizons.any { it.horizonDays == d }
            } ?: analysis.horizons.last().horizonDays
            val activeStats = analysis.statsFor(activeHorizonDays) ?: analysis.horizons.last()

            if (analysis.horizons.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "진단 시점",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(analysis.horizons, key = { "diag_h_${it.horizonDays}" }) { h ->
                            FilterChip(
                                selected = h.horizonDays == activeStats.horizonDays,
                                onClick = { vm.selectDiagnosticsHorizon(h.horizonDays) },
                                label = { Text("${formatHorizonShort(h.horizonDays)} 뒤") },
                            )
                        }
                    }
                }
            }

            RiskExpectancyCard(
                stats = activeStats,
                targetPct = analysis.targetPct,
                aboveMa200Today = diag?.aboveMa200,
            )
        }

        // 2) 종목 건강 진단: 52주 위치 · 변동성(ATR 14) · 1년 MDD · 변동성 참고 가격대
        if (diag != null) {
            StockHealthCard(diag = diag, market = symbol.market)
            // 3) 시장 대비 상대강도 (RS vs 코스피 / S&P 500 / 비트코인)
            RelativeStrengthCard(
                report = diag.relativeStrength,
                loading = state.loadingBenchmark,
                symbol = symbol,
            )
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "종목 진단 데이터를 계산할 수 있는 일봉 데이터가 부족해요.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 4) 대표 ETF(SPY · QQQ · QLD · KODEX 200)와 동일 목표 직접 비교
        if (state.loadingEtfBenchmarks && state.etfBenchmarks.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "SPY · QQQ · QLD 대표 ETF와 같은 조건으로 비교하는 중...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (state.etfBenchmarks.isNotEmpty() && analysis != null) {
            val activeH = state.diagnosticsHorizonDays?.takeIf { d ->
                analysis.horizons.any { it.horizonDays == d }
            } ?: analysis.horizons.last().horizonDays
            val activeStats = analysis.statsFor(activeH) ?: analysis.horizons.last()
            EtfBenchmarkSummaryCard(
                benchmarks = state.etfBenchmarks,
                months = analysis.months,
                horizonDays = activeStats.horizonDays,
                targetPct = analysis.targetPct,
                stockHitProb = if (activeStats.n > 0) activeStats.hitProb else null,
                stockName = symbol.name,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RiskExpectancyCard(
    stats: HorizonStats,
    targetPct: Double,
    aboveMa200Today: Boolean?,
) {
    val oddsColors = LocalOddsColors.current
    val risk: RiskMetrics? = stats.risk
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
                    text = "손익비 · 보유 중 흔들림 (${formatHorizonShort(stats.horizonDays)} 뒤)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "유사일 ${stats.n}건",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (risk == null || stats.n == 0) {
                Text(
                    text = "과거 유사일 표본이 없어 손익비와 보유 중 낙폭을 계산할 수 없어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            if (stats.lowSample) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = oddsColors.warningContainer,
                ) {
                    Text(
                        text = "표본이 ${stats.n}건으로 적어 손익비·낙폭 수치의 변동 폭이 클 수 있어요.",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = oddsColors.warning,
                    )
                }
            }

            // 핵심 3지표: 손익비 · 수익 팩터 · 1회 기대수익
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val payoffStr = risk.payoffRatio?.let { String.format(Locale.US, "%.2f : 1", it) } ?: "-"
                val payoffColor = when {
                    risk.payoffRatio == null -> MaterialTheme.colorScheme.onSurface
                    risk.payoffRatio >= 1.5 -> oddsColors.positive
                    risk.payoffRatio < 1.0 -> oddsColors.negative
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val pfStr = risk.profitFactor?.let { String.format(Locale.US, "%.2f", it) } ?: "-"
                val pfColor = when {
                    risk.profitFactor == null -> MaterialTheme.colorScheme.onSurface
                    risk.profitFactor >= 1.3 -> oddsColors.positive
                    risk.profitFactor < 1.0 -> oddsColors.negative
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val expPct = risk.expectancy * 100.0
                val expColor = when {
                    expPct > 0.5 -> oddsColors.positive
                    expPct < -0.5 -> oddsColors.negative
                    else -> MaterialTheme.colorScheme.onSurface
                }
                KpiBox("손익비", payoffStr, "이긴날÷진날", payoffColor, Modifier.weight(1f))
                KpiBox("수익 팩터", pfStr, "총이익÷총손실", pfColor, Modifier.weight(1f))
                KpiBox("기대 수익", formatSignedPct(expPct), "1회 평균", expColor, Modifier.weight(1f))
            }

            // 이긴 날 평균 vs 진 날 평균
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    color = oddsColors.positiveContainer.copy(alpha = 0.65f),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Text("상승 마감 평균", style = MaterialTheme.typography.labelSmall, color = oddsColors.positive)
                        Text(
                            text = risk.avgWin?.let { formatSignedPct(it * 100.0) } ?: "-",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.positive,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    color = oddsColors.negativeContainer.copy(alpha = 0.65f),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Text("하락 마감 평균", style = MaterialTheme.typography.labelSmall, color = oddsColors.negative)
                        Text(
                            text = risk.avgLoss?.let { formatSignedPct(it * 100.0) } ?: "-",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.negative,
                        )
                    }
                }
            }

            HorizontalDivider()

            // 보유 중 흔들림 (MAE vs MFE)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "보유 중 장중 흔들림 (MAE ↔ MFE)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                val maxAbs = maxOf(abs(risk.avgMae), abs(risk.avgMfe), 0.02)
                val maeFrac = (abs(risk.avgMae) / maxAbs).coerceIn(0.04, 1.0).toFloat()
                val mfeFrac = (abs(risk.avgMfe) / maxAbs).coerceIn(0.04, 1.0).toFloat()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "평균 최대낙폭 ${formatSignedPct(risk.avgMae * 100.0)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.negative,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(maeFrac)
                                    .fillMaxHeight()
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(oddsColors.negative),
                            )
                        }
                        Text(
                            text = "중앙값 ${formatSignedPct(risk.medianMae * 100.0)} · 최악 ${formatSignedPct(risk.worstMae * 100.0)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "평균 최대상승 ${formatSignedPct(risk.avgMfe * 100.0)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.positive,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(mfeFrac)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(oddsColors.positive),
                            )
                        }
                        Text(
                            text = "중앙값 ${formatSignedPct(risk.medianMfe * 100.0)} · 최고 ${formatSignedPct(risk.bestMfe * 100.0)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "과거 유사일 진입 후 ${formatHorizonShort(stats.horizonDays)} 보유하는 동안, 중간에 평균 ${formatSignedPct(risk.avgMae * 100.0)}까지 흔들렸고 장중 평균 ${formatSignedPct(risk.avgMfe * 100.0)}까지 올라갔어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 200일선 기준 상승장 vs 하락장 국면별 목표 달성률 비교
            if (risk.bullRegimeN > 0 || risk.bearRegimeN > 0) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "장기 추세(200일선) 국면별 목표(${formatTargetPct(targetPct)}) 달성률",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        if (aboveMa200Today != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (aboveMa200Today) oddsColors.positiveContainer else oddsColors.negativeContainer,
                            ) {
                                Text(
                                    text = if (aboveMa200Today) "현재: 상승 국면" else "현재: 하락 국면",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (aboveMa200Today) oddsColors.positive else oddsColors.negative,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RegimeSplitBox(
                            title = "200일선 위 (상승장)",
                            n = risk.bullRegimeN,
                            prob = risk.bullRegimeHitProb,
                            highlight = aboveMa200Today == true,
                            modifier = Modifier.weight(1f),
                        )
                        RegimeSplitBox(
                            title = "200일선 아래 (하락장)",
                            n = risk.bearRegimeN,
                            prob = risk.bearRegimeHitProb,
                            highlight = aboveMa200Today == false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RegimeSplitBox(
    title: String,
    n: Int,
    prob: Double?,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = if (highlight) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = prob?.let { formatPct1(it * 100.0) } ?: "-",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "${n}일 표본",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StockHealthCard(
    diag: StockDiagnostics,
    market: Market,
) {
    val oddsColors = LocalOddsColors.current
    val posFrac = diag.position52w.coerceIn(0.0, 1.0).toFloat()
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
                    text = "종목 건강 진단",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "기준일 ${diag.asOf}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 52주 가격 위치 바
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (diag.rangeDays >= 240) "52주 가격 위치" else "최근 ${diag.rangeDays}거래일 위치",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "상위 ${formatPct0((1.0 - diag.position52w) * 100.0)} · 위치 ${formatPct0(diag.position52w * 100.0)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val totalW = maxWidth
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(posFrac.coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Box(
                            modifier = Modifier
                                .offset(x = (totalW * posFrac - 5.dp).coerceIn(0.dp, (totalW - 10.dp).coerceAtLeast(0.dp)))
                                .size(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.onPrimary),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "저점 ${formatPrice(diag.low52w, market)} (${formatSignedPct(diag.fromLow52wPct * 100.0)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "고점 ${formatPrice(diag.high52w, market)} (${formatSignedPct(diag.fromHigh52wPct * 100.0)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 변동성·MDD 3칸 KPI
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val atrPctStr = diag.atr14Pct?.let { "±${formatPct1(it * 100.0)}" } ?: "-"
                val atrSub = diag.atr14?.let { formatPrice(it, market) } ?: "14일 평균"
                val volStr = diag.annualizedVolatility?.let { formatPct1(it * 100.0) } ?: "-"
                val mddStr = diag.mdd1y?.let { formatSignedPct(it * 100.0) } ?: "-"
                KpiBox("일간 변동(ATR)", atrPctStr, atrSub, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                KpiBox("연 변동성", volStr, "60일 연환산", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                KpiBox("1년 최대낙폭", mddStr, "고점→저점", oddsColors.negative, Modifier.weight(1f))
            }

            // ATR(14) 변동성 기반 참고 가격대
            if (diag.atr14 != null && diag.atr14 > 0.0) {
                val lowerRef = (diag.close - diag.atr14 * 1.5).coerceAtLeast(0.0)
                val upperRef = diag.close + diag.atr14 * 2.0
                val lowerPct = (lowerRef - diag.close) / diag.close * 100.0
                val upperPct = (upperRef - diag.close) / diag.close * 100.0
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "변동성(ATR 14) 기준 참고 가격 범위",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "-1.5 ATR: ${formatPrice(lowerRef, market)} (${formatSignedPct(lowerPct)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = oddsColors.negative,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "+2.0 ATR: ${formatPrice(upperRef, market)} (${formatSignedPct(upperPct)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = oddsColors.positive,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Text(
                            text = "※ 최근 14일 평균 변동폭 기반 단순 통계 범위이며 매매·손절 추천이 아닙니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RelativeStrengthCard(
    report: RelativeStrengthReport?,
    loading: Boolean,
    symbol: SymbolItem,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (report != null) "시장 대비 상대강도 (vs ${report.benchmarkName})" else "시장 대비 상대강도 (RS)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                report?.primaryPoint?.let { p ->
                    val exPp = p.excessReturn * 100.0
                    val (bg, fg, tag) = when {
                        exPp >= 3.0 -> Triple(oddsColors.positiveContainer, oddsColors.positive, "시장 강세")
                        exPp <= -3.0 -> Triple(oddsColors.negativeContainer, oddsColors.negative, "시장 약세")
                        else -> Triple(oddsColors.neutralContainer, oddsColors.neutral, "시장 유사")
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
                        Text(
                            text = tag,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = fg,
                        )
                    }
                }
            }

            when {
                loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "기준 지수 데이터를 불러와 상대강도를 계산하는 중...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                report == null || report.points.isEmpty() -> {
                    Text(
                        text = "${symbol.name}의 기준 지수 비교 데이터를 불러오지 못했어요 (오프라인이거나 기간이 짧음).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Text(
                        text = "${symbol.name} 수익률에서 ${report.benchmarkName}(${report.benchmarkSymbol}) 수익률을 뺀 초과성과예요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    report.points.forEach { pt ->
                        RelativeStrengthRow(pt = pt)
                    }
                }
            }
        }
    }
}

@Composable
private fun RelativeStrengthRow(pt: RelativeStrengthPoint) {
    val oddsColors = LocalOddsColors.current
    val exPp = pt.excessReturn * 100.0
    val color = when {
        exPp >= 2.0 -> oddsColors.positive
        exPp <= -2.0 -> oddsColors.negative
        else -> oddsColors.neutral
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = pt.label,
            modifier = Modifier.width(42.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "종목 ${formatSignedPct(pt.stockReturn * 100.0)} · 지수 ${formatSignedPct(pt.benchmarkReturn * 100.0)}",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatEdgePp(exPp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
            color = color,
        )
    }
}

@Composable
private fun KpiBox(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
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
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
