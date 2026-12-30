import argparse
from datetime import datetime, timedelta, timezone
import math
from zoneinfo import ZoneInfo
import numpy as np
import pandas as pd
import requests

IST = ZoneInfo("Asia/Kolkata")
SYMBOL = "BTCUSDT"
INTERVAL = "15m"
DAYS = 5
ADX_LEN = 8
DI_LEN = 13
ADX_MIN = 20.0
ADX_CROSS_MIN = 19.5
ATR_MIN = 300.0
ATR_DIFF_MIN = 50.0
DI_APPROX = 25.0
DI_APPROX_TOL = 4.0  #original 2
KISS_MIN_SPREAD = 0.0
KISS_MAX_SPREAD = 5.0
SWING_LOOKBACK = 3
EMA_SPANS = (20, 50, 100)
VWAP_WINDOW = timedelta(days=7)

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


def _interval_to_ms(interval: str) -> int:
    minutes = INTERVAL_MINUTES.get(interval)
    if minutes is None:
        raise ValueError(f"Unsupported interval: {interval}")
    return minutes * 60_000


def fetch_candles(
    symbol: str = SYMBOL,
    interval: str = INTERVAL,
    days: float = DAYS,
    warmup_candles: int = 250,
) -> pd.DataFrame:
    url = "https://fapi.binance.com/fapi/v1/klines"
    step_ms = _interval_to_ms(interval)
    week_candles = math.ceil(VWAP_WINDOW.total_seconds() * 1000 / step_ms)
    effective_warmup = max(warmup_candles, week_candles + 20)
    needed = max(500, math.ceil(days * 86_400_000 / step_ms) + effective_warmup + 2)

    all_rows: list[list] = []
    remaining = needed
    end_time: int | None = None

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

        all_rows = rows + all_rows
        remaining -= len(rows)

        if len(rows) < batch_limit:
            break
        end_time = int(rows[0][0]) - 1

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


def _latest_swing_before(pivots: list[tuple[int, float]], max_confirm_idx: int) -> float | None:
    eligible = [price for idx, price in pivots if idx <= max_confirm_idx]
    return eligible[-1] if eligible else None


def _nearest_anchor(row: pd.Series) -> str:
    close = float(row["close"])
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
    return f"{name}:{val:.2f} ({diff_pct:+.2f}%)"


def detect_signals(df: pd.DataFrame, days: float = DAYS) -> list[dict]:
    # Drop the last row assuming it is the live, still-forming candle
    closed = df.iloc[:-1].reset_index(drop=True)
    swing_highs, swing_lows = compute_confirmed_swings(closed, left_right=SWING_LOOKBACK)
    cutoff = datetime.now(timezone.utc) - timedelta(days=days)
    signals = []

    for i in range(2, len(closed)):
        c2, c1, c0 = closed.iloc[i - 2], closed.iloc[i - 1], closed.iloc[i]
        if c0["dt_utc"] < cutoff:
            continue

        adx_filter = c0["adx"] > ADX_MIN
        adx_cross_ok = c0["adx"] >= ADX_CROSS_MIN
        atr_delta = c0["atr"] - c1["atr"]
        atr_cross_ok = (c0["atr"] > ATR_MIN) or (abs(atr_delta) > ATR_DIFF_MIN)

        bull_cross = (
            c2["plus_di"] <= c2["minus_di"]
            and c1["plus_di"] > c1["minus_di"]
            and c0["plus_di"] > c1["plus_di"]
            and adx_cross_ok
            and atr_cross_ok
        )
        bear_cross = (
            c2["plus_di"] >= c2["minus_di"]
            and c1["plus_di"] < c1["minus_di"]
            and c0["minus_di"] > c1["minus_di"]
            and adx_cross_ok
            and atr_cross_ok
        )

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

        atr_cond = f"(ATR0>{ATR_MIN:g} | |ATR0-ATR1|>{ATR_DIFF_MIN:g})"
        matched_rules = [
            (
                "BULL_CROSS",
                "+TC",
                f"+DI2<=-DI2 & +DI1>-DI1 & +DI0>+DI1 & ADX0>={ADX_CROSS_MIN:g} & {atr_cond}",
                bull_cross,
            ),
            (
                "BEAR_CROSS",
                "-TC",
                f"+DI2>=-DI2 & +DI1<-DI1 & -DI0>-DI1 & ADX0>={ADX_CROSS_MIN:g} & {atr_cond}",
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
            has_bull = any(name in ("BULL_CROSS", "BULL_KISS") for name, _, _ in hits)
            has_bear = any(name in ("BEAR_CROSS", "BEAR_KISS") for name, _, _ in hits)
            max_confirm_idx = i - SWING_LOOKBACK

            swing_parts: list[str] = []
            if has_bull:
                sl = _latest_swing_before(swing_lows, max_confirm_idx)
                swing_parts.append(f"L:{sl:.2f}" if sl is not None else "L:NA")
            if has_bear:
                sh = _latest_swing_before(swing_highs, max_confirm_idx)
                swing_parts.append(f"H:{sh:.2f}" if sh is not None else "H:NA")

            ist_time = c0["dt_utc"].tz_convert(IST).strftime("%d %b %Y, %I:%M %p IST")
            signals.append(
                {
                    "time_ist": ist_time,
                    "signals": ", ".join(h[0] for h in hits),
                    "code": ", ".join(h[1] for h in hits),
                    "cond": " | ".join(h[2] for h in hits),
                    "close": round(c0["close"], 2),
                    "nearest_anchor": _nearest_anchor(c0),
                    "swing_ref": " | ".join(swing_parts),
                    "atr": round(c0["atr"], 2),
                    "atr_diff": round(atr_delta, 2),
                    "adx": round(c0["adx"], 2),
                    "plus_di": round(c0["plus_di"], 2),
                    "minus_di": round(c0["minus_di"], 2),
                }
            )
    return signals


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Binance Perpetual DMI/ADX scanner")
    parser.add_argument("--days", type=float, default=DAYS, help="Lookback window in days (e.g. 2, 7, 14)")
    parser.add_argument("--symbol", default=SYMBOL, help="Binance futures symbol (e.g. BTCUSDT)")
    parser.add_argument("--interval", default=INTERVAL, help="Kline interval (e.g. 15m, 1h, 4h)")
    return parser.parse_args()


if __name__ == "__main__":
    args = parse_args()
    raw = fetch_candles(symbol=args.symbol, interval=args.interval, days=args.days)
    ind_df = compute_indicators(raw)
    hits = detect_signals(ind_df, days=args.days)
    pd.set_option("display.max_columns", None)
    pd.set_option("display.width", 340)
    print(
        pd.DataFrame(hits).to_string(index=False)
        if hits
        else f"No signals in the last {args.days:g}d."
    )