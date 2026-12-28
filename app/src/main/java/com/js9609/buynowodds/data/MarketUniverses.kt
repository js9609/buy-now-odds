package com.js9609.buynowodds.data

enum class ScreenerUniverse(
    val shortLabel: String,
    val title: String,
    val subtitle: String,
) {
    KR_TOP30(
        shortLabel = "한국 Top 30",
        title = "한국 대표 시총 Top 30",
        subtitle = "코스피 시가총액 상위 대표 30종목 기준",
    ),
    NASDAQ_TOP30(
        shortLabel = "나스닥 Top 30",
        title = "나스닥 대표 시총 Top 30",
        subtitle = "NASDAQ-100 시가총액 상위 대표 30종목 기준",
    ),
    FAVORITES(
        shortLabel = "★ 즐겨찾기",
        title = "내 즐겨찾기 종목",
        subtitle = "저장한 관심종목 일괄 비교",
    ),
}

object MarketUniverses {
    /** 비교 기준 대표 ETF (미국 지수·레버리지 3종). */
    val usBenchmarkEtfs: List<SymbolItem> = listOf(
        SymbolItem("SPY", "SPY (S&P 500)", Market.US),
        SymbolItem("QQQ", "QQQ (나스닥100)", Market.US),
        SymbolItem("QLD", "QLD (나스닥 2배)", Market.US),
    )

    val krBenchmarkEtf = SymbolItem("069500.KS", "KODEX 200", Market.KR)

    fun benchmarkEtfsFor(universe: ScreenerUniverse): List<SymbolItem> = when (universe) {
        ScreenerUniverse.KR_TOP30 -> listOf(krBenchmarkEtf) + usBenchmarkEtfs
        ScreenerUniverse.NASDAQ_TOP30 -> usBenchmarkEtfs
        ScreenerUniverse.FAVORITES -> listOf(krBenchmarkEtf) + usBenchmarkEtfs
    }

    /** 한국 코스피 대표 시가총액 상위 30종목 (유동적 시총 순위를 대표하는 주요 대형주 30선). */
    val krTop30: List<SymbolItem> = listOf(
        SymbolItem("005930.KS", "삼성전자", Market.KR),
        SymbolItem("000660.KS", "SK하이닉스", Market.KR),
        SymbolItem("373220.KS", "LG에너지솔루션", Market.KR),
        SymbolItem("207940.KS", "삼성바이오로직스", Market.KR),
        SymbolItem("005380.KS", "현대차", Market.KR),
        SymbolItem("000270.KS", "기아", Market.KR),
        SymbolItem("068270.KS", "셀트리온", Market.KR),
        SymbolItem("105560.KS", "KB금융", Market.KR),
        SymbolItem("055550.KS", "신한지주", Market.KR),
        SymbolItem("035420.KS", "NAVER", Market.KR),
        SymbolItem("005490.KS", "POSCO홀딩스", Market.KR),
        SymbolItem("012450.KS", "한화에어로스페이스", Market.KR),
        SymbolItem("032830.KS", "삼성생명", Market.KR),
        SymbolItem("028260.KS", "삼성물산", Market.KR),
        SymbolItem("329180.KS", "HD현대중공업", Market.KR),
        SymbolItem("009540.KS", "HD한국조선해양", Market.KR),
        SymbolItem("012330.KS", "현대모비스", Market.KR),
        SymbolItem("086790.KS", "하나금융지주", Market.KR),
        SymbolItem("138040.KS", "메리츠금융지주", Market.KR),
        SymbolItem("035720.KS", "카카오", Market.KR),
        SymbolItem("006400.KS", "삼성SDI", Market.KR),
        SymbolItem("051910.KS", "LG화학", Market.KR),
        SymbolItem("000810.KS", "삼성화재", Market.KR),
        SymbolItem("034020.KS", "두산에너빌리티", Market.KR),
        SymbolItem("015760.KS", "한국전력", Market.KR),
        SymbolItem("010130.KS", "고려아연", Market.KR),
        SymbolItem("011200.KS", "HMM", Market.KR),
        SymbolItem("033780.KS", "KT&G", Market.KR),
        SymbolItem("066570.KS", "LG전자", Market.KR),
        SymbolItem("017670.KS", "SK텔레콤", Market.KR),
    )

    /** 미국 나스닥(NASDAQ-100) 대표 시가총액 상위 30종목. */
    val nasdaqTop30: List<SymbolItem> = listOf(
        SymbolItem("AAPL", "애플", Market.US),
        SymbolItem("NVDA", "엔비디아", Market.US),
        SymbolItem("MSFT", "마이크로소프트", Market.US),
        SymbolItem("AMZN", "아마존", Market.US),
        SymbolItem("GOOGL", "알파벳(구글)", Market.US),
        SymbolItem("META", "메타", Market.US),
        SymbolItem("AVGO", "브로드컴", Market.US),
        SymbolItem("TSLA", "테슬라", Market.US),
        SymbolItem("COST", "코스트코", Market.US),
        SymbolItem("NFLX", "넷플릭스", Market.US),
        SymbolItem("PLTR", "팔란티어", Market.US),
        SymbolItem("TMUS", "T모바일", Market.US),
        SymbolItem("CSCO", "시스코", Market.US),
        SymbolItem("LIN", "린데", Market.US),
        SymbolItem("PEP", "펩시코", Market.US),
        SymbolItem("AMD", "AMD", Market.US),
        SymbolItem("ISRG", "인튜이티브서지컬", Market.US),
        SymbolItem("INTU", "인튜이트", Market.US),
        SymbolItem("TXN", "텍사스인스트루먼트", Market.US),
        SymbolItem("QCOM", "퀄컴", Market.US),
        SymbolItem("AMGN", "암젠", Market.US),
        SymbolItem("BKNG", "부킹홀딩스", Market.US),
        SymbolItem("ADBE", "어도비", Market.US),
        SymbolItem("AMAT", "어플라이드머티리얼즈", Market.US),
        SymbolItem("PANW", "팔로알토", Market.US),
        SymbolItem("HON", "하니웰", Market.US),
        SymbolItem("GILD", "길리어드", Market.US),
        SymbolItem("MU", "마이크론", Market.US),
        SymbolItem("APP", "앱러빈", Market.US),
        SymbolItem("CRWD", "크라우드스트라이크", Market.US),
    )

    fun symbolsFor(universe: ScreenerUniverse, favorites: List<SymbolItem>): List<SymbolItem> = when (universe) {
        ScreenerUniverse.KR_TOP30 -> krTop30
        ScreenerUniverse.NASDAQ_TOP30 -> nasdaqTop30
        ScreenerUniverse.FAVORITES -> favorites
    }
}
