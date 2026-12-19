package com.example.data.repository

import com.example.data.api.ApiClient
import com.example.data.engine.TrailingSlEngine
import com.example.data.model.ActivityLog
import com.example.data.model.CoinDcxPosition
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingSlPlan
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TradingRepository(
    private val apiClient: ApiClient
) {
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun updateCredentials(key: String, secret: String) {
        apiClient.updateCredentials(key, secret)
    }

    /**
     * Checks all open CoinDCX positions and computes the trailing plan for each.
     */
    suspend fun checkOpenPositions(
        config: TrailingConfig
    ): Pair<List<TrailingSlPlan>, ActivityLog> = coroutineScope {
        val timestamp = timeFormat.format(Date())
        val positionsResult = apiClient.getOpenPositions()

        if (positionsResult.isFailure) {
            val errorMsg = positionsResult.exceptionOrNull()?.message ?: "Unknown error"
            return@coroutineScope Pair(
                emptyList(),
                ActivityLog(
                    timestamp = timestamp,
                    message = "Failed to fetch CoinDCX positions: $errorMsg",
                    isSuccess = false,
                    isAlert = true
                )
            )
        }

        val positions = positionsResult.getOrNull() ?: emptyList()
        if (positions.isEmpty()) {
            return@coroutineScope Pair(
                emptyList(),
                ActivityLog(
                    timestamp = timestamp,
                    message = "No active positions found on CoinDCX (active_pos == 0).",
                    isSuccess = true
                )
            )
        }

        // Fetch prices in parallel
        val coindcxPricesDeferred = async { apiClient.fetchCoinDcxPrices() }
        val coindcxPrices = coindcxPricesDeferred.await()

        val plans = positions.map { position ->
            async {
                val symbol = position.normalizedSymbol
                // Priority 1: Binance price
                var livePrice = apiClient.fetchBinancePrice(symbol)
                // Priority 2: CoinDCX live ticker
                if (livePrice == null || livePrice <= 0.0) {
                    livePrice = coindcxPrices[symbol]
                }
                // Priority 3: Position mark price
                if (livePrice == null || livePrice <= 0.0) {
                    livePrice = position.currentMarkPrice
                }
                if (livePrice <= 0.0) {
                    livePrice = position.entryPrice
                }

                // ATR / ADX calculation if enabled (CoinDCX Futures candles primary, Binance fallback)
                var atr: Double? = null
                var adx: Double? = null
                if (config.useAtr) {
                    val pairString = position.pair ?: symbol
                    val candles = apiClient.fetchCoinDcxCandles(pairString, limit = 50)
                        ?: apiClient.fetchBinanceKlines(symbol, limit = 50)

                    if (candles != null) {
                        val atrAdx = TrailingSlEngine.calculateAtrAdx(
                            highs = candles.first,
                            lows = candles.second,
                            closes = candles.third,
                            period = 14
                        )
                        atr = atrAdx.first
                        adx = atrAdx.second
                    }
                }

                TrailingSlEngine.evaluateTrailingPlan(
                    position = position,
                    livePrice = livePrice,
                    config = config,
                    atr = atr,
                    adx = adx
                )
            }
        }.awaitAll()

        val activeCount = plans.size
        val updateCount = plans.count { it.isSlChangeRecommended }

        val log = ActivityLog(
            timestamp = timestamp,
            message = "Checked $activeCount open positions. $updateCount SL updates recommended.",
            isSuccess = true
        )

        Pair(plans, log)
    }

    /**
     * Applies proposed Stop Loss to CoinDCX for a specific plan.
     */
    suspend fun applyTrailingSl(plan: TrailingSlPlan): ActivityLog {
        val timestamp = timeFormat.format(Date())
        val pos = plan.position
        val proposedSl = plan.proposedSl

        val positionId = pos.actualPositionId
        if (positionId.isNullOrBlank()) {
            return ActivityLog(
                timestamp = timestamp,
                message = "Failed SL update for ${pos.normalizedSymbol}: Position ID is missing from CoinDCX position",
                isSuccess = false,
                isAlert = true
            )
        }

        val result = apiClient.updateStopLoss(
            positionId = positionId,
            stopPrice = proposedSl,
            takeProfitPrice = pos.currentTp
        )
        return if (result.isSuccess) {
            ActivityLog(
                timestamp = timestamp,
                message = "Applied SL to ${pos.normalizedSymbol} (${pos.positionSide}): $proposedSl [${plan.updateReason}]",
                isSuccess = true
            )
        } else {
            val err = result.exceptionOrNull()?.message ?: "API Error"
            ActivityLog(
                timestamp = timestamp,
                message = "Failed SL update for ${pos.normalizedSymbol}: $err",
                isSuccess = false,
                isAlert = true
            )
        }
    }

    /**
     * Executes trailing updates for ALL positions where an update is recommended.
     */
    suspend fun applyTrailingSlToAll(plans: List<TrailingSlPlan>): List<ActivityLog> {
        val eligible = plans.filter { it.isSlChangeRecommended }
        if (eligible.isEmpty()) {
            val timestamp = timeFormat.format(Date())
            return listOf(
                ActivityLog(
                    timestamp = timestamp,
                    message = "All positions already have optimal Stop Loss set.",
                    isSuccess = true
                )
            )
        }

        return eligible.map { plan ->
            applyTrailingSl(plan)
        }
    }
}
