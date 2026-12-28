package com.js9609.buynowodds.domain

import java.time.LocalDate

object Analyzer {
    const val WEEK = 5
    const val MONTH = 21
    const val MIN_HORIZON_DAYS = 1
    const val MAX_HORIZON_DAYS = 365
    val DEFAULT_HORIZONS = listOf(WEEK, MONTH)
    const val MIN_SAMPLES = 10

    /**
     * 오늘(마지막 캔들)과 같은 상태였던 과거 날짜를 [months]개월 구간에서 찾아
     * 사용자가 선택한 [horizonDays](거래일) 뒤 [targetPct]% 이상 오른 비율을 계산한다.
     * 지표는 전체 이력으로 계산하고, 표본 날짜만 구간으로 제한한다(워밍업 확보).
     */
    fun analyze(
        rawCandles: List<Candle>,
        months: Int,
        targetPct: Double,
        horizonDays: List<Int> = DEFAULT_HORIZONS,
        indicators: Set<IndicatorType> = IndicatorType.DEFAULT_SET,
    ): Analysis {
        require(months > 0) { "months must be positive" }
        require(targetPct.isFinite()) { "targetPct must be finite" }
        val cleanHorizons = horizonDays.distinct().sorted()
        require(cleanHorizons.isNotEmpty()) { "horizonDays must not be empty" }
        require(cleanHorizons.all { it in MIN_HORIZON_DAYS..MAX_HORIZON_DAYS }) {
            "horizonDays must be in $MIN_HORIZON_DAYS..$MAX_HORIZON_DAYS"
        }
        val activeIndicators = IndicatorType.ordered(indicators)
        require(activeIndicators.isNotEmpty()) { "indicators must not be empty" }

        // 비정상 가격 제거 → 동일 날짜 중복 제거(나중 종가 유지, 동일 날짜 유효 거래량·고가·저가 보존) → 날짜 오름차순 정렬
        val dedup = LinkedHashMap<LocalDate, Candle>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) {
                val prev = dedup[c.date]
                val cleanVol = c.volume?.takeIf { it.isFinite() && it > 0.0 } ?: prev?.volume
                val cleanHigh = c.high?.takeIf { it.isFinite() && it > 0.0 }?.let { maxOf(it, c.close) }
                    ?: prev?.high?.let { maxOf(it, c.close) }
                val cleanLow = c.low?.takeIf { it.isFinite() && it > 0.0 }?.let { minOf(it, c.close) }
                    ?: prev?.low?.let { minOf(it, c.close) }
                dedup[c.date] = Candle(c.date, c.close, cleanVol, cleanHigh, cleanLow)
            }
        }
        val candles = dedup.values.sortedBy { it.date }

        val requiredWarmup = activeIndicators.maxOf { it.warmupBars }
        val minRequired = requiredWarmup + cleanHorizons.first() + 5
        if (candles.size < minRequired) {
            throw InsufficientDataException("데이터가 너무 적어요 (최소 약 ${minRequired}거래일 필요, 현재 ${candles.size}일)")
        }

        val closes = DoubleArray(candles.size) { candles[it].close }
        val highs = DoubleArray(candles.size) { candles[it].high ?: candles[it].close }
        val lows = DoubleArray(candles.size) { candles[it].low ?: candles[it].close }
        val volumes = DoubleArray(candles.size) { candles[it].volume ?: Double.NaN }
        val ma5 = Indicators.sma(closes, 5)
        val ma20 = Indicators.sma(closes, 20)
        val ma60 = Indicators.sma(closes, 60)
        val ma120 = Indicators.sma(closes, 120)
        val ma200 = Indicators.sma(closes, 200)
        val rsi = Indicators.rsi(closes, 14)
        val macdSeries = Indicators.macd(closes)
        val bbSeries = Indicators.bollinger(closes)
        val volSeries = Indicators.volumeRatio(volumes)
        val ichiSeries = Indicators.ichimoku(highs, lows, closes)

        val last = candles.lastIndex
        val windowStart = candles[last].date.minusMonths(months.toLong())
        val target = targetPct / 100.0

        val useMa = IndicatorType.MA in indicators
        val useRsi = IndicatorType.RSI in indicators
        val useMacd = IndicatorType.MACD in indicators
        val useBb = IndicatorType.BOLLINGER in indicators
        val useVol = IndicatorType.VOLUME in indicators
        val useIchi = IndicatorType.ICHIMOKU in indicators

        fun ichiReady(i: Int): Boolean =
            i >= 82 && !ichiSeries.cloudTop[i].isNaN() && !ichiSeries.cloudTop[i - 5].isNaN()

        fun validWithoutVol(i: Int): Boolean {
            if (useMa && ma120[i].isNaN()) return false
            if (useRsi && rsi[i].isNaN()) return false
            if (useMacd && macdSeries.histogram[i].isNaN()) return false
            if (useBb && bbSeries.percentB[i].isNaN()) return false
            if (useIchi && !ichiReady(i)) return false
            return true
        }

        fun valid(i: Int): Boolean = validWithoutVol(i) && (!useVol || !volSeries.ratio[i].isNaN())

        fun exactKey(i: Int): String = buildString {
            var first = true
            fun addPart(part: String) {
                if (!first) append('|')
                first = false
                append(part)
            }
            if (useMa) addPart(Indicators.maOrder(closes[i], ma5[i], ma20[i], ma60[i], ma120[i]))
            if (useRsi) addPart(Indicators.rsiBucket(rsi[i]).toString())
            if (useMacd) addPart("M${Indicators.macdBucket(macdSeries.macd[i], macdSeries.histogram[i])}")
            if (useBb) addPart("B${Indicators.bollingerBucket(bbSeries.percentB[i])}")
            if (useVol) addPart("V${Indicators.volumeBucket(volSeries.ratio[i])}")
            if (useIchi) addPart("I${Indicators.ichimokuBucket(closes, ichiSeries, i)}")
        }

        fun looseKey(i: Int): String = buildString {
            var first = true
            fun addPart(part: String) {
                if (!first) append('|')
                first = false
                append(part)
            }
            if (useMa) addPart(Indicators.trend(ma5[i], ma20[i], ma60[i], ma120[i]))
            if (useRsi) addPart(Indicators.rsiBucket(rsi[i]).toString())
            if (useMacd) addPart(if (macdSeries.histogram[i] >= 0.0) "M+" else "M-")
            if (useBb) addPart(if (bbSeries.percentB[i] < 0.5) "B-" else "B+")
            if (useVol) addPart(if (volSeries.ratio[i] >= 1.0) "V+" else "V-")
            if (useIchi) addPart(if (closes[i] > ichiSeries.cloudTop[i]) "I+" else "I-")
        }

        fun pctReturn(from: Int, to: Int) = (closes[to] - closes[from]) / closes[from]

        if (useVol && volSeries.ratio[last].isNaN()) {
            throw InsufficientDataException(
                "이 종목은 최근 거래량 데이터가 부족해 '거래량 비율' 지표를 계산할 수 없어요.",
                missingVolume = true,
            )
        }
        if (!valid(last)) throw InsufficientDataException("선택한 지표를 계산할 데이터가 부족해요.")

        val todayMacd = if (!macdSeries.histogram[last].isNaN()) {
            MacdState(
                macd = macdSeries.macd[last],
                signal = macdSeries.signal[last],
                histogram = macdSeries.histogram[last],
                bucket = Indicators.macdBucket(macdSeries.macd[last], macdSeries.histogram[last]),
            )
        } else null

        val todayBb = if (!bbSeries.percentB[last].isNaN()) {
            BollingerState(
                upper = bbSeries.upper[last],
                middle = bbSeries.middle[last],
                lower = bbSeries.lower[last],
                percentB = bbSeries.percentB[last],
                bucket = Indicators.bollingerBucket(bbSeries.percentB[last]),
            )
        } else null

        val todayVol = if (!volSeries.ratio[last].isNaN() && !volumes[last].isNaN()) {
            VolumeState(
                volume = volumes[last],
                avg20 = volSeries.avg[last],
                ratio = volSeries.ratio[last],
                bucket = Indicators.volumeBucket(volSeries.ratio[last]),
            )
        } else null

        val todayIchi = if (
            last >= 77 &&
            !ichiSeries.cloudTop[last].isNaN() &&
            !ichiSeries.tenkan[last].isNaN() &&
            !ichiSeries.kijun[last].isNaN()
        ) {
            val top = ichiSeries.cloudTop[last]
            val bot = ichiSeries.cloudBottom[last]
            val tenkan = ichiSeries.tenkan[last]
            val kijun = ichiSeries.kijun[last]
            val chikouBull = last >= 26 && closes[last] > closes[last - 26]
            val chikouBear = last >= 26 && closes[last] < closes[last - 26]
            val tkBull = tenkan > kijun
            val tkBear = tenkan < kijun
            val fA = ichiSeries.futureSpanA[last]
            val fB = ichiSeries.futureSpanB[last]
            IchimokuState(
                tenkan = tenkan,
                kijun = kijun,
                spanA = ichiSeries.spanA[last],
                spanB = ichiSeries.spanB[last],
                cloudTop = top,
                cloudBottom = bot,
                futureSpanA = fA,
                futureSpanB = fB,
                chikouBullish = chikouBull,
                tenkanAboveKijun = tkBull,
                bullishCloud = ichiSeries.spanA[last] >= ichiSeries.spanB[last],
                futureBullishCloud = !fA.isNaN() && !fB.isNaN() && fA >= fB,
                tripleBullish = closes[last] > top && tkBull && chikouBull,
                tripleBearish = closes[last] < bot && tkBear && chikouBear,
                bucket = Indicators.ichimokuBucket(closes, ichiSeries, last),
            )
        } else null

        val todayHasMa = !ma120[last].isNaN()
        val todayHasRsi = !rsi[last].isNaN()
        val today = MarketState(
            close = closes[last],
            ma5 = ma5[last],
            ma20 = ma20[last],
            ma60 = ma60[last],
            ma120 = ma120[last],
            maOrder = if (todayHasMa) Indicators.maOrder(closes[last], ma5[last], ma20[last], ma60[last], ma120[last]) else "",
            trend = if (todayHasMa) Indicators.trend(ma5[last], ma20[last], ma60[last], ma120[last]) else "",
            rsi = rsi[last],
            rsiBucket = if (todayHasRsi) Indicators.rsiBucket(rsi[last]) else -1,
            macd = todayMacd,
            bollinger = todayBb,
            volume = todayVol,
            ichimoku = todayIchi,
        )

        val eligibleInWindow = (0 until last).filter { valid(it) && candles[it].date >= windowStart }
        if (eligibleInWindow.isEmpty()) {
            val missingVolInWindow = useVol && (0 until last).any { validWithoutVol(it) && candles[it].date >= windowStart }
            if (missingVolInWindow) {
                throw InsufficientDataException(
                    "선택한 기간에 거래량 데이터가 부족해 '거래량 비율' 지표를 계산할 수 없어요.",
                    missingVolume = true,
                )
            }
            throw InsufficientDataException(
                "선택한 기간에 분석 가능한 데이터가 없어요. 기간을 넓혀 보세요.",
                emptyWindow = true,
            )
        }

        val exactToday = exactKey(last)
        val looseToday = looseKey(last)
        val exactAll = eligibleInWindow.filter { exactKey(it) == exactToday }
        val looseAll = eligibleInWindow.filter { looseKey(it) == looseToday }

        fun stats(h: Int): HorizonStats {
            val exactIdx = exactAll.filter { it + h <= last }
            val looseIdx = looseAll.filter { it + h <= last }
            val useLoose = exactIdx.size < MIN_SAMPLES && looseIdx.size > exactIdx.size
            val mode = if (useLoose) MatchMode.LOOSE else MatchMode.EXACT
            val idx = if (useLoose) looseIdx else exactIdx

            val rets = idx.map { pctReturn(it, it + h) }
            val samples = idx.indices.map { pos ->
                val i = idx[pos]
                val r = rets[pos]
                SampleDay(
                    date = candles[i].date,
                    entryClose = closes[i],
                    exitDate = candles[i + h].date,
                    exitClose = closes[i + h],
                    returnRatio = r,
                    hit = r >= target,
                )
            }.asReversed()

            val hits = rets.count { it >= target }
            val touch = idx.count { i -> (1..h).any { pctReturn(i, i + it) >= target } }
            val sorted = rets.sorted()
            val n = rets.size
            val (lo, hi) = Indicators.wilson(hits, n)
            var clusters = 0
            var prev = -2
            for (i in idx) { if (i != prev + 1) clusters++; prev = i }

            val base = eligibleInWindow.filter { it + h <= last }
            val baseHits = base.count { pctReturn(it, it + h) >= target }
            val risk = Diagnostics.computeRiskMetrics(
                indices = idx,
                horizonDays = h,
                targetRatio = target,
                closes = closes,
                highs = highs,
                lows = lows,
                ma200 = ma200,
            )

            return HorizonStats(
                horizonDays = h,
                mode = mode,
                n = n,
                hits = hits,
                hitProb = if (n == 0) 0.0 else hits.toDouble() / n,
                upProb = if (n == 0) 0.0 else rets.count { it > 0 }.toDouble() / n,
                touchProb = if (n == 0) 0.0 else touch.toDouble() / n,
                mean = if (n == 0) 0.0 else rets.average(),
                median = when {
                    n == 0 -> 0.0
                    n % 2 == 1 -> sorted[n / 2]
                    else -> (sorted[n / 2 - 1] + sorted[n / 2]) / 2
                },
                min = sorted.firstOrNull() ?: 0.0,
                max = sorted.lastOrNull() ?: 0.0,
                ciLow = lo, ciHigh = hi,
                clusters = clusters,
                baselineHitProb = if (base.isEmpty()) 0.0 else baseHits.toDouble() / base.size,
                baselineN = base.size,
                samples = samples,
                risk = risk,
            )
        }

        return Analysis(
            asOf = candles[last].date,
            windowStart = windowStart,
            months = months,
            targetPct = targetPct,
            today = today,
            horizons = cleanHorizons.map(::stats),
            indicators = activeIndicators.toSet(),
        )
    }
}
