# Anu — CoinDCX Trailing Stop Loss & DMI Scanner

Anu is an Android application built with Kotlin and Jetpack Compose for managing CoinDCX Futures trailing stop losses and scanning active CoinDCX Futures contracts for DMI/ADX/RSI setups.

## Features

- **CoinDCX Trailing SL Manager**: Syncs open USDT and INR futures positions from CoinDCX, evaluates tiered ROI & ATR(14) trailing stop losses using live prices, and supports one-tap or background auto-execution via a foreground service.
- **CoinDCX Futures DMI & RSI Scanner**: Scans active CoinDCX Futures contracts (`active_instruments`) across configurable timeframes (`15m`, `1h`, `4h`, `1d`) with multi-timeframe confluence, ADX thresholds, extra ADX delta filters, audio alerts, and CSV export.

## Configuration

1. Open **Settings** from the top bar and enter your CoinDCX **API Key** and **API Secret** to manage live CoinDCX positions.
2. Adjust trailing strategy parameters (Base SL ROI %, Activation ROI %, Fee Protection ROI %, ATR toggle, and polling interval).
3. The CoinDCX Futures DMI Scanner uses live public market data and works without API credentials.
