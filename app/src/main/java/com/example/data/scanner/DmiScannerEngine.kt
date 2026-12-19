package com.example.data.scanner

import kotlin.math.abs
import kotlin.math.max

object DmiScannerEngine {

    /**
     * Wilder's smoothing technical moving average (RMA) matching Python's pandas implementation.
     */
    fun wilderRma(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { Double.NaN }
        if (values.size < period) return result

        var sum = 0.0
        var count = 0
        for (i in 0 until period) {
            val v = values[i]
            if (!v.isNaN()) {
                sum += v
                count++
            }
        }
        if (count == 0) return result
        var rmaValue = sum / count
        result[period - 1] = rmaValue

        for (i in period until values.size) {
            val v = if (values[i].isNaN()) 0.0 else values[i]
            rmaValue = (rmaValue * (period - 1) + v) / period
            result[i] = rmaValue
        }

        return result
    }

    /**
     * Relative Strength Index (RSI) using Wilder's RMA.
     */
    fun calcRsi(closes: List<Double>, period: Int = 14): Double {
        if (closes.size < period + 1) return 50.0

        val gains = mutableListOf<Double>()
        val losses = mutableListOf<Double>()

        gains.add(0.0)
        losses.add(0.0)

        for (i in 1 until closes.size) {
            val delta = closes[i] - closes[i - 1]
            if (delta > 0) {
                gains.add(delta)
                losses.add(0.0)
            } else {
                gains.add(0.0)
                losses.add(-delta)
            }
        }

        val avgGainSeries = wilderRma(gains, period)
        val avgLossSeries = wilderRma(losses, period)

        val lastGain = avgGainSeries.lastOrNull() ?: Double.NaN
        val lastLoss = avgLossSeries.lastOrNull() ?: Double.NaN

        if (lastGain.isNaN() || lastLoss.isNaN()) return 50.0

        if (lastLoss == 0.0) {
            return if (lastGain > 0.0) 100.0 else 50.0
        }

        val rs = lastGain / lastLoss
        val rsi = 100.0 - (100.0 / (1.0 + rs))

        return if (rsi.isNaN()) 50.0 else rsi.coerceIn(0.0, 100.0)
    }

    /**
     * Exponential Moving Average (EMA) on chronological closing prices (oldest to newest).
     * Used for Limit Entry calculation (e.g. EMA 20 on 1d).
     */
    fun calcEma(closes: List<Double>, period: Int = 20): Double {
        if (closes.isEmpty()) return 0.0
        val p = period.coerceAtLeast(1)
        if (closes.size < p) {
            return closes.average()
        }

        val k = 2.0 / (p + 1.0)
        var ema = closes.take(p).average()
        for (i in p until closes.size) {
            ema = (closes[i] - ema) * k + ema
        }
        return ema
    }

    /**
     * Calculates Directional Movement Index (+DI, -DI, DX, ADX, ATR).
     */
    fun calculateDmi(
        highs: List<Double>,
        lows: List<Double>,
        closes: List<Double>,
        period: Int = 14,
        adxPeriod: Int = 14
    ): DmiResult {
        val size = highs.size
        val plusDm = MutableList(size) { 0.0 }
        val minusDm = MutableList(size) { 0.0 }
        val trList = MutableList(size) { 0.0 }

        if (size > 0) {
            trList[0] = highs[0] - lows[0]
        }

        for (i in 1 until size) {
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]

            if (upMove > downMove && upMove > 0) {
                plusDm[i] = upMove
            }
            if (downMove > upMove && downMove > 0) {
                minusDm[i] = downMove
            }

            val tr1 = highs[i] - lows[i]
            val tr2 = abs(highs[i] - closes[i - 1])
            val tr3 = abs(lows[i] - closes[i - 1])
            trList[i] = max(tr1, max(tr2, tr3))
        }

        val atr = wilderRma(trList, period)
        val smoothedPlusDm = wilderRma(plusDm, period)
        val smoothedMinusDm = wilderRma(minusDm, period)

        val plusDi = MutableList(size) { Double.NaN }
        val minusDi = MutableList(size) { Double.NaN }
        val dxList = MutableList(size) { 0.0 }

        for (i in 0 until size) {
            val currentAtr = atr[i]
            if (!currentAtr.isNaN() && currentAtr > 0) {
                val pDi = 100.0 * (smoothedPlusDm[i] / currentAtr)
                val mDi = 100.0 * (smoothedMinusDm[i] / currentAtr)
                plusDi[i] = pDi
                minusDi[i] = mDi

                val diSum = pDi + mDi
                val diDiff = abs(pDi - mDi)
                dxList[i] = if (diSum > 0) (100.0 * (diDiff / diSum)) else 0.0
            }
        }

        val adx = wilderRma(dxList, adxPeriod)

        return DmiResult(
            plusDi = plusDi,
            minusDi = minusDi,
            dx = dxList,
            adx = adx,
            atr = atr
        )
    }

    /**
     * Checks DMI Crossover & Trend Strength conditions matching the Python script.
     * Supports fully adjustable `extra_adx` acceleration condition:
     * ((curr_adx - prev_adx) > delta1 and (prev_adx - prev_prev_adx) > delta2)
     */
    fun evaluateDmiSignal(
        candles: List<KlineCandle>,
        period: Int = 14,
        adxPeriod: Int = 14,
        adxMin: Double = 20.0,
        extraAdxEnabled: Boolean = true,
        extraAdxDelta1: Double = 1.5,
        extraAdxDelta2: Double = 1.5,
        extraAdxRequireBothCandles: Boolean = true,
        extraAdxAsStrictFilter: Boolean = false
    ): DmiEvaluationResult {
        val minimumRequired = period + adxPeriod + 10
        if (candles.size < minimumRequired) {
            return DmiEvaluationResult("NONE", 0.0, 0.0, 0.0, 50.0, 0.0)
        }

        val highs = candles.map { it.high }
        val lows = candles.map { it.low }
        val closes = candles.map { it.close }

        val dmi = calculateDmi(highs, lows, closes, period, adxPeriod)
        val rsiVal = calcRsi(closes, 14)

        val currIdx = candles.size - 2
        val prevIdx = candles.size - 3
        val prevPrevIdx = candles.size - 4

        if (currIdx < 0 || prevIdx < 0 || prevPrevIdx < 0) {
            return DmiEvaluationResult("NONE", 0.0, 0.0, 0.0, rsiVal, 0.0)
        }

        val currPlus = dmi.plusDi.getOrNull(currIdx) ?: Double.NaN
        val currMinus = dmi.minusDi.getOrNull(currIdx) ?: Double.NaN
        val currAdx = dmi.adx.getOrNull(currIdx) ?: Double.NaN

        val prevPlus = dmi.plusDi.getOrNull(prevIdx) ?: Double.NaN
        val prevMinus = dmi.minusDi.getOrNull(prevIdx) ?: Double.NaN
        val prevAdx = dmi.adx.getOrNull(prevIdx) ?: Double.NaN

        val prevPrevPlus = dmi.plusDi.getOrNull(prevPrevIdx) ?: Double.NaN
        val prevPrevMinus = dmi.minusDi.getOrNull(prevPrevIdx) ?: Double.NaN
        val prevPrevAdx = dmi.adx.getOrNull(prevPrevIdx) ?: Double.NaN

        val values = listOf(
            currPlus, currMinus, currAdx,
            prevPlus, prevMinus, prevAdx,
            prevPrevPlus, prevPrevMinus, prevPrevAdx
        )

        if (values.any { it.isNaN() }) {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }

        // ADX Trend Filter (General rising trend above min ADX)
        if (!(currAdx > adxMin && currAdx > prevAdx && prevAdx > prevPrevAdx)) {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }

        val delta1 = currAdx - prevAdx
        val delta2 = prevAdx - prevPrevAdx

        // Adjustable extra_adx acceleration condition:
        val extraAdxCondition = if (!extraAdxEnabled) {
            false
        } else if (extraAdxRequireBothCandles) {
            (delta1 > extraAdxDelta1) && (delta2 > extraAdxDelta2)
        } else {
            delta1 > extraAdxDelta1
        }

        // If extra ADX is configured as a strict filter and not satisfied, reject signal
        if (extraAdxEnabled && extraAdxAsStrictFilter && !extraAdxCondition) {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }

        // Primary Crossover Rules
        val bullish = (prevPrevPlus <= prevPrevMinus && prevPlus > prevMinus && currPlus > prevPlus)
        val bearish = (prevPrevPlus >= prevPrevMinus && prevPlus < prevMinus && currMinus > prevMinus)

        // Fallback Momentum Expansion Rules
        val bullishFallback = (
            prevPrevPlus > prevPrevMinus &&
            prevPlus > prevPrevPlus &&
            prevPlus < currPlus &&
            prevPlus > prevMinus &&
            currPlus > currMinus &&
            prevPrevAdx < prevAdx &&
            prevAdx < currAdx &&
            currAdx > adxMin
        )

        val bearishFallback = (
            prevPrevMinus > prevPrevPlus &&
            prevMinus > prevPrevMinus &&
            prevMinus < currMinus &&
            prevMinus > prevPlus &&
            currMinus > currPlus &&
            prevPrevAdx < prevAdx &&
            prevAdx < currAdx &&
            currAdx > adxMin
        )

        var status = when {
            bullish || bullishFallback -> if (extraAdxCondition) "BULL$" else "BULLISH"
            bearish || bearishFallback -> if (extraAdxCondition) "BEAR$" else "BEARISH"
            else -> "NONE"
        }

        // RSI Exhaustion Filter
        if ((status == "BULLISH" || status == "BULL$") && rsiVal > 85.0) {
            status = "NONE"
        } else if ((status == "BEARISH" || status == "BEAR$") && rsiVal < 20.0) {
            status = "NONE"
        }

        if (status == "NONE") {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }

        // Stop Loss calculation:
        // Bullish: Lowest low of previous 2 completed candles (index -3 and -2)
        // Bearish: Highest high of previous 2 completed candles (index -3 and -2)
        val candle1 = candles[candles.size - 3]
        val candle2 = candles[candles.size - 2]

        val slVal = if (status == "BULLISH" || status == "BULL$") {
            kotlin.math.min(candle1.low, candle2.low)
        } else {
            kotlin.math.max(candle1.high, candle2.high)
        }

        return DmiEvaluationResult(
            status = status,
            adx = currAdx,
            plusDi = currPlus,
            minusDi = currMinus,
            rsi = rsiVal,
            sl = slVal,
            extraAdxMatched = extraAdxCondition,
            delta1 = delta1,
            delta2 = delta2
        )
    }
}

data class DmiEvaluationResult(
    val status: String,
    val adx: Double,
    val plusDi: Double,
    val minusDi: Double,
    val rsi: Double,
    val sl: Double,
    val extraAdxMatched: Boolean = false,
    val delta1: Double = 0.0,
    val delta2: Double = 0.0
)
