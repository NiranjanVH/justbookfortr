package com.example.data.scanner

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class KlineCandle(
    val openTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val closeTime: Long
)

data class DmiResult(
    val plusDi: List<Double>,
    val minusDi: List<Double>,
    val dx: List<Double>,
    val adx: List<Double>,
    val atr: List<Double>
)

data class TimeframeSignalDetail(
    val timeframe: String,
    val dmiStatus: String,
    val rsi: Double,
    val sl: Double,
    val adx: Double,
    val plusDi: Double,
    val minusDi: Double,
    val extraAdxMatched: Boolean = false,
    val delta1: Double = 0.0,
    val delta2: Double = 0.0
)

data class DmiSignalSetup(
    val id: String = UUID.randomUUID().toString(),
    val symbol: String,
    val currentPrice: Double,
    val timeframe: String,
    val dmiStatus: String, // "BULL$", "BULLISH", "BEAR$", "BEARISH"
    val rsi: Double,
    val sl: Double,
    val adx: Double = 0.0,
    val plusDi: Double = 0.0,
    val minusDi: Double = 0.0,
    val dayChangePercent: Double = 0.0, // 24h / 00:00 UTC % change
    val extraAdxMatched: Boolean = false,
    val adxDelta1: Double = 0.0,
    val adxDelta2: Double = 0.0,
    val matchedTimeframes: List<String> = emptyList(),
    val timeframeDetails: List<TimeframeSignalDetail> = emptyList(),
    val isConfluence: Boolean = matchedTimeframes.size >= 2,
    val timestampIst: String = getCurrentIstTimestamp(),
    val timestampEpoch: Long = System.currentTimeMillis()
) {
    val isBullish: Boolean
        get() = dmiStatus.contains("BULL", ignoreCase = true)

    val isSuperTrend: Boolean
        get() = dmiStatus.endsWith("$")

    val signalType: String
        get() = if (isBullish) "LONG" else "SHORT"

    val slDistancePercent: Double
        get() {
            if (currentPrice <= 0.0) return 0.0
            return ((sl - currentPrice) / currentPrice) * 100.0
        }

    companion object {
        fun getCurrentIstTimestamp(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            return sdf.format(Date())
        }
    }
}

enum class ScanTargetMode(val label: String, val shortLabel: String) {
    TOP_VOLUME("Top Volume", "Volume"),
    TOP_GAINERS("Top Gainers", "Gainers"),
    TOP_LOSERS("Top Losers", "Losers"),
    GAINERS_AND_LOSERS("Gainers & Losers", "Gain+Lose")
}

data class ScannerConfig(
    val scanTargetMode: ScanTargetMode = ScanTargetMode.TOP_VOLUME,
    val topSymbolsCount: Int = 100,
    val topGainersCount: Int = 10,
    val topLosersCount: Int = 10,
    val timeframes: List<String> = listOf("4h", "1d"),
    val requireMultiTimeframeConfluence: Boolean = true, // Must appear in both/all selected timeframes (e.g. 4h + 1d)
    val dmiPeriod: Int = 14,
    val adxPeriod: Int = 14,
    val adxMin: Double = 20.0,
    // Extra ADX acceleration condition customization:
    // extra_adx = ((curr_adx - prev_adx) > extraAdxDelta1 and (prev_adx - prev_prev_adx) > extraAdxDelta2)
    val extraAdxEnabled: Boolean = true,
    val extraAdxDelta1: Double = 1.5,
    val extraAdxDelta2: Double = 1.5,
    val extraAdxRequireBothCandles: Boolean = true, // If true, requires both delta1 & delta2. If false, requires delta1 only
    val extraAdxAsStrictFilter: Boolean = false, // If true, rejects signals unless extra_adx condition is satisfied
    val klineLimit: Int = 200,
    val scanIntervalSeconds: Int = 15,
    val isAutoScanEnabled: Boolean = false,
    val isSoundAlertEnabled: Boolean = true
)

data class ScannerUiState(
    val isScanning: Boolean = false,
    val currentProgress: Float = 0f,
    val currentScanningSymbol: String = "",
    val totalSymbolsToScan: Int = 0,
    val scannedCount: Int = 0,
    val signals: List<DmiSignalSetup> = emptyList(),
    val config: ScannerConfig = ScannerConfig(),
    val selectedTimeframeFilter: String = "ALL", // "ALL", "4h", "1d", "CONFLUENCE"
    val selectedSignalFilter: String = "ALL", // "ALL", "LONG", "SHORT", "SUPER$"
    val lastScanTimeIst: String = "--:--:--",
    val statusMessage: String = "Ready to scan Binance USDT Futures"
)
