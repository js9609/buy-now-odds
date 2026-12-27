package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.Candle
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** 블로킹 HTTP 요청을 코루틴 취소 시 즉시 중단하기 위한 경량 취소 토큰. */
class CancelToken {
    @Volatile
    var isCancelled: Boolean = false
        private set

    private val lock = Any()
    private val listeners = ArrayList<() -> Unit>()

    fun onCancel(action: () -> Unit) {
        val invokeNow = synchronized(lock) {
            if (isCancelled) true
            else {
                listeners.add(action)
                false
            }
        }
        if (invokeNow) runCatching(action)
    }

    /** 취소 플래그를 즉시 세우고, 실행할 리스너 목록을 꺼낸다(호출자가 IO 스레드에서 실행 가능). */
    fun markCancelledAndDrain(): List<() -> Unit> = synchronized(lock) {
        if (isCancelled) return emptyList()
        isCancelled = true
        val copy = listeners.toList()
        listeners.clear()
        copy
    }

    fun cancel() {
        for (action in markCancelledAndDrain()) runCatching(action)
    }
}

class RequestCancelledException : IOException("Request cancelled")

interface HttpClient {
    @Throws(IOException::class)
    fun get(url: String, cancelToken: CancelToken? = null): String
}

class UrlConnectionHttpClient(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 12_000,
) : HttpClient {
    override fun get(url: String, cancelToken: CancelToken?): String {
        if (cancelToken?.isCancelled == true) throw RequestCancelledException()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36",
            )
            setRequestProperty("Accept", "application/json,text/csv,*/*")
        }
        cancelToken?.onCancel { conn.disconnect() }
        try {
            val code = conn.responseCode
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            if (code !in 200..299) {
                throw IOException("HTTP $code from $url")
            }
            return body
        } catch (e: IOException) {
            if (cancelToken?.isCancelled == true) throw RequestCancelledException()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}

data class FetchResult(
    val candles: List<Candle>,
    val source: String,
    val fromCache: Boolean,
    val stale: Boolean,
)

class DataFetchException(message: String, cause: Throwable? = null) : Exception(message, cause)

class PriceRepository(
    private val http: HttpClient = UrlConnectionHttpClient(),
    private val cache: PriceCache? = null,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val cacheTtlMillis: Long = 6L * 60 * 60 * 1000, // 6시간
) {
    /**
     * 과거 일봉 데이터를 가져온다.
     * 1) 유효 캐시 → 2) Yahoo Finance (15y, 정상 응답인데 짧으면 max 보완) → 3) Stooq CSV 폴백 → 4) 만료 캐시(오프라인)
     */
    fun getHistory(
        rawSymbol: String,
        forceRefresh: Boolean = false,
        cancelToken: CancelToken? = null,
    ): FetchResult {
        val symbol = SymbolCatalog.normalizeSymbol(rawSymbol)
        if (symbol.isBlank()) throw DataFetchException("종목 코드를 입력해 주세요.")
        checkNotCancelled(cancelToken)

        val cached = cache?.read(symbol)
        val checkNow = nowMillis()
        if (!forceRefresh && cached != null && cached.hasVolumeSchema && (checkNow - cached.fetchedAtMillis) in 0..cacheTtlMillis) {
            return FetchResult(cached.candles, cached.source, fromCache = true, stale = false)
        }

        var lastError: Throwable? = null

        val yahoo = try {
            fetchYahoo(symbol, cancelToken)
        } catch (e: RequestCancelledException) {
            throw e
        } catch (e: Throwable) {
            lastError = e
            null
        }
        checkNotCancelled(cancelToken)
        if (!yahoo.isNullOrEmpty()) {
            val fetchedAt = nowMillis()
            cache?.write(symbol, CachedHistory(yahoo, fetchedAt, "Yahoo Finance"))
            return FetchResult(yahoo, "Yahoo Finance", fromCache = false, stale = false)
        }

        val stooq = try {
            fetchStooq(symbol, cancelToken)
        } catch (e: RequestCancelledException) {
            throw e
        } catch (e: Throwable) {
            lastError = e
            null
        }
        checkNotCancelled(cancelToken)
        if (!stooq.isNullOrEmpty()) {
            val fetchedAt = nowMillis()
            cache?.write(symbol, CachedHistory(stooq, fetchedAt, "Stooq"))
            return FetchResult(stooq, "Stooq", fromCache = false, stale = false)
        }

        if (cached != null) {
            return FetchResult(cached.candles, cached.source, fromCache = true, stale = true)
        }

        throw DataFetchException(
            "시세를 불러오지 못했어요. 종목 코드($symbol)와 네트워크 연결을 확인해 주세요.",
            lastError,
        )
    }

    /**
     * 로컬 인기 종목 + 네이버 증권 자동완성(한글/영문 전 종목·ETF·해외주식) + Yahoo 글로벌 검색을 병합한다.
     * 티커를 몰라도 종목명만으로 한국·미국·코인 종목을 바로 찾을 수 있다.
     */
    fun searchSymbols(query: String, cancelToken: CancelToken? = null): List<SymbolItem> {
        val trimmed = query.trim()
        val local = SymbolCatalog.filterLocal(trimmed)
        if (trimmed.length < 2) return local
        checkNotCancelled(cancelToken)

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val hasKorean = trimmed.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }

        // 1) 네이버 증권 자동완성: 한국 주식/ETF 전체 + 미국 주식 한글명("팔란티어", "브로드컴" 등) 지원
        val naver = fetchNaverSearch(encoded, cancelToken)
        checkNotCancelled(cancelToken)

        // 2) Yahoo 글로벌 검색: 영문 회사명/티커 검색 (한글 단독 검색이 이미 충분하면 불필요한 왕복 생략)
        val yahoo = if (!hasKorean || naver.size < 3) {
            try {
                val url = "https://query1.finance.yahoo.com/v1/finance/search?q=$encoded&quotesCount=8&newsCount=0"
                PriceParsers.parseYahooSearchJson(http.get(url, cancelToken))
            } catch (e: RequestCancelledException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }

        val seen = HashSet<String>()
        val merged = ArrayList<SymbolItem>(local.size + naver.size + yahoo.size)
        for (item in local + naver + yahoo) {
            if (seen.add(item.symbol.uppercase(Locale.ROOT))) merged.add(item)
        }
        return merged.take(15)
    }

    private fun fetchNaverSearch(encodedQuery: String, cancelToken: CancelToken?): List<SymbolItem> {
        val primaryUrl =
            "https://m.stock.naver.com/front-api/search/autoComplete?query=$encodedQuery&target=stock,index,coin"
        try {
            return PriceParsers.parseNaverAutoCompleteJson(http.get(primaryUrl, cancelToken))
        } catch (e: RequestCancelledException) {
            throw e
        } catch (_: Throwable) {
            // 1차 엔드포인트 오류 시에만 레거시 자동완성으로 폴백
        }

        checkNotCancelled(cancelToken)
        val fallbackUrl =
            "https://ac.stock.naver.com/ac?q=$encodedQuery&target=stock,index,coin&st=111"
        return try {
            PriceParsers.parseNaverAutoCompleteJson(http.get(fallbackUrl, cancelToken))
        } catch (e: RequestCancelledException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun fetchYahoo(symbol: String, cancelToken: CancelToken?): List<Candle> {
        val encoded = encodePathSegment(symbol)
        val primaryUrl = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=15y&interval=1d"
        // primary가 네트워크/HTTP 예외면 즉시 전파(불필요한 range=max 재시도·타임아웃 방지)
        val primary = PriceParsers.parseYahooChartJson(http.get(primaryUrl, cancelToken))
        if (primary.size >= 160) return primary

        checkNotCancelled(cancelToken)
        // HTTP 200이었지만 15y 데이터가 짧을 때만 max 보완 시도; 실패해도 기존 primary는 보존
        val maxUrl = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=max&interval=1d"
        val fallback = try {
            PriceParsers.parseYahooChartJson(http.get(maxUrl, cancelToken))
        } catch (e: RequestCancelledException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        return if (fallback.size > primary.size) fallback else primary
    }

    private fun fetchStooq(symbol: String, cancelToken: CancelToken?): List<Candle> {
        val stooqSym = PriceParsers.toStooqSymbol(symbol)
        val encoded = URLEncoder.encode(stooqSym, "UTF-8")
        val url = "https://stooq.com/q/d/l/?s=$encoded&i=d"
        return PriceParsers.parseStooqCsv(http.get(url, cancelToken))
    }

    private fun encodePathSegment(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun checkNotCancelled(cancelToken: CancelToken?) {
        if (cancelToken?.isCancelled == true) throw RequestCancelledException()
    }
}
