package com.js9609.buynowodds.domain

import java.time.LocalDate

object Analyzer {
    const val WEEK = 5
    const val MONTH = 21
    const val MIN_HORIZON_DAYS = 1
    const val MAX_HORIZON_DAYS = 365
    val DEFAULT_HORIZONS = listOf(WEEK, MONTH)
    const val MIN_SAMPLES = 10
    private const val WARMUP = 120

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
    ): Analysis {
        require(months > 0) { "months must be positive" }
        require(targetPct.isFinite()) { "targetPct must be finite" }
        val cleanHorizons = horizonDays.distinct().sorted()
        require(cleanHorizons.isNotEmpty()) { "horizonDays must not be empty" }
        require(cleanHorizons.all { it in MIN_HORIZON_DAYS..MAX_HORIZON_DAYS }) {
            "horizonDays must be in $MIN_HORIZON_DAYS..$MAX_HORIZON_DAYS"
        }

        // 비정상 가격 제거 → 동일 날짜 중복 제거(나중 항목 유지) → 날짜 오름차순 정렬
        val dedup = LinkedHashMap<LocalDate, Double>(rawCandles.size)
        for (c in rawCandles) {
            if (c.close.isFinite() && c.close > 0.0) {
                dedup[c.date] = c.close
            }
        }
        val candles = dedup.entries
            .sortedBy { it.key }
            .map { Candle(it.key, it.value) }

        val minRequired = WARMUP + cleanHorizons.first() + 5
        if (candles.size < minRequired) {
            throw InsufficientDataException("데이터가 너무 적어요 (최소 약 ${minRequired}거래일 필요, 현재 ${candles.size}일)")
        }
        val closes = DoubleArray(candles.size) { candles[it].close }
        val ma5 = Indicators.sma(closes, 5)
        val ma20 = Indicators.sma(closes, 20)
        val ma60 = Indicators.sma(closes, 60)
        val ma120 = Indicators.sma(closes, 120)
        val rsi = Indicators.rsi(closes, 14)

        val last = candles.lastIndex
        val windowStart = candles[last].date.minusMonths(months.toLong())
        val target = targetPct / 100.0

        fun valid(i: Int) = !ma120[i].isNaN() && !rsi[i].isNaN()
        fun exactKey(i: Int) = Indicators.maOrder(closes[i], ma5[i], ma20[i], ma60[i], ma120[i]) + "|" + Indicators.rsiBucket(rsi[i])
        fun looseKey(i: Int) = Indicators.trend(ma5[i], ma20[i], ma60[i], ma120[i]) + "|" + Indicators.rsiBucket(rsi[i])
        fun pctReturn(from: Int, to: Int) = (closes[to] - closes[from]) / closes[from]

        if (!valid(last)) throw InsufficientDataException("지표를 계산할 데이터가 부족해요")

        val today = MarketState(
            close = closes[last],
            ma5 = ma5[last],
            ma20 = ma20[last],
            ma60 = ma60[last],
            ma120 = ma120[last],
            maOrder = Indicators.maOrder(closes[last], ma5[last], ma20[last], ma60[last], ma120[last]),
            trend = Indicators.trend(ma5[last], ma20[last], ma60[last], ma120[last]),
            rsi = rsi[last],
            rsiBucket = Indicators.rsiBucket(rsi[last]),
        )

        val eligibleInWindow = (0 until last).filter { valid(it) && candles[it].date >= windowStart }
        if (eligibleInWindow.isEmpty()) {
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
            )
        }

        return Analysis(
            asOf = candles[last].date,
            windowStart = windowStart,
            months = months,
            targetPct = targetPct,
            today = today,
            horizons = cleanHorizons.map(::stats),
        )
    }
}
