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


def ema(values: List[float], period: int) -> List[float]:
    assert period > 0
    out = [math.nan] * len(values)
    if len(values) < period:
        return out
    out[period - 1] = sum(values[:period]) / period
    k = 2.0 / (period + 1)
    for i in range(period, len(values)):
        out[i] = values[i] * k + out[i - 1] * (1.0 - k)
    return out


def macd(values: List[float], fast: int = 12, slow: int = 26, signal: int = 9):
    n = len(values)
    m_line = [math.nan] * n
    s_line = [math.nan] * n
    hist = [math.nan] * n
    if n < slow:
        return m_line, s_line, hist
    ef = ema(values, fast)
    es = ema(values, slow)
    m_start = slow - 1
    for i in range(m_start, n):
        m_line[i] = ef[i] - es[i]
    s_start = m_start + signal - 1
    if n <= s_start:
        return m_line, s_line, hist
    s_line[s_start] = sum(m_line[m_start : s_start + 1]) / signal
    hist[s_start] = m_line[s_start] - s_line[s_start]
    k = 2.0 / (signal + 1)
    for i in range(s_start + 1, n):
        s_line[i] = m_line[i] * k + s_line[i - 1] * (1.0 - k)
        hist[i] = m_line[i] - s_line[i]
    return m_line, s_line, hist


def macd_bucket(m: float, h: float) -> int:
    if m >= 0.0 and h >= 0.0:
        return 0
    if m >= 0.0:
        return 1
    if h >= 0.0:
        return 2
    return 3


def bollinger(values: List[float], period: int = 20, mult: float = 2.0):
    n = len(values)
    mid = sma(values, period)
    upper = [math.nan] * n
    lower = [math.nan] * n
    pct_b = [math.nan] * n
    for i in range(period - 1, n):
        m = mid[i]
        sd = math.sqrt(sum((values[j] - m) ** 2 for j in range(i - period + 1, i + 1)) / period)
        u = m + mult * sd
        l = m - mult * sd
        upper[i], lower[i] = u, l
        band = u - l
        eps = max(1e-15, abs(m) * 1e-10)
        pct_b[i] = 0.5 if band <= eps else (values[i] - l) / band
    return upper, mid, lower, pct_b


def bollinger_bucket(pb: float) -> int:
    if pb < 0.0:
        return 0
    if pb < 0.5:
        return 1
    if pb < 1.0:
        return 2
    return 3


def volume_ratio(volumes: List[float], period: int = 20, min_valid: int = 15):
    n = len(volumes)
    avg = [math.nan] * n
    ratio = [math.nan] * n
    for i in range(period - 1, n):
        cur = volumes[i]
        if not math.isfinite(cur) or cur <= 0.0:
            continue
        vals = [volumes[j] for j in range(i - period + 1, i + 1) if math.isfinite(volumes[j]) and volumes[j] > 0.0]
        if len(vals) >= min_valid:
            a = sum(vals) / len(vals)
            avg[i] = a
            ratio[i] = cur / a
    return avg, ratio


def volume_bucket(r: float) -> int:
    if r < 0.7:
        return 0
    if r < 1.0:
        return 1
    if r < 1.5:
        return 2
    return 3


def ichimoku(
    highs: List[float],
    lows: List[float],
    closes: List[float],
    tenkan_p: int = 9,
    kijun_p: int = 26,
    senkou_b_p: int = 52,
    disp: int = 26,
):
    n = len(closes)
    eff_h = [max(h, c) if (h is not None and math.isfinite(h) and h > 0.0) else c for h, c in zip(highs, closes)]
    eff_l = [min(l, c) if (l is not None and math.isfinite(l) and l > 0.0) else c for l, c in zip(lows, closes)]

    def midpoint(p: int) -> List[float]:
        out = [math.nan] * n
        for i in range(p - 1, n):
            out[i] = (max(eff_h[i - p + 1 : i + 1]) + min(eff_l[i - p + 1 : i + 1])) / 2.0
        return out

    tenkan = midpoint(tenkan_p)
    kijun = midpoint(kijun_p)
    f_span_a = [(tenkan[i] + kijun[i]) / 2.0 if not math.isnan(tenkan[i]) and not math.isnan(kijun[i]) else math.nan for i in range(n)]
    f_span_b = midpoint(senkou_b_p)
    span_a = [math.nan] * n
    span_b = [math.nan] * n
    c_top = [math.nan] * n
    c_bot = [math.nan] * n
    for i in range(disp, n):
        a, b = f_span_a[i - disp], f_span_b[i - disp]
        span_a[i], span_b[i] = a, b
        if not math.isnan(a) and not math.isnan(b):
            c_top[i], c_bot[i] = max(a, b), min(a, b)
    return tenkan, kijun, span_a, span_b, c_top, c_bot


def ichimoku_bucket(closes: List[float], c_top: List[float], c_bot: List[float], idx: int, lookback: int = 5) -> int:
    c = closes[idx]
    if c < c_bot[idx]:
        return 0
    if c <= c_top[idx]:
        return 1
    for k in range(max(0, idx - lookback), idx):
        if not math.isnan(c_top[k]) and closes[k] <= c_top[k]:
            return 2
    return 3


def subtract_months(d: dt.date, months: int) -> dt.date:
    y = d.year
    m = d.month - months
    while m <= 0:
        m += 12
        y -= 1
    max_day = calendar.monthrange(y, m)[1]
    return dt.date(y, m, min(d.day, max_day))


WARMUP_MAP = {"MA": 120, "RSI": 15, "MACD": 34, "BOLLINGER": 20, "VOLUME": 20, "ICHIMOKU": 83}


def analyze(
    raw_candles: List[Tuple],
    months: int,
    target_pct: float,
    horizon_days: Tuple[int, ...] = (WEEK, MONTH),
    indicators: Tuple[str, ...] = ("MA", "RSI"),
) -> dict:
    assert months > 0 and math.isfinite(target_pct)
    clean_horizons = sorted(set(horizon_days))
    assert clean_horizons and all(1 <= h <= 365 for h in clean_horizons)
    ind_set = set(indicators)
    assert ind_set
    dedup: Dict[dt.date, Tuple[float, float, float, float]] = {}
    for row in raw_candles:
        d, c = row[0], row[1]
        prev = dedup.get(d)
        prev_v = prev[1] if prev else math.nan
        prev_h = prev[2] if prev else math.nan
        prev_l = prev[3] if prev else math.nan
        v = row[2] if len(row) > 2 and row[2] is not None and math.isfinite(row[2]) and row[2] > 0.0 else prev_v
        h = row[3] if len(row) > 3 and row[3] is not None and math.isfinite(row[3]) and row[3] > 0.0 else prev_h
        l = row[4] if len(row) > 4 and row[4] is not None and math.isfinite(row[4]) and row[4] > 0.0 else prev_l
        if math.isfinite(c) and c > 0.0:
            dedup[d] = (c, v, h, l)
    candles = sorted(dedup.items(), key=lambda kv: kv[0])
    warmup = max(WARMUP_MAP[k] for k in ind_set)
    if len(candles) < warmup + clean_horizons[0] + 5:
        raise ValueError("insufficient data")

    closes = [kv[1][0] for kv in candles]
    vols = [kv[1][1] for kv in candles]
    highs = [kv[1][2] if not math.isnan(kv[1][2]) else kv[1][0] for kv in candles]
    lows = [kv[1][3] if not math.isnan(kv[1][3]) else kv[1][0] for kv in candles]
    ma5 = sma(closes, 5)
    ma20 = sma(closes, 20)
    ma60 = sma(closes, 60)
    ma120 = sma(closes, 120)
    r = rsi(closes, 14)
    m_line, s_line, m_hist = macd(closes)
    _, _, _, bb_pb = bollinger(closes)
    _, vol_r = volume_ratio(vols)
    i_tenkan, i_kijun, i_sa, i_sb, i_top, i_bot = ichimoku(highs, lows, closes)

    last = len(candles) - 1
    win_start = subtract_months(candles[last][0], months)
    target = target_pct / 100.0

    def valid(i: int) -> bool:
        if "MA" in ind_set and math.isnan(ma120[i]):
            return False
        if "RSI" in ind_set and math.isnan(r[i]):
            return False
        if "MACD" in ind_set and math.isnan(m_hist[i]):
            return False
        if "BOLLINGER" in ind_set and math.isnan(bb_pb[i]):
            return False
        if "VOLUME" in ind_set and math.isnan(vol_r[i]):
            return False
        if "ICHIMOKU" in ind_set and (i < 82 or math.isnan(i_top[i]) or math.isnan(i_top[i - 5])):
            return False
        return True

    if not valid(last):
        raise ValueError("insufficient indicator data on latest bar")

    def exact_k(i: int) -> str:
        parts = []
        if "MA" in ind_set:
            parts.append(ma_order(closes[i], ma5[i], ma20[i], ma60[i], ma120[i]))
        if "RSI" in ind_set:
            parts.append(str(rsi_bucket(r[i])))
        if "MACD" in ind_set:
            parts.append(f"M{macd_bucket(m_line[i], m_hist[i])}")
        if "BOLLINGER" in ind_set:
            parts.append(f"B{bollinger_bucket(bb_pb[i])}")
        if "VOLUME" in ind_set:
            parts.append(f"V{volume_bucket(vol_r[i])}")
        if "ICHIMOKU" in ind_set:
            parts.append(f"I{ichimoku_bucket(closes, i_top, i_bot, i)}")
        return "|".join(parts)

    def loose_k(i: int) -> str:
        parts = []
        if "MA" in ind_set:
            parts.append(trend(ma5[i], ma20[i], ma60[i], ma120[i]))
        if "RSI" in ind_set:
            parts.append(str(rsi_bucket(r[i])))
        if "MACD" in ind_set:
            parts.append("M+" if m_hist[i] >= 0.0 else "M-")
        if "BOLLINGER" in ind_set:
            parts.append("B-" if bb_pb[i] < 0.5 else "B+")
        if "VOLUME" in ind_set:
            parts.append("V+" if vol_r[i] >= 1.0 else "V-")
        if "ICHIMOKU" in ind_set:
            parts.append("I+" if closes[i] > i_top[i] else "I-")
        return "|".join(parts)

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
        "ma_order": ma_order(closes[last], ma5[last], ma20[last], ma60[last], ma120[last]) if not math.isnan(ma120[last]) else "",
        "macd": (m_line[last], s_line[last], m_hist[last]),
        "bb_percent_b": bb_pb[last],
        "vol_ratio": vol_r[last],
        "ichimoku": (i_tenkan[last], i_kijun[last], i_sa[last], i_sb[last], ichimoku_bucket(closes, i_top, i_bot, last) if not math.isnan(i_top[last]) else -1),
        "horizons": horizons_out,
    }


def _demo_vector() -> List[Tuple[dt.date, float, float, float, float]]:
    start = dt.date(2022, 1, 1)
    out = []
    price = 100.0
    for i in range(500):
        step = math.sin(i * 0.13) * 1.8 + math.cos(i * 0.047) * 1.1 + 0.06
        price = max(10.0, price + step)
        vol = round(1_000_000.0 * (1.0 + 0.65 * math.sin(i * 0.27) + 0.35 * math.cos(i * 0.11)), 2)
        c = round(price, 4)
        h = round(c + 1.2 + abs(math.sin(i * 0.19)), 4)
        l = round(max(1.0, c - 1.1 - abs(math.cos(i * 0.17))), 4)
        out.append((start + dt.timedelta(days=i), c, vol, h, l))
    return out


def atr(highs: List[float], lows: List[float], closes: List[float], period: int = 14) -> List[float]:
    n = len(closes)
    out = [math.nan] * n
    if n <= period:
        return out
    tr = [math.nan] * n
    for i in range(1, n):
        c, pc = closes[i], closes[i - 1]
        h = max(highs[i], c) if highs[i] is not None and math.isfinite(highs[i]) and highs[i] > 0 else c
        l = min(lows[i], c) if lows[i] is not None and math.isfinite(lows[i]) and lows[i] > 0 else c
        tr[i] = max(h - l, abs(h - pc), abs(l - pc))
    cur = sum(tr[1 : period + 1]) / period
    out[period] = cur
    for i in range(period + 1, n):
        cur = (cur * (period - 1) + tr[i]) / period
        out[i] = cur
    return out


if __name__ == "__main__":
    vec = _demo_vector()
    print("MA+RSI:", analyze(vec, months=12, target_pct=3.0, horizon_days=(5, 21, 63), indicators=("MA", "RSI")))
    print("MACD+BB+VOL:", analyze(vec, months=12, target_pct=3.0, horizon_days=(5, 21), indicators=("MACD", "BOLLINGER", "VOLUME")))
    print("ICHIMOKU:", analyze(vec, months=12, target_pct=3.0, horizon_days=(5, 21), indicators=("ICHIMOKU",)))
    cs = [r[1] for r in vec]
    hs = [r[3] for r in vec]
    ls = [r[4] for r in vec]
    print("ATR14_LAST:", atr(hs, ls, cs, 14)[-1])
