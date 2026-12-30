package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.AiAdvisor
import com.js9609.buynowodds.domain.AiPeerCandidate
import com.js9609.buynowodds.domain.AiPeerSuggestion
import com.js9609.buynowodds.domain.AiStockOpinion
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale

class GeminiException(message: String, val httpCode: Int? = null, cause: Throwable? = null) : Exception(message, cause)

data class GeminiHttpResponse(
    val statusCode: Int,
    val body: String,
)

data class GeminiConnectionResult(
    val resolvedModel: String,
    val message: String,
    val availableModels: List<GeminiModelOption>,
    val autoSwitched: Boolean,
)

interface GeminiHttpClient {
    @Throws(IOException::class)
    fun postJson(
        url: String,
        apiKey: String,
        jsonBody: String,
        cancelToken: CancelToken? = null,
    ): GeminiHttpResponse

    @Throws(IOException::class)
    fun getJson(
        url: String,
        apiKey: String,
        cancelToken: CancelToken? = null,
    ): GeminiHttpResponse = GeminiHttpResponse(404, "")
}

class UrlConnectionGeminiHttpClient(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 35_000,
) : GeminiHttpClient {
    override fun postJson(
        url: String,
        apiKey: String,
        jsonBody: String,
        cancelToken: CancelToken?,
    ): GeminiHttpResponse {
        if (cancelToken?.isCancelled == true) throw RequestCancelledException()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            // API 키는 URL 쿼리가 아닌 HTTP 헤더로 전송해 URL/로그 노출을 원천 차단한다.
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        cancelToken?.onCancel { conn.disconnect() }
        try {
            val payload = jsonBody.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(payload.size)
            conn.outputStream.use { it.write(payload) }

            val code = conn.responseCode
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            return GeminiHttpResponse(statusCode = code, body = body)
        } catch (e: IOException) {
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    override fun getJson(
        url: String,
        apiKey: String,
        cancelToken: CancelToken?,
    ): GeminiHttpResponse {
        if (cancelToken?.isCancelled == true) throw RequestCancelledException()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        cancelToken?.onCancel { conn.disconnect() }
        try {
            val code = conn.responseCode
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            return GeminiHttpResponse(statusCode = code, body = body)
        } catch (e: IOException) {
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Google Gemini REST API(v1beta generateContent + models.list) 경량 클라이언트.
 * - 사용자 본인의 API 키(BYOK)로 내 계정이 실제 호출 가능한 모델 목록을 실시간 조회한다.
 * - 저장된 모델이 종료/미지원(HTTP 404)이면 사용 가능한 최신 텍스트 모델로 자동 폴백한다.
 */
class GeminiClient(
    private val http: GeminiHttpClient = UrlConnectionGeminiHttpClient(),
) {
    /** 현재 API 키로 generateContent 호출 가능한 텍스트 Gemini 모델 목록을 실시간 조회한다. */
    fun listAvailableModels(
        apiKey: String,
        cancelToken: CancelToken? = null,
    ): List<GeminiModelOption> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return emptyList()
        val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"
        val resp = try {
            http.getJson(url = url, apiKey = cleanKey, cancelToken = cancelToken)
        } catch (e: RequestCancelledException) {
            throw e
        } catch (e: IOException) {
            throw GeminiException("Gemini 모델 목록을 불러오지 못했어요. 네트워크를 확인해 주세요.", cause = e)
        }
        if (resp.statusCode !in 200..299) {
            throw mapHttpError(resp.statusCode, resp.body, "models.list")
        }
        return parseAvailableModels(resp.body)
    }

    fun testConnection(
        apiKey: String,
        model: String,
        cancelToken: CancelToken? = null,
    ): String = testConnectionWithDiscovery(apiKey, model, cancelToken).message

    /**
     * 선택한 모델로 연결을 테스트하고, 404(모델 없음/지원 종료) 시 내 키로 실제 호출 가능한 모델 목록을
     * 조회해 동작하는 모델로 자동 전환한다.
     */
    fun testConnectionWithDiscovery(
        apiKey: String,
        preferredModel: String,
        cancelToken: CancelToken? = null,
    ): GeminiConnectionResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiException("Gemini API 키가 설정되어 있지 않아요. 상단 ⚙️ 설정에서 키를 입력해 주세요.")
        }
        val cleanModel = preferredModel.trim().ifBlank { GeminiModels.DEFAULT_MODEL }
        val discovered = runCatching { listAvailableModels(cleanKey, cancelToken) }
            .onFailure { if (it is RequestCancelledException) throw it }
            .getOrDefault(emptyList())

        val pingPrompt = """Respond with pure JSON: {"status":"ok"}"""
        try {
            val text = callGenerateContent(
                apiKey = cleanKey,
                model = cleanModel,
                prompt = pingPrompt,
                temperature = 0.0,
                maxOutputTokens = 64,
                cancelToken = cancelToken,
            )
            if (text.isNotBlank()) {
                return GeminiConnectionResult(
                    resolvedModel = cleanModel,
                    message = "연결 성공 · ${GeminiModels.labelFor(cleanModel)} ($cleanModel)",
                    availableModels = discovered,
                    autoSwitched = false,
                )
            }
        } catch (e: GeminiException) {
            // 404(모델 없음/종료)가 아닌 인증/한도 오류는 즉시 보고
            if (e.httpCode != 404) throw e
        }

        // 404 폴백: 실시간 조회된 모델 + 최신 프리셋 순으로 최대 4개 시도해 실제 동작 모델 자동 선택
        val fallbackIds = buildFallbackCandidates(cleanModel, discovered)
        var lastError: GeminiException? = null
        for (candId in fallbackIds) {
            try {
                val text = callGenerateContent(
                    apiKey = cleanKey,
                    model = candId,
                    prompt = pingPrompt,
                    temperature = 0.0,
                    maxOutputTokens = 64,
                    cancelToken = cancelToken,
                )
                if (text.isNotBlank()) {
                    return GeminiConnectionResult(
                        resolvedModel = candId,
                        message = "연결 성공 · '$cleanModel' 대신 사용 가능한 '$candId' 모델로 자동 전환했어요.",
                        availableModels = discovered,
                        autoSwitched = true,
                    )
                }
            } catch (e: GeminiException) {
                if (e.httpCode != 404) throw e
                lastError = e
            }
        }
        throw lastError ?: GeminiException(
            "선택한 모델($cleanModel)을 찾을 수 없어요. 아래 '사용 가능한 모델 불러오기'에서 다른 모델을 골라 보세요.",
            httpCode = 404,
        )
    }

    fun generateStockOpinion(
        apiKey: String,
        model: String,
        symbol: String,
        asOf: LocalDate,
        prompt: String,
        cancelToken: CancelToken? = null,
    ): AiStockOpinion {
        val (usedModel, rawText) = callGenerateContentWithFallback(
            apiKey = apiKey,
            model = model,
            prompt = prompt,
            temperature = 0.25,
            maxOutputTokens = 1400,
            cancelToken = cancelToken,
        )
        return parseOpinion(symbol = symbol, asOf = asOf, model = usedModel, rawText = rawText)
    }

    fun suggestSimilarPeers(
        apiKey: String,
        model: String,
        symbol: SymbolItem,
        cancelToken: CancelToken? = null,
    ): Pair<String, AiPeerSuggestion> {
        val prompt = AiAdvisor.buildPeerSuggestionPrompt(symbol)
        val (usedModel, rawText) = callGenerateContentWithFallback(
            apiKey = apiKey,
            model = model,
            prompt = prompt,
            temperature = 0.2,
            maxOutputTokens = 1024,
            cancelToken = cancelToken,
        )
        return usedModel to parsePeerSuggestion(rawText = rawText, targetSymbol = symbol.symbol)
    }

    private fun callGenerateContentWithFallback(
        apiKey: String,
        model: String,
        prompt: String,
        temperature: Double,
        maxOutputTokens: Int,
        cancelToken: CancelToken?,
    ): Pair<String, String> {
        val cleanModel = model.trim().ifBlank { GeminiModels.DEFAULT_MODEL }
        try {
            val text = callGenerateContent(apiKey, cleanModel, prompt, temperature, maxOutputTokens, cancelToken)
            return cleanModel to text
        } catch (e: GeminiException) {
            if (e.httpCode != 404) throw e
            val discovered = runCatching { listAvailableModels(apiKey, cancelToken) }
                .onFailure { if (it is RequestCancelledException) throw it }
                .getOrDefault(emptyList())
            val fallbacks = buildFallbackCandidates(cleanModel, discovered)
            for (candId in fallbacks) {
                try {
                    val text = callGenerateContent(apiKey, candId, prompt, temperature, maxOutputTokens, cancelToken)
                    return candId to text
                } catch (e2: GeminiException) {
                    if (e2.httpCode != 404) throw e2
                }
            }
            throw e
        }
    }

    private fun buildFallbackCandidates(
        failedModel: String,
        discovered: List<GeminiModelOption>,
    ): List<String> {
        val ordered = LinkedHashSet<String>()
        for (m in discovered) {
            if (!m.id.equals(failedModel, ignoreCase = true)) ordered.add(m.id)
        }
        for (p in GeminiModels.presets) {
            if (!p.id.equals(failedModel, ignoreCase = true)) ordered.add(p.id)
        }
        return ordered.take(4)
    }

    private fun callGenerateContent(
        apiKey: String,
        model: String,
        prompt: String,
        temperature: Double,
        maxOutputTokens: Int,
        cancelToken: CancelToken?,
    ): String {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiException("Gemini API 키가 설정되어 있지 않아요. 상단 ⚙️ 설정에서 키를 입력해 주세요.")
        }
        val cleanModel = model.trim().ifBlank { GeminiModels.DEFAULT_MODEL }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"

        val body = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    },
                ),
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", temperature)
                    put("maxOutputTokens", maxOutputTokens)
                    put("responseMimeType", "application/json")
                },
            )
        }.toString()

        val resp = try {
            http.postJson(url = url, apiKey = cleanKey, jsonBody = body, cancelToken = cancelToken)
        } catch (e: RequestCancelledException) {
            throw e
        } catch (e: IOException) {
            throw GeminiException("Gemini 서버에 연결하지 못했어요. 네트워크를 확인해 주세요.", cause = e)
        }

        if (resp.statusCode !in 200..299) {
            throw mapHttpError(resp.statusCode, resp.body, cleanModel)
        }

        return extractCandidateText(resp.body)
    }

    internal fun parseAvailableModels(responseBody: String): List<GeminiModelOption> {
        val root = runCatching { JSONObject(responseBody) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("models") ?: return emptyList()
        val out = ArrayList<GeminiModelOption>()
        val excludedTokens = listOf(
            "embedding", "aqa", "imagen", "veo", "lyria", "genie",
            "-image", "-tts", "-live", "audio", "transcribe", "robotics",
            "computer-use", "deep-research", "decision", "omni",
        )
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rawName = safeString(o, "name")
            val id = rawName.removePrefix("models/").trim()
            val lower = id.lowercase(Locale.US)
            if (!lower.startsWith("gemini-")) continue
            if (excludedTokens.any { it in lower }) continue
            val methods = safeStringList(o, "supportedGenerationMethods")
            if ("generateContent" !in methods) continue
            val display = safeString(o, "displayName").ifBlank { GeminiModels.labelFor(id) }
            val desc = safeString(o, "description").take(60)
            out.add(GeminiModelOption(id = id, label = display, note = desc.ifBlank { id }))
        }
        return out
            .distinctBy { it.id }
            .sortedWith(
                compareBy<GeminiModelOption> { modelPreferenceRank(it.id) }
                    .thenByDescending { it.id },
            )
            .take(12)
    }

    private fun modelPreferenceRank(id: String): Int {
        val l = id.lowercase(Locale.US)
        return when {
            l == "gemini-3.5-flash-lite" -> 0
            l == "gemini-helium" -> 1
            l == "gemini-3.8-flash" -> 2
            "flash-lite" in l && "preview" !in l && "exp" !in l -> 3
            "helium" in l -> 4
            "flash" in l && "preview" !in l && "exp" !in l -> 5
            "flash" in l -> 6
            l == "gemini-4-neon" -> 7
            l == "gemini-4-carbon" -> 8
            "pro" in l && "preview" !in l && "exp" !in l -> 9
            else -> 10
        }
    }

    private fun mapHttpError(code: Int, body: String, model: String): GeminiException {
        val apiMsg = runCatching {
            val err = JSONObject(body).optJSONObject("error")
            if (err != null && !err.isNull("message")) err.optString("message", "") else ""
        }.getOrDefault("")
        val lower = apiMsg.lowercase(Locale.US)
        val msg = when {
            code == 401 || code == 403 || (code == 400 && ("api key" in lower || "api_key" in lower)) ->
                "Gemini API 키가 올바르지 않거나 권한이 없어요. ⚙️ 설정에서 키를 다시 확인해 주세요."
            code == 404 ->
                "선택한 모델($model)을 찾을 수 없어요. ⚙️ 설정에서 '사용 가능한 모델 불러오기'를 눌러 보세요."
            code == 429 ->
                "Gemini 무료/분당 호출 한도에 도달했어요. 잠시 후 다시 시도해 주세요."
            code >= 500 ->
                "Gemini 서버가 일시적으로 혼잡해요(HTTP $code). 잠시 후 다시 시도해 주세요."
            else ->
                "Gemini 요청을 처리하지 못했어요(HTTP $code)."
        }
        return GeminiException(msg, httpCode = code)
    }

    internal fun extractCandidateText(responseBody: String): String {
        val root = runCatching { JSONObject(responseBody) }.getOrNull()
            ?: throw GeminiException("Gemini 응답 형식을 해석하지 못했어요.")
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            throw GeminiException("Gemini가 답변을 생성하지 못했어요. 잠시 후 다시 시도해 주세요.")
        }
        val content = candidates.optJSONObject(0)?.optJSONObject("content")
        val parts = content?.optJSONArray("parts")
            ?: throw GeminiException("Gemini 응답에 텍스트가 비어 있어요.")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (!part.isNull("text")) {
                sb.append(part.optString("text", ""))
            }
        }
        val out = sb.toString().trim()
        if (out.isEmpty()) throw GeminiException("Gemini 응답이 비어 있어요.")
        return out
    }

    internal fun parseOpinion(
        symbol: String,
        asOf: LocalDate,
        model: String,
        rawText: String,
    ): AiStockOpinion {
        val json = extractJsonObject(rawText)
            ?: throw GeminiException("AI 종합 의견 JSON 파싱에 실패했어요. 다시 시도해 주세요.")
        val stanceTag = safeString(json, "stanceTag").ifBlank { "통계 참고" }
        val headline = safeString(json, "headline").ifBlank { "현재 지표와 과거 통계 종합 요약" }
        val summary = safeString(json, "summary").ifBlank { headline }
        val positives = safeStringList(json, "positives")
        val risks = safeStringList(json, "risks")
        val checkpoints = safeStringList(json, "checkpoints")
        val indicatorTip = safeString(json, "indicatorTip")
        return AiStockOpinion(
            symbol = symbol,
            asOf = asOf,
            model = model,
            stanceTag = stanceTag,
            headline = headline,
            summary = summary,
            positives = positives,
            risks = risks,
            checkpoints = checkpoints,
            indicatorTip = indicatorTip,
        )
    }

    internal fun parsePeerSuggestion(rawText: String, targetSymbol: String): AiPeerSuggestion {
        val json = extractJsonObject(rawText)
            ?: throw GeminiException("유사 사업 종목 목록 파싱에 실패했어요. 다시 시도해 주세요.")
        val businessSummary = safeString(json, "businessSummary")
        val arr = json.optJSONArray("peers") ?: JSONArray()
        val normTarget = SymbolCatalog.normalizeSymbol(targetSymbol)
        val seen = HashSet<String>()
        seen.add(normTarget)
        val out = ArrayList<AiPeerCandidate>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = safeString(o, "name")
            val rawTicker = safeString(o, "ticker").uppercase(Locale.US)
            if (name.isBlank() || rawTicker.isBlank()) continue
            val marketStr = safeString(o, "market").uppercase(Locale.US)
            val market = when {
                marketStr == "KR" || rawTicker.endsWith(".KS") || rawTicker.endsWith(".KQ") ||
                    SymbolCatalog.isSixDigitKrCode(rawTicker) -> Market.KR
                else -> Market.US
            }
            val normalizedTicker = when {
                market == Market.KR && SymbolCatalog.isSixDigitKrCode(rawTicker) -> "$rawTicker.KS"
                else -> SymbolCatalog.normalizeSymbol(rawTicker)
            }
            if (!seen.add(normalizedTicker)) continue
            val reason = safeString(o, "similarityReason").ifBlank { "유사 산업·사업 구조" }
            out.add(
                AiPeerCandidate(
                    name = name,
                    ticker = normalizedTicker,
                    market = market,
                    similarityReason = reason,
                ),
            )
            if (out.size >= 8) break
        }
        return AiPeerSuggestion(
            businessSummary = businessSummary,
            peers = out,
        )
    }

    private fun extractJsonObject(raw: String): JSONObject? {
        var cleaned = raw.trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            if (cleaned.endsWith("```")) cleaned = cleaned.removeSuffix("```").trim()
        }
        runCatching { return JSONObject(cleaned) }
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull()
        }
        return null
    }

    private fun safeString(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key, "").trim()

    private fun safeStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            if (arr.isNull(i)) continue
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }
}
