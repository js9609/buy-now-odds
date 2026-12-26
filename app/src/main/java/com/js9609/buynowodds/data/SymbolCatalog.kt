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

private data class CatalogEntry(
    val item: SymbolItem,
    val aliases: List<String> = emptyList(),
)

object SymbolCatalog {
    private val entries: List<CatalogEntry> = listOf(
        // 한국 (코스피 / 코스닥 / ETF)
        CatalogEntry(SymbolItem("005930.KS", "삼성전자", Market.KR), listOf("삼전", "samsung")),
        CatalogEntry(SymbolItem("000660.KS", "SK하이닉스", Market.KR), listOf("하닉", "하이닉스", "hynix")),
        CatalogEntry(SymbolItem("035420.KS", "NAVER", Market.KR), listOf("네이버")),
        CatalogEntry(SymbolItem("035720.KS", "카카오", Market.KR), listOf("kakao")),
        CatalogEntry(SymbolItem("005380.KS", "현대차", Market.KR), listOf("현대자동차", "hyundai")),
        CatalogEntry(SymbolItem("373220.KS", "LG에너지솔루션", Market.KR), listOf("엘지에너지", "엘엔솔", "lges")),
        CatalogEntry(SymbolItem("068270.KS", "셀트리온", Market.KR), listOf("celltrion")),
        CatalogEntry(SymbolItem("086520.KQ", "에코프로", Market.KR), listOf("ecopro")),
        CatalogEntry(SymbolItem("196170.KQ", "알테오젠", Market.KR), listOf("alteogen")),
        CatalogEntry(SymbolItem("069500.KS", "KODEX 200", Market.KR), listOf("코덱스", "코스피200")),
        // 미국 (빅테크 / 인기 ETF)
        CatalogEntry(SymbolItem("AAPL", "애플", Market.US), listOf("apple")),
        CatalogEntry(SymbolItem("NVDA", "엔비디아", Market.US), listOf("nvidia")),
        CatalogEntry(SymbolItem("TSLA", "테슬라", Market.US), listOf("tesla")),
        CatalogEntry(SymbolItem("MSFT", "마이크로소프트", Market.US), listOf("마소", "microsoft")),
        CatalogEntry(SymbolItem("AMZN", "아마존", Market.US), listOf("amazon")),
        CatalogEntry(SymbolItem("GOOGL", "알파벳 (구글)", Market.US), listOf("구글", "google", "alphabet")),
        CatalogEntry(SymbolItem("SPY", "S&P 500 ETF", Market.US), listOf("스파이", "에스앤피", "sp500")),
        CatalogEntry(SymbolItem("QQQ", "나스닥100 ETF", Market.US), listOf("큐큐큐", "나스닥")),
        CatalogEntry(SymbolItem("SCHD", "미국배당다우존스 ETF", Market.US), listOf("슈드", "배당")),
        CatalogEntry(SymbolItem("TQQQ", "나스닥100 3배 ETF", Market.US), listOf("티큐", "티큐큐큐")),
        CatalogEntry(SymbolItem("SOXL", "반도체 3배 ETF", Market.US), listOf("속슬", "반도체")),
        // 코인
        CatalogEntry(SymbolItem("BTC-USD", "비트코인", Market.CRYPTO), listOf("비트", "bitcoin", "btc")),
        CatalogEntry(SymbolItem("ETH-USD", "이더리움", Market.CRYPTO), listOf("이더", "ethereum", "eth")),
        CatalogEntry(SymbolItem("SOL-USD", "솔라나", Market.CRYPTO), listOf("solana", "sol")),
        CatalogEntry(SymbolItem("XRP-USD", "리플", Market.CRYPTO), listOf("ripple", "xrp")),
        // 지수
        CatalogEntry(SymbolItem("^KS11", "코스피", Market.INDEX), listOf("kospi")),
        CatalogEntry(SymbolItem("^KQ11", "코스닥", Market.INDEX), listOf("kosdaq")),
        CatalogEntry(SymbolItem("^IXIC", "나스닥 종합", Market.INDEX), listOf("nasdaq")),
        CatalogEntry(SymbolItem("^GSPC", "S&P 500 지수", Market.INDEX), listOf("sp500", "에스앤피")),
    )

    val popular: List<SymbolItem> = entries.map { it.item }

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
        return entries
            .filter { e ->
                e.item.symbol.lowercase(Locale.ROOT).contains(q) ||
                    e.item.name.lowercase(Locale.ROOT).contains(q) ||
                    e.aliases.any { it.lowercase(Locale.ROOT).contains(q) }
            }
            .map { it.item }
    }

    fun findOrCreate(rawSymbol: String): SymbolItem {
        val trimmed = rawSymbol.trim()
        entries.firstOrNull { e ->
            e.item.name.equals(trimmed, ignoreCase = true) ||
                e.aliases.any { it.equals(trimmed, ignoreCase = true) }
        }?.let { return it.item }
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
