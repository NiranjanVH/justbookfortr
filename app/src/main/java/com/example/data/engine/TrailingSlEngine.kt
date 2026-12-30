package com.example.data.engine

import com.example.data.model.CoinDcxPosition
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingSlPlan
import com.example.data.model.TrailingStatus
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import java.util.Locale

object TrailingSlEngine {

    /**
     * Normalizes a coin/pair string to its uppercase base symbol (e.g. "B-BTC_USDT", "BTCUSDT", "btc" -> "BTC").
     */
    fun normalizeBaseSymbol(raw: String): String {
        val trimmed = raw.trim().uppercase(Locale.US)
        if (trimmed.isEmpty()) return ""
        val afterDash = if (trimmed.contains("-")) trimmed.substringAfter("-") else trimmed
        val noUnderscore = afterDash.replace("_", "").replace("-", "").replace("/", "")
        return when {
            noUnderscore.endsWith("USDT") && noUnderscore.length > 4 -> noUnderscore.removeSuffix("USDT")
            noUnderscore.endsWith("INR") && noUnderscore.length > 3 -> noUnderscore.removeSuffix("INR")
            else -> noUnderscore
        }
    }

    /**
     * Parses a user-entered comma/space/newline-separated excluded symbol list into clean unique entries.
     */
    fun parseExcludedSymbols(raw: String): List<String> {
        return raw.split(',', ';', '\n', ' ')
            .map { normalizeBaseSymbol(it) }
            .filter { it.isNotBlank() }
            .distinct()
    }

    /**
     * Returns true if the given position symbol/pair matches any symbol in the excluded list.
     */
    fun isSymbolExcluded(
        positionSymbol: String,
        positionPair: String?,
        excludedSymbols: List<String>
    ): Boolean {
        if (excludedSymbols.isEmpty()) return false
        val excludedNorm = excludedSymbols.map { normalizeBaseSymbol(it) }.filter { it.isNotBlank() }.toSet()
        if (excludedNorm.isEmpty()) return false
        val posSymNorm = normalizeBaseSymbol(positionSymbol)
        val posPairNorm = normalizeBaseSymbol(positionPair.orEmpty())
        return (posSymNorm.isNotBlank() && posSymNorm in excludedNorm) ||
            (posPairNorm.isNotBlank() && posPairNorm in excludedNorm)
    }

    /**
     * Calculates the return on investment (ROI %) based on position side and leverage.
     */
    fun calculateRoi(
        entryPrice: Double,
        currentPrice: Double,
        side: String,
        leverage: Double
    ): Double {
        if (entryPrice <= 0.0) return 0.0
        val rawPct = if (side.equals("LONG", ignoreCase = true)) {
            ((currentPrice - entryPrice) / entryPrice) * 100.0
        } else {
            ((entryPrice - currentPrice) / entryPrice) * 100.0
        }
        return rawPct * leverage
    }

    /**
     * Calculates the price needed to reach a specific target ROI %.
     */
    fun priceForTargetRoi(
        entryPrice: Double,
        side: String,
        leverage: Double,
        targetRoi: Double
    ): Double {
        val lev = if (leverage <= 0.0) 1.0 else leverage
        val priceChangePct = (targetRoi / lev) / 100.0
        return if (side.equals("LONG", ignoreCase = true)) {
            entryPrice * (1.0 + priceChangePct)
        } else {
            entryPrice * (1.0 - priceChangePct)
        }
    }

    /**
     * Formats and adjusts the SL price for CoinDCX step precision to avoid "divisible by" errors.
     */
    fun formatSlForCoinDcx(price: Double, side: String): Double {
        val step = when {
            price >= 10000.0 -> 0.1
            price >= 100.0 -> 0.01
            price >= 1.0 -> 0.001
            price >= 0.1 -> 0.0001
            else -> 0.00001
        }

        val factor = 1.0 / step
        val isShort = side.equals("SHORT", ignoreCase = true)

        // For short, ceil to slightly safer higher price only? Keep floor to lock profit closer,
        // while evaluateTrailingPlan ensures it stays strictly above livePrice for SHORT.
        val adjusted = if (isShort) {
            floor(price * factor) / factor
        } else {
            ceil(price * factor) / factor
        }

        // Determine decimal places for clean floating point representation
        val decimals = when {
            step == 0.1 -> 1
            step == 0.01 -> 2
            step == 0.001 -> 3
            step == 0.0001 -> 4
            else -> 5
        }
        val p = 10.0.pow(decimals)
        return round(adjusted * p) / p
    }

    /**
     * Calculates ATR and ADX from OHLC kline arrays (limit 100 1m klines).
     */
    fun calculateAtrAdx(
        highs: List<Double>,
        lows: List<Double>,
        closes: List<Double>,
        period: Int = 14
    ): Pair<Double?, Double?> {
        if (closes.size < period + 2) return Pair(null, null)

        val trs = mutableListOf<Double>()
        val plusDm = mutableListOf<Double>()
        val minusDm = mutableListOf<Double>()

        for (i in 1 until highs.size) {
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]

            val plus = if (upMove > downMove && upMove > 0) upMove else 0.0
            val minus = if (downMove > upMove && downMove > 0) downMove else 0.0

            val tr = maxOf(
                highs[i] - lows[i],
                abs(highs[i] - closes[i - 1]),
                abs(lows[i] - closes[i - 1])
            )
            trs.add(tr)
            plusDm.add(plus)
            minusDm.add(minus)
        }

        if (trs.size < period) return Pair(null, null)

        val atr = trs.takeLast(period).average()
        if (atr == 0.0) return Pair(0.0, 0.0)

        val plusDi = (plusDm.takeLast(period).average() / atr) * 100.0
        val minusDi = (minusDm.takeLast(period).average() / atr) * 100.0
        val denom = plusDi + minusDi
        val adx = if (denom != 0.0) (abs(plusDi - minusDi) / denom) * 100.0 else 0.0

        return Pair(atr, adx)
    }

    /**
     * Evaluates an open position and calculates the next Trailing Stop Loss Plan
     * adhering strictly to the user's RSL USDT Python logic.
     */
    fun evaluateTrailingPlan(
        position: CoinDcxPosition,
        livePrice: Double,
        config: TrailingConfig = TrailingConfig(),
        atr: Double? = null,
        adx: Double? = null
    ): TrailingSlPlan {
        val entryPrice = position.entryPrice
        val side = position.positionSide
        val leverage = position.leverageValue
        val existingSl = position.currentSl

        val roi = calculateRoi(entryPrice, livePrice, side, leverage)

        // 1. Base SL check (-5% ROI by default)
        val baseSlPrice = priceForTargetRoi(entryPrice, side, leverage, config.baseSlRoi)
        var candidateSl = existingSl ?: baseSlPrice
        var updateReason = "Base SL (${config.baseSlRoi}%)"
        var status = TrailingStatus.BASE_SL_PROTECTION

        // 2. Trailing Activation: when ROI >= 1.0%
        val isActivated = roi >= config.activationRoi
        if (isActivated) {
            status = TrailingStatus.ROI_ACTIVATED
        }

        // 3. Tiered ROI Targets
        var targetReservedRoi: Double? = null
        when {
            roi >= 40.0 -> targetReservedRoi = roi * 0.80
            roi >= 30.0 -> targetReservedRoi = 25.0
            roi >= 20.0 -> targetReservedRoi = 15.0
            roi >= 10.0 -> targetReservedRoi = 10.0
            roi >= 5.0 -> targetReservedRoi = config.feeProtectionRoi
        }

        val reservedSl = targetReservedRoi?.let { target ->
            priceForTargetRoi(entryPrice, side, leverage, target)
        }

        // 4. ATR Trailing calculation
        var atrSl: Double? = null
        if (isActivated && config.useAtr && atr != null && atr > 0) {
            val mult = when {
                adx != null && adx >= 20.0 && roi >= 50.0 -> 0.5
                adx != null && adx >= 20.0 && roi >= 14.0 -> 1.0
                else -> 2.0
            }
            atrSl = if (side.equals("LONG", ignoreCase = true)) {
                livePrice - (atr * mult)
            } else {
                livePrice + (atr * mult)
            }
        }

        // 5. Select Best Candidate SL
        val validSls = listOfNotNull(reservedSl, atrSl)

        if (validSls.isNotEmpty()) {
            if (side.equals("LONG", ignoreCase = true)) {
                val bestSl = validSls.maxOrNull() ?: candidateSl
                // For LONG: only trail UPWARDS to lock higher profits
                if (existingSl == null || existingSl <= 0 || bestSl > existingSl) {
                    candidateSl = bestSl
                    if (bestSl == reservedSl) {
                        updateReason = "Tiered Lock (+${String.format(Locale.US, "%.1f", targetReservedRoi)}%)"
                        status = TrailingStatus.TIERED_LOCKED
                    } else {
                        updateReason = "ATR Volatility Trail"
                        status = TrailingStatus.ATR_VOLATILITY
                    }
                }
            } else {
                // For SHORT: only trail DOWNWARDS to lock higher profits
                val bestSl = validSls.minOrNull() ?: candidateSl
                if (existingSl == null || existingSl <= 0 || bestSl < existingSl) {
                    candidateSl = bestSl
                    if (bestSl == reservedSl) {
                        updateReason = "Tiered Lock (+${String.format(Locale.US, "%.1f", targetReservedRoi)}%)"
                        status = TrailingStatus.TIERED_LOCKED
                    } else {
                        updateReason = "ATR Volatility Trail"
                        status = TrailingStatus.ATR_VOLATILITY
                    }
                }
            }
        } else if (existingSl == null || existingSl <= 0) {
            candidateSl = baseSlPrice
            updateReason = "Base SL (${config.baseSlRoi}% Initial)"
            status = TrailingStatus.BASE_SL_PROTECTION
        }

        val formattedProposedSl = formatSlForCoinDcx(candidateSl, side)

        // CoinDCX create_tpsl rejects stop_market orders on the wrong side of the current price:
        // LONG SL must be strictly below livePrice; SHORT SL must be strictly above livePrice.
        val isValidTriggerSide = if (livePrice > 0.0) {
            if (side.equals("LONG", ignoreCase = true)) {
                formattedProposedSl < livePrice
            } else {
                formattedProposedSl > livePrice
            }
        } else {
            false
        }

        // Check if an SL change is recommended
        val isSlChangeRecommended = if (!isValidTriggerSide) {
            false
        } else if (existingSl == null || existingSl <= 0) {
            true
        } else {
            if (side.equals("LONG", ignoreCase = true)) {
                formattedProposedSl > existingSl + 1e-6
            } else {
                formattedProposedSl < existingSl - 1e-6
            }
        }

        return TrailingSlPlan(
            position = position,
            livePrice = livePrice,
            currentRoi = roi,
            currentSl = existingSl,
            proposedSl = formattedProposedSl,
            updateReason = updateReason,
            isSlChangeRecommended = isSlChangeRecommended,
            status = status,
            atr = atr,
            adx = adx
        )
    }
}
