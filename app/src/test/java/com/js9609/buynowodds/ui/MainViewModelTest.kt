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

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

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
        assertNotNull(vm.state.value.customTargetError)

        // Step 3에서 직접 입력창을 닫으면 에러 정리
        vm.dismissCustomTargetError()
        assertNull(vm.state.value.customTargetError)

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
}
