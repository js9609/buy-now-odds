#!/usr/bin/env python3
"""Independent reference implementation of buy-now-odds domain logic for cross-checking."""

from __future__ import annotations
import calendar
import datetime as dt
import math
from typing import Dict, List, Tuple

WEEK = 5
MONTH = 21
MIN_SAMPLES = 10
WARMUP = 120


def sma(values: List[float], period: int) -> List[float]:
    assert period > 0
    out = [math.nan] * len(values)
    for i in range(period - 1, len(values)):
        out[i] = sum(values[i - period + 1 : i + 1]) / period
    return out


def rsi(values: List[float], period: int = 14) -> List[float]:
    assert period > 0
    out = [math.nan] * len(values)
    if len(values) <= period:
        return out
    gain = 0.0
    loss = 0.0
    for i in range(1, period + 1):
        d = values[i] - values[i - 1]
        if d > 0:
            gain += d
        else:
            loss -= d
    avg_g = gain / period
    avg_l = loss / period

    def val(g: float, l: float) -> float:
        if g == 0.0 and l == 0.0:
            return 50.0
        if l == 0.0:
            return 100.0
        return 100.0 - 100.0 / (1.0 + g / l)

    out[period] = val(avg_g, avg_l)
    for i in range(period + 1, len(values)):
        d = values[i] - values[i - 1]
        g = d if d > 0 else 0.0
        l = -d if d < 0 else 0.0
        avg_g = (avg_g * (period - 1) + g) / period
        avg_l = (avg_l * (period - 1) + l) / period
        out[i] = val(avg_g, avg_l)
    return out


def rsi_bucket(v: float) -> int:
    assert not math.isnan(v)
    if v < 30:
        return 0
    if v < 50:
        return 1
    if v < 70:
        return 2
    return 3


def ma_order(c: float, m5: float, m20: float, m60: float, m120: float) -> str:
    items = [("종가", c), ("5", m5), ("20", m20), ("60", m60), ("120", m120)]
    ordered = sorted(enumerate(items), key=lambda kv: (-kv[1][1], kv[0]))
    return ">".join(kv[1][0] for kv in ordered)


def trend(m5: float, m20: float, m60: float, m120: float) -> str:
    if m5 > m20 > m60 > m120:
        return "정배열"
    if m5 < m20 < m60 < m120:
        return "역배열"
    return "혼조"


def subtract_months(d: dt.date, months: int) -> dt.date:
    y = d.year
    m = d.month - months
    while m <= 0:
        m += 12
        y -= 1
    max_day = calendar.monthrange(y, m)[1]
    return dt.date(y, m, min(d.day, max_day))


def analyze(
    raw_candles: List[Tuple[dt.date, float]],
    months: int,
    target_pct: float,
    horizon_days: Tuple[int, ...] = (WEEK, MONTH),
) -> dict:
    assert months > 0 and math.isfinite(target_pct)
    clean_horizons = sorted(set(horizon_days))
    assert clean_horizons and all(1 <= h <= 365 for h in clean_horizons)
    dedup: Dict[dt.date, float] = {}
    for d, c in raw_candles:
        if math.isfinite(c) and c > 0.0:
            dedup[d] = c
    candles = sorted(dedup.items(), key=lambda kv: kv[0])
    if len(candles) < WARMUP + clean_horizons[0] + 5:
        raise ValueError("insufficient data")

    closes = [c for _, c in candles]
    ma5 = sma(closes, 5)
    ma20 = sma(closes, 20)
    ma60 = sma(closes, 60)
    ma120 = sma(closes, 120)
    r = rsi(closes, 14)
    last = len(candles) - 1
    win_start = subtract_months(candles[last][0], months)
    target = target_pct / 100.0

    def valid(i: int) -> bool:
        return not math.isnan(ma120[i]) and not math.isnan(r[i])

    def exact_k(i: int) -> str:
        return f"{ma_order(closes[i], ma5[i], ma20[i], ma60[i], ma120[i])}|{rsi_bucket(r[i])}"

    def loose_k(i: int) -> str:
        return f"{trend(ma5[i], ma20[i], ma60[i], ma120[i])}|{rsi_bucket(r[i])}"

    def pct_ret(a: int, b: int) -> float:
        return (closes[b] - closes[a]) / closes[a]

    eligible = [i for i in range(last) if valid(i) and candles[i][0] >= win_start]
    exact_all = [i for i in eligible if exact_k(i) == exact_k(last)]
    loose_all = [i for i in eligible if loose_k(i) == loose_k(last)]

    def stats(h: int) -> dict:
        exact_idx = [i for i in exact_all if i + h <= last]
        loose_idx = [i for i in loose_all if i + h <= last]
        use_loose = len(exact_idx) < MIN_SAMPLES and len(loose_idx) > len(exact_idx)
        idx = loose_idx if use_loose else exact_idx
        rets = [pct_ret(i, i + h) for i in idx]
        hits = sum(1 for x in rets if x >= target)
        touch = sum(1 for i in idx if any(pct_ret(i, i + k) >= target for k in range(1, h + 1)))
        base = [i for i in eligible if i + h <= last]
        base_hits = sum(1 for i in base if pct_ret(i, i + h) >= target)
        n = len(rets)
        s_rets = sorted(rets)
        clusters = 0
        prev = -2
        for i in idx:
            if i != prev + 1:
                clusters += 1
            prev = i
        median = 0.0 if n == 0 else (s_rets[n // 2] if n % 2 == 1 else (s_rets[n // 2 - 1] + s_rets[n // 2]) / 2)
        return {
            "days": h,
            "mode": "LOOSE" if use_loose else "EXACT",
            "n": n,
            "hits": hits,
            "hit_prob": hits / n if n else 0.0,
            "up_prob": sum(1 for x in rets if x > 0) / n if n else 0.0,
            "touch_prob": touch / n if n else 0.0,
            "mean": sum(rets) / n if n else 0.0,
            "median": median,
            "min": s_rets[0] if n else 0.0,
            "max": s_rets[-1] if n else 0.0,
            "clusters": clusters,
            "baseline": base_hits / len(base) if base else 0.0,
            "baseline_n": len(base),
        }

    horizons_out = {h: stats(h) for h in clean_horizons}
    return {
        "rsi": r[last],
        "ma_order": ma_order(closes[last], ma5[last], ma20[last], ma60[last], ma120[last]),
        "horizons": horizons_out,
    }


def _demo_vector() -> List[Tuple[dt.date, float]]:
    start = dt.date(2022, 1, 1)
    out = []
    price = 100.0
    for i in range(500):
        step = math.sin(i * 0.13) * 1.8 + math.cos(i * 0.047) * 1.1 + 0.06
        price = max(10.0, price + step)
        out.append((start + dt.timedelta(days=i), round(price, 4)))
    return out


if __name__ == "__main__":
    print(analyze(_demo_vector(), months=12, target_pct=3.0, horizon_days=(5, 21, 63)))
