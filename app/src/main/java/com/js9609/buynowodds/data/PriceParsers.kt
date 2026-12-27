package com.js9609.buynowodds.data

import com.js9609.buynowodds.domain.Candle
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

object PriceParsers {

    /** Android org.json은 명시적 JSON null에 대해 optString()이 "null"을 반환하므로 isNull로 방어한다. */
    private fun JSONObject.optCleanString(key: String): String =
        if (isNull(key)) "" else optString(key, "").trim()

    private fun JSONArray.optPositiveDouble(index: Int): Double? {
        if (index >= length() || isNull(index)) return null
        val v = optDouble(index, Double.NaN)
        return if (v.isFinite() && v > 0.0) v else null
    }

    /**
     * Yahoo Finance v8 chart JSON을 일봉 리스트로 변환한다.
     * 수정종가(adjclose)가 있는 종목은 일관된 수정종가 시계열만 사용해 분할/배당 스파이크를 방지한다.
     * (단, 가장 마지막 봉은 조정계수가 1.0이므로 adjclose 누락 시 close 보완을 허용한다.)
     */
    fun parseYahooChartJson(json: String): List<Candle> {
        val root = JSONObject(json)
        val chart = root.optJSONObject("chart") ?: return emptyList()
        val results = chart.optJSONArray("result") ?: return emptyList()
        if (results.length() == 0) return emptyList()
        val first = results.optJSONObject(0) ?: return emptyList()

        val zone = runCatching {
            val tz = first.optJSONObject("meta")?.optCleanString("exchangeTimezoneName").orEmpty()
            if (tz.isNotBlank()) ZoneId.of(tz) else ZoneId.of("UTC")
        }.getOrDefault(ZoneId.of("UTC"))

        val timestamps = first.optJSONArray("timestamp") ?: return emptyList()
        val indicators = first.optJSONObject("indicators") ?: return emptyList()
        val adjArray = indicators.optJSONArray("adjclose")
            ?.optJSONObject(0)?.optJSONArray("adjclose")
        val quoteObj = indicators.optJSONArray("quote")?.optJSONObject(0)
        val closeArray = quoteObj?.optJSONArray("close")
        val highArray = quoteObj?.optJSONArray("high")
        val lowArray = quoteObj?.optJSONArray("low")
        val volumeArray = quoteObj?.optJSONArray("volume")
        if (adjArray == null && closeArray == null) return emptyList()

        val hasAdjSeries = adjArray != null && (0 until adjArray.length()).any { adjArray.optPositiveDouble(it) != null }
        val lastIdx = timestamps.length() - 1

        val byDate = LinkedHashMap<LocalDate, Candle>(timestamps.length())
        for (i in 0 until timestamps.length()) {
            if (timestamps.isNull(i)) continue
            val ts = timestamps.optLong(i, Long.MIN_VALUE)
            if (ts == Long.MIN_VALUE) continue

            val rawClose = closeArray?.optPositiveDouble(i)
            val price = if (hasAdjSeries) {
                adjArray?.optPositiveDouble(i)
                    ?: if (i == lastIdx) rawClose else null
            } else {
                rawClose
            } ?: continue

            val factor = if (hasAdjSeries && rawClose != null && rawClose > 0.0) price / rawClose else 1.0
            val adjHigh = if (factor.isFinite() && factor > 0.0) {
                highArray?.optPositiveDouble(i)?.let { (it * factor).takeIf { v -> v.isFinite() && v > 0.0 } }
            } else null
            val adjLow = if (factor.isFinite() && factor > 0.0) {
                lowArray?.optPositiveDouble(i)?.let { (it * factor).takeIf { v -> v.isFinite() && v > 0.0 } }
            } else null

            val date = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()
            val prev = byDate[date]
            val volume = volumeArray?.optPositiveDouble(i) ?: prev?.volume
            val high = adjHigh?.let { maxOf(it, price) } ?: prev?.high?.let { maxOf(it, price) }
            val low = adjLow?.let { minOf(it, price) } ?: prev?.low?.let { minOf(it, price) }
            byDate[date] = Candle(date, price, volume, high, low)
        }
        return byDate.values.sortedBy { it.date }
    }

    /** Yahoo Finance 검색 응답 파싱. 주식/ETF/지수/코인만 추린다. */
    fun parseYahooSearchJson(json: String): List<SymbolItem> {
        val quotes = runCatching { JSONObject(json).optJSONArray("quotes") }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<SymbolItem>(quotes.length())
        for (i in 0 until quotes.length()) {
            val q = quotes.optJSONObject(i) ?: continue
            val symbol = q.optCleanString("symbol")
            if (symbol.isEmpty()) continue
            val type = q.optCleanString("quoteType").uppercase(Locale.ROOT)
            val market = when (type) {
                "CRYPTOCURRENCY" -> Market.CRYPTO
                "INDEX" -> Market.INDEX
                "EQUITY", "ETF" -> if (symbol.endsWith(".KS") || symbol.endsWith(".KQ")) Market.KR else Market.US
                else -> continue
            }
            val name = q.optCleanString("shortname")
                .ifBlank { q.optCleanString("longname") }
                .ifBlank { symbol }
            out.add(SymbolItem(symbol, name, market))
        }
        return out
    }

    private val krStockCodePattern = Regex("^[0-9A-Z]{6}(\\.K[SQ])?$")
    private val usExchangeCodes = setOf("NASDAQ", "NYSE", "AMEX", "NMS", "NYQ", "ASE", "NAS", "NYS", "AMS")

    /**
     * 네이버 증권 자동완성 JSON 파싱 (m.stock.naver.com/front-api/search/autoComplete 및 ac.stock.naver.com/ac 공용).
     * 분기 순서: ① 지수 → ② 암호화폐 → ③ 국내 주식/ETF(코스피 .KS / 코스닥 .KQ) → ④ 미국 주식/ETF.
     */
    fun parseNaverAutoCompleteJson(json: String): List<SymbolItem> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val items = root.optJSONObject("result")?.optJSONArray("items")
            ?: root.optJSONArray("items")
            ?: return emptyList()

        val out = ArrayList<SymbolItem>(items.length())
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val code = item.optCleanString("code")
            val name = item.optCleanString("name").ifBlank { code }
            if (code.isEmpty()) continue

            val typeName = item.optCleanString("typeName")
            val typeCode = item.optCleanString("typeCode").uppercase(Locale.ROOT)
            val nationCode = item.optCleanString("nationCode").uppercase(Locale.ROOT)
            val category = item.optCleanString("category").lowercase(Locale.ROOT)
            val url = item.optCleanString("url").lowercase(Locale.ROOT)

            val mapped: Pair<String, Market>? = when {
                // 1) 국내/해외 주요 지수 (국내 지수도 nationCode=KOR, typeCode=KOSPI를 가지므로 주식보다 먼저 판별)
                category == "index" || url.contains("/index/") -> {
                    val upper = code.uppercase(Locale.ROOT)
                    val idxSym = when {
                        upper == "KOSPI" -> "^KS11"
                        upper == "KOSDAQ" -> "^KQ11"
                        upper == "IXIC" || upper == ".IXIC" || upper == "NASDAQ" -> "^IXIC"
                        upper == "SPX" || upper == ".INX" || upper == "GSPC" -> "^GSPC"
                        upper == "DJI" || upper == ".DJI" -> "^DJI"
                        upper.startsWith("^") -> upper
                        else -> null
                    }
                    idxSym?.let { it to Market.INDEX }
                }
                // 2) 암호화폐 (구분자 없는 FDUSD/PYUSD 손상 방지)
                category == "coin" || category == "crypto" || url.contains("/crypto/") -> {
                    val base = code.uppercase(Locale.ROOT)
                        .substringBefore('.')
                        .removePrefix("KRW-").removePrefix("USD-")
                        .removeSuffix("-KRW").removeSuffix("_KRW")
                        .removeSuffix("-USD").removeSuffix("_USD")
                    if (base.isNotEmpty() && base.all { it.isLetterOrDigit() }) "$base-USD" to Market.CRYPTO else null
                }
                // 3) 국내 주식 / ETF / ETN (KONEX 제외, 6자리 코드 검증으로 채권/선물/지수 오분류 차단)
                typeCode != "KONEX" && (
                    nationCode == "KOR" || url.startsWith("/domestic/stock/") ||
                        typeCode == "KOSPI" || typeCode == "KOSDAQ" ||
                        typeName.contains("코스피") || typeName.contains("코스닥")
                    ) -> {
                    val cleanCode = code.uppercase(Locale.ROOT)
                    if (!krStockCodePattern.matches(cleanCode)) {
                        null
                    } else {
                        val isKosdaq = typeCode == "KOSDAQ" || typeName.contains("코스닥")
                        val suffix = if (isKosdaq) ".KQ" else ".KS"
                        val yahooSym = if (cleanCode.endsWith(".KS") || cleanCode.endsWith(".KQ")) cleanCode else "$cleanCode$suffix"
                        yahooSym to Market.KR
                    }
                }
                // 4) 미국 주식 / ETF (일본·홍콩·중국 등 비미국 worldstock 오분류 차단)
                nationCode == "USA" || (
                    nationCode.isEmpty() && (
                        typeCode in usExchangeCodes ||
                            typeName.contains("나스닥") || typeName.contains("뉴욕") || typeName.contains("아멕스")
                        )
                    ) -> {
                    val yahooUs = code.uppercase(Locale.ROOT).replace('.', '-').replace('/', '-')
                    if (yahooUs.isNotEmpty() && SymbolCatalog.isTickerLike(yahooUs)) yahooUs to Market.US else null
                }
                else -> null
            }

            if (mapped != null) {
                out.add(SymbolItem(mapped.first, name, mapped.second))
            }
        }
        return out
    }

    /** Stooq CSV (Date,Open,High,Low,Close,Volume) 파싱. UTF-8 BOM 대응. */
    fun parseStooqCsv(csv: String): List<Candle> {
        val lines = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return emptyList()
        val header = lines.first().removePrefix("\uFEFF").split(",").map { it.trim().lowercase(Locale.ROOT) }
        val dateIdx = header.indexOf("date")
        val highIdx = header.indexOf("high")
        val lowIdx = header.indexOf("low")
        val closeIdx = header.indexOf("close")
        val volumeIdx = header.indexOf("volume")
        if (dateIdx < 0 || closeIdx < 0) return emptyList()

        val byDate = LinkedHashMap<LocalDate, Candle>(lines.size)
        for (i in 1 until lines.size) {
            val cols = lines[i].split(",")
            if (cols.size <= maxOf(dateIdx, closeIdx)) continue
            val date = runCatching { LocalDate.parse(cols[dateIdx].trim()) }.getOrNull() ?: continue
            val close = cols[closeIdx].trim().toDoubleOrNull() ?: continue
            if (!close.isFinite() || close <= 0.0) continue
            val volume = if (volumeIdx in cols.indices) {
                cols[volumeIdx].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            } else null
            val high = if (highIdx in cols.indices) {
                cols[highIdx].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }?.let { maxOf(it, close) }
            } else null
            val low = if (lowIdx in cols.indices) {
                cols[lowIdx].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }?.let { minOf(it, close) }
            } else null
            byDate[date] = Candle(date, close, volume, high, low)
        }
        return byDate.values.sortedBy { it.date }
    }

    /** 표준 티커를 Stooq 쿼리 심볼로 변환한다. */
    fun toStooqSymbol(symbol: String): String {
        val s = symbol.trim().lowercase(Locale.ROOT)
        return when {
            s == "^ks11" -> "^kospi"
            s == "^ixic" -> "^ndq"
            s.endsWith("-usd") -> s.removeSuffix("-usd") + ".v"
            s.endsWith(".ks") -> s.removeSuffix(".ks") + ".kr"
            s.endsWith(".kq") -> s.removeSuffix(".kq") + ".kr"
            s.contains(".") || s.startsWith("^") -> s
            else -> "$s.us"
        }
    }
}
