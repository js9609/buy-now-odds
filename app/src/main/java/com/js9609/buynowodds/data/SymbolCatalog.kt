package com.js9609.buynowodds.data

import java.util.Locale

enum class Market(val label: String) {
    KR("한국"),
    US("미국"),
    CRYPTO("코인"),
    INDEX("지수"),
}

data class SymbolItem(
    val symbol: String,
    val name: String,
    val market: Market,
)

object SymbolCatalog {
    val popular: List<SymbolItem> = listOf(
        SymbolItem("005930.KS", "삼성전자", Market.KR),
        SymbolItem("000660.KS", "SK하이닉스", Market.KR),
        SymbolItem("035420.KS", "NAVER", Market.KR),
        SymbolItem("005380.KS", "현대차", Market.KR),
        SymbolItem("069500.KS", "KODEX 200", Market.KR),
        SymbolItem("AAPL", "애플", Market.US),
        SymbolItem("NVDA", "엔비디아", Market.US),
        SymbolItem("TSLA", "테슬라", Market.US),
        SymbolItem("MSFT", "마이크로소프트", Market.US),
        SymbolItem("SPY", "S&P 500 ETF", Market.US),
        SymbolItem("QQQ", "나스닥100 ETF", Market.US),
        SymbolItem("BTC-USD", "비트코인", Market.CRYPTO),
        SymbolItem("ETH-USD", "이더리움", Market.CRYPTO),
        SymbolItem("^KS11", "코스피", Market.INDEX),
        SymbolItem("^IXIC", "나스닥 종합", Market.INDEX),
    )

    private val krSixDigits = Regex("^\\d{6}$")
    private val tickerPattern = Regex("^[A-Za-z0-9.^=-]+$")

    fun isSixDigitKrCode(raw: String): Boolean = krSixDigits.matches(raw.trim())

    fun isTickerLike(raw: String): Boolean {
        val cleaned = raw.trim()
        return cleaned.isNotEmpty() && tickerPattern.matches(cleaned)
    }

    /** 사용자 입력을 야후 파이낸스 표준 티커로 정리한다. 6자리 숫자는 코스피(.KS)로 기본 보정. */
    fun normalizeSymbol(raw: String): String {
        val cleaned = raw.trim().uppercase(Locale.ROOT)
        return if (krSixDigits.matches(cleaned)) "$cleaned.KS" else cleaned
    }

    fun filterLocal(query: String): List<SymbolItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return popular
        return popular.filter {
            it.symbol.lowercase(Locale.ROOT).contains(q) ||
                it.name.lowercase(Locale.ROOT).contains(q)
        }
    }

    fun findOrCreate(rawSymbol: String): SymbolItem {
        val trimmed = rawSymbol.trim()
        // 한글/영문 이름이 인기 종목과 정확히 일치하면 해당 종목 반환
        popular.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let { return it }
        val norm = normalizeSymbol(trimmed)
        popular.firstOrNull { it.symbol.equals(norm, ignoreCase = true) }?.let { return it }
        val market = when {
            norm.endsWith(".KS") || norm.endsWith(".KQ") -> Market.KR
            norm.endsWith("-USD") || norm.endsWith("-KRW") -> Market.CRYPTO
            norm.startsWith("^") -> Market.INDEX
            else -> Market.US
        }
        return SymbolItem(norm, norm, market)
    }
}
