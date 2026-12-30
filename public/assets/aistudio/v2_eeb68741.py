from datetime import datetime, timedelta, timezone
import math
from zoneinfo import ZoneInfo
import numpy as np
import pandas as pd
import requests

IST = ZoneInfo("Asia/Kolkata")
SYMBOL = "BTC"         # Input: "BTC", "ETH", "SOL", "INIT", "IBIT", "ETHA", "BTCUSDT", etc.
INTERVAL = "15m"
BT_INTERVAL = "1m"
DAYS = 2
ADX_LEN = 8
DI_LEN = 13
ADX_MIN = 20.0
ADX_CROSS_MIN = 19.5
ADX_CROSS_OR_MIN = 18.0       # ADX threshold for the OR condition on crossovers

# Crossover OR-condition threshold (DI point jumps from c2 to c0)
CROSS_DI_OR_DIFF = 10.0       # Min (DI0 - DI2) for OR condition on BULL_CROSS / BEAR_CROSS

# Generic ATR controls (scale-invariant across symbols)
USE_PERCENT_ATR = True          # True: use % of close (generic); False: use legacy BTC USDT thresholds
ATR_PCT_MIN = 0.50              # Min (ATR / close) * 100 for generic mode
ATR_DIFF_PCT_MIN = 0.08         # Min |ATR0 - ATR1| / close * 100 for generic mode
ATR_MIN = 300.0                 # Legacy BTCUSDT fallback when USE_PERCENT_ATR is False
ATR_DIFF_MIN = 50.0             # Legacy BTCUSDT fallback when USE_PERCENT_ATR is False

DI_APPROX = 25.0
DI_APPROX_TOL = 4.0  # original 2
KISS_MIN_SPREAD = 0.0
KISS_MAX_SPREAD = 5.0
SWING_LOOKBACK = 3
EMA_SPANS = (20, 50, 100)
VWAP_WINDOW = timedelta(days=7)
TRAILING_SWING_COUNT: int | None = 5  # Set to None for uncapped dynamic steps
TRAILING_LOOKAHEAD_BARS = 40
TRAILING_ATR_MULT = 1.5
SWING_ATR_BUFFER = 0.35
TSL_ARM_PROFIT_PCT = 0.60   # Arm TSL only after trade reaches this profit %
TSL_LOCK_OFFSET_PCT = 1     # Minimum profit floor once TSL is armed (keep < TSL_ARM_PROFIT_PCT)

# Market-entry fallback when anchor order is UNFILLED (e.g. 01:15 signal -> 01:17 1m open)
MARKET_ENTRY_DELAY_MINUTES = 2

# Display toggle: True -> show both Trailing SL swings and 1m Backtest summary
SHOW_TSL_AND_BACKTEST = True
LTF_TRAIL = False

INTERVAL_MINUTES = {
    "1m": 1,
    "3m": 3,
    "5m": 5,
    "15m": 15,
    "30m": 30,
    "1h": 60,
    "2h": 120,
    "4h": 240,
    "6h": 360,
    "8h": 480,
    "12h": 720,
    "1d": 1440,
}

KLINE_COLS = [
    "open_time",
    "open",
    "high",
    "low",
    "close",
    "volume",
    "close_time",
    "quote_volume",
    "trades",
    "taker_buy_base",
    "taker_buy_quote",
    "ignore",
]

# Known spot/ETF proxies mapped to 24/7 Binance USDT-M perpetuals for signal parity
SYMBOL_ALIASES: dict[str, str] = {
    "BTC": "BTCUSDT",
    "BTCUSD": "BTCUSDT",
    "ETH": "ETHUSDT",
    "ETHUSD": "ETHUSDT",
    "SOL": "SOLUSDT",
    "SOLUSD": "SOLUSDT",
    "IBIT": "BTCUSDT",
    "FBTC": "BTCUSDT",
    "ETHA": "ETHUSDT",
    "ETHE": "ETHUSDT",
    "BSOL": "SOLUSDT",
}


def _price_decimals(price: float | None) -> int:
    if price is None or not np.isfinite(price) or price <= 0:
        return 2
    if price < 1:
        return 4
    if price < 100:
        return 3
    return 2


def _fmt_price(price: float | None, decimals: int | None = None) -> str:
    if price is None or not np.isfinite(price):
        return "NA"
    d = _price_decimals(price) if decimals is None else decimals
    return f"{price:.{d}f}"


def resolve_symbol(user_symbol: str) -> tuple[str, str]:
    raw = user_symbol.strip().upper()
    if raw in SYMBOL_ALIASES:
        mapped = SYMBOL_ALIASES[raw]
        return mapped, f"{raw}->{mapped}"
    if raw.endswith("USDT"):
        return raw, raw
    if raw.endswith("USD"):
        mapped = raw[:-3] + "USDT"
        return mapped, f"{raw}->{mapped}"
    mapped = f"{raw}USDT"
    return mapped, f"{raw}->{mapped}"


def _interval_to_ms(interval: str) -> int:
    minutes = INTERVAL_MINUTES.get(interval)
    if minutes is None:
        raise ValueError(f"Unsupported interval: {interval}")
    return minutes * 60_000


def fetch_candles(
    symbol: str,
    interval: str = INTERVAL,
    days: float = DAYS,
    warmup_candles: int = 250,
    start_utc: datetime | None = None,
    end_utc: datetime | None = None,
) -> pd.DataFrame:
    url = "https://fapi.binance.com/fapi/v1/klines"
    step_ms = _interval_to_ms(interval)
    week_candles = math.ceil(VWAP_WINDOW.total_seconds() * 1000 / step_ms)
    effective_warmup = max(warmup_candles, week_candles + 20)
    needed = max(500, math.ceil(days * 86_400_000 / step_ms) + effective_warmup + 2)

    all_rows: list[list] = []
    remaining = needed
    end_time: int | None = int(end_utc.timestamp() * 1000) if end_utc is not None else None
    start_ms: int | None = int(start_utc.timestamp() * 1000) if start_utc is not None else None

    while remaining > 0:
        batch_limit = min(1500, remaining)
        params: dict[str, str | int] = {
            "symbol": symbol,
            "interval": interval,
            "limit": batch_limit,
        }
        if end_time is not None:
            params["endTime"] = end_time

        resp = requests.get(url, params=params, timeout=20)
        resp.raise_for_status()
        rows = resp.json()
        if not rows:
            break

        if start_ms is not None:
            rows = [r for r in rows if int(r[0]) >= start_ms]
            if not rows:
                break

        all_rows = rows + all_rows
        remaining -= len(rows)

        if len(rows) < batch_limit:
            break
        end_time = int(rows[0][0]) - 1
        if start_ms is not None and end_time < start_ms:
            break

    df = pd.DataFrame(all_rows, columns=KLINE_COLS)
    df = df.drop_duplicates(subset=["open_time"]).sort_values("open_time").reset_index(drop=True)
    df["dt_utc"] = pd.to_datetime(df["open_time"], unit="ms", utc=True)
    for col in ("open", "high", "low", "close", "volume"):
        df[col] = df[col].astype(float)
    return df


def fetch_1m_range(symbol: str, start_utc: datetime, end_utc: datetime) -> pd.DataFrame:
    """Fetch 1m klines covering [start_utc, end_utc] using paginated forward queries."""
    url = "https://fapi.binance.com/fapi/v1/klines"
    step_ms = _interval_to_ms(BT_INTERVAL)
    start_ms = int(start_utc.timestamp() * 1000)
    end_ms = int(end_utc.timestamp() * 1000)
    cursor = start_ms
    all_rows: list[list] = []

    while cursor <= end_ms:
        params: dict[str, str | int] = {
            "symbol": symbol,
            "interval": BT_INTERVAL,
            "startTime": cursor,
            "endTime": end_ms,
            "limit": 1500,
        }
        resp = requests.get(url, params=params, timeout=20)
        resp.raise_for_status()
        rows = resp.json()
        if not rows:
            break

        all_rows.extend(rows)
        last_open = int(rows[-1][0])
        if last_open < cursor or len(rows) < 1500:
            break
        cursor = last_open + step_ms

    if not all_rows:
        return pd.DataFrame(columns=KLINE_COLS + ["dt_utc"])

    df = pd.DataFrame(all_rows, columns=KLINE_COLS)
    df = df.drop_duplicates(subset=["open_time"]).sort_values("open_time").reset_index(drop=True)
    df["dt_utc"] = pd.to_datetime(df["open_time"], unit="ms", utc=True)
    for col in ("open", "high", "low", "close", "volume"):
        df[col] = df[col].astype(float)
    return df


def compute_rolling_vwap(df: pd.DataFrame, window: timedelta = VWAP_WINDOW) -> pd.Series:
    """Rolling 1-week VWAP using typical price and two-pointer windowing."""
    tp = (df["high"] + df["low"] + df["close"]) / 3.0
    vol = df["volume"].to_numpy()
    pv = (tp * df["volume"]).to_numpy()
    ts = df["dt_utc"].to_numpy()
    window_ns = np.timedelta64(window)

    out = np.full(len(df), np.nan, dtype=float)
    left = 0
    sum_pv = 0.0
    sum_vol = 0.0

    for right in range(len(df)):
        sum_pv += pv[right]
        sum_vol += vol[right]
        cutoff = ts[right] - window_ns
        while left <= right and ts[left] < cutoff:
            sum_pv -= pv[left]
            sum_vol -= vol[left]
            left += 1
        if sum_vol > 0:
            out[right] = sum_pv / sum_vol

    return pd.Series(out, index=df.index)


def compute_indicators(df: pd.DataFrame, di_len: int = DI_LEN, adx_len: int = ADX_LEN) -> pd.DataFrame:
    high, low, close = df["high"], df["low"], df["close"]
    up_move = high.diff()
    down_move = -low.diff()

    plus_dm = np.where((up_move > down_move) & (up_move > 0), up_move, 0.0)
    minus_dm = np.where((down_move > up_move) & (down_move > 0), down_move, 0.0)

    tr = pd.concat(
        [
            high - low,
            (high - close.shift(1)).abs(),
            (low - close.shift(1)).abs(),
        ],
        axis=1,
    ).max(axis=1)

    atr = tr.ewm(alpha=1 / di_len, adjust=False).mean()
    plus_di = 100.0 * pd.Series(plus_dm, index=df.index).ewm(alpha=1 / di_len, adjust=False).mean() / atr
    minus_di = 100.0 * pd.Series(minus_dm, index=df.index).ewm(alpha=1 / di_len, adjust=False).mean() / atr

    dx = 100.0 * (plus_di - minus_di).abs() / (plus_di + minus_di).replace(0, np.nan)
    adx = dx.ewm(alpha=1 / adx_len, adjust=False).mean()

    out = df.copy()
    out["atr"] = atr
    out["plus_di"] = plus_di
    out["minus_di"] = minus_di
    out["adx"] = adx

    for span in EMA_SPANS:
        out[f"ema_{span}"] = close.ewm(span=span, adjust=False).mean()

    out["vwap_1w"] = compute_rolling_vwap(out, VWAP_WINDOW)
    return out


def compute_confirmed_swings(
    df: pd.DataFrame, left_right: int = SWING_LOOKBACK
) -> tuple[list[tuple[int, float]], list[tuple[int, float]]]:
    """Return lists of (index, price) for confirmed swing highs and swing lows."""
    highs = df["high"].to_numpy()
    lows = df["low"].to_numpy()
    swing_highs: list[tuple[int, float]] = []
    swing_lows: list[tuple[int, float]] = []

    for i in range(left_right, len(df) - left_right):
        window_h = highs[i - left_right : i + left_right + 1]
        if highs[i] == window_h.max() and np.sum(window_h == highs[i]) == 1:
            swing_highs.append((i, float(highs[i])))

        window_l = lows[i - left_right : i + left_right + 1]
        if lows[i] == window_l.min() and np.sum(window_l == lows[i]) == 1:
            swing_lows.append((i, float(lows[i])))

    return swing_highs, swing_lows


def _anchor_reference_price(row: pd.Series) -> float | None:
    close = float(row["close"])
    candidates = [
        row.get("ema_20"),
        row.get("ema_50"),
        row.get("ema_100"),
        row.get("vwap_1w"),
    ]
    valid = [float(val) for val in candidates if pd.notna(val)]
    if not valid:
        return close if pd.notna(close) else None
    return min(valid, key=lambda val: abs(val - close))


def _build_ltf_swing_map(
    symbol: str,
    closed_df: pd.DataFrame,
    signal_indices: list[int],
    ltf_interval: str = "5m",
) -> dict[int, tuple[list[tuple[int, float]], list[tuple[int, float]], pd.DataFrame]]:
    """Optional lower-timeframe (e.g. 5m) swings per signal window for tighter trailing SLs."""
    ltf_map: dict[int, tuple[list[tuple[int, float]], list[tuple[int, float]], pd.DataFrame]] = {}
    if not signal_indices:
        return ltf_map

    start_dt = closed_df.iloc[signal_indices[0]]["dt_utc"] - timedelta(hours=2)
    end_dt = closed_df.iloc[-1]["dt_utc"] + timedelta(minutes=15)
    days_span = max(1.0, (end_dt - start_dt).total_seconds() / 86400.0)
    ltf_df = fetch_candles(
        symbol=symbol,
        interval=ltf_interval,
        days=days_span,
        warmup_candles=60,
        start_utc=start_dt,
        end_utc=end_dt,
    )
    if ltf_df.empty:
        return ltf_map

    ltf_df = compute_indicators(ltf_df)
    sh, sl = compute_confirmed_swings(ltf_df, left_right=SWING_LOOKBACK)
    ltf_ts = ltf_df["dt_utc"].to_numpy()

    for sig_idx in signal_indices:
        sig_t = closed_df.iloc[sig_idx]["dt_utc"]
        end_t = sig_t + timedelta(minutes=15 * TRAILING_LOOKAHEAD_BARS)
        pos_start = int(np.searchsorted(ltf_ts, np.datetime64(sig_t), side="left"))
        pos_end = int(np.searchsorted(ltf_ts, np.datetime64(end_t), side="right")) - 1
        if pos_end > pos_start:
            sub_df = ltf_df.iloc[pos_start : pos_end + 1].reset_index(drop=True)
            sub_sh = [(idx - pos_start, p) for idx, p in sh if pos_start <= idx <= pos_end]
            sub_sl = [(idx - pos_start, p) for idx, p in sl if pos_start <= idx <= pos_end]
            ltf_map[sig_idx] = (sub_sh, sub_sl, sub_df)
    return ltf_map


def compute_hybrid_trailing_sl(
    closed_df: pd.DataFrame,
    signal_idx: int,
    side: str,
    swing_pivots: list[tuple[int, float]],
    entry_price: float,
    anchor_price: float | None,
    lookahead_bars: int = TRAILING_LOOKAHEAD_BARS,
    atr_mult: float = TRAILING_ATR_MULT,
    count: int | None = TRAILING_SWING_COUNT,
    ltf_bundle: tuple[list[tuple[int, float]], list[tuple[int, float]], pd.DataFrame] | None = None,
) -> tuple[list[float], str, list[tuple[datetime, float, str]]]:
    sig_row = closed_df.iloc[signal_idx]
    sig_atr = float(sig_row["atr"]) if np.isfinite(sig_row["atr"]) else max(1e-4, entry_price * 0.004)
    end_idx = min(len(closed_df) - 1, signal_idx + lookahead_bars)
    decimals = _price_decimals(entry_price)

    if side == "bull":
        current_sl = entry_price - atr_mult * sig_atr
        extreme_high = float(sig_row["high"])
    else:
        current_sl = entry_price + atr_mult * sig_atr
        extreme_low = float(sig_row["low"])

    timeline: list[tuple[str, float, str]] = []
    events: list[tuple[datetime, float, str]] = []
    prev_rounded = round(current_sl, decimals)
    sig_dt = sig_row["dt_utc"]
    sig_time = sig_dt.tz_convert(IST).strftime("%d %b %H:%M")
    timeline.append((sig_time, prev_rounded, "INIT"))
    events.append((sig_dt, prev_rounded, "INIT"))

    use_ltf = ltf_bundle is not None and len(ltf_bundle[2]) > 1
    if use_ltf:
        ltf_sh, ltf_sl, ltf_df = ltf_bundle
        pivots = ltf_sl if side == "bull" else ltf_sh
        bars = ltf_df
        lookback_offset = SWING_LOOKBACK
    else:
        pivots = swing_pivots
        bars = closed_df.iloc[signal_idx : end_idx + 1].reset_index(drop=True)
        lookback_offset = SWING_LOOKBACK

    for b in range(1, len(bars)):
        row = bars.iloc[b]
        atr_val = float(row["atr"]) if np.isfinite(row["atr"]) else sig_atr
        close_val = float(row["close"])
        bar_dt = row["dt_utc"]
        t_label = bar_dt.tz_convert(IST).strftime("%d %b %H:%M")

        if side == "bull":
            extreme_high = max(extreme_high, float(row["high"]))
            atr_trail = extreme_high - atr_mult * atr_val
            in_profit = anchor_price is not None and close_val > anchor_price

            confirmed_swings = [
                p for p_idx, p in pivots
                if (p_idx + lookback_offset) <= b and p < close_val
            ]
            swing_trail = None
            if confirmed_swings:
                cand = confirmed_swings[-1] - SWING_ATR_BUFFER * atr_val
                if not in_profit or cand >= anchor_price - 0.5 * atr_val:
                    swing_trail = cand

            candidates = [x for x in (atr_trail, swing_trail) if x is not None and x < close_val]
            mode = "ATR"
            if swing_trail is not None and (not candidates or swing_trail >= atr_trail):
                mode = "SWG"
            if candidates:
                best = max(candidates)
                if best > current_sl:
                    current_sl = best
                    r_val = round(current_sl, decimals)
                    if r_val != prev_rounded:
                        timeline.append((t_label, r_val, mode))
                        events.append((bar_dt, r_val, mode))
                        prev_rounded = r_val
        else:
            extreme_low = min(extreme_low, float(row["low"]))
            atr_trail = extreme_low + atr_mult * atr_val
            in_profit = anchor_price is not None and close_val < anchor_price

            confirmed_swings = [
                p for p_idx, p in pivots
                if (p_idx + lookback_offset) <= b and p > close_val
            ]
            swing_trail = None
            if confirmed_swings:
                cand = confirmed_swings[-1] + SWING_ATR_BUFFER * atr_val
                if not in_profit or cand <= anchor_price + 0.5 * atr_val:
                    swing_trail = cand

            candidates = [x for x in (atr_trail, swing_trail) if x is not None and x > close_val]
            mode = "ATR"
            if swing_trail is not None and (not candidates or swing_trail <= atr_trail):
                mode = "SWG"
            if candidates:
                best = min(candidates)
                if best < current_sl:
                    current_sl = best
                    r_val = round(current_sl, decimals)
                    if r_val != prev_rounded:
                        timeline.append((t_label, r_val, mode))
                        events.append((bar_dt, r_val, mode))
                        prev_rounded = r_val

    sliced_timeline = timeline if count is None else timeline[-count:]
    summary_vals = [val for _, val, _ in sliced_timeline]
    formatted = " -> ".join(f"{t}: {v:.{decimals}f}({m})" for t, v, m in sliced_timeline)
    return summary_vals, formatted, events


def _backtest_signal_1m(
    one_m_df: pd.DataFrame,
    signal_dt: datetime,
    window_end_dt: datetime,
    side: str,
    entry_price: float | None,
    swing_ref_sl: float | None,
    tsl_events: list[tuple[datetime, float, str]],
    market_entry_delay_minutes: int = MARKET_ENTRY_DELAY_MINUTES,
) -> dict:
    """Backtest from nearest anchor entry on 1m candles; if UNFILLED, enter at market after delay."""
    decimals = _price_decimals(entry_price)
    if one_m_df.empty:
        return {
            "entry": _fmt_price(entry_price, decimals),
            "entry_type": "NA",
            "swing_sl": _fmt_price(swing_ref_sl, decimals),
            "status": "NO_1M_DATA",
            "exit_time": "NA",
            "exit_price": "NA",
            "profit_pct": "0.00%",
        }

    sub = one_m_df[
        (one_m_df["dt_utc"] > signal_dt) & (one_m_df["dt_utc"] <= window_end_dt)
    ].reset_index(drop=True)

    if sub.empty:
        return {
            "entry": _fmt_price(entry_price, decimals),
            "entry_type": "NA",
            "swing_sl": _fmt_price(swing_ref_sl, decimals),
            "status": "NO_1M_DATA",
            "exit_time": "NA",
            "exit_price": "NA",
            "profit_pct": "0.00%",
        }

    active_pos: int | None = None
    entry_type = "ANCHOR"
    effective_entry: float | None = None

    if entry_price is not None and np.isfinite(entry_price) and entry_price > 0:
        for idx in range(len(sub)):
            bar = sub.iloc[idx]
            if float(bar["low"]) <= entry_price <= float(bar["high"]):
                active_pos = idx
                effective_entry = float(entry_price)
                break

    # Fallback: market entry at signal_dt + market_entry_delay_minutes (e.g. 01:15 -> 01:17)
    if active_pos is None:
        target_dt = signal_dt + timedelta(minutes=market_entry_delay_minutes)
        candidates = sub.index[sub["dt_utc"] >= target_dt].tolist()
        active_pos = int(candidates[0]) if candidates else 0
        effective_entry = float(sub.iloc[active_pos]["open"])
        entry_type = "MARKET_ENTRY"

    assert effective_entry is not None and effective_entry > 0
    decimals = _price_decimals(effective_entry)

    # Guard so lock offset is strictly less than arm threshold
    effective_lock_pct = min(TSL_LOCK_OFFSET_PCT, max(0.0, TSL_ARM_PROFIT_PCT - 0.10))

    sorted_events = sorted(tsl_events, key=lambda item: item[0])
    arm_price_bull = effective_entry * (1.0 + TSL_ARM_PROFIT_PCT / 100.0)
    arm_price_bear = effective_entry * (1.0 - TSL_ARM_PROFIT_PCT / 100.0)
    floor_price_bull = effective_entry * (1.0 + effective_lock_pct / 100.0)
    floor_price_bear = effective_entry * (1.0 - effective_lock_pct / 100.0)

    armed_dt: datetime | None = None
    active_tsl: float | None = None
    event_ptr = 0

    exit_reason = "OPEN"
    exit_dt = sub.iloc[-1]["dt_utc"]
    exit_price = float(sub.iloc[-1]["close"])

    for idx in range(active_pos, len(sub)):
        bar = sub.iloc[idx]
        bar_dt = bar["dt_utc"]
        bar_low = float(bar["low"])
        bar_high = float(bar["high"])

        just_armed = False
        if side == "bull":
            if swing_ref_sl is not None and bar_low <= swing_ref_sl:
                exit_reason = "SWING_REF_HIT"
                exit_price = swing_ref_sl
                exit_dt = bar_dt
                break
            if armed_dt is None and bar_high >= arm_price_bull:
                armed_dt = bar_dt
                active_tsl = floor_price_bull
                just_armed = True
        else:
            if swing_ref_sl is not None and bar_high >= swing_ref_sl:
                exit_reason = "SWING_REF_HIT"
                exit_price = swing_ref_sl
                exit_dt = bar_dt
                break
            if armed_dt is None and bar_low <= arm_price_bear:
                armed_dt = bar_dt
                active_tsl = floor_price_bear
                just_armed = True

        # Do not stop out on the exact same 1m candle that armed the TSL
        if just_armed:
            continue

        if armed_dt is not None:
            while event_ptr < len(sorted_events) and sorted_events[event_ptr][0] <= bar_dt:
                ev_dt, ev_val, _ = sorted_events[event_ptr]
                if ev_dt >= armed_dt:
                    if side == "bull" and ev_val >= floor_price_bull:
                        active_tsl = ev_val if active_tsl is None else max(active_tsl, ev_val)
                    elif side == "bear" and ev_val <= floor_price_bear:
                        active_tsl = ev_val if active_tsl is None else min(active_tsl, ev_val)
                event_ptr += 1

            if side == "bull" and active_tsl is not None and bar_low <= active_tsl:
                exit_reason = "TRAILING_SL_HIT"
                exit_price = active_tsl
                exit_dt = bar_dt
                break
            if side == "bear" and active_tsl is not None and bar_high >= active_tsl:
                exit_reason = "TRAILING_SL_HIT"
                exit_price = active_tsl
                exit_dt = bar_dt
                break

    if side == "bull":
        pct = ((exit_price - effective_entry) / effective_entry) * 100.0
    else:
        pct = ((effective_entry - exit_price) / effective_entry) * 100.0

    exit_ist = exit_dt.tz_convert(IST).strftime("%d %b %Y, %I:%M %p IST")
    prefix = "MARKET_ENTRY/" if entry_type == "MARKET_ENTRY" else ""
    status_str = f"{prefix}{exit_reason} @ {exit_ist}"

    return {
        "entry": _fmt_price(effective_entry, decimals),
        "entry_type": entry_type,
        "swing_sl": _fmt_price(swing_ref_sl, decimals),
        "status": status_str,
        "exit_time": exit_ist,
        "exit_price": _fmt_price(exit_price, decimals),
        "profit_pct": f"{pct:+.2f}%",
    }


def _nearest_anchor(row: pd.Series) -> str:
    close = float(row["close"])
    decimals = _price_decimals(close)
    candidates = [
        ("EMA20", row.get("ema_20")),
        ("EMA50", row.get("ema_50")),
        ("EMA100", row.get("ema_100")),
        ("VWAP_1W", row.get("vwap_1w")),
    ]
    valid = [(name, float(val)) for name, val in candidates if pd.notna(val) and close != 0]
    if not valid:
        return "NA"
    name, val = min(valid, key=lambda item: abs(item[1] - close))
    diff_pct = ((val - close) / close) * 100.0
    return f"{name}:{val:.{decimals}f} ({diff_pct:+.2f}%)"


def detect_signals(
    df: pd.DataFrame,
    days: float = DAYS,
    symbol: str = "BTCUSDT",
    interval: str = INTERVAL,
    ltf_trail: bool = LTF_TRAIL,
    show_tsl_and_backtest: bool = SHOW_TSL_AND_BACKTEST,
    use_percent_atr: bool = USE_PERCENT_ATR,
    atr_pct_min: float = ATR_PCT_MIN,
    atr_diff_pct_min: float = ATR_DIFF_PCT_MIN,
) -> list[dict]:
    closed = df.iloc[:-1].reset_index(drop=True)
    swing_highs, swing_lows = compute_confirmed_swings(closed, left_right=SWING_LOOKBACK)
    cutoff = datetime.now(timezone.utc) - timedelta(days=days)
    raw_hits: list[tuple[int, pd.Series, pd.Series, pd.Series, float, list]] = []

    for i in range(2, len(closed)):
        c2, c1, c0 = closed.iloc[i - 2], closed.iloc[i - 1], closed.iloc[i]
        if c0["dt_utc"] < cutoff:
            continue

        adx_filter = c0["adx"] > ADX_MIN
        adx_cross_ok = c0["adx"] >= ADX_CROSS_MIN
        atr_delta = c0["atr"] - c1["atr"]
        close0 = float(c0["close"])

        if use_percent_atr and close0 > 0:
            atr_pct = (float(c0["atr"]) / close0) * 100.0
            atr_diff_pct = (abs(atr_delta) / close0) * 100.0
            atr_cross_ok = (atr_pct > atr_pct_min) or (atr_diff_pct > atr_diff_pct_min)
            atr_cond = f"(ATR%>{atr_pct_min:g} | |dATR|%>{atr_diff_pct_min:g})"
        else:
            atr_cross_ok = (c0["atr"] > ATR_MIN) or (abs(atr_delta) > ATR_DIFF_MIN)
            atr_cond = f"(ATR0>{ATR_MIN:g} | |ATR0-ATR1|>{ATR_DIFF_MIN:g})"

        bull_cross_base = (
            c1["plus_di"] <= c1["minus_di"]
            and c0["plus_di"] > c0["minus_di"]
            and c0["plus_di"] > c1["plus_di"]
            and adx_cross_ok
            and atr_cross_ok
        )
        bear_cross_base = (
            c1["plus_di"] >= c1["minus_di"]
            and c0["minus_di"] > c0["plus_di"]
            and c0["minus_di"] > c1["minus_di"]
            and adx_cross_ok
            and atr_cross_ok
        )

        bull_cross_or = (
            c1["plus_di"] <= c1["minus_di"]
            and c0["plus_di"] > c0["minus_di"]
            and c0["plus_di"] > c1["plus_di"]
            and (c0["plus_di"] - c2["plus_di"]) >= CROSS_DI_OR_DIFF
            and c0["adx"] >= ADX_CROSS_OR_MIN
        )
        bear_cross_or = (
            c1["plus_di"] >= c1["minus_di"]
            and c0["minus_di"] > c0["plus_di"]
            and c0["minus_di"] > c1["minus_di"]
            and (c0["minus_di"] - c2["minus_di"]) >= CROSS_DI_OR_DIFF
            and c0["adx"] >= ADX_CROSS_OR_MIN
        )

        bull_cross = bull_cross_base or bull_cross_or
        bear_cross = bear_cross_base or bear_cross_or

        # Restored KISS setup from v2bkp.py (no KISS_DI_OR_DIFF / OR branch)
        spread_c1_bull = c1["plus_di"] - c1["minus_di"]
        spread_c0_bull = c0["plus_di"] - c0["minus_di"]
        bull_kiss = (
            adx_filter
            and all(r["plus_di"] > r["minus_di"] for r in (c2, c1, c0))
            and (KISS_MIN_SPREAD < spread_c1_bull <= KISS_MAX_SPREAD)
            and abs(max(c1["plus_di"], c1["minus_di"]) - DI_APPROX) <= DI_APPROX_TOL
            and spread_c0_bull > spread_c1_bull
        )

        spread_c1_bear = c1["minus_di"] - c1["plus_di"]
        spread_c0_bear = c0["minus_di"] - c0["plus_di"]
        bear_kiss = (
            adx_filter
            and all(r["minus_di"] > r["plus_di"] for r in (c2, c1, c0))
            and (KISS_MIN_SPREAD < spread_c1_bear <= KISS_MAX_SPREAD)
            and abs(max(c1["plus_di"], c1["minus_di"]) - DI_APPROX) <= DI_APPROX_TOL
            and spread_c0_bear > spread_c1_bear
        )

        matched_rules = [
            (
                "BULL_CROSS",
                "+TC",
                f"(+DI1<=-DI1 & +DI0>-DI0 & +DI0>+DI1 & ADX0>={ADX_CROSS_MIN:g} & {atr_cond}) OR (d+DI(c0-c2)>={CROSS_DI_OR_DIFF:g} & ADX0>={ADX_CROSS_OR_MIN:g})",
                bull_cross,
            ),
            (
                "BEAR_CROSS",
                "-TC",
                f"(+DI1>=-DI1 & -DI0>+DI0 & -DI0>-DI1 & ADX0>={ADX_CROSS_MIN:g} & {atr_cond}) OR (d-DI(c0-c2)>={CROSS_DI_OR_DIFF:g} & ADX0>={ADX_CROSS_OR_MIN:g})",
                bear_cross,
            ),
            (
                "BULL_KISS",
                "+KS",
                f"ADX0>{ADX_MIN:g} & +DI>-DI(c2..c0) & {KISS_MIN_SPREAD:g}<sp1<={KISS_MAX_SPREAD:g} & ~{DI_APPROX:g} & sp0>sp1",
                bull_kiss,
            ),
            (
                "BEAR_KISS",
                "-KS",
                f"ADX0>{ADX_MIN:g} & -DI>+DI(c2..c0) & {KISS_MIN_SPREAD:g}<sp1<={KISS_MAX_SPREAD:g} & ~{DI_APPROX:g} & sp0>sp1",
                bear_kiss,
            ),
        ]

        hits = [(name, code, cond) for name, code, cond, ok in matched_rules if ok]
        if hits:
            raw_hits.append((i, c2, c1, c0, atr_delta, hits))

    step_minutes = INTERVAL_MINUTES.get(interval, 15)
    if show_tsl_and_backtest and raw_hits:
        ltf_map = (
            _build_ltf_swing_map(symbol, closed, [h[0] for h in raw_hits], ltf_interval="5m")
            if ltf_trail
            else {}
        )
        bt_start = closed.iloc[raw_hits[0][0]]["dt_utc"]
        bt_end = max(
            closed.iloc[h[0]]["dt_utc"] + timedelta(minutes=step_minutes * TRAILING_LOOKAHEAD_BARS)
            for h in raw_hits
        ) + timedelta(minutes=step_minutes)
        one_m_df = fetch_1m_range(symbol, bt_start, bt_end)
    else:
        ltf_map = {}
        one_m_df = pd.DataFrame(columns=KLINE_COLS + ["dt_utc"])

    signals = []
    for i, c2, c1, c0, atr_delta, hits in raw_hits:
        has_bull = any(name in ("BULL_CROSS", "BULL_KISS") for name, _, _ in hits)
        has_bear = any(name in ("BEAR_CROSS", "BEAR_KISS") for name, _, _ in hits)
        max_confirm_idx = i - SWING_LOOKBACK
        anchor_price = _anchor_reference_price(c0)
        entry_price = anchor_price if anchor_price is not None else float(c0["close"])
        decimals = _price_decimals(entry_price)
        ltf_bundle = ltf_map.get(i)

        sig_dt = c0["dt_utc"]
        window_end_dt = sig_dt + timedelta(minutes=step_minutes * TRAILING_LOOKAHEAD_BARS)

        swing_parts: list[str] = []
        trailing_parts: list[str] = []
        bt_rows: list[dict] = []

        if has_bull:
            eligible_l = [p for idx, p in swing_lows if idx <= max_confirm_idx]
            sl = eligible_l[-1] if eligible_l else None
            swing_parts.append(f"L:{sl:.{decimals}f}" if sl is not None else "L:NA")
            if show_tsl_and_backtest:
                vals, trail_str, events = compute_hybrid_trailing_sl(
                    closed, i, "bull", swing_lows, entry_price, anchor_price, ltf_bundle=ltf_bundle
                )
                trailing_parts.append(f"L [{', '.join(f'{v:.{decimals}f}' for v in vals)}] {trail_str}")
                bt_rows.append(
                    _backtest_signal_1m(one_m_df, sig_dt, window_end_dt, "bull", anchor_price, sl, events)
                )
        if has_bear:
            eligible_h = [p for idx, p in swing_highs if idx <= max_confirm_idx]
            sh = eligible_h[-1] if eligible_h else None
            swing_parts.append(f"H:{sh:.{decimals}f}" if sh is not None else "H:NA")
            if show_tsl_and_backtest:
                vals, trail_str, events = compute_hybrid_trailing_sl(
                    closed, i, "bear", swing_highs, entry_price, anchor_price, ltf_bundle=ltf_bundle
                )
                trailing_parts.append(f"H [{', '.join(f'{v:.{decimals}f}' for v in vals)}] {trail_str}")
                bt_rows.append(
                    _backtest_signal_1m(one_m_df, sig_dt, window_end_dt, "bear", anchor_price, sh, events)
                )

        primary_bt = bt_rows[0] if bt_rows else {
            "entry": "NA",
            "entry_type": "NA",
            "swing_sl": "NA",
            "status": "NA",
            "exit_time": "NA",
            "exit_price": "NA",
            "profit_pct": "0.00%",
        }

        ist_time = sig_dt.tz_convert(IST).strftime("%d %b %Y, %I:%M %p IST")
        row_dict = {
            "time_ist": ist_time,
            "signals": ", ".join(h[0] for h in hits),
            "code": ", ".join(h[1] for h in hits),
            "cond": " | ".join(h[2] for h in hits),
            "close": round(float(c0["close"]), decimals),
            "nearest_anchor": _nearest_anchor(c0),
            "swing_ref": " | ".join(swing_parts),
            "atr": round(float(c0["atr"]), decimals),
            "atr_diff": round(float(atr_delta), decimals),
            "adx": round(float(c0["adx"]), 2),
            "plus_di": round(float(c0["plus_di"]), 2),
            "minus_di": round(float(c0["minus_di"]), 2),
        }
        if show_tsl_and_backtest:
            row_dict["_trailing_sl"] = " | ".join(trailing_parts)
            row_dict["_backtest"] = {
                "time_ist": ist_time,
                "code": ", ".join(h[1] for h in hits),
                "entry": primary_bt["entry"],
                "entry_type": primary_bt["entry_type"],
                "swing_sl": primary_bt["swing_sl"],
                "hit_event": primary_bt["status"],
                "exit_price": primary_bt["exit_price"],
                "profit_pct": primary_bt["profit_pct"],
            }
        signals.append(row_dict)
    return signals


if __name__ == "__main__":
    resolved_symbol, symbol_label = resolve_symbol(SYMBOL)
    print(f"Analyzing {symbol_label} ({INTERVAL}, {DAYS:g}d, atr_pct_min={ATR_PCT_MIN:g})")

    raw = fetch_candles(symbol=resolved_symbol, interval=INTERVAL, days=DAYS)
    ind_df = compute_indicators(raw)
    hits = detect_signals(
        ind_df,
        days=DAYS,
        symbol=resolved_symbol,
        interval=INTERVAL,
        ltf_trail=LTF_TRAIL,
        show_tsl_and_backtest=SHOW_TSL_AND_BACKTEST,
        use_percent_atr=USE_PERCENT_ATR,
        atr_pct_min=ATR_PCT_MIN,
        atr_diff_pct_min=ATR_DIFF_PCT_MIN,
    )
    pd.set_option("display.max_columns", None)
    pd.set_option("display.width", 340)
    if hits:
        table_df = pd.DataFrame(
            [{k: v for k, v in row.items() if k not in ("_trailing_sl", "_backtest")} for row in hits]
        )
        print(table_df.to_string(index=False))

        if SHOW_TSL_AND_BACKTEST:
            print("\nTrailing SL swings:")
            for row in hits:
                print(f"{row['time_ist']} [{row['code']}] -> {row['_trailing_sl']}")

            print("\nBacktest summary (1m candles):")
            bt_df = pd.DataFrame([row["_backtest"] for row in hits])
            print(bt_df.to_string(index=False))
    else:
        print(f"No signals in the last {DAYS:g}d.")