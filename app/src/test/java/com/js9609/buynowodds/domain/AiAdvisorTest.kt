package com.js9609.buynowodds.domain

import com.js9609.buynowodds.data.CancelToken
import com.js9609.buynowodds.data.GeminiClient
import com.js9609.buynowodds.data.GeminiException
import com.js9609.buynowodds.data.GeminiHttpClient
import com.js9609.buynowodds.data.GeminiHttpResponse
import com.js9609.buynowodds.data.GeminiSettings
import com.js9609.buynowodds.data.GeminiSettingsStore
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.SymbolItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class AiAdvisorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleCandles(days: Int = 320, slope: Double = 0.25): List<Candle> {
        val start = LocalDate.of(2024, 1, 2)
        return (0 until days).map { i ->
            val p = 100.0 + i * slope + (if (i % 7 == 0) -1.5 else 0.5)
            Candle(
                date = start.plusDays(i.toLong()),
                close = p.coerceAtLeast(10.0),
                volume = 1_000_000.0 + (i % 5) * 150_000.0,
                high = (p * 1.015).coerceAtLeast(10.5),
                low = (p * 0.985).coerceAtLeast(9.5),
            )
        }
    }

    @Test
    fun settingsStoreRoundTripAndMaskingNeverLeaksFullKey() {
        val file = tempFolder.newFile("gemini_settings.json")
        val store = GeminiSettingsStore(file)
        assertFalse(store.load().hasApiKey)

        val saved = store.save(GeminiSettings(apiKey = "  AIzaSyTestSecretKey1234  ", model = "gemini-2.5-pro"))
        assertEquals("AIzaSyTestSecretKey1234", saved.apiKey)
        assertEquals("gemini-2.5-pro", saved.model)
        assertEquals(saved, store.load())
        assertEquals("AIza••••••••1234", saved.maskedKey())
        assertFalse(saved.maskedKey().contains("TestSecret"))
    }

    @Test
    fun geminiClientSendsApiKeyViaHeaderAndParsesCodeFencedOpinionAndPeers() {
        var capturedUrl = ""
        var capturedKey = ""
        var callCount = 0
        val fakeHttp = object : GeminiHttpClient {
            override fun postJson(
                url: String,
                apiKey: String,
                jsonBody: String,
                cancelToken: CancelToken?,
            ): GeminiHttpResponse {
                capturedUrl = url
                capturedKey = apiKey
                callCount++
                val text = if (callCount == 1) {
                    """
                    ```json
                    {
                      "stanceTag": "통계 우위·주의 동반",
                      "headline": "정배열 유지 중이나 표본과 낙폭 확인 필요",
                      "summary": "과거 유사 구간 달성률이 평소보다 높지만 보유 중 변동폭도 존재해요.",
                      "positives": ["목표 달성률 68%", "200일선 위 상승 추세"],
                      "risks": ["보유 중 평균 낙폭 -4.2%"],
                      "checkpoints": ["최근 실적 공시 확인"],
                      "indicatorTip": "일목균형표와 RSI가 안정적인 변별력을 보였어요."
                    }
                    ```
                    """.trimIndent()
                } else {
                    """
                    {
                      "businessSummary": "메모리·파운드리 반도체 제조 기업",
                      "peers": [
                        {"name": "삼성전자", "ticker": "005930.KS", "market": "KR", "similarityReason": "자기 자신은 제외되어야 함"},
                        {"name": "SK하이닉스", "ticker": "000660", "market": "KR", "similarityReason": "HBM·DRAM 메모리 핵심 경쟁사"},
                        {"name": "마이크론", "ticker": "MU", "market": "US", "similarityReason": "글로벌 DRAM·NAND 메모리 제조사"}
                      ]
                    }
                    """.trimIndent()
                }
                val resp = JSONObject().put(
                    "candidates",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "content",
                            JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", text))),
                        ),
                    ),
                ).toString()
                return GeminiHttpResponse(200, resp)
            }
        }

        val client = GeminiClient(fakeHttp)
        val opinion = client.generateStockOpinion(
            apiKey = "AIzaKeyHeaderOnly9999",
            model = "gemini-2.5-flash",
            symbol = "005930.KS",
            asOf = LocalDate.of(2026, 12, 29),
            prompt = "test",
        )
        assertFalse("API key must NOT appear in URL", capturedUrl.contains("AIza"))
        assertEquals("AIzaKeyHeaderOnly9999", capturedKey)
        assertEquals("통계 우위·주의 동반", opinion.stanceTag)
        assertEquals(2, opinion.positives.size)
        assertEquals(1, opinion.risks.size)

        val (_, peers) = client.suggestSimilarPeers(
            apiKey = "AIzaKeyHeaderOnly9999",
            model = "gemini-3.5-flash-lite",
            symbol = SymbolItem("005930.KS", "삼성전자", Market.KR),
        )
        assertEquals("메모리·파운드리 반도체 제조 기업", peers.businessSummary)
        assertEquals("Self-ticker 005930.KS must be filtered out", 2, peers.peers.size)
        assertEquals("000660.KS", peers.peers[0].ticker)
        assertEquals(Market.KR, peers.peers[0].market)
        assertEquals("MU", peers.peers[1].ticker)
        assertEquals(Market.US, peers.peers[1].market)
    }

    @Test
    fun liveModelDiscoveryAndAuto404FallbackSwitchesToWorkingModel() {
        val fakeHttp = object : GeminiHttpClient {
            override fun getJson(url: String, apiKey: String, cancelToken: CancelToken?): GeminiHttpResponse {
                val modelsJson = """
                    {
                      "models": [
                        {"name": "models/gemini-embedding-2", "displayName": "Embedding", "supportedGenerationMethods": ["embedContent"]},
                        {"name": "models/gemini-3-pro-image", "displayName": "Image", "supportedGenerationMethods": ["generateContent"]},
                        {"name": "models/gemini-4-carbon", "displayName": "Gemini 4 Carbon", "supportedGenerationMethods": ["generateContent"]},
                        {"name": "models/gemini-3.5-flash-lite", "displayName": "Gemini 3.5 Flash-Lite", "supportedGenerationMethods": ["generateContent"]}
                      ]
                    }
                """.trimIndent()
                return GeminiHttpResponse(200, modelsJson)
            }

            override fun postJson(
                url: String,
                apiKey: String,
                jsonBody: String,
                cancelToken: CancelToken?,
            ): GeminiHttpResponse {
                // 종료된 2.5-flash 요청은 404, 자동 폴백된 3.5-flash-lite 요청은 200 반환
                if (url.contains("gemini-2.5-flash")) {
                    return GeminiHttpResponse(404, """{"error":{"message":"Model not found"}}""")
                }
                val resp = JSONObject().put(
                    "candidates",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "content",
                            JSONObject().put(
                                "parts",
                                org.json.JSONArray().put(JSONObject().put("text", """{"status":"ok"}""")),
                            ),
                        ),
                    ),
                ).toString()
                return GeminiHttpResponse(200, resp)
            }
        }

        val client = GeminiClient(fakeHttp)
        val res = client.testConnectionWithDiscovery("AIzaValidKey12345", "gemini-2.5-flash")
        assertTrue("Should auto-switch from 404 deprecated model", res.autoSwitched)
        assertEquals("gemini-3.5-flash-lite", res.resolvedModel)
        assertEquals(2, res.availableModels.size)
        assertEquals("gemini-3.5-flash-lite", res.availableModels[0].id)
        assertEquals("gemini-4-carbon", res.availableModels[1].id)
    }

    @Test
    fun geminiClientMapsAuthAndRateLimitErrorsToHelpfulKoreanMessages() {
        val fake401 = object : GeminiHttpClient {
            override fun postJson(url: String, apiKey: String, jsonBody: String, cancelToken: CancelToken?) =
                GeminiHttpResponse(403, """{"error":{"message":"API key not valid"}}""")
        }
        try {
            GeminiClient(fake401).testConnection("bad-key", "gemini-3.5-flash-lite")
            fail("Expected GeminiException")
        } catch (e: GeminiException) {
            assertEquals(403, e.httpCode)
            assertTrue(e.message!!.contains("API 키"))
        }

        val fake429 = object : GeminiHttpClient {
            override fun postJson(url: String, apiKey: String, jsonBody: String, cancelToken: CancelToken?) =
                GeminiHttpResponse(429, """{"error":{"message":"Resource exhausted"}}""")
        }
        try {
            GeminiClient(fake429).testConnection("ok-key", "gemini-3.5-flash-lite")
            fail("Expected GeminiException")
        } catch (e: GeminiException) {
            assertEquals(429, e.httpCode)
            assertTrue(e.message!!.contains("한도"))
        }
    }

    @Test
    fun buildFactsJsonAndRankPeersComputeIdenticalCriteriaComparison() {
        val targetCandles = sampleCandles(days = 320, slope = 0.20)
        val strongPeerCandles = sampleCandles(days = 320, slope = 0.55)
        val targetSym = SymbolItem("005930.KS", "삼성전자", Market.KR)
        val peerSym = SymbolItem("000660.KS", "SK하이닉스", Market.KR)

        val analysis = Analyzer.analyze(targetCandles, months = 12, targetPct = 5.0, horizonDays = listOf(21))
        val diag = Diagnostics.analyzeStock(targetCandles)
        val fitness = IndicatorFitness.evaluate(targetCandles, months = 12, horizonDays = 21, targetPct = 5.0)
        val factsStr = AiAdvisor.buildFactsJson(
            symbol = targetSym,
            analysis = analysis,
            diagnostics = diag,
            fitness = fitness,
            etfBenchmarks = emptyList(),
            optimization = null,
        )
        val facts = JSONObject(factsStr)
        assertEquals("005930.KS", facts.getString("symbol"))
        assertEquals(1, facts.getJSONArray("horizons").length())
        assertNotNull(facts.optJSONObject("diagnostics"))
        assertNotNull(facts.optJSONObject("indicatorFitness"))

        val peerCand = AiPeerCandidate("SK하이닉스", "000660.KS", Market.KR, "HBM·DRAM 경쟁사")
        val report = AiAdvisor.rankPeers(
            targetSymbol = targetSym,
            targetCandles = targetCandles,
            businessSummary = "메모리 반도체 제조",
            model = "gemini-2.5-flash",
            verifiedPeers = listOf(peerCand to (peerSym to strongPeerCandles)),
            failedPeers = listOf("가짜종목(FAKE)"),
            months = 12,
            horizonDays = 21,
            targetPct = 5.0,
            indicators = IndicatorType.DEFAULT_SET,
        )
        assertEquals(2, report.rows.size)
        assertTrue(report.rows.any { it.isTargetStock })
        val peerRow = report.rows.first { !it.isTargetStock }
        assertEquals("000660.KS", peerRow.symbol.symbol)
        assertNotNull("Peer delta vs target stock should be computed", peerRow.vsTargetStockPp)
        assertEquals(listOf("가짜종목(FAKE)"), report.failedPeers)
    }
}
