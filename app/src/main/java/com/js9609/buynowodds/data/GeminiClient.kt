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

interface GeminiHttpClient {
    @Throws(IOException::class)
    fun postJson(
        url: String,
        apiKey: String,
        jsonBody: String,
        cancelToken: CancelToken? = null,
    ): GeminiHttpResponse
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
}

/**
 * Google Gemini REST API(v1beta generateContent) 경량 클라이언트.
 * 사용자 본인의 API 키(BYOK)를 사용해 종목 종합 브리핑과 동종 업계(코스피·나스닥) 유사 종목 후보를 요청한다.
 */
class GeminiClient(
    private val http: GeminiHttpClient = UrlConnectionGeminiHttpClient(),
) {
    fun testConnection(
        apiKey: String,
        model: String,
        cancelToken: CancelToken? = null,
    ): String {
        val text = callGenerateContent(
            apiKey = apiKey,
            model = model,
            prompt = """Respond with pure JSON: {"status":"ok"}""",
            temperature = 0.0,
            maxOutputTokens = 64,
            cancelToken = cancelToken,
        )
        return if (text.isNotBlank()) "연결 성공 · ${GeminiModels.labelFor(model)}" else "응답이 비어 있어요."
    }

    fun generateStockOpinion(
        apiKey: String,
        model: String,
        symbol: String,
        asOf: LocalDate,
        prompt: String,
        cancelToken: CancelToken? = null,
    ): AiStockOpinion {
        val rawText = callGenerateContent(
            apiKey = apiKey,
            model = model,
            prompt = prompt,
            temperature = 0.25,
            maxOutputTokens = 1400,
            cancelToken = cancelToken,
        )
        return parseOpinion(symbol = symbol, asOf = asOf, model = model, rawText = rawText)
    }

    fun suggestSimilarPeers(
        apiKey: String,
        model: String,
        symbol: SymbolItem,
        cancelToken: CancelToken? = null,
    ): AiPeerSuggestion {
        val prompt = AiAdvisor.buildPeerSuggestionPrompt(symbol)
        val rawText = callGenerateContent(
            apiKey = apiKey,
            model = model,
            prompt = prompt,
            temperature = 0.2,
            maxOutputTokens = 1024,
            cancelToken = cancelToken,
        )
        return parsePeerSuggestion(rawText = rawText, targetSymbol = symbol.symbol)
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
                "선택한 모델($model)을 찾을 수 없어요. ⚙️ 설정에서 다른 모델을 선택해 보세요."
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
