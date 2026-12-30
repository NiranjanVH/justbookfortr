package com.example.data.scanner

import com.example.data.api.ApiClient
import kotlin.math.abs

sealed class ZecOrderAction {
    data class Skip(val reason: String) : ZecOrderAction()
    data class KeepExisting(val orderId: String, val price: Double) : ZecOrderAction()
    data object PlaceNew : ZecOrderAction()
    data class ReplaceExisting(val cancelOrderIds: List<String>, val reason: String) : ZecOrderAction()
    data class CancelStale(val cancelOrderIds: List<String>, val reason: String) : ZecOrderAction()
}

data class ZecExistingOrderRef(
    val id: String,
    val side: String,
    val price: Double,
    val status: String = ""
)

/**
 * Pure Kotlin port of the user's ZECUSDT 1m EMA100 backtest logic:
 * - EMA20, EMA50, EMA100, EMA200 (ewm span=period, adjust=False)
 * - Wilder ADX / +DI / -DI (period=14, alpha=1/14, adjust=False)
 * - RSI(14) computed strictly for display (NOT filtered, per user instruction)
 * - Active rules:
 *     1. EMA Stack: LONG if EMA20,EMA50 > EMA100,EMA200; SHORT if EMA20,EMA50 < EMA100,EMA200
 *     2. Target EMA Slope: LONG if EMA[p][t-1] > EMA[p][t-2]; SHORT if EMA[p][t-1] < EMA[p][t-2]
 *     3. ADX Filter: require ADX >= minAdx (default 20.0); otherwise cancel resting order
 *     4. Opposite DI Cap: no SHORT if +DI > maxOppositeDi (30); no LONG if -DI > maxOppositeDi (30)
 *     5. Resting limit side: SHORT when price < EMA[p] (sell limit at EMA[p]); LONG when price > EMA[p] (buy limit at EMA[p])
 *     6. Optional maxDistancePct (0.0 = disabled)
 * - Entry = EMA[targetEmaPeriod][t-1] (default 100, configurable e.g. 50), SL = 1.0%, TP = 0.5%
 */
object ZecEmaEngine {

    const val MIN_CANDLES_REQUIRED = 205

    fun calculateEmaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period.toDouble() + 1.0)
        val out = MutableList(values.size) { 0.0 }
        out[0] = values[0]
        for (i in 1 until values.size) {
            out[i] = alpha * values[i] + (1.0 - alpha) * out[i - 1]
        }
        return out
    }

    fun calculateRsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        val n = closes.size
        val out = MutableList(n) { Double.NaN }
        if (n < period + 1) return out

        val alpha = 1.0 / period.toDouble()
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1 until n) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            if (i == 1) {
                avgGain = gain
                avgLoss = loss
            } else {
                avgGain = alpha * gain + (1.0 - alpha) * avgGain
                avgLoss = alpha * loss + (1.0 - alpha) * avgLoss
            }
            if (i >= period) {
                out[i] = when {
                    avgGain == 0.0 && avgLoss == 0.0 -> 50.0
                    avgLoss == 0.0 -> 100.0
                    else -> {
                        val rs = avgGain / avgLoss
                        100.0 - (100.0 / (1.0 + rs))
                    }
                }
            }
        }
        return out
    }

    /**
     * Returns Triple(adxSeries, plusDiSeries, minusDiSeries) matching pandas ewm(alpha=1/period, adjust=False, min_periods=period).
     */
    fun calculateWilderDmiSeries(
        highs: List<Double>,
        lows: List<Double>,
        closes: List<Double>,
        period: Int = 14
    ): Triple<List<Double>, List<Double>, List<Double>> {
        val n = closes.size
        val adxOut = MutableList(n) { Double.NaN }
        val plusOut = MutableList(n) { Double.NaN }
        val minusOut = MutableList(n) { Double.NaN }
        if (n < period * 2) return Triple(adxOut, plusOut, minusOut)

        val alpha = 1.0 / period.toDouble()
        var atr = 0.0
        var smPlus = 0.0
        var smMinus = 0.0
        var dxCount = 0
        var adx = Double.NaN

        for (i in 1 until n) {
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            val plusDm = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            val minusDm = if (downMove > upMove && downMove > 0.0) downMove else 0.0
            val tr = maxOf(
                highs[i] - lows[i],
                abs(highs[i] - closes[i - 1]),
                abs(lows[i] - closes[i - 1])
            )

            if (i == 1) {
                atr = tr
                smPlus = plusDm
                smMinus = minusDm
            } else {
                atr = alpha * tr + (1.0 - alpha) * atr
                smPlus = alpha * plusDm + (1.0 - alpha) * smPlus
                smMinus = alpha * minusDm + (1.0 - alpha) * smMinus
            }

            if (i >= period && atr > 0.0) {
                val pDi = 100.0 * smPlus / atr
                val mDi = 100.0 * smMinus / atr
                plusOut[i] = pDi
                minusOut[i] = mDi

                val sum = pDi + mDi
                if (sum > 0.0) {
                    val dx = 100.0 * abs(pDi - mDi) / sum
                    dxCount++
                    adx = if (adx.isNaN()) dx else alpha * dx + (1.0 - alpha) * adx
                    if (dxCount >= period) {
                        adxOut[i] = adx
                    }
                }
            }
        }
        return Triple(adxOut, plusOut, minusOut)
    }

    fun evaluateLatestClosedCandle(
        candles: List<KlineCandle>,
        config: ZecStrategyConfig,
        priceIncrement: Double = 0.01,
        nowEpochMs: Long = System.currentTimeMillis(),
        evaluatedAtIst: String = "",
        dropFormingCandle: Boolean = true
    ): ZecEmaEvaluation {
        val closed = if (dropFormingCandle) {
            DmiScannerEngine.selectClosedCandles(candles, dropFormingCandle = true, nowEpochMs = nowEpochMs)
        } else {
            candles.sortedBy { it.openTime }
        }
        val targetPeriod = config.targetEmaPeriod.coerceIn(2, 500)
        val minRequired = maxOf(MIN_CANDLES_REQUIRED, targetPeriod + 5)
        if (closed.size < minRequired) {
            return ZecEmaEvaluation(
                hasSignal = false,
                reason = "Insufficient 1m candles (${closed.size}/$minRequired)",
                targetEmaPeriod = targetPeriod,
                evaluatedAtIst = evaluatedAtIst
            )
        }

        val closes = closed.map { it.close }
        val highs = closed.map { it.high }
        val lows = closed.map { it.low }

        val ema20s = calculateEmaSeries(closes, 20)
        val ema50s = calculateEmaSeries(closes, 50)
        val ema100s = calculateEmaSeries(closes, 100)
        val ema200s = calculateEmaSeries(closes, 200)
        val targetEmas = when (targetPeriod) {
            20 -> ema20s
            50 -> ema50s
            100 -> ema100s
            200 -> ema200s
            else -> calculateEmaSeries(closes, targetPeriod)
        }
        val rsiSeries = calculateRsiSeries(closes, 14)
        val (adxSeries, plusSeries, minusSeries) = calculateWilderDmiSeries(highs, lows, closes, 14)

        val idx = closed.lastIndex
        val prevIdx = idx - 1
        val candle = closed[idx]
        val close = candle.close
        val e20 = ema20s[idx]
        val e50 = ema50s[idx]
        val e100 = ema100s[idx]
        val e100Prev = ema100s[prevIdx]
        val e200 = ema200s[idx]
        val targetEma = targetEmas[idx]
        val targetEmaPrev = targetEmas[prevIdx]
        val emaLabel = "EMA$targetPeriod"
        val adx = adxSeries[idx].takeIf { it.isFinite() } ?: Double.NaN
        val plusDi = plusSeries[idx].takeIf { it.isFinite() } ?: Double.NaN
        val minusDi = minusSeries[idx].takeIf { it.isFinite() } ?: Double.NaN
        val rsi = rsiSeries[idx].takeIf { it.isFinite() } ?: 0.0

        val step = if (priceIncrement > 0.0) priceIncrement else 0.01
        val alignedEntry = ApiClient.roundNearestToStep(targetEma, step)
        val distPct = if (alignedEntry > 0.0) abs(close - alignedEntry) / alignedEntry * 100.0 else 0.0
        val candleTimeIst = DmiScannerEngine.formatCandleTimeIst(candle.openTime, candle.closeTime)

        fun buildEval(
            hasSignal: Boolean,
            isBullish: Boolean,
            direction: String,
            reason: String,
            sl: Double = 0.0,
            tp: Double = 0.0
        ) = ZecEmaEvaluation(
            hasSignal = hasSignal,
            isBullish = isBullish,
            direction = direction,
            reason = reason,
            closePrice = close,
            ema20 = e20,
            ema50 = e50,
            ema100 = e100,
            ema100Prev = e100Prev,
            ema200 = e200,
            targetEmaPeriod = targetPeriod,
            targetEma = targetEma,
            targetEmaPrev = targetEmaPrev,
            adx = if (adx.isFinite()) adx else 0.0,
            plusDi = if (plusDi.isFinite()) plusDi else 0.0,
            minusDi = if (minusDi.isFinite()) minusDi else 0.0,
            rsi1m = rsi,
            distancePct = distPct,
            entryPrice = alignedEntry,
            slPrice = sl,
            tpPrice = tp,
            candleOpenTime = candle.openTime,
            candleTimeIst = candleTimeIst,
            evaluatedAtIst = evaluatedAtIst
        )

        // 1. EMA Stack Direction (matches get_market_direction in backtest code)
        val bullishStack = e20 > e100 && e20 > e200 && e50 > e100 && e50 > e200
        val bearishStack = e20 < e100 && e20 < e200 && e50 < e100 && e50 < e200
        if (!bullishStack && !bearishStack) {
            return buildEval(false, false, "NONE", "EMA stack mixed (waiting for alignment)")
        }

        val isBullish = bullishStack
        val direction = if (isBullish) "LONG" else "SHORT"
        val rawSl = if (isBullish) alignedEntry * (1.0 - config.slPercent / 100.0) else alignedEntry * (1.0 + config.slPercent / 100.0)
        val rawTp = if (isBullish) alignedEntry * (1.0 + config.tpPercent / 100.0) else alignedEntry * (1.0 - config.tpPercent / 100.0)
        val sl = ApiClient.roundNearestToStep(rawSl, step)
        val tp = ApiClient.roundNearestToStep(rawTp, step)

        // 2. Target EMA Slope Filter (uses configured EMA period)
        if (config.useEmaSlopeFilter) {
            val slopeOk = if (isBullish) targetEma > targetEmaPrev else targetEma < targetEmaPrev
            if (!slopeOk) {
                val slopeText = if (isBullish) "$emaLabel not rising" else "$emaLabel not falling"
                return buildEval(false, isBullish, direction, "Blocked: $slopeText", sl, tp)
            }
        }

        // 3. ADX Minimum Filter (default ADX >= 20; if below, signal=false cancels any resting order)
        if (config.useAdxFilter) {
            if (!adx.isFinite()) {
                return buildEval(false, isBullish, direction, "Blocked: ADX warming up", sl, tp)
            }
            if (adx < config.minAdx) {
                return buildEval(
                    false,
                    isBullish,
                    direction,
                    "Blocked: ADX ${String.format(java.util.Locale.US, "%.1f", adx)} < ${String.format(java.util.Locale.US, "%.1f", config.minAdx)}",
                    sl,
                    tp
                )
            }
        }

        // 4. Opposite DI Filter (no SHORT if +DI > maxOppositeDi; no LONG if -DI > maxOppositeDi)
        if (config.useOppositeDiFilter) {
            if (!plusDi.isFinite() || !minusDi.isFinite() || !adx.isFinite()) {
                return buildEval(false, isBullish, direction, "Blocked: DMI warming up", sl, tp)
            }
            if (!isBullish && plusDi > config.maxOppositeDi) {
                return buildEval(
                    false,
                    false,
                    direction,
                    "Blocked: +DI ${String.format(java.util.Locale.US, "%.1f", plusDi)} > ${config.maxOppositeDi}",
                    sl,
                    tp
                )
            }
            if (isBullish && minusDi > config.maxOppositeDi) {
                return buildEval(
                    false,
                    true,
                    direction,
                    "Blocked: -DI ${String.format(java.util.Locale.US, "%.1f", minusDi)} > ${config.maxOppositeDi}",
                    sl,
                    tp
                )
            }
        }

        // 5. Resting limit order side check:
        //    SHORT -> price must be BELOW target EMA (sell limit sits above price waiting for bounce to EMA)
        //    LONG  -> price must be ABOVE target EMA (buy limit sits below price waiting for pullback to EMA)
        val isRestingSide = if (isBullish) close > alignedEntry else close < alignedEntry
        if (!isRestingSide) {
            val needText = if (isBullish) "above" else "below"
            return buildEval(
                false,
                isBullish,
                direction,
                "Waiting: price must be $needText $emaLabel (${String.format(java.util.Locale.US, "%.2f", alignedEntry)})",
                sl,
                tp
            )
        }

        // 6. Optional max distance from target EMA
        if (config.maxDistancePct > 0.0 && distPct > config.maxDistancePct) {
            return buildEval(
                false,
                isBullish,
                direction,
                "Waiting: gap ${String.format(java.util.Locale.US, "%.2f%%", distPct)} > max ${String.format(java.util.Locale.US, "%.2f%%", config.maxDistancePct)}",
                sl,
                tp
            )
        }

        val readyMsg = if (isBullish) {
            "LONG limit ready @ $alignedEntry (price above $emaLabel)"
        } else {
            "SHORT limit ready @ $alignedEntry (price below $emaLabel)"
        }
        return buildEval(true, isBullish, direction, readyMsg, sl, tp)
    }

    /**
     * Decides what to do with resting B-ZEC_USDT open orders on each new closed 1m candle.
     */
    fun decideOrderAction(
        eval: ZecEmaEvaluation,
        hasOpenPosition: Boolean,
        existingOrders: List<ZecExistingOrderRef>,
        priceIncrement: Double = 0.01
    ): ZecOrderAction {
        if (hasOpenPosition) {
            return ZecOrderAction.Skip("Active ZEC position open — holding")
        }
        val cancellable = existingOrders.filter { it.id.isNotBlank() }
        val hasPartial = existingOrders.any { it.status.equals("partially_filled", ignoreCase = true) }
        if (hasPartial) {
            return ZecOrderAction.Skip("Existing ZEC order partially filled")
        }

        if (!eval.hasSignal) {
            return if (cancellable.isNotEmpty()) {
                ZecOrderAction.CancelStale(cancellable.map { it.id }, "Signal cleared: ${eval.reason}")
            } else {
                ZecOrderAction.Skip(eval.reason)
            }
        }

        val targetSide = if (eval.isBullish) "buy" else "sell"
        val targetPrice = eval.entryPrice
        val tol = (if (priceIncrement > 0.0) priceIncrement else 0.01) * 0.5

        if (cancellable.isEmpty()) {
            return ZecOrderAction.PlaceNew
        }

        if (cancellable.size == 1) {
            val only = cancellable.first()
            val sameSide = only.side.equals(targetSide, ignoreCase = true)
            val samePrice = abs(only.price - targetPrice) <= tol
            if (sameSide && samePrice) {
                return ZecOrderAction.KeepExisting(only.id, only.price)
            }
        }

        val oldPrice = cancellable.first().price
        val oldSide = cancellable.first().side.uppercase()
        return ZecOrderAction.ReplaceExisting(
            cancelOrderIds = cancellable.map { it.id },
            reason = "Updating $oldSide @ $oldPrice -> ${targetSide.uppercase()} @ $targetPrice"
        )
    }
}
