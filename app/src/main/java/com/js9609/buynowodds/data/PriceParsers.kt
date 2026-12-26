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
        val closeArray = indicators.optJSONArray("quote")
            ?.optJSONObject(0)?.optJSONArray("close")
        if (adjArray == null && closeArray == null) return emptyList()

        val hasAdjSeries = adjArray != null && (0 until adjArray.length()).any { adjArray.optPositiveDouble(it) != null }
        val lastIdx = timestamps.length() - 1

        val byDate = LinkedHashMap<LocalDate, Double>(timestamps.length())
        for (i in 0 until timestamps.length()) {
            if (timestamps.isNull(i)) continue
            val ts = timestamps.optLong(i, Long.MIN_VALUE)
            if (ts == Long.MIN_VALUE) continue

            val price = if (hasAdjSeries) {
                adjArray?.optPositiveDouble(i)
                    ?: if (i == lastIdx) closeArray?.optPositiveDouble(i) else null
            } else {
                closeArray?.optPositiveDouble(i)
            } ?: continue

            val date = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()
            byDate[date] = price
        }
        return byDate.entries
            .sortedBy { it.key }
            .map { Candle(it.key, it.value) }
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

    /** Stooq CSV (Date,Open,High,Low,Close,Volume) 파싱. UTF-8 BOM 대응. */
    fun parseStooqCsv(csv: String): List<Candle> {
        val lines = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return emptyList()
        val header = lines.first().removePrefix("\uFEFF").split(",").map { it.trim().lowercase(Locale.ROOT) }
        val dateIdx = header.indexOf("date")
        val closeIdx = header.indexOf("close")
        if (dateIdx < 0 || closeIdx < 0) return emptyList()

        val byDate = LinkedHashMap<LocalDate, Double>(lines.size)
        for (i in 1 until lines.size) {
            val cols = lines[i].split(",")
            if (cols.size <= maxOf(dateIdx, closeIdx)) continue
            val date = runCatching { LocalDate.parse(cols[dateIdx].trim()) }.getOrNull() ?: continue
            val close = cols[closeIdx].trim().toDoubleOrNull() ?: continue
            if (!close.isFinite() || close <= 0.0) continue
            byDate[date] = close
        }
        return byDate.entries
            .sortedBy { it.key }
            .map { Candle(it.key, it.value) }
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
