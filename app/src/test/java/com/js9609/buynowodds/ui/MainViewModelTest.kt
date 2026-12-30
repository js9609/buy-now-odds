package com.js9609.buynowodds.ui

import com.js9609.buynowodds.data.CancelToken
import com.js9609.buynowodds.data.HttpClient
import com.js9609.buynowodds.data.Market
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.SymbolItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

import com.js9609.buynowodds.data.CachedHistory
import com.js9609.buynowodds.data.FilePriceCache
import com.js9609.buynowodds.data.UserPrefs
import com.js9609.buynowodds.data.UserPrefsStore
import com.js9609.buynowodds.domain.Candle
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun yahooSeriesJson(days: Int = 260, base: Double = 100.0): String {
        val start = LocalDate.of(2023, 1, 1)
        val ts = (0 until days).map { start.plusDays(it.toLong()).toEpochDay() * 86400L }
        val prices = (0 until days).map { base + it * 0.5 }
        return """
            {
              "chart": {
                "result": [{
                  "meta": { "exchangeTimezoneName": "UTC" },
                  "timestamp": [${ts.joinToString(",")}],
                  "indicators": {
                    "quote": [{ "close": [${prices.joinToString(",")}] }],
                    "adjclose": [{ "adjclose": [${prices.joinToString(",")}] }]
                  }
                }]
              }
            }
        """.trimIndent()
    }

    @Test fun threeStepFlowAndBackNavigationAndNoStaleAnalysisOnReentry() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson()
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)

        // Step 1 -> Step 2 (prefetch)
        vm.goToStep(Step.CONFIG) // 종목 미선택 시 무시
        assertEquals(Step.SYMBOL, vm.state.value.step)

        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US))
        assertEquals(Step.CONFIG, vm.state.value.step)
        advanceUntilIdle()
        assertNotNull(vm.state.value.history)

        // Step 2 -> Step 3
        vm.calculate()
        assertEquals(Step.RESULT, vm.state.value.step)
        assertEquals(12, vm.state.value.analysis!!.months)
        assertEquals(5.0, vm.state.value.analysis!!.targetPct, 1e-6)

        // Step 3 -> Step 2, 기간/목표 변경 후 goToStep(RESULT) 시 이전 analysis가 아닌 새 값 계산
        assertTrue(vm.navigateBack())
        assertEquals(Step.CONFIG, vm.state.value.step)
        vm.selectMonths(3)
        vm.selectTargetPreset(10.0)
        assertNull(vm.state.value.analysis)

        vm.goToStep(Step.RESULT)
        assertEquals(Step.RESULT, vm.state.value.step)
        assertEquals(3, vm.state.value.analysis!!.months)
        assertEquals(10.0, vm.state.value.analysis!!.targetPct, 1e-6)

        // Back: RESULT -> CONFIG -> SYMBOL -> false
        assertTrue(vm.navigateBack())
        assertEquals(Step.CONFIG, vm.state.value.step)
        assertTrue(vm.navigateBack())
        assertEquals(Step.SYMBOL, vm.state.value.step)
        assertFalse(vm.navigateBack())
    }

    @Test fun customTargetBoundariesAndClearRestoresLastPreset() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson()
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US))
        advanceUntilIdle()
        vm.selectTargetPreset(3.0)
        vm.calculate()

        vm.onCustomTargetChange("7.5")
        assertNull(vm.state.value.customTargetError)
        assertEquals(7.5, vm.state.value.targetPct, 1e-6)
        assertEquals(7.5, vm.state.value.analysis!!.targetPct, 1e-6)

        vm.onCustomTargetChange("-50")
        assertNull(vm.state.value.customTargetError)
        assertEquals(-50.0, vm.state.value.targetPct, 1e-6)

        vm.onCustomTargetChange("500")
        assertNull(vm.state.value.customTargetError)
        assertEquals(500.0, vm.state.value.targetPct, 1e-6)

        vm.onCustomTargetChange("-50.1")
        assertNotNull(vm.state.value.customTargetError)
        vm.onCustomTargetChange("500.1")
        assertNotNull(vm.state.value.customTargetError)
        vm.onCustomTargetChange("abc")
        assertNotNull(vm.state.value.customTargetError)
        vm.onCustomTargetChange("NaN")
        assertNotNull(vm.state.value.customTargetError)
        vm.onCustomTargetChange("-")
        assertNull(vm.state.value.customTargetError)
        assertTrue(vm.state.value.isCustomTargetIncomplete)
        assertFalse(vm.state.value.canSubmitTarget)

        // ± 부호 토글 검증
        vm.onCustomTargetChange("7.5")
        vm.toggleCustomTargetSign()
        assertEquals("-7.5", vm.state.value.customTargetInput)
        assertEquals(-7.5, vm.state.value.targetPct, 1e-6)
        vm.toggleCustomTargetSign()
        assertEquals("7.5", vm.state.value.customTargetInput)
        assertEquals(7.5, vm.state.value.targetPct, 1e-6)

        // Step 3에서 직접 입력창을 닫으면 미완료/오류 정리
        vm.onCustomTargetChange("abc")
        assertNotNull(vm.state.value.customTargetError)
        vm.dismissCustomTargetError()
        assertNull(vm.state.value.customTargetError)
        assertTrue(vm.state.value.canSubmitTarget)

        // 빈 문자열로 지우면 마지막 프리셋(3.0%)으로 복원 + 즉시 재계산
        vm.onCustomTargetChange("")
        assertNull(vm.state.value.customTargetError)
        assertEquals(3.0, vm.state.value.targetPct, 1e-6)
        assertEquals(3.0, vm.state.value.analysis!!.targetPct, 1e-6)
    }

    @Test fun marketFilterPreservesRemoteSearchResultsAndKoreanSubmitSelectsCatalogItem() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String =
                if (url.contains("search")) {
                    """{"quotes":[{"symbol":"PLTR","shortname":"Palantir","quoteType":"EQUITY"}]}"""
                } else {
                    yahooSeriesJson()
                }
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)

        vm.onQueryChange("PLTR")
        advanceUntilIdle()
        assertTrue(vm.state.value.searchResults.any { it.symbol == "PLTR" })

        // 시장 필터 전환 후에도 원격 결과 유지
        vm.onMarketFilter(Market.US)
        assertTrue(vm.state.value.searchResults.any { it.symbol == "PLTR" })
        vm.onMarketFilter(Market.KR)
        assertTrue(vm.state.value.searchResults.none { it.symbol == "PLTR" })
        vm.onMarketFilter(null)
        assertTrue(vm.state.value.searchResults.any { it.symbol == "PLTR" })

        // 한글명 입력 후 검색 제출 시 실제 삼성전자(005930.KS) 선택
        vm.onQueryChange("삼성전자")
        vm.submitSearch()
        assertEquals("005930.KS", vm.state.value.selectedSymbol?.symbol)
    }

    @Test fun refreshFailureClearsHistorySoChipTapCannotResurrectStaleData() = runTest(testDispatcher) {
        var shouldFail = false
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                if (shouldFail) throw IOException("network down")
                return yahooSeriesJson()
            }
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US))
        advanceUntilIdle()
        vm.calculate()
        assertNotNull(vm.state.value.analysis)

        shouldFail = true
        vm.refresh()
        advanceUntilIdle()
        assertNotNull(vm.state.value.errorMessage)
        assertNull(vm.state.value.history)
        assertNull(vm.state.value.analysis)

        // 오류 화면에서 칩 탭해도 구데이터가 되살아나지 않음
        vm.selectMonths(6)
        assertNull(vm.state.value.analysis)
        assertNotNull(vm.state.value.errorMessage)
    }

    @Test fun rapidSymbolSwitchingKeepsLatestSelection() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = when {
                url.contains("AAA") -> yahooSeriesJson(base = 100.0)
                else -> yahooSeriesJson(base = 500.0)
            }
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm.selectSymbol(SymbolItem("AAA", "AAA", Market.US))
        vm.selectSymbol(SymbolItem("BBB", "BBB", Market.US))
        advanceUntilIdle()
        assertEquals("BBB", vm.state.value.selectedSymbol?.symbol)
        assertEquals(500.0, vm.state.value.history!!.candles.first().close, 1e-6)
    }

    @Test fun favoriteToggleOneTapResultAndMemoryCacheReuse() = runTest(testDispatcher) {
        var httpCalls = 0
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                httpCalls++
                return yahooSeriesJson()
            }
        }
        val vm = MainViewModel(PriceRepository(http), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        val aapl = SymbolItem("AAPL", "애플", Market.US)

        vm.toggleFavorite(aapl)
        assertTrue(vm.state.value.isFavorite("AAPL"))

        // 즐겨찾기 1탭 바로 결과 진입
        vm.selectSymbol(aapl, openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(Step.RESULT, vm.state.value.step)
        assertNotNull(vm.state.value.analysis)
        assertEquals(1, httpCalls)

        // 종목 변경 후 다시 선택 시 세션 메모리 캐시 재사용(추가 HTTP 0회)
        vm.goToStep(Step.SYMBOL)
        vm.selectSymbol(aapl, openResultImmediately = true)
        assertEquals(Step.RESULT, vm.state.value.step)
        assertNotNull(vm.state.value.analysis)
        assertEquals(1, httpCalls)

        // 결과 포맷터 및 공유 텍스트 검증
        val analysis = vm.state.value.analysis!!
        val takeaway = ResultFormatters.buildTakeawaySentence(analysis)
        assertTrue(takeaway.isNotBlank())
        val share = ResultFormatters.buildShareText(aapl, analysis)
        assertTrue(share.contains("AAPL") && share.contains("투자 권유가 아닙니다"))
        assertEquals("58,400원", ResultFormatters.formatPrice(58400.0, Market.KR))
        assertEquals("$185.40", ResultFormatters.formatPrice(185.4, Market.US))
        assertEquals("$0.5432", ResultFormatters.formatPrice(0.5432, Market.CRYPTO))
    }

    @Test fun memoryCacheHitCancelsInFlightFetchAndExpiresByTtl() = runTest(testDispatcher) {
        var now = 10_000L
        var callsA = 0
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = when {
                url.contains("AAA") -> { callsA++; yahooSeriesJson(base = 100.0) }
                else -> yahooSeriesJson(base = 999.0)
            }
        }
        val vm = MainViewModel(
            repository = PriceRepository(http),
            ioDispatcher = testDispatcher,
            searchDebounceMs = 0L,
            nowMillis = { now },
            memoryCacheTtlMillis = 10_000L,
        )
        val a = SymbolItem("AAA", "AAA", Market.US)
        val b = SymbolItem("BBB", "BBB", Market.US)

        // 1) A 로드하여 메모리 캐시에 적재
        vm.selectSymbol(a, openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(1, callsA)

        // 2) 미캐시 B 선택(요청 아직 대기 중, loadingHistory == true) → 완료 전 A 1탭 재선택
        vm.selectSymbol(b, openResultImmediately = false)
        assertTrue(vm.state.value.loadingHistory)
        vm.selectSymbol(a, openResultImmediately = true)
        // 즉시 로딩 해제 및 A 분석 완료, 이후 idle을 돌려도 B 응답이 A를 덮어쓰지 않음!
        assertFalse(vm.state.value.loadingHistory)
        assertNotNull(vm.state.value.analysis)
        advanceUntilIdle()
        assertEquals("AAA", vm.state.value.selectedSymbol?.symbol)
        assertEquals(100.0, vm.state.value.history!!.candles.first().close, 1e-6)
        assertEquals(1, callsA)

        // 3) TTL 만료 후 재선택 시 네트워크 다시 조회
        now += 20_000L
        vm.selectSymbol(a, openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(2, callsA)
    }

    @Test fun staleOfflineResultIsNotCachedInMemory() = runTest(testDispatcher) {
        val diskCache = FilePriceCache(tempFolder.newFolder("stale_mem_cache"))
        val start = LocalDate.of(2023, 1, 1)
        val candles = List(200) { Candle(start.plusDays(it.toLong()), 100.0 + it) }
        diskCache.write("AAPL", CachedHistory(candles, fetchedAtMillis = 1_000L, source = "Yahoo Finance"))

        var online = false
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                if (!online) throw IOException("offline")
                return yahooSeriesJson(base = 500.0)
            }
        }
        val repo = PriceRepository(http, diskCache, nowMillis = { 100_000_000L }, cacheTtlMillis = 1_000L)
        val vm = MainViewModel(repo, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        val aapl = SymbolItem("AAPL", "애플", Market.US)

        // 오프라인 stale 응답 수신
        vm.selectSymbol(aapl, openResultImmediately = true)
        advanceUntilIdle()
        assertTrue(vm.state.value.history!!.stale)

        // 네트워크 복구 후 재선택 시 stale이 메모리 캐시되지 않았으므로 최신 데이터 재수신!
        online = true
        vm.selectSymbol(aapl, openResultImmediately = true)
        advanceUntilIdle()
        assertFalse(vm.state.value.history!!.stale)
        assertEquals(500.0, vm.state.value.history!!.candles.first().close, 1e-6)
    }

    @Test fun prefsRestoreCustomTargetExactDecimalAndPreserveFieldsBeforeInit() = runTest(testDispatcher) {
        val prefsFile = tempFolder.newFile("prefs_vm.tsv")
        val prefsStore = UserPrefsStore(prefsFile)
        val fav = SymbolItem("005930.KS", "삼성전자", Market.KR)
        prefsStore.save(UserPrefs(months = 60, targetPct = 2.25, favorites = listOf(fav)))

        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson()
        }

        // 1) 재실행 시 2.25가 반올림(2.3)되지 않고 정확히 "2.25"로 복원되는지 검증
        val vm1 = MainViewModel(PriceRepository(http), prefsStore = prefsStore, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        advanceUntilIdle()
        assertEquals(60, vm1.state.value.months)
        assertEquals(2.25, vm1.state.value.targetPct, 1e-9)
        assertEquals("2.25", vm1.state.value.customTargetInput)
        assertTrue(vm1.state.value.isFavorite("005930.KS"))

        // "-0" 입력 시 -0.0이 아닌 0.0으로 정규화
        vm1.onCustomTargetChange("-0")
        advanceUntilIdle()
        assertEquals(0.0, vm1.state.value.targetPct, 0.0)
        assertFalse(java.lang.Double.doubleToRawLongBits(vm1.state.value.targetPct) < 0)

        // 2) init 완료 전 사용자가 기간만 변경해도 기존 즐겨찾기와 저장 목표%(2.25)가 소실되지 않는지 검증
        prefsStore.save(UserPrefs(months = 60, targetPct = 2.25, favorites = listOf(fav)))
        val vm2 = MainViewModel(PriceRepository(http), prefsStore = prefsStore, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm2.selectMonths(3) // init 실행 전 호출
        advanceUntilIdle()
        assertEquals(3, vm2.state.value.months)
        assertEquals(2.25, vm2.state.value.targetPct, 1e-9)
        assertTrue(vm2.state.value.isFavorite("005930.KS"))
        val persisted = prefsStore.load()
        assertEquals(3, persisted.months)
        assertEquals(2.25, persisted.targetPct, 1e-9)
        assertEquals(listOf("005930.KS"), persisted.favorites.map { it.symbol })
    }

    @Test fun favoriteOneTapHandlesFetchAndInsufficientDataErrorsAndBackReturnsToSymbol() = runTest(testDispatcher) {
        val failingHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = throw IOException("down")
        }
        val vmFail = MainViewModel(PriceRepository(failingHttp), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vmFail.onQueryChange("삼성")
        vmFail.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        // 종목 선택 시 검색어 자동 초기화
        assertEquals("", vmFail.state.value.query)
        advanceUntilIdle()
        assertEquals(Step.RESULT, vmFail.state.value.step)
        assertEquals(ErrorKind.NETWORK, vmFail.state.value.errorKind)
        assertNotNull(vmFail.state.value.errorMessage)
        assertNull(vmFail.state.value.analysis)
        // 즐겨찾기 1탭 직행 후 뒤로가기는 Step 2를 거치지 않고 Step 1로 즉시 복귀
        assertTrue(vmFail.navigateBack())
        assertEquals(Step.SYMBOL, vmFail.state.value.step)

        val shortHttp = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson(days = 50)
        }
        val vmShort = MainViewModel(PriceRepository(shortHttp), ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vmShort.selectSymbol(SymbolItem("NEW", "신규", Market.US), openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(Step.RESULT, vmShort.state.value.step)
        assertEquals(ErrorKind.INSUFFICIENT_HISTORY, vmShort.state.value.errorKind)
        assertTrue(vmShort.state.value.errorMessage!!.contains("데이터가 너무 적어요"))
    }

    @Test fun horizonToggleCustomAddMin1Max4AndPersistence() = runTest(testDispatcher) {
        val prefsFile = tempFolder.newFile("prefs_h_vm.tsv")
        val prefsStore = UserPrefsStore(prefsFile)
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson(days = 320)
        }
        val vm = MainViewModel(PriceRepository(http), prefsStore = prefsStore, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(listOf(5, 21), vm.state.value.analysis!!.horizons.map { it.horizonDays })

        // 63일(3달) 추가 & 즉시 재계산
        vm.toggleHorizon(63)
        assertEquals(listOf(5, 21, 63), vm.state.value.selectedHorizons)
        assertEquals(listOf(5, 21, 63), vm.state.value.analysis!!.horizons.map { it.horizonDays })

        // 직접 입력 15거래일 추가 → 4개 도달
        vm.onCustomHorizonChange("15")
        assertTrue(vm.addCustomHorizon())
        assertEquals(listOf(5, 15, 21, 63), vm.state.value.selectedHorizons)

        // 5번째 추가 시도 → 최대 4개 안내 후 차단
        vm.toggleHorizon(126)
        assertEquals(listOf(5, 15, 21, 63), vm.state.value.selectedHorizons)
        assertNotNull(vm.state.value.horizonHint)

        // 최소 1개 유지 가드
        vm.toggleHorizon(5)
        vm.toggleHorizon(15)
        vm.toggleHorizon(21)
        assertEquals(listOf(63), vm.state.value.selectedHorizons)
        vm.toggleHorizon(63)
        assertEquals(listOf(63), vm.state.value.selectedHorizons)
        assertNotNull(vm.state.value.horizonHint)

        // 설정 저장 후 재시작 복원 검증
        advanceUntilIdle()
        val vmReloaded = MainViewModel(PriceRepository(http), prefsStore = prefsStore, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        advanceUntilIdle()
        assertEquals(listOf(63), vmReloaded.state.value.selectedHorizons)
    }

    @Test fun indicatorToggleMin1WarningPersistenceAndMissingVolumeRecovery() = runTest(testDispatcher) {
        val prefsFile = tempFolder.newFile("prefs_ind_vm.tsv")
        val prefsStore = UserPrefsStore(prefsFile)
        val http = object : HttpClient {
            // yahooSeriesJson()에는 volume 배열이 없으므로 VOLUME 활성화 시 MISSING_VOLUME 유도
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson(days = 260)
        }
        val vm = MainViewModel(PriceRepository(http), prefsStore = prefsStore, ioDispatcher = testDispatcher, searchDebounceMs = 0L)
        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(com.js9609.buynowodds.domain.IndicatorType.DEFAULT_SET, vm.state.value.selectedIndicators)
        assertNotNull(vm.state.value.analysis)

        // MACD + BOLLINGER 추가 → 4개 선택(tooManyIndicators = true)
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.MACD)
        assertFalse(vm.state.value.tooManyIndicators)
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.BOLLINGER)
        assertTrue(vm.state.value.tooManyIndicators)
        assertEquals(4, vm.state.value.analysis!!.indicators.size)

        // 거래량 없는 데이터에서 VOLUME 켜기 → ErrorKind.MISSING_VOLUME
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.VOLUME)
        assertEquals(ErrorKind.MISSING_VOLUME, vm.state.value.errorKind)
        assertNull(vm.state.value.analysis)

        // 1탭 복구: 거래량 제외하고 즉시 재계산
        vm.disableVolumeAndRecompute()
        assertNull(vm.state.value.errorKind)
        assertNotNull(vm.state.value.analysis)
        assertFalse(com.js9609.buynowodds.domain.IndicatorType.VOLUME in vm.state.value.selectedIndicators)

        // 최소 1개 유지 가드
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.MA)
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.RSI)
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.BOLLINGER)
        assertEquals(setOf(com.js9609.buynowodds.domain.IndicatorType.MACD), vm.state.value.selectedIndicators)
        vm.toggleIndicator(com.js9609.buynowodds.domain.IndicatorType.MACD)
        assertEquals(setOf(com.js9609.buynowodds.domain.IndicatorType.MACD), vm.state.value.selectedIndicators)
        assertNotNull(vm.state.value.indicatorHint)

        advanceUntilIdle()
        assertEquals(setOf(com.js9609.buynowodds.domain.IndicatorType.MACD), prefsStore.load().indicators)
    }

    @Test fun optimizerTabAlertRegistrationSchedulingAndManualCheck() = runTest(testDispatcher) {
        val alertFile = tempFolder.newFile("alerts_vm.tsv")
        val alertStore = com.js9609.buynowodds.data.AlertStore(alertFile)
        val scheduleHistory = ArrayList<Boolean>()
        val fakeScheduler = object : com.js9609.buynowodds.alerts.AlertScheduleBridge {
            override fun syncSchedule(hasEnabledAlerts: Boolean) {
                scheduleHistory.add(hasEnabledAlerts)
            }
        }
        // 파동형 600일 시계열 + 거래량 제공
        val start = LocalDate.of(2022, 1, 1)
        var price = 100.0
        val ts = ArrayList<Long>(600)
        val cl = ArrayList<Double>(600)
        val vl = ArrayList<Double>(600)
        for (i in 0 until 600) {
            val wave = kotlin.math.sin(i * 0.16) * 2.4 + kotlin.math.cos(i * 0.055) * 1.4 + 0.05
            price = maxOf(20.0, price + wave)
            ts.add(start.plusDays(i.toLong()).toEpochDay() * 86400L)
            cl.add(kotlin.math.round(price * 100.0) / 100.0)
            vl.add(1_000_000.0 + i * 500.0)
        }
        val waveJson = """{"chart":{"result":[{"meta":{"exchangeTimezoneName":"UTC"},"timestamp":[${ts.joinToString(",")}],"indicators":{"quote":[{"close":[${cl.joinToString(",")}],"volume":[${vl.joinToString(",")}]}],"adjclose":[{"adjclose":[${cl.joinToString(",")}]}]}}]}}"""
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = waveJson
        }
        val vm = MainViewModel(
            repository = PriceRepository(http),
            alertStore = alertStore,
            alertScheduler = fakeScheduler,
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
            searchDebounceMs = 0L,
        )
        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        vm.selectMonths(12)
        vm.selectTargetPreset(3.0)
        advanceUntilIdle()

        // 최적 조건 찾기 탭 전환 → 자동 탐색 실행
        vm.selectResultTab(ResultTab.OPTIMIZER)
        advanceUntilIdle()
        val report = vm.state.value.optimizationReport!!
        assertTrue(report.candidates.isNotEmpty())

        // 1등 조건 알림 등록 → 저장 + WorkManager 스케줄 활성화(true)
        val top = report.candidates.first()
        assertTrue(vm.toggleAlertRule(top))
        advanceUntilIdle()
        assertEquals(1, vm.state.value.alertRules.size)
        assertTrue(scheduleHistory.last())
        assertEquals(1, alertStore.load().size)

        // 알림 패널 열고 뒤로가기 → Step 유지한 채 패널만 닫힘
        vm.openAlertsSheet()
        assertTrue(vm.state.value.showAlertsSheet)
        assertTrue(vm.navigateBack())
        assertFalse(vm.state.value.showAlertsSheet)
        assertEquals(Step.RESULT, vm.state.value.step)

        // 수동 조건 확인 실행
        vm.checkAlertsNow()
        advanceUntilIdle()
        assertNotNull(vm.state.value.alertCheckStatus)

        // 알림 삭제 → WorkManager 스케줄 해제(false)
        vm.removeAlertRule(vm.state.value.alertRules.first().id)
        advanceUntilIdle()
        assertTrue(vm.state.value.alertRules.isEmpty())
        assertFalse(scheduleHistory.last())

        // 일목균형표 4대 기법 프리셋 1탭 알림 등록 → 스케줄 재활성화(true)
        assertEquals(4, report.ichimokuPresets.size)
        assertEquals(5, report.masterPresets.size)
        val breakoutPreset = report.ichimokuPresets.first()
        assertTrue(vm.toggleAlertRuleForPreset(breakoutPreset))
        advanceUntilIdle()
        assertEquals(1, vm.state.value.alertRules.size)
        assertTrue(scheduleHistory.last())
        assertEquals(breakoutPreset.rule, alertStore.load().first().rule)

        // 리스크·진단 탭 전환 → 벤치마크(^GSPC) 로드 후 상대강도(RS) 및 진단 지표 완성
        vm.selectResultTab(ResultTab.DIAGNOSTICS)
        advanceUntilIdle()
        val diag = vm.state.value.diagnostics
        assertNotNull(diag)
        assertNotNull(diag!!.atr14)
        assertNotNull(diag.relativeStrength)
        assertEquals("^GSPC", diag.relativeStrength!!.benchmarkSymbol)
        assertTrue(vm.state.value.etfBenchmarks.isNotEmpty())
    }

    @Test fun screenerScanReRankFromCacheAndSelectSymbolToResult() = runTest(testDispatcher) {
        var httpCalls = 0
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                httpCalls++
                return yahooSeriesJson(days = 320)
            }
        }
        val vm = MainViewModel(
            repository = PriceRepository(http),
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
            searchDebounceMs = 0L,
        )
        val nvda = SymbolItem("NVDA", "엔비디아", Market.US)
        val aapl = SymbolItem("AAPL", "애플", Market.US)
        vm.toggleFavorite(nvda)
        vm.toggleFavorite(aapl)

        vm.openScreener(com.js9609.buynowodds.data.ScreenerUniverse.FAVORITES)
        advanceUntilIdle()
        assertTrue(vm.state.value.showScreenerSheet)
        assertFalse(vm.state.value.screenerScanning)
        val firstReport = vm.state.value.screenerReport!!
        assertEquals(2, firstReport.analyzedCount)
        assertEquals(4, firstReport.etfBenchmarks.size) // KODEX200 + SPY + QQQ + QLD
        val callsAfterScan = httpCalls

        // 스크리너가 열린 상태에서 목표% 변경 → 네트워크 재호출 0회로 즉시 재순위화
        vm.selectTargetPreset(10.0)
        advanceUntilIdle()
        assertEquals(callsAfterScan, httpCalls)
        assertEquals(10.0, vm.state.value.screenerReport!!.targetPct, 1e-6)

        // 종목 탭 → 스크리너 닫히고 캐시된 시세로 Step 3 결과 화면 직행(추가 네트워크 0회)
        vm.selectScreenerSymbol(nvda)
        advanceUntilIdle()
        assertFalse(vm.state.value.showScreenerSheet)
        assertEquals(Step.RESULT, vm.state.value.step)
        assertEquals("NVDA", vm.state.value.selectedSymbol?.symbol)
        assertEquals(callsAfterScan, httpCalls)
    }

    @Test fun indicatorFitnessComputedAndApplyIndicatorsSwitchesTabAndPersists() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson(days = 420)
        }
        val prefsStore = UserPrefsStore(tempFolder.newFile("fitness_prefs.json"))
        val vm = MainViewModel(
            repository = PriceRepository(http),
            prefsStore = prefsStore,
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
            searchDebounceMs = 0L,
        )
        advanceUntilIdle()

        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        advanceUntilIdle()
        assertEquals(Step.RESULT, vm.state.value.step)

        val fit = vm.state.value.fitnessReport
        assertNotNull(fit)
        assertEquals(6, fit!!.items.size)
        assertEquals(21, fit.horizonDays)

        // 진단 탭으로 이동해 시점을 5거래일로 변경하면 적합도 리포트도 5거래일로 동기화
        vm.selectResultTab(ResultTab.DIAGNOSTICS)
        vm.selectDiagnosticsHorizon(5)
        advanceUntilIdle()
        assertEquals(5, vm.state.value.fitnessReport!!.horizonDays)

        // 1탭 지표 적용 시 오늘 확률 탭으로 복귀 + 지표/분석 갱신 + prefs 저장
        val targetSet = setOf(
            com.js9609.buynowodds.domain.IndicatorType.ICHIMOKU,
            com.js9609.buynowodds.domain.IndicatorType.RSI,
        )
        vm.applyIndicators(targetSet, switchToTodayTab = true)
        advanceUntilIdle()
        assertEquals(ResultTab.TODAY, vm.state.value.resultTab)
        assertEquals(targetSet, vm.state.value.selectedIndicators)
        assertEquals(targetSet, vm.state.value.analysis!!.indicators)
        assertEquals(targetSet, prefsStore.load().indicators)
    }

    @Test fun trackCurrentAsBoughtPersistsSchedulesChecksAndEdits() = runTest(testDispatcher) {
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String = yahooSeriesJson(days = 320)
        }
        val posStore = com.js9609.buynowodds.data.PositionStore(tempFolder.newFile("vm_positions.tsv"))
        var lastScheduled: Boolean? = null
        val scheduler = object : com.js9609.buynowodds.alerts.AlertScheduleBridge {
            override fun syncSchedule(hasEnabledAlerts: Boolean) {
                lastScheduled = hasEnabledAlerts
            }
        }
        val vm = MainViewModel(
            repository = PriceRepository(http),
            positionStore = posStore,
            alertScheduler = scheduler,
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
            searchDebounceMs = 0L,
        )
        advanceUntilIdle()

        vm.selectSymbol(SymbolItem("AAPL", "애플", Market.US), openResultImmediately = true)
        advanceUntilIdle()

        // 1탭 지금 샀다고 가정하기 등록
        val created = vm.trackCurrentAsBought()
        advanceUntilIdle()
        assertNotNull(created)
        assertEquals(1, vm.state.value.trackedPositions.size)
        assertNotNull(vm.state.value.positionEvaluations[created!!.id])
        assertEquals(true, lastScheduled)
        assertEquals(1, posStore.load().size)

        // 매수가를 현재가보다 낮게 수정하면 목표 달성으로 즉시 재계산
        val currentClose = vm.state.value.analysis!!.today.close
        val lowerEntry = currentClose / 1.12
        assertTrue(vm.updateTrackedPosition(created.id, entryPrice = lowerEntry, targetPct = 5.0, horizonDays = 21))
        advanceUntilIdle()
        val updatedEval = vm.state.value.positionEvaluations[created.id]!!
        assertEquals(com.js9609.buynowodds.domain.PositionStatus.TARGET_REACHED, updatedEval.status)

        // 추적 오버레이 열기 -> 전체 점검 -> 뒤로가기로 닫기
        vm.openPositionsSheet()
        assertTrue(vm.state.value.showPositionsSheet)
        vm.checkPositionsNow(forceRefresh = true)
        advanceUntilIdle()
        assertFalse(vm.state.value.checkingPositions)
        assertNotNull(vm.state.value.positionCheckStatus)
        assertTrue(vm.navigateBack())
        assertFalse(vm.state.value.showPositionsSheet)

        // 추적 종료 시 스케줄 해제 및 저장소 반영
        vm.removeTrackedPosition(created.id)
        advanceUntilIdle()
        assertTrue(vm.state.value.trackedPositions.isEmpty())
        assertEquals(false, lastScheduled)
        assertTrue(posStore.load().isEmpty())
    }

    @Test fun geminiSettingsAiOpinionAndPeerComparisonUseSessionCache() = runTest(testDispatcher) {
        var priceCalls = 0
        val http = object : HttpClient {
            override fun get(url: String, cancelToken: CancelToken?): String {
                priceCalls++
                return yahooSeriesJson(days = 320)
            }
        }
        var geminiCalls = 0
        val fakeGeminiHttp = object : com.js9609.buynowodds.data.GeminiHttpClient {
            override fun postJson(
                url: String,
                apiKey: String,
                jsonBody: String,
                cancelToken: CancelToken?,
            ): com.js9609.buynowodds.data.GeminiHttpResponse {
                geminiCalls++
                val text = if (jsonBody.contains("businessSummary")) {
                    """
                    {
                      "businessSummary": "메모리 반도체 제조 기업",
                      "peers": [
                        {"name": "SK하이닉스", "ticker": "000660.KS", "market": "KR", "similarityReason": "HBM·DRAM 핵심 경쟁사"},
                        {"name": "마이크론", "ticker": "MU", "market": "US", "similarityReason": "글로벌 DRAM 메모리 경쟁사"}
                      ]
                    }
                    """.trimIndent()
                } else {
                    """
                    {
                      "stanceTag": "통계 참고",
                      "headline": "상승 추세 유지 · 변동성 확인 필요",
                      "summary": "과거 유사 구간이 양호하지만 표본과 낙폭을 함께 보셔야 해요.",
                      "positives": ["정배열 유지"],
                      "risks": ["보유 중 흔들림 유의"],
                      "checkpoints": ["실적 일정 확인"],
                      "indicatorTip": "이평선과 RSI를 함께 참고하세요."
                    }
                    """.trimIndent()
                }
                val wrapped = org.json.JSONObject().put(
                    "candidates",
                    org.json.JSONArray().put(
                        org.json.JSONObject().put(
                            "content",
                            org.json.JSONObject().put("parts", org.json.JSONArray().put(org.json.JSONObject().put("text", text))),
                        ),
                    ),
                ).toString()
                return com.js9609.buynowodds.data.GeminiHttpResponse(200, wrapped)
            }
        }
        val settingsStore = com.js9609.buynowodds.data.GeminiSettingsStore(tempFolder.newFile("vm_gemini.json"))
        val vm = MainViewModel(
            repository = PriceRepository(http),
            geminiSettingsStore = settingsStore,
            geminiClient = com.js9609.buynowodds.data.GeminiClient(fakeGeminiHttp),
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
            searchDebounceMs = 0L,
        )
        advanceUntilIdle()

        vm.selectSymbol(SymbolItem("005930.KS", "삼성전자", Market.KR), openResultImmediately = true)
        advanceUntilIdle()

        // 키 미설정 상태에서 AI 의견 요청 -> 설정 화면으로 바로 안내
        vm.requestAiOpinion()
        assertTrue(vm.state.value.showSettingsSheet)
        assertEquals(0, geminiCalls)

        // 키 저장 후 닫기
        vm.saveGeminiSettings("AIzaTestKey99999", "gemini-2.5-flash")
        advanceUntilIdle()
        assertEquals("AIzaTestKey99999", settingsStore.load().apiKey)
        assertTrue(vm.navigateBack())
        assertFalse(vm.state.value.showSettingsSheet)

        // AI 종합 의견 요청 -> 1회 호출 + 동일 조건 재요청 시 캐시 적중(추가 호출 0회)
        vm.requestAiOpinion()
        advanceUntilIdle()
        assertNotNull(vm.state.value.aiOpinion)
        assertEquals(1, geminiCalls)
        vm.requestAiOpinion()
        advanceUntilIdle()
        assertEquals(1, geminiCalls)

        // 유사 사업(코스피·나스닥) 비교 요청 -> Gemini 1회 + 피어 시세 조회 후 3종목(현재+2피어) 비교
        vm.requestPeerComparison()
        advanceUntilIdle()
        val peerReport = vm.state.value.peerComparison
        assertNotNull(peerReport)
        assertEquals(3, peerReport!!.rows.size)
        assertEquals(2, geminiCalls)
        val priceCallsAfterPeers = priceCalls

        // 목표% 변경 -> Gemini 및 시세 추가 호출 0회로 비교표 자동 재계산
        vm.selectTargetPreset(10.0)
        advanceUntilIdle()
        assertEquals(2, geminiCalls)
        assertEquals(priceCallsAfterPeers, priceCalls)
        assertEquals(10.0, vm.state.value.peerComparison!!.targetPct, 1e-6)

        // 피어 종목 탭 -> 캐시 물려받아 추가 시세 호출 0회로 Step 3 직행
        val muRow = peerReport.rows.first { it.symbol.symbol == "MU" }
        vm.selectPeerSymbol(muRow.symbol)
        advanceUntilIdle()
        assertEquals("MU", vm.state.value.selectedSymbol?.symbol)
        assertEquals(Step.RESULT, vm.state.value.step)
        assertEquals(priceCallsAfterPeers, priceCalls)
    }
}



