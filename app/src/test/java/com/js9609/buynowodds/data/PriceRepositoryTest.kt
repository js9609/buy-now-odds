package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class PriceRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // 중간 인덱스의 adjclose가 null이면 비수정종가와 섞지 않고 건너뛰며, 마지막 인덱스만 close 보완 허용
    private val sampleYahooAdjJson = """
        {
          "chart": {
            "result": [{
              "meta": { "exchangeTimezoneName": "America/New_York" },
              "timestamp": [1704205800, 1704292200, 1704378600, 1704465000],
              "indicators": {
                "quote": [{ "close": [370.0, 368.0, 181.91, 182.5] }],
                "adjclose": [{ "adjclose": [185.0, null, 181.5, null] }]
              }
            }]
          }
        }
    """.trimIndent()

    // 코인/지수처럼 adjclose 자체가 없는 경우 전체를 close로 사용
    private val sampleYahooCloseOnlyJson = """
        {
          "chart": {
            "result": [{
              "meta": { "exchangeTimezoneName": "UTC" },
              "timestamp": [1704153600, 1704240000],
              "indicators": {
                "quote": [{ "close": [42000.0, 43500.0] }]
              }
            }]
          }
        }
    """.trimIndent()

    private val sampleStooqCsv = "\uFEFF" + """
        Date,Open,High,Low,Close,Volume
        2024-01-02,185,186,184,185.5,1000
        2024-01-03,185,186,183,184.0,1000
        2024-01-04,184,185,180,-1,1000
        2024-01-05,181,182,180,181.2,1000
    """.trimIndent()

    @Test fun parseYahooNeverMixesPastAdjCloseWithRawClose() {
        val candles = PriceParsers.parseYahooChartJson(sampleYahooAdjJson)
        assertEquals(3, candles.size)
        assertEquals(LocalDate.of(2024, 1, 2), candles[0].date)
        assertEquals(185.0, candles[0].close, 1e-6)
        // 1월 3일(과거 adjclose null)은 분할 전 raw 368.0과 섞이지 않도록 제외됨
        assertEquals(LocalDate.of(2024, 1, 4), candles[1].date)
        assertEquals(181.5, candles[1].close, 1e-6)
        // 마지막 봉(1월 5일)은 조정계수 1.0이므로 raw 182.5 보완 허용
        assertEquals(LocalDate.of(2024, 1, 5), candles[2].date)
        assertEquals(182.5, candles[2].close, 1e-6)
    }

    @Test fun parseYahooUsesCloseWhenAdjCloseAbsent() {
        val candles = PriceParsers.parseYahooChartJson(sampleYahooCloseOnlyJson)
        assertEquals(2, candles.size)
        assertEquals(42000.0, candles[0].close, 1e-6)
        assertEquals(43500.0, candles[1].close, 1e-6)
    }

    @Test fun parseYahooSearchHandlesExplicitJsonNullWithoutLiteralNullString() {
        val json = """
            {
              "quotes": [
                { "symbol": "PLTR", "shortname": null, "longname": "Palantir Technologies", "quoteType": "EQUITY" },
                { "symbol": "XYZ", "shortname": null, "longname": null, "quoteType": "ETF" },
                { "symbol": "IGNORE", "shortname": "Future", "quoteType": "FUTURE" }
              ]
            }
        """.trimIndent()
        val items = PriceParsers.parseYahooSearchJson(json)
        assertEquals(2, items.size)
        assertEquals("Palantir Technologies", items[0].name)
        assertEquals("XYZ", items[1].name)
    }

    @Test fun parseStooqHandlesBomAndFiltersInvalidRows() {
        val candles = PriceParsers.parseStooqCsv(sampleStooqCsv)
        assertEquals(3, candles.size)
        assertEquals(185.5, candles[0].close, 1e-6)
        assertEquals(181.2, candles[2].close, 1e-6)
        assertTrue(PriceParsers.parseStooqCsv("No data").isEmpty())
        assertTrue(PriceParsers.parseStooqCsv("").isEmpty())
    }

    @Test fun normalizeTickerValidationAndStooqMapping() {
        assertEquals("005930.KS", SymbolCatalog.normalizeSymbol(" 005930 "))
        assertEquals("035720.KQ", SymbolCatalog.normalizeSymbol("035720.kq"))
        assertEquals("AAPL", SymbolCatalog.normalizeSymbol("aapl"))
        assertTrue(SymbolCatalog.isSixDigitKrCode("005930"))
        assertFalse(SymbolCatalog.isTickerLike("삼성전자"))
        assertTrue(SymbolCatalog.isTickerLike("^KS11"))
        assertEquals("005930.KS", SymbolCatalog.findOrCreate("삼성전자").symbol)

        assertEquals("aapl.us", PriceParsers.toStooqSymbol("AAPL"))
        assertEquals("005930.kr", PriceParsers.toStooqSymbol("005930.KS"))
        assertEquals("035720.kr", PriceParsers.toStooqSymbol("035720.KQ"))
        assertEquals("eth.v", PriceParsers.toStooqSymbol("ETH-USD"))
        assertEquals("^kospi", PriceParsers.toStooqSymbol("^KS11"))
    }

    @Test fun yahooHttpErrorImmediatelyFallsBackToStooqWithoutRedundantMaxCall() {
        val cache = FilePriceCache(tempFolder.newFolder("cache"))
        var now = 1_000_000L
        val requestedUrls = ArrayList<String>()
        val fakeHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                requestedUrls.add(url)
                if (url.contains("yahoo.com")) throw IOException("503")
                return sampleStooqCsv
            }
        }
        val repo = PriceRepository(fakeHttp, cache, nowMillis = { now }, cacheTtlMillis = 10_000L)

        val first = repo.getHistory("^KS11")
        assertEquals("Stooq", first.source)
        assertFalse(first.fromCache)
        // Yahoo는 15y 1회만 호출되고 실패 시 range=max를 중복 호출하지 않아야 함
        assertEquals(2, requestedUrls.size)
        assertTrue(requestedUrls[0].contains("%5EKS11"))
        assertTrue(requestedUrls[1].contains("%5Ekospi"))

        now += 5_000L
        val second = repo.getHistory("^KS11")
        assertTrue(second.fromCache)
        assertEquals(2, requestedUrls.size)
    }

    @Test fun yahooShortPrimaryPreservedWhenMaxFallbackFails() {
        val fakeHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = when {
                url.contains("range=15y") -> sampleYahooCloseOnlyJson
                url.contains("range=max") -> throw IOException("429")
                else -> throw IOException("unexpected")
            }
        }
        val repo = PriceRepository(fakeHttp, cache = null)
        val res = repo.getHistory("BTC-USD")
        assertEquals("Yahoo Finance", res.source)
        assertEquals(2, res.candles.size)
    }

    @Test fun forceRefreshBypassesFreshCacheAndFallsBackToStaleOnError() {
        val cache = FilePriceCache(tempFolder.newFolder("cache_force"))
        cache.write(
            "AAPL",
            CachedHistory(
                listOf(Candle(LocalDate.of(2024, 1, 2), 185.0)),
                fetchedAtMillis = 10_000L,
                source = "Yahoo Finance",
            ),
        )
        var httpCalls = 0
        val offlineHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                httpCalls++
                throw IOException("offline")
            }
        }
        val repo = PriceRepository(offlineHttp, cache, nowMillis = { 10_500L }, cacheTtlMillis = 100_000L)
        val res = repo.getHistory("AAPL", forceRefresh = true)
        assertTrue(httpCalls > 0)
        assertTrue(res.fromCache)
        assertTrue(res.stale)
    }

    @Test fun blankSymbolAndAllSourcesFailThrowDataFetchException() {
        val offlineHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = throw IOException("offline")
        }
        val repo = PriceRepository(offlineHttp, cache = null)
        assertThrows(DataFetchException::class.java) { repo.getHistory("   ") }
        assertThrows(DataFetchException::class.java) { repo.getHistory("NOPE") }
    }

    @Test fun fileCacheCollisionFreeAndMonotonicAndCorruptSafe() {
        val dir = tempFolder.newFolder("cache_special")
        val cache = FilePriceCache(dir)
        val c1 = listOf(Candle(LocalDate.of(2024, 1, 2), 100.0))
        val c2 = listOf(Candle(LocalDate.of(2024, 1, 2), 200.0))

        cache.write("^KS11", CachedHistory(c1, fetchedAtMillis = 2000L, source = "Yahoo"))
        cache.write("005930.KS", CachedHistory(c2, fetchedAtMillis = 2000L, source = "Yahoo"))
        assertEquals(100.0, cache.read("^KS11")!!.candles.first().close, 1e-6)
        assertEquals(200.0, cache.read("005930.KS")!!.candles.first().close, 1e-6)

        // 더 과거 타임스탬프로 덮어쓰기 거부
        cache.write("^KS11", CachedHistory(c2, fetchedAtMillis = 1000L, source = "Stale"))
        assertEquals(100.0, cache.read("^KS11")!!.candles.first().close, 1e-6)

        // 손상된 캐시 파일은 예외 대신 null 반환
        File(dir, "BROKEN.csv").writeText("corrupted_header\nnot,a,candle")
        assertNull(cache.read("BROKEN"))
    }

    @Test fun searchSymbolsOfflineDedupAndLimit12() {
        val offlineHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = throw IOException("offline")
        }
        val repo = PriceRepository(offlineHttp, cache = null)
        val local = repo.searchSymbols("삼성")
        assertEquals("005930.KS", local.first().symbol)

        val manyQuotes = (1..20).joinToString(",") { i ->
            """{"symbol":"SYM$i","shortname":"Name $i","quoteType":"EQUITY"}"""
        }
        val onlineHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String =
                if (url.contains("yahoo.com")) {
                    """{"quotes":[{"symbol":"aapl","shortname":"Apple Dup","quoteType":"EQUITY"},$manyQuotes]}"""
                } else {
                    """{"result":{"items":[]}}"""
                }
        }
        val onlineRepo = PriceRepository(onlineHttp, cache = null)
        val merged = onlineRepo.searchSymbols("aapl")
        assertTrue(merged.size <= 15)
        assertEquals(1, merged.count { it.symbol.equals("AAPL", ignoreCase = true) })
        assertNotNull(merged.firstOrNull { it.symbol == "SYM1" })
    }

    @Test fun recentSymbolsStorePersistsOrderAndSanitizesTabs() {
        val store = RecentSymbolsStore(tempFolder.newFile("recent.tsv"), maxItems = 3)
        store.record(SymbolItem("AAPL", "애플\tInc\n", Market.US))
        store.record(SymbolItem("005930.KS", "삼성전자", Market.KR))
        store.record(SymbolItem("AAPL", "애플", Market.US))
        val list = store.load()
        assertEquals(listOf("AAPL", "005930.KS"), list.map { it.symbol })
    }

    @Test fun userPrefsStoreRoundTripAndCorruptSafe() {
        val file = tempFolder.newFile("prefs.tsv")
        val store = UserPrefsStore(file)
        assertEquals(UserPrefs(), store.load())

        val saved = UserPrefs(
            months = 60,
            targetPct = 7.5,
            favorites = listOf(
                SymbolItem("005930.KS", "삼성전자", Market.KR),
                SymbolItem("SCHD", "미국배당다우존스 ETF", Market.US),
            ),
        )
        store.save(saved)
        val loaded = store.load()
        assertEquals(60, loaded.months)
        assertEquals(7.5, loaded.targetPct, 1e-6)
        assertEquals(listOf("005930.KS", "SCHD"), loaded.favorites.map { it.symbol })

        // 손상 파일이어도 기본값으로 안전 복구
        file.writeText("M\tnotanint\nT\tNaN\nF\tbroken")
        val fallback = store.load()
        assertEquals(12, fallback.months)
        assertEquals(5.0, fallback.targetPct, 1e-6)
        assertTrue(fallback.favorites.isEmpty())
    }

    @Test fun koreanAliasSearchWorks() {
        assertEquals("005930.KS", SymbolCatalog.filterLocal("삼전").first().symbol)
        assertEquals("SCHD", SymbolCatalog.filterLocal("슈드").first().symbol)
        assertEquals("086520.KQ", SymbolCatalog.filterLocal("에코프로").first().symbol)
        assertEquals("000660.KS", SymbolCatalog.findOrCreate("하닉").symbol)
    }

    @Test fun expiredCacheFallsBackToStaleWhenForceRefreshFalseAndOffline() {
        val cache = FilePriceCache(tempFolder.newFolder("cache_ttl"))
        cache.write(
            "AAPL",
            CachedHistory(
                listOf(Candle(LocalDate.of(2024, 1, 2), 185.0)),
                fetchedAtMillis = 1_000L,
                source = "Yahoo Finance",
            ),
        )
        val offlineHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = throw IOException("offline")
        }
        val repo = PriceRepository(offlineHttp, cache, nowMillis = { 100_000L }, cacheTtlMillis = 10_000L)
        val res = repo.getHistory("AAPL", forceRefresh = false)
        assertTrue(res.fromCache)
        assertTrue(res.stale)
    }

    @Test fun malformedOrEmptyYahooJsonFallsBackToStooq() {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String =
                if (url.contains("yahoo.com")) "{not-json" else sampleStooqCsv
        }
        val res = PriceRepository(http, cache = null).getHistory("AAPL")
        assertEquals("Stooq", res.source)
        assertEquals(3, res.candles.size)
    }

    @Test fun parseNaverAutoCompleteMapsKoreanKospiKosdaqUsIndexAndCrypto() {
        val naverJson = """
            {
              "result": {
                "items": [
                  { "code": "012450", "name": "한화에어로스페이스", "typeName": "코스피", "nationCode": "KOR", "url": "/domestic/stock/012450/total" },
                  { "code": "277810", "name": "레인보우로보틱스", "typeName": "코스닥", "nationCode": "KOR", "url": "/domestic/stock/277810/total" },
                  { "code": "123456", "name": "코넥스종목", "typeCode": "KONEX", "nationCode": "KOR", "url": "/domestic/stock/123456/total" },
                  { "code": "PLTR", "name": "팔란티어 테크놀로지스", "typeCode": "NASDAQ", "nationCode": "USA", "url": "/worldstock/stock/PLTR.O/total" },
                  { "code": "BRK/B", "name": "버크셔 해서웨이 B", "typeCode": "NYSE", "nationCode": "USA", "url": "/worldstock/stock/BRK.B/total" },
                  { "code": "7203", "name": "도요타자동차", "typeCode": "TYO", "nationCode": "JPN", "url": "/worldstock/stock/7203.T/total" },
                  { "code": "KOSPI", "name": "코스피", "typeCode": "KOSPI", "nationCode": "KOR", "category": "index", "url": "/domestic/index/KOSPI/total" },
                  { "code": "BTC", "name": "비트코인", "category": "coin", "url": "/crypto/UPBIT/BTC" },
                  { "code": "FDUSD", "name": "퍼스트디지털USD", "category": "coin", "url": "/crypto/BINANCE/FDUSD" }
                ]
              }
            }
        """.trimIndent()
        val parsed = PriceParsers.parseNaverAutoCompleteJson(naverJson)
        assertEquals(
            listOf("012450.KS", "277810.KQ", "PLTR", "BRK-B", "^KS11", "BTC-USD", "FDUSD-USD"),
            parsed.map { it.symbol },
        )
        assertEquals(
            listOf(Market.KR, Market.KR, Market.US, Market.US, Market.INDEX, Market.CRYPTO, Market.CRYPTO),
            parsed.map { it.market },
        )
        assertEquals("한화에어로스페이스", parsed[0].name)
        assertEquals("팔란티어 테크놀로지스", parsed[2].name)
    }

    @Test fun searchSymbolsResolvesKoreanNameViaNaverPrimaryAndLegacyAcFallback() {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = when {
                url.contains("front-api/search/autoComplete") -> throw IOException("429")
                url.contains("ac.stock.naver.com") ->
                    """{"items":[{"code":"012450","name":"한화에어로스페이스","typeCode":"KOSPI","nationCode":"KOR"}]}"""
                else -> """{"quotes":[]}"""
            }
        }
        val repo = PriceRepository(http, cache = null)
        val res = repo.searchSymbols("한화에어로")
        assertEquals("012450.KS", res.first().symbol)
        assertEquals("한화에어로스페이스", res.first().name)
    }

    @Test fun userPrefsStorePersistsHorizonsAndHandlesLegacyFileWithoutHLine() {
        val file = tempFolder.newFile("prefs_horizons.tsv")
        val store = UserPrefsStore(file)
        store.save(UserPrefs(months = 60, targetPct = 5.0, horizons = listOf(63, 3, 252, 15)))
        val loaded = store.load()
        assertEquals(listOf(3, 15, 63, 252), loaded.horizons)

        // 기존 v0.3 파일(H 줄 없음)은 기본 [5, 21]로 안전 복원
        file.writeText("M\t12\nT\t5.0\n")
        assertEquals(listOf(5, 21), store.load().horizons)
    }

    @Test fun volumeParsingCacheV2AndLegacyCacheOnlineUpgrade() {
        val yahooWithVol = """
            {
              "chart": {
                "result": [{
                  "meta": { "exchangeTimezoneName": "America/New_York" },
                  "timestamp": [1704205800, 1704220000, 1704292200],
                  "indicators": {
                    "quote": [{ "close": [185.0, 185.2, 186.0], "volume": [55000000, 0, 0] }],
                    "adjclose": [{ "adjclose": [185.0, 185.2, 186.0] }]
                  }
                }]
              }
            }
        """.trimIndent()
        val parsed = PriceParsers.parseYahooChartJson(yahooWithVol)
        // 동일 날짜 중복 스냅샷(2번째 타임스탬프 volume=0)에도 기존 유효 거래량 55,000,000 보존
        assertEquals(2, parsed.size)
        assertEquals(185.2, parsed[0].close, 1e-6)
        assertEquals(55_000_000.0, parsed[0].volume!!, 1e-6)
        assertNull(parsed[1].volume) // 0 거래량은 결측(null) 처리

        val stooqParsed = PriceParsers.parseStooqCsv(sampleStooqCsv)
        assertEquals(1000.0, stooqParsed.first().volume!!, 1e-6)

        // v2 캐시 왕복 시 거래량 보존
        val dir = tempFolder.newFolder("cache_v2")
        val cache = FilePriceCache(dir)
        cache.write("AAPL", CachedHistory(parsed, fetchedAtMillis = 5000L, source = "Yahoo Finance"))
        val readBack = cache.read("AAPL")!!
        assertTrue(readBack.hasVolumeSchema)
        assertEquals(55_000_000.0, readBack.candles[0].volume!!, 1e-6)
        assertNull(readBack.candles[1].volume)

        // 구버전 v0.4 캐시(헤더에 |v2 없음)는 온라인 시 자동 재조회, 오프라인 시 stale 폴백 유지
        File(dir, "OLD.csv").writeText("#Yahoo Finance|9000\n2024-01-02,100.0\n")
        val oldRead = cache.read("OLD")!!
        assertFalse(oldRead.hasVolumeSchema)
        var calls = 0
        val onlineRepo = PriceRepository(
            http = object : HttpClient {
                override fun get(url: String, cancelToken: CancelToken?): String {
                    calls++
                    return yahooWithVol
                }
            },
            cache = cache,
            nowMillis = { 9500L },
            cacheTtlMillis = 100_000L,
        )
        val refreshed = onlineRepo.getHistory("OLD")
        assertTrue(calls >= 1)
        assertFalse(refreshed.fromCache)
        assertEquals(55_000_000.0, refreshed.candles.first().volume!!, 1e-6)
    }

    @Test fun userPrefsStorePersistsIndicatorsAndDefaultsLegacyFile() {
        val file = tempFolder.newFile("prefs_ind.tsv")
        val store = UserPrefsStore(file)
        val custom = setOf(
            com.js9609.buynowodds.domain.IndicatorType.MACD,
            com.js9609.buynowodds.domain.IndicatorType.BOLLINGER,
            com.js9609.buynowodds.domain.IndicatorType.VOLUME,
        )
        store.save(UserPrefs(indicators = custom))
        assertEquals(custom, store.load().indicators)

        // 기존 v0.4 파일(I 줄 없음)은 기본 MA+RSI로 복원
        file.writeText("M\t12\nT\t5.0\nH\t5,21\n")
        assertEquals(com.js9609.buynowodds.domain.IndicatorType.DEFAULT_SET, store.load().indicators)
    }

    @Test fun ohlcRatioScalingAndCacheV3UpgradeFromV2() {
        // 2:1 분할 전 raw close=200, high=210, low=190, adjclose=100 → 고가/저가도 0.5배(105/95)로 조정되어야 함
        val yahooSplitOhlc = """
            {
              "chart": {
                "result": [{
                  "meta": { "exchangeTimezoneName": "UTC" },
                  "timestamp": [1704153600, 1704240000],
                  "indicators": {
                    "quote": [{
                      "high": [210.0, 108.0],
                      "low": [190.0, 98.0],
                      "close": [200.0, 104.0],
                      "volume": [1000000, 2000000]
                    }],
                    "adjclose": [{ "adjclose": [100.0, 104.0] }]
                  }
                }]
              }
            }
        """.trimIndent()
        val parsed = PriceParsers.parseYahooChartJson(yahooSplitOhlc)
        assertEquals(2, parsed.size)
        assertEquals(105.0, parsed[0].high!!, 1e-6)
        assertEquals(95.0, parsed[0].low!!, 1e-6)
        assertEquals(108.0, parsed[1].high!!, 1e-6)
        assertEquals(98.0, parsed[1].low!!, 1e-6)

        // Stooq CSV high/low 파싱 확인
        val stooq = PriceParsers.parseStooqCsv(sampleStooqCsv)
        assertEquals(186.0, stooq[0].high!!, 1e-6)
        assertEquals(184.0, stooq[0].low!!, 1e-6)

        // v3 캐시 왕복 시 high/low 보존 및 v2 구캐시 자동 업그레이드 확인
        val dir = tempFolder.newFolder("cache_v3")
        val cache = FilePriceCache(dir)
        cache.write("NVDA", CachedHistory(parsed, fetchedAtMillis = 5000L, source = "Yahoo Finance"))
        val readBack = cache.read("NVDA")!!
        assertTrue(readBack.hasOhlcSchema)
        assertTrue(readBack.hasVolumeSchema)
        assertEquals(105.0, readBack.candles[0].high!!, 1e-6)
        assertEquals(95.0, readBack.candles[0].low!!, 1e-6)

        File(dir, "V2OLD.csv").writeText("#Yahoo Finance|9000|v2\n2024-01-02,100.0,5000\n")
        val v2 = cache.read("V2OLD")!!
        assertTrue(v2.hasVolumeSchema)
        assertFalse(v2.hasOhlcSchema)
        var calls = 0
        val repo = PriceRepository(
            http = object : HttpClient {
                override fun get(url: String, cancelToken: CancelToken?): String {
                    calls++
                    return yahooSplitOhlc
                }
            },
            cache = cache,
            nowMillis = { 9500L },
            cacheTtlMillis = 100_000L,
        )
        val upgraded = repo.getHistory("V2OLD")
        assertTrue(calls >= 1)
        assertFalse(upgraded.fromCache)
        assertEquals(105.0, upgraded.candles[0].high!!, 1e-6)
    }
}
