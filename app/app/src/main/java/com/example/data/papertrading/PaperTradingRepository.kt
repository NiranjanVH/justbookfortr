package com.example.data.papertrading

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import com.example.data.scanner.DmiSignalSetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class PaperTradingRepository private constructor(
    private val context: Context
) {
    private val TAG = "PaperTradingRepo"

    companion object {
        @Volatile
        private var INSTANCE: PaperTradingRepository? = null

        fun getInstance(context: Context): PaperTradingRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PaperTradingRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("anu_paper_trading_prefs", Context.MODE_PRIVATE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val _positions = MutableStateFlow<List<PaperTradePosition>>(emptyList())
    val positions: StateFlow<List<PaperTradePosition>> = _positions.asStateFlow()

    private val _closedPositions = MutableStateFlow<List<PaperTradePosition>>(emptyList())
    val closedPositions: StateFlow<List<PaperTradePosition>> = _closedPositions.asStateFlow()

    private val _config = MutableStateFlow(PaperTradingConfig())
    val config: StateFlow<PaperTradingConfig> = _config.asStateFlow()

    private val _summary = MutableStateFlow(PaperTradingSummary())
    val summary: StateFlow<PaperTradingSummary> = _summary.asStateFlow()

    private val _activityLogs = MutableStateFlow<List<PaperTradeLogEvent>>(emptyList())
    val activityLogs: StateFlow<List<PaperTradeLogEvent>> = _activityLogs.asStateFlow()

    private var toneGenerator: ToneGenerator? = null

    init {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 95)
        } catch (e: Exception) {
            Log.w(TAG, "ToneGenerator init failed: ${e.message}")
        }
        loadStateFromPrefs()
    }

    private fun playSound(type: String) {
        if (!_config.value.isSoundAlertEnabled) return
        try {
            when (type) {
                "OPEN" -> toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
                "SL_HIT" -> toneGenerator?.startTone(ToneGenerator.TONE_CDMA_SOFT_ERROR_LITE, 400)
                "TP_HIT" -> {
                    toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 250)
                }
                "LIQ" -> toneGenerator?.startTone(ToneGenerator.TONE_SUP_ERROR, 500)
                "TRAILING" -> toneGenerator?.startTone(ToneGenerator.TONE_PROP_PROMPT, 150)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Sound play failed: ${e.message}")
        }
    }

    /**
     * Opens a paper trade position triggered by a DMI Scanner signal.
     */
    suspend fun openTradeFromSignal(
        signal: DmiSignalSetup,
        customMargin: Double? = null,
        customLeverage: Int? = null,
        forceOpen: Boolean = false
    ): PaperTradePosition? = withContext(Dispatchers.Default) {
        val currentCfg = _config.value
        val symbol = signal.symbol.uppercase()

        // Check if an OPEN position on this symbol already exists
        val existing = _positions.value.find { it.isOpen && it.symbol == symbol }
        if (existing != null && !forceOpen) {
            Log.d(TAG, "Position already open for $symbol, returning active position")
            return@withContext existing
        }

        var entryPrice = signal.currentPrice
        if (entryPrice <= 0.0) {
            val livePrices = fetchBinanceTickerPrices()
            entryPrice = livePrices[symbol] ?: livePrices[symbol.replace("USDT", "")] ?: 0.0
        }
        if (entryPrice <= 0.0) return@withContext null

        val isBull = signal.isBullish || signal.dmiStatus.contains("BULL", ignoreCase = true)
        val side = if (isBull) PositionSide.LONG else PositionSide.SHORT
        val margin = customMargin ?: currentCfg.tradeMargin
        val leverage = customLeverage ?: currentCfg.defaultLeverage

        // Initial Stop Loss calculation:
        // Priority 1: From scanner signal SL if valid (lowest low of last 2 candles for long, highest high for short)
        // Priority 2: Fallback custom offset %
        val calculatedSl = if (currentCfg.useSignalSl && signal.sl > 0.0) {
            val valid = when (side) {
                PositionSide.LONG -> signal.sl < entryPrice
                PositionSide.SHORT -> signal.sl > entryPrice
            }
            if (valid) signal.sl else getFallbackSl(entryPrice, side, currentCfg.customSlOffsetPercent)
        } else {
            getFallbackSl(entryPrice, side, currentCfg.customSlOffsetPercent)
        }

        // Calculate Take Profit if configured
        val tpPrice = if (currentCfg.takeProfitPercent > 0.0) {
            when (side) {
                PositionSide.LONG -> entryPrice * (1.0 + (currentCfg.takeProfitPercent / 100.0))
                PositionSide.SHORT -> entryPrice * (1.0 - (currentCfg.takeProfitPercent / 100.0))
            }
        } else null

        // Liquidation Price
        val liqPrice = PaperTradePosition.calculateLiquidationPrice(
            entryPrice = entryPrice,
            leverage = leverage,
            side = side
        )

        val position = PaperTradePosition(
            symbol = symbol,
            side = side,
            status = PositionStatus.OPEN,
            entryPrice = entryPrice,
            currentPrice = entryPrice,
            initialMargin = margin,
            leverage = leverage,
            initialSl = calculatedSl,
            currentSl = calculatedSl,
            takeProfit = tpPrice,
            liquidationPrice = liqPrice,
            peakPrice = entryPrice,
            peakRoi = 0.0,
            unrealizedPnl = 0.0,
            unrealizedRoi = 0.0,
            signalSource = "${signal.dmiStatus} [${signal.timeframe}]",
            trailingActivated = false,
            timeframe = signal.timeframe
        )

        val updatedOpen = _positions.value.toMutableList().apply { add(0, position) }
        _positions.value = updatedOpen

        addLog(
            symbol = symbol,
            action = "OPEN ${side.name} (Paper Trade)",
            price = entryPrice,
            details = "Margin: $$margin • ${leverage}x • Initial SL: $calculatedSl • Liq: $liqPrice [${signal.dmiStatus}]"
        )

        playSound("OPEN")
        recalculateSummary()
        saveStateToPrefs()

        position
    }

    /**
     * Manually opens a paper trade.
     */
    suspend fun openManualTrade(
        symbol: String,
        side: PositionSide,
        entryPrice: Double,
        margin: Double,
        leverage: Int,
        customSl: Double? = null,
        customTp: Double? = null
    ): PaperTradePosition = withContext(Dispatchers.Default) {
        val slPrice = customSl ?: getFallbackSl(entryPrice, side, _config.value.customSlOffsetPercent)
        val liqPrice = PaperTradePosition.calculateLiquidationPrice(entryPrice, leverage, side)

        val position = PaperTradePosition(
            symbol = symbol.uppercase(),
            side = side,
            status = PositionStatus.OPEN,
            entryPrice = entryPrice,
            currentPrice = entryPrice,
            initialMargin = margin,
            leverage = leverage,
            initialSl = slPrice,
            currentSl = slPrice,
            takeProfit = customTp,
            liquidationPrice = liqPrice,
            peakPrice = entryPrice,
            peakRoi = 0.0,
            unrealizedPnl = 0.0,
            unrealizedRoi = 0.0,
            signalSource = "Manual Entry",
            trailingActivated = false
        )

        val updated = _positions.value.toMutableList().apply { add(0, position) }
        _positions.value = updated

        addLog(
            symbol = symbol.uppercase(),
            action = "OPEN ${side.name} (Manual)",
            price = entryPrice,
            details = "Margin: $$margin • ${leverage}x • SL: $slPrice • Liq: $liqPrice"
        )

        playSound("OPEN")
        recalculateSummary()
        saveStateToPrefs()

        position
    }

    private data class ClosedTradeTrigger(
        val position: PaperTradePosition,
        val status: PositionStatus,
        val reason: String,
        val exitPrice: Double,
        val pnl: Double,
        val roi: Double
    )

    /**
     * Closes an open position manually or by system trigger.
     */
    suspend fun closePosition(
        positionId: String,
        status: PositionStatus = PositionStatus.CLOSED_MANUAL,
        reason: String = "Manual Close"
    ) = withContext(Dispatchers.Default) {
        val openList = _positions.value.toMutableList()
        val index = openList.indexOfFirst { it.id == positionId }
        if (index == -1) return@withContext

        val pos = openList.removeAt(index)
        val closePrice = if (pos.currentPrice > 0) pos.currentPrice else pos.entryPrice
        val finalPnl = calculatePnl(pos.entryPrice, closePrice, pos.initialMargin, pos.leverage, pos.side)
        val finalRoi = (finalPnl / pos.initialMargin) * 100.0

        val closedPos = pos.copy(
            status = status,
            currentPrice = closePrice,
            closePrice = closePrice,
            closeReason = reason,
            realizedPnl = finalPnl,
            realizedRoi = finalRoi,
            closedAtIst = PaperTradePosition.getCurrentIstTimestamp(),
            closedAtEpoch = System.currentTimeMillis()
        )

        _positions.value = openList
        val closedList = _closedPositions.value.toMutableList().apply { add(0, closedPos) }
        _closedPositions.value = closedList.take(500)

        // Adjust wallet balance by realized PnL
        val currentSummary = _summary.value
        val newWalletBalance = currentSummary.walletBalance + finalPnl

        _summary.update {
            it.copy(
                walletBalance = newWalletBalance,
                totalRealizedPnl = it.totalRealizedPnl + finalPnl
            )
        }

        addLog(
            symbol = pos.symbol,
            action = status.name,
            price = closePrice,
            details = "$reason • Realized PnL: ${if (finalPnl >= 0) "+$" else "-$"}${String.format(java.util.Locale.US, "%.2f", abs(finalPnl))} (${String.format(java.util.Locale.US, "%.2f", finalRoi)}%)",
            pnl = finalPnl,
            roi = finalRoi
        )

        when (status) {
            PositionStatus.CLOSED_SL -> playSound("SL_HIT")
            PositionStatus.CLOSED_TP -> playSound("TP_HIT")
            PositionStatus.LIQUIDATED -> playSound("LIQ")
            else -> playSound("SL_HIT")
        }

        recalculateSummary()
        saveStateToPrefs()
    }

    /**
     * Closes all open positions simultaneously.
     */
    suspend fun closeAllPositions() = withContext(Dispatchers.Default) {
        val openList = _positions.value.toList()
        for (pos in openList) {
            closePosition(pos.id, PositionStatus.CLOSED_MANUAL, "Manual Close All")
        }
    }

    /**
     * Modifies the active Trailing SL or Take Profit for an open trade.
     */
    fun updatePositionSlTp(positionId: String, newSl: Double?, newTp: Double?) {
        _positions.update { list ->
            list.map { pos ->
                if (pos.id == positionId) {
                    pos.copy(
                        currentSl = newSl ?: pos.currentSl,
                        takeProfit = newTp
                    )
                } else pos
            }
        }
        saveStateToPrefs()
    }

    /**
     * Background ticker fetcher & real-time Trailing SL / Liquidation monitor.
     * Fetches current prices for all open paper trade positions and executes:
     * 1. PnL / ROI update
     * 2. Liquidation check
     * 3. Take Profit check
     * 4. Trailing Stop Loss ratchet update & SL trigger check
     */
    suspend fun checkAndProcessLivePrices() = withContext(Dispatchers.IO) {
        val openPositions = _positions.value.filter { it.isOpen }
        if (openPositions.isEmpty()) return@withContext

        // Fetch live ticker prices from Binance Futures
        val latestPrices = fetchBinanceTickerPrices()
        if (latestPrices.isEmpty()) return@withContext

        val cfg = _config.value
        val toCloseList = mutableListOf<ClosedTradeTrigger>()
        val updatedPositions = mutableListOf<PaperTradePosition>()

        for (pos in openPositions) {
            val livePrice = latestPrices[pos.symbol]
                ?: latestPrices["${pos.symbol}USDT"]
                ?: latestPrices[pos.symbol.replace("USDT", "")]
                ?: pos.currentPrice

            if (livePrice <= 0.0) {
                updatedPositions.add(pos)
                continue
            }

            // Calculate live PnL & ROI
            val livePnl = calculatePnl(pos.entryPrice, livePrice, pos.initialMargin, pos.leverage, pos.side)
            val liveRoi = (livePnl / pos.initialMargin) * 100.0

            var newPeakPrice = pos.peakPrice
            var newPeakRoi = pos.peakRoi
            var currentSl = pos.currentSl
            var trailingActivated = pos.trailingActivated

            // Check LIQUIDATION FIRST
            val isLiquidated = when (pos.side) {
                PositionSide.LONG -> livePrice <= pos.liquidationPrice
                PositionSide.SHORT -> livePrice >= pos.liquidationPrice
            }

            if (isLiquidated) {
                toCloseList.add(
                    ClosedTradeTrigger(
                        position = pos,
                        status = PositionStatus.LIQUIDATED,
                        reason = "Liquidated at Mark Price $livePrice (Liq Price was ${pos.liquidationPrice})",
                        exitPrice = livePrice,
                        pnl = -pos.initialMargin,
                        roi = -100.0
                    )
                )
                continue
            }

            // Check TAKE PROFIT
            if (pos.takeProfit != null && pos.takeProfit > 0.0) {
                val tpTriggered = when (pos.side) {
                    PositionSide.LONG -> livePrice >= pos.takeProfit
                    PositionSide.SHORT -> livePrice <= pos.takeProfit
                }
                if (tpTriggered) {
                    toCloseList.add(
                        ClosedTradeTrigger(
                            position = pos,
                            status = PositionStatus.CLOSED_TP,
                            reason = "Take Profit Target Hit at $livePrice (Target: ${pos.takeProfit})",
                            exitPrice = livePrice,
                            pnl = livePnl,
                            roi = liveRoi
                        )
                    )
                    continue
                }
            }

            // Dynamic Trailing SL Ratchet Logic:
            if (pos.side == PositionSide.LONG) {
                // As price moves up, track higher high
                if (livePrice > newPeakPrice) {
                    newPeakPrice = livePrice
                    newPeakRoi = max(newPeakRoi, liveRoi)
                }

                // Check Trailing Activation:
                if (liveRoi >= cfg.trailingActivationRoi || trailingActivated) {
                    val trailDistance = newPeakPrice * (cfg.trailingCallbackPercent / 100.0)
                    var dynamicSl = newPeakPrice - trailDistance

                    // Breakeven lock
                    if (cfg.moveSlToBreakeven && dynamicSl < pos.entryPrice && liveRoi >= cfg.trailingActivationRoi) {
                        dynamicSl = pos.entryPrice
                    }

                    // Only ratchet SL upwards, never downwards
                    if (dynamicSl > currentSl) {
                        currentSl = dynamicSl
                        trailingActivated = true
                        addLog(
                            symbol = pos.symbol,
                            action = "TRAILING SL RATCHET",
                            price = livePrice,
                            details = "New High: $newPeakPrice • Trailing SL raised to $currentSl (Peak ROI: +${String.format(java.util.Locale.US, "%.2f", newPeakRoi)}%)"
                        )
                    }
                }

                // Check if current price breached Stop Loss
                if (livePrice <= currentSl) {
                    toCloseList.add(
                        ClosedTradeTrigger(
                            position = pos,
                            status = PositionStatus.CLOSED_SL,
                            reason = if (trailingActivated) "Hit Trailing Stop Loss at $livePrice (SL was $currentSl)"
                            else "Hit Initial Stop Loss at $livePrice (SL was $currentSl)",
                            exitPrice = livePrice,
                            pnl = livePnl,
                            roi = liveRoi
                        )
                    )
                    continue
                }
            } else {
                // SHORT Position:
                // As price moves down, track lower low
                if (livePrice < newPeakPrice || newPeakPrice == 0.0) {
                    newPeakPrice = livePrice
                    newPeakRoi = max(newPeakRoi, liveRoi)
                }

                // Check Trailing Activation:
                if (liveRoi >= cfg.trailingActivationRoi || trailingActivated) {
                    val trailDistance = newPeakPrice * (cfg.trailingCallbackPercent / 100.0)
                    var dynamicSl = newPeakPrice + trailDistance

                    // Breakeven lock
                    if (cfg.moveSlToBreakeven && dynamicSl > pos.entryPrice && liveRoi >= cfg.trailingActivationRoi) {
                        dynamicSl = pos.entryPrice
                    }

                    // Only ratchet SL downwards for shorts, never upwards
                    if (dynamicSl < currentSl) {
                        currentSl = dynamicSl
                        trailingActivated = true
                        addLog(
                            symbol = pos.symbol,
                            action = "TRAILING SL RATCHET",
                            price = livePrice,
                            details = "New Low: $newPeakPrice • Trailing SL lowered to $currentSl (Peak ROI: +${String.format(java.util.Locale.US, "%.2f", newPeakRoi)}%)"
                        )
                    }
                }

                // Check if current price breached Stop Loss
                if (livePrice >= currentSl) {
                    toCloseList.add(
                        ClosedTradeTrigger(
                            position = pos,
                            status = PositionStatus.CLOSED_SL,
                            reason = if (trailingActivated) "Hit Trailing Stop Loss at $livePrice (SL was $currentSl)"
                            else "Hit Initial Stop Loss at $livePrice (SL was $currentSl)",
                            exitPrice = livePrice,
                            pnl = livePnl,
                            roi = liveRoi
                        )
                    )
                    continue
                }
            }

            // Update open position live metrics
            updatedPositions.add(
                pos.copy(
                    currentPrice = livePrice,
                    peakPrice = newPeakPrice,
                    peakRoi = newPeakRoi,
                    currentSl = currentSl,
                    unrealizedPnl = livePnl,
                    unrealizedRoi = liveRoi,
                    trailingActivated = trailingActivated
                )
            )
        }

        _positions.value = updatedPositions

        // Process any exits triggered during this tick directly into _closedPositions
        if (toCloseList.isNotEmpty()) {
            val newlyClosed = mutableListOf<PaperTradePosition>()
            var deltaRealizedPnl = 0.0

            for (trigger in toCloseList) {
                val pos = trigger.position
                val closedPos = pos.copy(
                    status = trigger.status,
                    currentPrice = trigger.exitPrice,
                    closePrice = trigger.exitPrice,
                    closeReason = trigger.reason,
                    realizedPnl = trigger.pnl,
                    realizedRoi = trigger.roi,
                    closedAtIst = PaperTradePosition.getCurrentIstTimestamp(),
                    closedAtEpoch = System.currentTimeMillis()
                )
                newlyClosed.add(closedPos)
                deltaRealizedPnl += trigger.pnl

                addLog(
                    symbol = pos.symbol,
                    action = trigger.status.name,
                    price = trigger.exitPrice,
                    details = "${trigger.reason} • Realized PnL: ${if (trigger.pnl >= 0) "+$" else "-$"}${String.format(java.util.Locale.US, "%.2f", abs(trigger.pnl))} (${String.format(java.util.Locale.US, "%.2f", trigger.roi)}%)",
                    pnl = trigger.pnl,
                    roi = trigger.roi
                )

                when (trigger.status) {
                    PositionStatus.CLOSED_SL -> playSound("SL_HIT")
                    PositionStatus.CLOSED_TP -> playSound("TP_HIT")
                    PositionStatus.LIQUIDATED -> playSound("LIQ")
                    else -> playSound("SL_HIT")
                }
            }

            val currentClosed = _closedPositions.value.toMutableList()
            currentClosed.addAll(0, newlyClosed)
            _closedPositions.value = currentClosed.take(500)

            val currentSummary = _summary.value
            _summary.update {
                it.copy(
                    walletBalance = it.walletBalance + deltaRealizedPnl,
                    totalRealizedPnl = it.totalRealizedPnl + deltaRealizedPnl
                )
            }
        }

        recalculateSummary()
        saveStateToPrefs()
    }

    private suspend fun fetchBinanceTickerPrices(): Map<String, Double> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://data-api.binance.vision/api/v3/ticker/price",
            "https://api.binance.com/api/v3/ticker/price",
            "https://api1.binance.com/api/v3/ticker/price",
            "https://api2.binance.com/api/v3/ticker/price",
            "https://api3.binance.com/api/v3/ticker/price",
            "https://fapi.binance.com/fapi/v1/ticker/price"
        )

        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) AnuCrypto/1.0")
                    .get()
                    .build()
                val response = client.newCall(request).execute()
                if (!response.isSuccessful) continue

                val body = response.body?.string() ?: continue
                val jsonArray = JSONArray(body)
                val map = mutableMapOf<String, Double>()

                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    val sym = item.optString("symbol")
                    val price = item.optString("price").toDoubleOrNull() ?: item.optDouble("price", 0.0)
                    if (sym.isNotEmpty() && price > 0.0) {
                        map[sym] = price
                    }
                }
                if (map.isNotEmpty()) {
                    return@withContext map
                }
            } catch (e: Exception) {
                // Try next endpoint
            }
        }
        emptyMap()
    }

    fun updateConfig(newConfig: PaperTradingConfig) {
        _config.value = newConfig
        saveStateToPrefs()
    }

    fun resetPaperWallet(newBalance: Double = 10000.0) {
        _positions.value = emptyList()
        _closedPositions.value = emptyList()
        _activityLogs.value = emptyList()
        _summary.value = PaperTradingSummary(
            walletBalance = newBalance,
            marginLocked = 0.0,
            unrealizedPnl = 0.0,
            totalRealizedPnl = 0.0,
            totalTradesCount = 0,
            openTradesCount = 0,
            winningTradesCount = 0,
            losingTradesCount = 0
        )
        saveStateToPrefs()
    }

    private fun getFallbackSl(entry: Double, side: PositionSide, offsetPercent: Double): Double {
        return when (side) {
            PositionSide.LONG -> entry * (1.0 - (offsetPercent / 100.0))
            PositionSide.SHORT -> entry * (1.0 + (offsetPercent / 100.0))
        }
    }

    private fun calculatePnl(
        entry: Double,
        exit: Double,
        margin: Double,
        leverage: Int,
        side: PositionSide
    ): Double {
        if (entry <= 0.0) return 0.0
        val priceDiffPercent = (exit - entry) / entry
        val multiplier = if (side == PositionSide.LONG) 1.0 else -1.0
        val pnl = margin * leverage * priceDiffPercent * multiplier
        return String.format(java.util.Locale.US, "%.4f", pnl).toDoubleOrNull() ?: pnl
    }

    private fun recalculateSummary() {
        val opens = _positions.value.filter { it.isOpen }
        val closed = _closedPositions.value

        val totalLocked = opens.sumOf { it.initialMargin }
        val totalUnrealized = opens.sumOf { it.unrealizedPnl }
        val totalRealized = closed.sumOf { it.realizedPnl }

        val wins = closed.count { it.realizedPnl > 0 }
        val losses = closed.count { it.realizedPnl <= 0 }

        _summary.update {
            it.copy(
                marginLocked = totalLocked,
                unrealizedPnl = totalUnrealized,
                totalRealizedPnl = totalRealized,
                totalTradesCount = closed.size,
                openTradesCount = opens.size,
                winningTradesCount = wins,
                losingTradesCount = losses
            )
        }
    }

    private fun addLog(
        symbol: String,
        action: String,
        price: Double,
        details: String,
        pnl: Double? = null,
        roi: Double? = null
    ) {
        val event = PaperTradeLogEvent(
            symbol = symbol,
            action = action,
            price = price,
            details = details,
            pnl = pnl,
            roi = roi
        )
        val logs = _activityLogs.value.toMutableList().apply { add(0, event) }
        _activityLogs.value = logs.take(200)
    }

    private fun saveStateToPrefs() {
        try {
            val editor = prefs.edit()
            // Save open positions JSON
            val openArray = JSONArray()
            for (pos in _positions.value) {
                openArray.put(serializePosition(pos))
            }
            editor.putString("open_positions_json", openArray.toString())

            // Save closed positions JSON (keep up to 200)
            val closedArray = JSONArray()
            for (pos in _closedPositions.value.take(200)) {
                closedArray.put(serializePosition(pos))
            }
            editor.putString("closed_positions_json", closedArray.toString())

            // Save activity logs JSON
            val logsArray = JSONArray()
            for (event in _activityLogs.value.take(100)) {
                logsArray.put(serializeLogEvent(event))
            }
            editor.putString("activity_logs_json", logsArray.toString())

            // Save wallet balance
            editor.putFloat("wallet_balance", _summary.value.walletBalance.toFloat())

            // Save config
            val cfg = _config.value
            editor.putBoolean("auto_paper_trade", cfg.isAutoPaperTradeOnSignal)
            editor.putBoolean("background_monitor", cfg.isBackgroundMonitorActive)
            editor.putFloat("trade_margin", cfg.tradeMargin.toFloat())
            editor.putInt("default_leverage", cfg.defaultLeverage)
            editor.putFloat("trailing_activation_roi", cfg.trailingActivationRoi.toFloat())
            editor.putFloat("trailing_callback_pct", cfg.trailingCallbackPercent.toFloat())
            editor.putBoolean("move_sl_breakeven", cfg.moveSlToBreakeven)

            editor.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving state to prefs: ${e.message}")
        }
    }

    private fun loadStateFromPrefs() {
        try {
            val openJson = prefs.getString("open_positions_json", null)
            if (!openJson.isNullOrEmpty()) {
                val array = JSONArray(openJson)
                val list = mutableListOf<PaperTradePosition>()
                for (i in 0 until array.length()) {
                    deserializePosition(array.getJSONObject(i))?.let { list.add(it) }
                }
                _positions.value = list
            }

            val closedJson = prefs.getString("closed_positions_json", null)
            if (!closedJson.isNullOrEmpty()) {
                val array = JSONArray(closedJson)
                val list = mutableListOf<PaperTradePosition>()
                for (i in 0 until array.length()) {
                    deserializePosition(array.getJSONObject(i))?.let { list.add(it) }
                }
                _closedPositions.value = list
            }

            val logsJson = prefs.getString("activity_logs_json", null)
            if (!logsJson.isNullOrEmpty()) {
                val array = JSONArray(logsJson)
                val list = mutableListOf<PaperTradeLogEvent>()
                for (i in 0 until array.length()) {
                    deserializeLogEvent(array.getJSONObject(i))?.let { list.add(it) }
                }
                _activityLogs.value = list
            }

            val savedBalance = prefs.getFloat("wallet_balance", 10000.0f).toDouble()
            _summary.update { it.copy(walletBalance = savedBalance) }

            val cfg = PaperTradingConfig(
                isAutoPaperTradeOnSignal = prefs.getBoolean("auto_paper_trade", true),
                isBackgroundMonitorActive = prefs.getBoolean("background_monitor", true),
                tradeMargin = prefs.getFloat("trade_margin", 100.0f).toDouble(),
                defaultLeverage = prefs.getInt("default_leverage", 20),
                trailingActivationRoi = prefs.getFloat("trailing_activation_roi", 1.5f).toDouble(),
                trailingCallbackPercent = prefs.getFloat("trailing_callback_pct", 1.2f).toDouble(),
                moveSlToBreakeven = prefs.getBoolean("move_sl_breakeven", true)
            )
            _config.value = cfg

            recalculateSummary()
        } catch (e: Exception) {
            Log.e(TAG, "Failed loading state from prefs: ${e.message}")
        }
    }

    private fun serializeLogEvent(event: PaperTradeLogEvent): JSONObject {
        return JSONObject().apply {
            put("id", event.id)
            put("timestampIst", event.timestampIst)
            put("symbol", event.symbol)
            put("action", event.action)
            put("price", event.price)
            put("details", event.details)
            event.pnl?.let { put("pnl", it) }
            event.roi?.let { put("roi", it) }
        }
    }

    private fun deserializeLogEvent(obj: JSONObject): PaperTradeLogEvent? {
        return try {
            PaperTradeLogEvent(
                id = obj.optString("id", UUID.randomUUID().toString()),
                timestampIst = obj.optString("timestampIst", PaperTradePosition.getCurrentIstTimestamp()),
                symbol = obj.optString("symbol", ""),
                action = obj.optString("action", ""),
                price = obj.optDouble("price", 0.0),
                details = obj.optString("details", ""),
                pnl = if (obj.has("pnl") && !obj.isNull("pnl")) obj.optDouble("pnl") else null,
                roi = if (obj.has("roi") && !obj.isNull("roi")) obj.optDouble("roi") else null
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun serializePosition(pos: PaperTradePosition): JSONObject {
        return JSONObject().apply {
            put("id", pos.id)
            put("symbol", pos.symbol)
            put("side", pos.side.name)
            put("status", pos.status.name)
            put("entryPrice", pos.entryPrice)
            put("currentPrice", pos.currentPrice)
            put("initialMargin", pos.initialMargin)
            put("leverage", pos.leverage)
            put("initialSl", pos.initialSl)
            put("currentSl", pos.currentSl)
            pos.takeProfit?.let { put("takeProfit", it) }
            put("liquidationPrice", pos.liquidationPrice)
            put("peakPrice", pos.peakPrice)
            put("peakRoi", pos.peakRoi)
            put("unrealizedPnl", pos.unrealizedPnl)
            put("unrealizedRoi", pos.unrealizedRoi)
            put("realizedPnl", pos.realizedPnl)
            put("realizedRoi", pos.realizedRoi)
            pos.closePrice?.let { put("closePrice", it) }
            pos.closeReason?.let { put("closeReason", it) }
            put("openedAtIst", pos.openedAtIst)
            put("openedAtEpoch", pos.openedAtEpoch)
            pos.closedAtIst?.let { put("closedAtIst", it) }
            pos.closedAtEpoch?.let { put("closedAtEpoch", it) }
            put("signalSource", pos.signalSource)
            put("trailingActivated", pos.trailingActivated)
            put("timeframe", pos.timeframe)
        }
    }

    private fun deserializePosition(obj: JSONObject): PaperTradePosition? {
        return try {
            val sideStr = obj.optString("side", "LONG")
            val side = try { PositionSide.valueOf(sideStr) } catch (e: Exception) { PositionSide.LONG }
            val statusStr = obj.optString("status", "OPEN")
            val status = try { PositionStatus.valueOf(statusStr) } catch (e: Exception) { PositionStatus.OPEN }

            PaperTradePosition(
                id = obj.optString("id", UUID.randomUUID().toString()),
                symbol = obj.optString("symbol", "BTCUSDT"),
                side = side,
                status = status,
                entryPrice = obj.optDouble("entryPrice", 0.0),
                currentPrice = obj.optDouble("currentPrice", 0.0),
                initialMargin = obj.optDouble("initialMargin", 100.0),
                leverage = obj.optInt("leverage", 20),
                initialSl = obj.optDouble("initialSl", 0.0),
                currentSl = obj.optDouble("currentSl", 0.0),
                takeProfit = if (obj.has("takeProfit") && !obj.isNull("takeProfit")) obj.optDouble("takeProfit") else null,
                liquidationPrice = obj.optDouble("liquidationPrice", 0.0),
                peakPrice = obj.optDouble("peakPrice", 0.0),
                peakRoi = obj.optDouble("peakRoi", 0.0),
                unrealizedPnl = obj.optDouble("unrealizedPnl", 0.0),
                unrealizedRoi = obj.optDouble("unrealizedRoi", 0.0),
                realizedPnl = obj.optDouble("realizedPnl", 0.0),
                realizedRoi = obj.optDouble("realizedRoi", 0.0),
                closePrice = if (obj.has("closePrice") && !obj.isNull("closePrice")) obj.optDouble("closePrice") else null,
                closeReason = if (obj.has("closeReason") && !obj.isNull("closeReason")) obj.optString("closeReason") else null,
                openedAtIst = obj.optString("openedAtIst", ""),
                openedAtEpoch = obj.optLong("openedAtEpoch", 0L),
                closedAtIst = if (obj.has("closedAtIst") && !obj.isNull("closedAtIst")) obj.optString("closedAtIst") else null,
                closedAtEpoch = if (obj.has("closedAtEpoch") && !obj.isNull("closedAtEpoch")) obj.optLong("closedAtEpoch") else null,
                signalSource = obj.optString("signalSource", "DMI Scanner"),
                trailingActivated = obj.optBoolean("trailingActivated", false),
                timeframe = obj.optString("timeframe", "4h + 1d")
            )
        } catch (e: Exception) {
            Log.e(TAG, "deserializePosition error: ${e.message}")
            null
        }
    }
}
