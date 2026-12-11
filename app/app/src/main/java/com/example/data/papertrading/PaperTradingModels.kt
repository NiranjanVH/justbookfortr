package com.example.data.papertrading

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class PositionSide(val label: String) {
    LONG("LONG"),
    SHORT("SHORT")
}

enum class PositionStatus(val label: String) {
    OPEN("OPEN"),
    CLOSED_SL("CLOSED (SL)"),
    CLOSED_TP("CLOSED (TP)"),
    LIQUIDATED("LIQUIDATED"),
    CLOSED_MANUAL("CLOSED (MANUAL)")
}

data class PaperTradePosition(
    val id: String = UUID.randomUUID().toString(),
    val symbol: String,
    val side: PositionSide,
    val status: PositionStatus = PositionStatus.OPEN,
    val entryPrice: Double,
    val currentPrice: Double,
    val initialMargin: Double, // in USDT (e.g. $100.0)
    val leverage: Int, // e.g. 20
    val initialSl: Double, // Original SL price
    val currentSl: Double, // Dynamic Trailing Stop Loss price
    val takeProfit: Double? = null, // Optional TP price
    val liquidationPrice: Double, // Simulated liquidation price
    val peakPrice: Double = entryPrice, // Highest price for Long, lowest for Short
    val peakRoi: Double = 0.0, // Peak ROI % reached
    val unrealizedPnl: Double = 0.0, // in USDT
    val unrealizedRoi: Double = 0.0, // in %
    val realizedPnl: Double = 0.0, // in USDT when closed
    val realizedRoi: Double = 0.0, // in % when closed
    val closePrice: Double? = null,
    val closeReason: String? = null,
    val openedAtIst: String = getCurrentIstTimestamp(),
    val openedAtEpoch: Long = System.currentTimeMillis(),
    val closedAtIst: String? = null,
    val closedAtEpoch: Long? = null,
    val signalSource: String = "DMI Scanner",
    val trailingActivated: Boolean = false,
    val timeframe: String = "4h + 1d"
) {
    // Total notional position value (Margin * Leverage)
    val notionalValue: Double
        get() = initialMargin * leverage

    // Contract Quantity
    val quantity: Double
        get() = if (entryPrice > 0) notionalValue / entryPrice else 0.0

    // Distance to current SL in percentage
    val slDistancePercent: Double
        get() {
            if (currentPrice <= 0.0) return 0.0
            return when (side) {
                PositionSide.LONG -> ((currentSl - currentPrice) / currentPrice) * 100.0
                PositionSide.SHORT -> ((currentPrice - currentSl) / currentPrice) * 100.0
            }
        }

    // Distance to Liquidation in percentage
    val liqDistancePercent: Double
        get() {
            if (currentPrice <= 0.0 || liquidationPrice <= 0.0) return 0.0
            return when (side) {
                PositionSide.LONG -> ((liquidationPrice - currentPrice) / currentPrice) * 100.0
                PositionSide.SHORT -> ((currentPrice - liquidationPrice) / currentPrice) * 100.0
            }
        }

    val isOpen: Boolean
        get() = status == PositionStatus.OPEN

    companion object {
        fun getCurrentIstTimestamp(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            return sdf.format(Date())
        }

        /**
         * Calculates isolated margin liquidation price on Binance Futures with 0.5% maintenance margin rate.
         */
        fun calculateLiquidationPrice(
            entryPrice: Double,
            leverage: Int,
            side: PositionSide,
            maintenanceMarginRate: Double = 0.005 // 0.5% standard Binance maintenance margin
        ): Double {
            if (entryPrice <= 0 || leverage <= 0) return 0.0
            val levDouble = leverage.toDouble()

            return when (side) {
                PositionSide.LONG -> {
                    // Long liq = Entry * (1 - (1/Lev) + MMR)
                    val factor = 1.0 - (1.0 / levDouble) + maintenanceMarginRate
                    (entryPrice * factor).coerceAtLeast(0.0)
                }
                PositionSide.SHORT -> {
                    // Short liq = Entry * (1 + (1/Lev) - MMR)
                    val factor = 1.0 + (1.0 / levDouble) - maintenanceMarginRate
                    entryPrice * factor
                }
            }
        }
    }
}

data class PaperTradingConfig(
    val isAutoPaperTradeOnSignal: Boolean = true, // Auto take paper trade on any discovered scanner signal
    val isBackgroundMonitorActive: Boolean = true, // Poll live mark prices continuously in background
    val initialBalance: Double = 10000.0, // Starting virtual portfolio USDT
    val tradeMargin: Double = 100.0, // Margin USDT per trade
    val defaultLeverage: Int = 20, // 20x leverage
    val useSignalSl: Boolean = true, // Use SL from scanner signal
    val customSlOffsetPercent: Double = 2.0, // Fallback SL offset % if signal has no SL
    val trailingActivationRoi: Double = 1.5, // Start trailing when trade reaches +1.5% ROI (or +1.5% price gain)
    val trailingCallbackPercent: Double = 1.2, // Trail 1.2% behind peak price
    val moveSlToBreakeven: Boolean = true, // Move SL to entry price once activation ROI is reached
    val takeProfitPercent: Double = 0.0, // 0.0 = disabled / pure trailing SL, or e.g. 5.0%
    val pollIntervalSeconds: Int = 4, // Live mark price refresh loop interval
    val isSoundAlertEnabled: Boolean = true // Audio alert on trade events
)

data class PaperTradingSummary(
    val walletBalance: Double = 10000.0,
    val marginLocked: Double = 0.0,
    val unrealizedPnl: Double = 0.0,
    val totalRealizedPnl: Double = 0.0,
    val totalTradesCount: Int = 0,
    val openTradesCount: Int = 0,
    val winningTradesCount: Int = 0,
    val losingTradesCount: Int = 0
) {
    val totalEquity: Double
        get() = walletBalance + unrealizedPnl

    val totalRoiPercent: Double
        get() = if (walletBalance > 0) (totalRealizedPnl / 10000.0) * 100.0 else 0.0

    val winRatePercent: Double
        get() = if (totalTradesCount > 0) (winningTradesCount.toDouble() / totalTradesCount.toDouble()) * 100.0 else 0.0
}

data class PaperTradeLogEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampIst: String = PaperTradePosition.getCurrentIstTimestamp(),
    val symbol: String,
    val action: String, // "OPEN LONG", "OPEN SHORT", "TRAILING SL UPDATED", "SL HIT", "TP HIT", "LIQUIDATED"
    val price: Double,
    val details: String,
    val pnl: Double? = null,
    val roi: Double? = null
)
