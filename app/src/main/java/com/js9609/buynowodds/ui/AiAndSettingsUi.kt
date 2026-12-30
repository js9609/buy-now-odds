package com.js9609.buynowodds.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.js9609.buynowodds.data.GeminiModels
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import com.js9609.buynowodds.domain.AiStockOpinion
import com.js9609.buynowodds.domain.PeerComparisonReport
import com.js9609.buynowodds.domain.PeerComparisonRow
import com.js9609.buynowodds.ui.ResultFormatters.formatEdgePp
import com.js9609.buynowodds.ui.ResultFormatters.formatHorizonShort
import com.js9609.buynowodds.ui.ResultFormatters.formatMonthsShort
import com.js9609.buynowodds.ui.ResultFormatters.formatPct1
import com.js9609.buynowodds.ui.ResultFormatters.formatPrice
import com.js9609.buynowodds.ui.ResultFormatters.formatSignedPct
import com.js9609.buynowodds.ui.ResultFormatters.formatTargetPct

/** 전체 화면: Gemini API 키(BYOK) 및 모델 설정 오버레이. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsOverlayScreen(
    state: UiState,
    vm: MainViewModel,
) {
    val context = LocalContext.current
    val oddsColors = LocalOddsColors.current
    var apiKeyInput by remember(state.geminiSettings.apiKey) { mutableStateOf(state.geminiSettings.apiKey) }
    var selectedModel by remember(state.geminiSettings.model) { mutableStateOf(state.geminiSettings.model) }
    var showKeyPlain by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "⚙️ 설정 · Gemini AI",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "본인 Gemini API 키로 AI 종합 브리핑과 유사 사업 비교를 쓸 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = vm::closeSettingsSheet,
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text("닫기", fontWeight = FontWeight.Bold)
            }
        }

        // 현재 연결 상태 요약 배너
        val hasKey = state.geminiSettings.hasApiKey
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = if (hasKey) oddsColors.positiveContainer.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        ) {
            Text(
                text = if (hasKey) {
                    "✓ API 키 저장됨 (${state.geminiSettings.maskedKey()}) · 모델: ${GeminiModels.labelFor(state.geminiSettings.model)}"
                } else {
                    "아직 Gemini API 키가 설정되지 않았어요. 키 없이도 기존 앱 기능은 모두 정상 동작해요."
                },
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (hasKey) oddsColors.positive else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 1) API 키 입력 & 연결 테스트 카드
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Gemini API 키",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("AIza... 형식의 API 키") },
                    placeholder = { Text("Google AI Studio에서 발급한 키 붙여넣기") },
                    visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(
                            onClick = { showKeyPlain = !showKeyPlain },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(if (showKeyPlain) "숨김" else "보기", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { vm.testGeminiConnection(apiKeyInput, selectedModel) },
                        enabled = !state.testingGeminiKey && apiKeyInput.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    ) {
                        if (state.testingGeminiKey) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("연결 확인 중...")
                        } else {
                            Text("연결 테스트 · 저장", fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        onClick = { vm.saveGeminiSettings(apiKeyInput, selectedModel) },
                        enabled = !state.testingGeminiKey,
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text("저장만", fontWeight = FontWeight.SemiBold)
                    }
                }

                state.geminiTestMessage?.let { msg ->
                    val ok = state.geminiTestSuccess == true
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (ok) oddsColors.positiveContainer else oddsColors.negativeContainer,
                    ) {
                        Text(
                            text = msg,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (ok) oddsColors.positive else oddsColors.negative,
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        Text("🔑 Google AI Studio 무료 키 발급 →", fontWeight = FontWeight.Bold)
                    }
                    if (state.geminiSettings.hasApiKey) {
                        TextButton(
                            onClick = {
                                apiKeyInput = ""
                                vm.clearGeminiApiKey()
                            },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("키 삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        // 2) 모델 선택 카드 (실시간 조회 + 프리셋 + 직접 입력)
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            val modelList = remember(state.availableGeminiModels) {
                if (state.availableGeminiModels.isNotEmpty()) state.availableGeminiModels else GeminiModels.presets
            }
            var showCustomModel by remember { mutableStateOf(false) }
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
                        text = if (state.availableGeminiModels.isNotEmpty()) {
                            "사용 가능한 모델 (실시간 ${state.availableGeminiModels.size}개)"
                        } else {
                            "사용할 Gemini 모델"
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = { vm.fetchAvailableGeminiModels(apiKeyInput) },
                        enabled = !state.loadingGeminiModels && apiKeyInput.trim().isNotEmpty(),
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        if (state.loadingGeminiModels) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text("내 키 모델 불러오기", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    modelList.forEach { opt ->
                        val active = selectedModel == opt.id
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedModel = opt.id
                                if (apiKeyInput.trim().isNotEmpty()) {
                                    vm.saveGeminiSettings(apiKeyInput, opt.id)
                                }
                            },
                            label = { Text(opt.label) },
                        )
                    }
                    FilterChip(
                        selected = showCustomModel,
                        onClick = { showCustomModel = !showCustomModel },
                        label = { Text("+ 직접 입력") },
                    )
                }
                if (showCustomModel) {
                    OutlinedTextField(
                        value = selectedModel,
                        onValueChange = { selectedModel = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("모델 ID 직접 입력") },
                        placeholder = { Text("예: gemini-3.5-flash-lite, gemini-helium") },
                    )
                }
                val activeNote = modelList.firstOrNull { it.id == selectedModel }?.note
                Text(
                    text = if (activeNote != null && activeNote != selectedModel) "$selectedModel · $activeNote"
                    else "선택된 모델 ID: $selectedModel (404 시 연결 테스트가 사용 가능한 모델로 자동 전환해 드려요)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 3) 보안·호출 안내
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "보안 및 호출 절약 안내",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "• API 키는 이 기기 내부 전용 저장소에만 보관되며, URL이 아닌 HTTP 헤더(x-goog-api-key)로 Google Gemini 서버에만 전송됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 자동 호출하지 않으며, 사용자가 버튼을 누를 때만 호출됩니다. 같은 종목·같은 조건은 세션 캐시로 재사용해 호출을 아낍니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "• 유사 사업 종목 비교 시 Gemini는 후보 제안만 맡고, 모든 수익률·확률·낙폭 계산은 앱이 실제 시세로 직접 검증합니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

/** Step 3 '오늘 확률' 탭: ✨ AI 종합 브리핑 & 🏭 유사 사업(코스피·나스닥) 비교 통합 섹션. */
@Composable
internal fun AiAndPeerSection(
    symbol: SymbolItem,
    state: UiState,
    vm: MainViewModel,
) {
    val hasKey = state.geminiSettings.hasApiKey

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "✨ Gemini AI 분석 · 유사 사업 비교",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = vm::openSettingsSheet,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (hasKey) "⚙️ 모델" else "⚙️ API 키 설정",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { vm.requestAiOpinion(forceRefresh = state.aiOpinion != null) },
                        enabled = !state.loadingAiOpinion,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        if (state.loadingAiOpinion) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("요약 중...", maxLines = 1)
                        } else {
                            Text(
                                text = if (state.aiOpinion != null) "✨ 다시 브리핑" else "✨ AI 종합 의견",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { vm.requestPeerComparison(forceRefresh = state.peerComparison != null) },
                        enabled = !state.loadingPeerComparison,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        if (state.loadingPeerComparison) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("비교 중...", maxLines = 1)
                        } else {
                            Text(
                                text = if (state.peerComparison != null) "🏭 피어 다시 찾기" else "🏭 유사 사업 비교",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (!hasKey) {
                    Text(
                        text = "버튼을 누르면 Gemini API 키 설정 화면으로 바로 이동해요 (Google AI Studio 무료 키 사용 가능).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 1) AI 종합 의견 결과 / 오류
        if (state.aiOpinionError != null) {
            AiErrorCard(
                title = "AI 종합 브리핑 오류",
                message = state.aiOpinionError,
                onRetry = { vm.requestAiOpinion(forceRefresh = true) },
                onOpenSettings = vm::openSettingsSheet,
            )
        } else if (state.aiOpinion != null) {
            AiOpinionCard(opinion = state.aiOpinion, symbolName = symbol.name)
        }

        // 2) 유사 사업(코스피·나스닥) 피어 비교 진행 / 결과 / 오류
        if (state.loadingPeerComparison && state.peerProgressText.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = state.peerProgressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (state.peerComparisonError != null) {
            AiErrorCard(
                title = "유사 사업 종목 비교 오류",
                message = state.peerComparisonError,
                onRetry = { vm.requestPeerComparison(forceRefresh = true) },
                onOpenSettings = vm::openSettingsSheet,
            )
        } else if (state.peerComparison != null) {
            PeerComparisonCard(
                report = state.peerComparison,
                onSelectPeer = vm::selectPeerSymbol,
            )
        }
    }
}

@Composable
private fun AiErrorCard(
    title: String,
    message: String,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = oddsColors.negativeContainer,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = oddsColors.negative,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("다시 시도")
                }
                TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("⚙️ API 설정")
                }
            }
        }
    }
}

@Composable
private fun AiOpinionCard(
    opinion: AiStockOpinion,
    symbolName: String,
) {
    val oddsColors = LocalOddsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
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
                    text = "✨ $symbolName AI 종합 브리핑",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = opinion.stanceTag,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Text(
                text = opinion.headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = opinion.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (opinion.positives.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = oddsColors.positiveContainer.copy(alpha = 0.55f),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "✅ 긍정적 데이터 근거",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.positive,
                        )
                        opinion.positives.forEach { p ->
                            Text(
                                text = "• $p",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (opinion.risks.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = oddsColors.warningContainer.copy(alpha = 0.65f),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "⚠️ 주의할 리스크 · 통계 한계",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = oddsColors.warning,
                        )
                        opinion.risks.forEach { r ->
                            Text(
                                text = "• $r",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (opinion.checkpoints.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "🔎 판단 전 별도 확인할 항목",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    opinion.checkpoints.forEach { c ->
                        Text(
                            text = "• $c",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (opinion.indicatorTip.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                ) {
                    Text(
                        text = "🎯 지표 팁: ${opinion.indicatorTip}",
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Text(
                text = "※ ${GeminiModels.labelFor(opinion.model)} · 기준일 ${opinion.asOf} · 앱이 계산한 과거 통계·지표만으로 정리한 AI 참고 요약이며 최신 실적·뉴스·공시는 미반영입니다(투자 권유 아님).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PeerComparisonCard(
    report: PeerComparisonReport,
    onSelectPeer: (SymbolItem) -> Unit,
) {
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
                    text = "🏭 유사 사업(코스피·나스닥) 동일 조건 비교",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatMonthsShort(report.months)} · ${formatHorizonShort(report.horizonDays)} · ${formatTargetPct(report.targetPct)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (report.businessSummary.isNotBlank()) {
                Text(
                    text = "사업 구조: ${report.businessSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (report.rows.size <= 1) {
                Text(
                    text = "시세가 검증된 유사 사업 종목이 부족해요. '피어 다시 찾기'를 눌러 다시 시도해 보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "동일한 기간·보유기간·목표%·지표로 앱이 직접 계산한 결과예요. 종목을 탭하면 상세 분석으로 이동해요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                report.rows.forEachIndexed { idx, row ->
                    PeerComparisonRowCard(
                        rank = idx + 1,
                        row = row,
                        onClick = { if (!row.isTargetStock) onSelectPeer(row.symbol) },
                    )
                }
            }

            if (report.failedPeers.isNotEmpty()) {
                Text(
                    text = "시세 미확인 제외: ${report.failedPeers.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "※ ${GeminiModels.labelFor(report.model)}가 제안한 동종 업계 후보를 실제 일봉 시세로 검증해 계산했습니다. 과거 통계이며 매수·교체 권유가 아닙니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PeerComparisonRowCard(
    rank: Int,
    row: PeerComparisonRow,
    onClick: () -> Unit,
) {
    val oddsColors = LocalOddsColors.current
    val marketTag = when (row.symbol.market) {
        Market.KR -> "코스피/국장"
        Market.US -> "나스닥/미장"
        Market.CRYPTO -> "코인"
        Market.INDEX -> "지수"
    }
    val probPct = row.stats.hitProb * 100.0
    val probColor = when {
        row.stats.n == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
        !row.reliable -> oddsColors.warning
        (row.stats.edge ?: 0.0) >= 0.05 -> oddsColors.positive
        (row.stats.edge ?: 0.0) <= -0.05 -> oddsColors.negative
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !row.isTargetStock, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (row.isTargetStock) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = if (row.isTargetStock) {
            BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
        } else null,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surface) {
                    Text(
                        text = "${rank}위",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = row.symbol.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (row.isTargetStock) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface,
                        ) {
                            Text(
                                text = if (row.isTargetStock) "현재 종목" else marketTag,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (row.isTargetStock) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = "${row.symbol.symbol} · ${formatPrice(row.close, row.symbol.market)} · ${row.similarityReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (row.stats.n > 0) formatPct1(probPct) else "-",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = probColor,
                    )
                    row.vsTargetStockPp?.let { diff ->
                        val dColor = when {
                            diff >= 2.0 -> oddsColors.positive
                            diff <= -2.0 -> oddsColors.negative
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = "현재 대비 ${formatEdgePp(diff)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = dColor,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val sampleStr = if (row.reliable) {
                    "표본 ${row.stats.n}건 · 독립 ${row.stats.clusters}번"
                } else {
                    "표본 적음(${row.stats.n}건)"
                }
                val maeStr = row.avgMae?.let { " · 평균낙폭 ${formatSignedPct(it * 100.0)}" }.orEmpty()
                val mddStr = row.mdd1y?.let { " · MDD ${formatSignedPct(it * 100.0)}" }.orEmpty()
                Text(
                    text = "$sampleStr$maeStr$mddStr",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!row.isTargetStock) {
                    Text(
                        text = "분석 →",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
