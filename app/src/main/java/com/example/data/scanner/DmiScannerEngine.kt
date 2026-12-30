package com.example.data.scanner

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max

/**
 * Signal Engine updated to match v2.py signaling formulas ONLY
 * (backtesting, TSL swings, and LTF trail from v2.py are intentionally excluded).
 *
 * All previous DMI/RSI/ADX/crossover logic is preserved below as a TEMPORARY COMMENT.
 */
object DmiScannerEngine {

    // =========================================================================
    // V2.PY SIGNALING CONSTANTS
    // =========================================================================
    const val V2_INTERVAL = "15m"
    const val V2_DI_LEN = 13
    const val V2_ADX_LEN = 8
    const val V2_ADX_MIN = 20.0
    const val V2_ADX_CROSS_MIN = 19.5
    const val V2_ADX_CROSS_OR_MIN = 18.0
    const val V2_CROSS_DI_OR_DIFF = 7.0
    const val V2_CROSS_DI_MIN_C0 = 25.0
    const val V2_KISS_DI_MIN_C0 = 33.0

    const val V2_USE_PERCENT_ATR = true
    const val V2_ATR_PCT_MIN = 0.50
    const val V2_ATR_DIFF_PCT_MIN = 0.08
    const val V2_ATR_MIN = 300.0
    const val V2_ATR_DIFF_MIN = 50.0

    const val V2_DI_APPROX = 25.0
    const val V2_DI_APPROX_TOL = 4.0
    const val V2_KISS_MIN_SPREAD = 0.0
    const val V2_KISS_MAX_SPREAD = 5.0
    const val V2_SWING_LOOKBACK = 3
    val V2_EMA_SPANS = listOf(20, 50, 100)
    const val V2_VWAP_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L // 7 days rolling

    // =========================================================================
    // PANDAS-PARITY EWM HELPERS
    // =========================================================================

    /**
     * Exact equivalent of pandas Series.ewm(alpha = alpha, adjust = False).mean().
     * Initializes at the first non-NaN value and propagates state cleanly across NaNs.
     */
    fun ewmAlpha(values: List<Double>, alpha: Double): List<Double> {
        val out = MutableList(values.size) { Double.NaN }
        if (values.isEmpty() || alpha <= 0.0 || alpha > 1.0) return out

        var state = Double.NaN
        for (i in values.indices) {
            val v = values[i]
            if (v.isNaN() || v.isInfinite()) {
                out[i] = state
            } else if (state.isNaN()) {
                state = v
                out[i] = state
            } else {
                state = alpha * v + (1.0 - alpha) * state
                out[i] = state
            }
        }
        return out
    }

    /**
     * Exact equivalent of pandas Series.ewm(span = span, adjust = False).mean().
     */
    fun ewmSpan(values: List<Double>, span: Int): List<Double> {
        val s = span.coerceAtLeast(1)
        val alpha = 2.0 / (s + 1.0)
        return ewmAlpha(values, alpha)
    }

    /**
     * Kept as a utility helper for legacy call sites / tests using standard EMA.
     */
    fun calcEma(closes: List<Double>, period: Int = 20): Double {
        if (closes.isEmpty()) return 0.0
        val p = period.coerceAtLeast(1)
        if (closes.size < p) return closes.average()
        val k = 2.0 / (p + 1.0)
        var ema = closes.take(p).average()
        for (i in p until closes.size) {
            ema = (closes[i] - ema) * k + ema
        }
        return ema
    }

    /**
     * Rolling 1-week (7-day) VWAP using typical price (H+L+C)/3 and two-pointer windowing.
     * Direct port of v2.py compute_rolling_vwap.
     */
    fun computeRollingVwap(
        candles: List<KlineCandle>,
        windowMs: Long = V2_VWAP_WINDOW_MS
    ): List<Double> {
        val n = candles.size
        val out = MutableList(n) { Double.NaN }
        if (n == 0) return out

        var left = 0
        var sumPv = 0.0
        var sumVol = 0.0

        for (right in 0 until n) {
            val c = candles[right]
            val tp = (c.high + c.low + c.close) / 3.0
            val vol = if (c.volume.isFinite() && c.volume > 0.0) c.volume else 0.0
            sumPv += tp * vol
            sumVol += vol

            val cutoff = c.openTime - windowMs
            while (left <= right && candles[left].openTime < cutoff) {
                val l = candles[left]
                val lTp = (l.high + l.low + l.close) / 3.0
                val lVol = if (l.volume.isFinite() && l.volume > 0.0) l.volume else 0.0
                sumPv -= lTp * lVol
                sumVol -= lVol
                left++
            }
            if (sumVol > 0.0) {
                out[right] = sumPv / sumVol
            }
        }
        return out
    }

    /**
     * Computes all v2.py indicators (ATR, +DI, -DI, ADX, EMA20/50/100, VWAP_1W) on candles.
     * Direct port of v2.py compute_indicators.
     */
    fun computeV2Indicators(
        candles: List<KlineCandle>,
        diLen: Int = V2_DI_LEN,
        adxLen: Int = V2_ADX_LEN,
        vwapWindowMs: Long = V2_VWAP_WINDOW_MS
    ): V2IndicatorSeries {
        val n = candles.size
        if (n == 0) {
            return V2IndicatorSeries(
                atr = emptyList(),
                plusDi = emptyList(),
                minusDi = emptyList(),
                adx = emptyList(),
                ema20 = emptyList(),
                ema50 = emptyList(),
                ema100 = emptyList(),
                vwap1w = emptyList()
            )
        }

        val plusDm = MutableList(n) { 0.0 }
        val minusDm = MutableList(n) { 0.0 }
        val tr = MutableList(n) { 0.0 }
        val closes = MutableList(n) { 0.0 }

        tr[0] = candles[0].high - candles[0].low
        closes[0] = candles[0].close

        for (i in 1 until n) {
            val prev = candles[i - 1]
            val curr = candles[i]
            closes[i] = curr.close

            val upMove = curr.high - prev.high
            val downMove = prev.low - curr.low

            plusDm[i] = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            minusDm[i] = if (downMove > upMove && downMove > 0.0) downMove else 0.0

            val tr1 = curr.high - curr.low
            val tr2 = abs(curr.high - prev.close)
            val tr3 = abs(curr.low - prev.close)
            tr[i] = max(tr1, max(tr2, tr3))
        }

        val diAlpha = 1.0 / diLen.coerceAtLeast(1)
        val adxAlpha = 1.0 / adxLen.coerceAtLeast(1)

        val atr = ewmAlpha(tr, diAlpha)
        val smoothedPlusDm = ewmAlpha(plusDm, diAlpha)
        val smoothedMinusDm = ewmAlpha(minusDm, diAlpha)

        val plusDi = MutableList(n) { Double.NaN }
        val minusDi = MutableList(n) { Double.NaN }
        val dx = MutableList(n) { Double.NaN }

        for (i in 0 until n) {
            val atrVal = atr[i]
            if (atrVal.isFinite() && atrVal > 0.0) {
                val pDi = 100.0 * smoothedPlusDm[i] / atrVal
                val mDi = 100.0 * smoothedMinusDm[i] / atrVal
                plusDi[i] = pDi
                minusDi[i] = mDi
                val sum = pDi + mDi
                if (sum != 0.0 && sum.isFinite()) {
                    dx[i] = 100.0 * abs(pDi - mDi) / sum
                }
            }
        }

        val adx = ewmAlpha(dx, adxAlpha)
        val ema20 = ewmSpan(closes, 20)
        val ema50 = ewmSpan(closes, 50)
        val ema100 = ewmSpan(closes, 100)
        val vwap1w = computeRollingVwap(candles, vwapWindowMs)

        return V2IndicatorSeries(
            atr = atr,
            plusDi = plusDi,
            minusDi = minusDi,
            adx = adx,
            ema20 = ema20,
            ema50 = ema50,
            ema100 = ema100,
            vwap1w = vwap1w
        )
    }

    /**
     * Confirmed swing highs and swing lows with strict unique extremum over [i-leftRight .. i+leftRight].
     * Direct port of v2.py compute_confirmed_swings.
     */
    fun computeConfirmedSwings(
        candles: List<KlineCandle>,
        leftRight: Int = V2_SWING_LOOKBACK
    ): Pair<List<Pair<Int, Double>>, List<Pair<Int, Double>>> {
        val highs = mutableListOf<Pair<Int, Double>>()
        val lows = mutableListOf<Pair<Int, Double>>()
        if (candles.size <= leftRight * 2) return highs to lows

        for (i in leftRight until candles.size - leftRight) {
            val currH = candles[i].high
            var isUniqueMax = true
            for (j in (i - leftRight)..(i + leftRight)) {
                if (j == i) continue
                if (candles[j].high >= currH) {
                    isUniqueMax = false
                    break
                }
            }
            if (isUniqueMax) {
                highs.add(i to currH)
            }

            val currL = candles[i].low
            var isUniqueMin = true
            for (j in (i - leftRight)..(i + leftRight)) {
                if (j == i) continue
                if (candles[j].low <= currL) {
                    isUniqueMin = false
                    break
                }
            }
            if (isUniqueMin) {
                lows.add(i to currL)
            }
        }
        return highs to lows
    }

    /**
     * Finds the nearest anchor among EMA20, EMA50, EMA100, and VWAP_1W to close price.
     * Direct port of v2.py _anchor_reference_price / _nearest_anchor.
     */
    fun nearestAnchor(
        close: Double,
        ema20: Double,
        ema50: Double,
        ema100: Double,
        vwap1w: Double
    ): V2AnchorInfo {
        val candidates = listOf(
            "EMA20" to ema20,
            "EMA50" to ema50,
            "EMA100" to ema100,
            "VWAP_1W" to vwap1w
        ).filter { it.second.isFinite() && it.second > 0.0 }

        if (candidates.isEmpty() || !close.isFinite() || close <= 0.0) {
            return V2AnchorInfo(label = "CLOSE", price = close, diffPct = 0.0)
        }

        val (bestName, bestVal) = candidates.minByOrNull { abs(it.second - close) }!!
        val diffPct = ((bestVal - close) / close) * 100.0
        return V2AnchorInfo(label = bestName, price = bestVal, diffPct = diffPct)
    }

    /**
     * Crossover-only trend filter comparing EMA20, EMA50, EMA100, and VWAP_1W vs close(c0):
     * - Bearish crossover (-TC): blocked if all valid lines are below close; allowed if >= 1 is above close.
     * - Bullish crossover (+TC): blocked if all valid lines are above close; allowed if >= 1 is below close.
     */
    fun passesCrossoverAnchorFilter(
        isBullish: Boolean,
        close: Double,
        ema20: Double,
        ema50: Double,
        ema100: Double,
        vwap1w: Double
    ): Boolean {
        if (!close.isFinite() || close <= 0.0) return true
        val refs = listOf(ema20, ema50, ema100, vwap1w).filter { it.isFinite() && it > 0.0 }
        if (refs.isEmpty()) return true
        return if (isBullish) {
            refs.any { it < close }
        } else {
            refs.any { it > close }
        }
    }

    /**
     * DMI Scanner rule evaluation at candle triplet (c2, c1, c0):
     * - Crossover (+TC / -TC): c1 -> c0 cross, dominant DI rising, (DI0 - DI2) >= 7,
     *   ADX0 >= 18, dominant DI0 >= 25, and |+DI - -DI|(c0) > |+DI - -DI|(c1).
     *   (ADX >= 19.5 & ATR branch removed per user spec.)
     * - Kiss (+KS / -KS): existing rules + dominant DI0 >= 33.
     */
    fun evaluateV2RuleMatch(
        c2PlusDi: Double,
        c2MinusDi: Double,
        c1PlusDi: Double,
        c1MinusDi: Double,
        c0PlusDi: Double,
        c0MinusDi: Double,
        c0Adx: Double,
        c1Atr: Double,
        c0Atr: Double,
        c0Close: Double,
        usePercentAtr: Boolean = V2_USE_PERCENT_ATR,
        atrPctMin: Double = V2_ATR_PCT_MIN,
        atrDiffPctMin: Double = V2_ATR_DIFF_PCT_MIN,
        atrMin: Double = V2_ATR_MIN,
        atrDiffMin: Double = V2_ATR_DIFF_MIN,
        adxCrossMin: Double = V2_ADX_CROSS_OR_MIN,
        crossDiDiffMin: Double = V2_CROSS_DI_OR_DIFF,
        crossDiMinC0: Double = V2_CROSS_DI_MIN_C0,
        kissAdxMin: Double = V2_ADX_MIN,
        kissDiMinC0: Double = V2_KISS_DI_MIN_C0,
        diApprox: Double = V2_DI_APPROX,
        diApproxTol: Double = V2_DI_APPROX_TOL,
        kissMinSpread: Double = V2_KISS_MIN_SPREAD,
        kissMaxSpread: Double = V2_KISS_MAX_SPREAD
    ): V2RuleMatch {
        val values = listOf(
            c2PlusDi, c2MinusDi, c1PlusDi, c1MinusDi,
            c0PlusDi, c0MinusDi, c0Adx, c1Atr, c0Atr, c0Close
        )
        if (values.any { !it.isFinite() }) {
            return V2RuleMatch(emptyList(), 0.0, 0.0, 0.0)
        }

        val atrDelta = c0Atr - c1Atr
        val atrPct = if (c0Close > 0.0) (c0Atr / c0Close) * 100.0 else 0.0
        val atrDiffPct = if (c0Close > 0.0) (abs(atrDelta) / c0Close) * 100.0 else 0.0

        val absSpreadC1 = abs(c1PlusDi - c1MinusDi)
        val absSpreadC0 = abs(c0PlusDi - c0MinusDi)
        val spreadExpanding = absSpreadC0 > absSpreadC1

        val bullCross = (
            c1PlusDi <= c1MinusDi &&
                c0PlusDi > c0MinusDi &&
                c0PlusDi > c1PlusDi &&
                (c0PlusDi - c2PlusDi) >= crossDiDiffMin &&
                c0Adx >= adxCrossMin &&
                c0PlusDi >= crossDiMinC0 &&
                spreadExpanding
            )
        val bearCross = (
            c1PlusDi >= c1MinusDi &&
                c0MinusDi > c0PlusDi &&
                c0MinusDi > c1MinusDi &&
                (c0MinusDi - c2MinusDi) >= crossDiDiffMin &&
                c0Adx >= adxCrossMin &&
                c0MinusDi >= crossDiMinC0 &&
                spreadExpanding
            )

        val adxFilter = c0Adx > kissAdxMin
        val spreadC1Bull = c1PlusDi - c1MinusDi
        val spreadC0Bull = c0PlusDi - c0MinusDi
        val maxDiC1 = max(c1PlusDi, c1MinusDi)

        val bullKiss = (
            adxFilter &&
                (c2PlusDi > c2MinusDi && c1PlusDi > c1MinusDi && c0PlusDi > c0MinusDi) &&
                (spreadC1Bull > kissMinSpread && spreadC1Bull <= kissMaxSpread) &&
                abs(maxDiC1 - diApprox) <= diApproxTol &&
                spreadC0Bull > spreadC1Bull &&
                c0PlusDi >= kissDiMinC0
            )

        val spreadC1Bear = c1MinusDi - c1PlusDi
        val spreadC0Bear = c0MinusDi - c0PlusDi
        val bearKiss = (
            adxFilter &&
                (c2MinusDi > c2PlusDi && c1MinusDi > c1PlusDi && c0MinusDi > c0PlusDi) &&
                (spreadC1Bear > kissMinSpread && spreadC1Bear <= kissMaxSpread) &&
                abs(maxDiC1 - diApprox) <= diApproxTol &&
                spreadC0Bear > spreadC1Bear &&
                c0MinusDi >= kissDiMinC0
            )

        val hits = mutableListOf<V2SignalHit>()
        if (bullCross) hits.add(V2SignalHit("BULL_CROSS", "+TC", true))
        if (bearCross) hits.add(V2SignalHit("BEAR_CROSS", "-TC", false))
        if (bullKiss) hits.add(V2SignalHit("BULL_KISS", "+KS", true))
        if (bearKiss) hits.add(V2SignalHit("BEAR_KISS", "-KS", false))

        return V2RuleMatch(
            hits = hits,
            atrDelta = atrDelta,
            atrPct = atrPct,
            atrDiffPct = atrDiffPct
        )
    }

    /**
     * Exact BTC rule evaluation matching the user's shared v2bkp_cc8be9d0.py script:
     * - Crossover (+TC / -TC): c2 -> c1 cross, dominant DI rising c1 -> c0,
     *   ADX(c0) >= adxCrossMin (19.5), AND (ATR(c0) > atrMin (300) OR |ΔATR| > atrDiffMin (50)).
     * - Kiss (+KS / -KS): ADX(c0) > adxMin (20), same DI side on c2..c0,
     *   kissMinSpread < spread(c1) <= kissMaxSpread (5), |maxDI(c1) - diApprox (25)| <= diApproxTol (4),
     *   spread(c0) > spread(c1).
     */
    fun evaluateBtcV2BkpRuleMatch(
        c2PlusDi: Double,
        c2MinusDi: Double,
        c1PlusDi: Double,
        c1MinusDi: Double,
        c0PlusDi: Double,
        c0MinusDi: Double,
        c0Adx: Double,
        c1Atr: Double,
        c0Atr: Double,
        c0Close: Double,
        adxMin: Double = V2_ADX_MIN,
        adxCrossMin: Double = V2_ADX_CROSS_MIN,
        atrMin: Double = V2_ATR_MIN,
        atrDiffMin: Double = V2_ATR_DIFF_MIN,
        diApprox: Double = V2_DI_APPROX,
        diApproxTol: Double = V2_DI_APPROX_TOL,
        kissMinSpread: Double = V2_KISS_MIN_SPREAD,
        kissMaxSpread: Double = V2_KISS_MAX_SPREAD
    ): V2RuleMatch {
        val values = listOf(
            c2PlusDi, c2MinusDi, c1PlusDi, c1MinusDi,
            c0PlusDi, c0MinusDi, c0Adx, c1Atr, c0Atr, c0Close
        )
        if (values.any { !it.isFinite() }) {
            return V2RuleMatch(emptyList(), 0.0, 0.0, 0.0)
        }

        val adxFilter = c0Adx > adxMin
        val adxCrossOk = c0Adx >= adxCrossMin
        val atrDelta = c0Atr - c1Atr
        val atrPct = if (c0Close > 0.0) (c0Atr / c0Close) * 100.0 else 0.0
        val atrDiffPct = if (c0Close > 0.0) (abs(atrDelta) / c0Close) * 100.0 else 0.0
        val atrCrossOk = (c0Atr > atrMin) || (abs(atrDelta) > atrDiffMin)

        val bullCross = (
            c2PlusDi <= c2MinusDi &&
                c1PlusDi > c1MinusDi &&
                c0PlusDi > c1PlusDi &&
                adxCrossOk &&
                atrCrossOk
            )
        val bearCross = (
            c2PlusDi >= c2MinusDi &&
                c1PlusDi < c1MinusDi &&
                c0MinusDi > c1MinusDi &&
                adxCrossOk &&
                atrCrossOk
            )

        val spreadC1Bull = c1PlusDi - c1MinusDi
        val spreadC0Bull = c0PlusDi - c0MinusDi
        val maxDiC1 = max(c1PlusDi, c1MinusDi)

        val bullKiss = (
            adxFilter &&
                (c2PlusDi > c2MinusDi && c1PlusDi > c1MinusDi && c0PlusDi > c0MinusDi) &&
                (spreadC1Bull > kissMinSpread && spreadC1Bull <= kissMaxSpread) &&
                abs(maxDiC1 - diApprox) <= diApproxTol &&
                spreadC0Bull > spreadC1Bull
            )

        val spreadC1Bear = c1MinusDi - c1PlusDi
        val spreadC0Bear = c0MinusDi - c0PlusDi
        val bearKiss = (
            adxFilter &&
                (c2MinusDi > c2PlusDi && c1MinusDi > c1PlusDi && c0MinusDi > c0PlusDi) &&
                (spreadC1Bear > kissMinSpread && spreadC1Bear <= kissMaxSpread) &&
                abs(maxDiC1 - diApprox) <= diApproxTol &&
                spreadC0Bear > spreadC1Bear
            )

        val hits = mutableListOf<V2SignalHit>()
        if (bullCross) hits.add(V2SignalHit("BULL_CROSS", "+TC", true))
        if (bearCross) hits.add(V2SignalHit("BEAR_CROSS", "-TC", false))
        if (bullKiss) hits.add(V2SignalHit("BULL_KISS", "+KS", true))
        if (bearKiss) hits.add(V2SignalHit("BEAR_KISS", "-KS", false))

        return V2RuleMatch(
            hits = hits,
            atrDelta = atrDelta,
            atrPct = atrPct,
            atrDiffPct = atrDiffPct
        )
    }

    fun intervalToMs(interval: String): Long {
        return when (interval.trim().lowercase(Locale.US)) {
            "1m" -> 60_000L
            "3m" -> 3 * 60_000L
            "5m" -> 5 * 60_000L
            "15m" -> 15 * 60_000L
            "30m" -> 30 * 60_000L
            "1h" -> 60 * 60_000L
            "2h" -> 2 * 60 * 60_000L
            "4h" -> 4 * 60 * 60_000L
            "6h" -> 6 * 60 * 60_000L
            "8h" -> 8 * 60 * 60_000L
            "12h" -> 12 * 60 * 60_000L
            "1d" -> 24 * 60 * 60_000L
            "1w" -> 7 * 24 * 60 * 60_000L
            else -> 15 * 60_000L
        }
    }

    /**
     * Drops trailing candle(s) only when they are actually still forming (`closeTime + 1 > nowEpochMs`),
     * preventing a double-drop bug when an exchange endpoint returns only already-closed candles.
     * Falls back to `dropLast(1)` only when synthetic candles lack a real `closeTime`.
     */
    fun selectClosedCandles(
        candles: List<KlineCandle>,
        dropFormingCandle: Boolean = true,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<KlineCandle> {
        if (!dropFormingCandle || candles.size <= 1) return candles
        val last = candles.last()
        return if (last.closeTime > last.openTime) {
            val trimmed = candles.dropLastWhile { c ->
                c.closeTime > c.openTime && (c.closeTime + 1L) > nowEpochMs
            }
            if (trimmed.isNotEmpty()) trimmed else candles.take(1)
        } else {
            candles.dropLast(1)
        }
    }

    /**
     * Evaluates the latest closed candle against updated DMI Scanner rules.
     * Computes nearest anchor entry (EMA20/EMA50/EMA100/VWAP_1W) and confirmed swing SL.
     */
    fun evaluateV2Signal(
        candles: List<KlineCandle>,
        usePercentAtr: Boolean = V2_USE_PERCENT_ATR,
        atrPctMin: Double = V2_ATR_PCT_MIN,
        atrDiffPctMin: Double = V2_ATR_DIFF_PCT_MIN,
        tpPercent: Double = 1.0,
        diLen: Int = V2_DI_LEN,
        adxLen: Int = V2_ADX_LEN,
        dropFormingCandle: Boolean = true,
        nowEpochMs: Long = System.currentTimeMillis(),
        adxCrossMin: Double = V2_ADX_CROSS_OR_MIN,
        crossDiDiffMin: Double = V2_CROSS_DI_OR_DIFF,
        crossDiMinC0: Double = V2_CROSS_DI_MIN_C0,
        kissAdxMin: Double = V2_ADX_MIN,
        kissDiMinC0: Double = V2_KISS_DI_MIN_C0
    ): V2EvaluationResult {
        val closed = selectClosedCandles(candles, dropFormingCandle = dropFormingCandle, nowEpochMs = nowEpochMs)
        if (closed.size < max(30, V2_SWING_LOOKBACK * 2 + 5)) {
            return V2EvaluationResult(hasSignal = false)
        }

        val indicators = computeV2Indicators(closed, diLen = diLen, adxLen = adxLen)
        val i = closed.lastIndex
        if (i < 2) return V2EvaluationResult(hasSignal = false)

        val c2Idx = i - 2
        val c1Idx = i - 1
        val c0Idx = i
        val c0 = closed[c0Idx]

        val match = evaluateV2RuleMatch(
            c2PlusDi = indicators.plusDi[c2Idx],
            c2MinusDi = indicators.minusDi[c2Idx],
            c1PlusDi = indicators.plusDi[c1Idx],
            c1MinusDi = indicators.minusDi[c1Idx],
            c0PlusDi = indicators.plusDi[c0Idx],
            c0MinusDi = indicators.minusDi[c0Idx],
            c0Adx = indicators.adx[c0Idx],
            c1Atr = indicators.atr[c1Idx],
            c0Atr = indicators.atr[c0Idx],
            c0Close = c0.close,
            usePercentAtr = usePercentAtr,
            atrPctMin = atrPctMin,
            atrDiffPctMin = atrDiffPctMin,
            adxCrossMin = adxCrossMin,
            crossDiDiffMin = crossDiDiffMin,
            crossDiMinC0 = crossDiMinC0,
            kissAdxMin = kissAdxMin,
            kissDiMinC0 = kissDiMinC0
        )

        return finalizeV2Evaluation(
            closed = closed,
            indicators = indicators,
            c0Idx = c0Idx,
            match = match,
            tpPercent = tpPercent,
            applyCrossoverAnchorFilter = true
        )
    }

    /**
     * Evaluates the latest closed candle for BTC using exact v2bkp_cc8be9d0.py rules
     * with user-configurable ATR/ADX/DI/Kiss parameters.
     */
    fun evaluateBtcV2BkpSignal(
        candles: List<KlineCandle>,
        diLen: Int = V2_DI_LEN,
        adxLen: Int = V2_ADX_LEN,
        adxMin: Double = V2_ADX_MIN,
        adxCrossMin: Double = V2_ADX_CROSS_MIN,
        atrMin: Double = V2_ATR_MIN,
        atrDiffMin: Double = V2_ATR_DIFF_MIN,
        diApprox: Double = V2_DI_APPROX,
        diApproxTol: Double = V2_DI_APPROX_TOL,
        kissMinSpread: Double = V2_KISS_MIN_SPREAD,
        kissMaxSpread: Double = V2_KISS_MAX_SPREAD,
        tpPercent: Double = 1.0,
        useCrossoverAnchorFilter: Boolean = false,
        dropFormingCandle: Boolean = true,
        nowEpochMs: Long = System.currentTimeMillis()
    ): V2EvaluationResult {
        val closed = selectClosedCandles(candles, dropFormingCandle = dropFormingCandle, nowEpochMs = nowEpochMs)
        if (closed.size < max(30, V2_SWING_LOOKBACK * 2 + 5)) {
            return V2EvaluationResult(hasSignal = false)
        }

        val indicators = computeV2Indicators(closed, diLen = diLen, adxLen = adxLen)
        val i = closed.lastIndex
        if (i < 2) return V2EvaluationResult(hasSignal = false)

        val match = evaluateBtcV2BkpRuleMatch(
            c2PlusDi = indicators.plusDi[i - 2],
            c2MinusDi = indicators.minusDi[i - 2],
            c1PlusDi = indicators.plusDi[i - 1],
            c1MinusDi = indicators.minusDi[i - 1],
            c0PlusDi = indicators.plusDi[i],
            c0MinusDi = indicators.minusDi[i],
            c0Adx = indicators.adx[i],
            c1Atr = indicators.atr[i - 1],
            c0Atr = indicators.atr[i],
            c0Close = closed[i].close,
            adxMin = adxMin,
            adxCrossMin = adxCrossMin,
            atrMin = atrMin,
            atrDiffMin = atrDiffMin,
            diApprox = diApprox,
            diApproxTol = diApproxTol,
            kissMinSpread = kissMinSpread,
            kissMaxSpread = kissMaxSpread
        )

        return finalizeV2Evaluation(
            closed = closed,
            indicators = indicators,
            c0Idx = i,
            match = match,
            tpPercent = tpPercent,
            applyCrossoverAnchorFilter = useCrossoverAnchorFilter
        )
    }

    private fun finalizeV2Evaluation(
        closed: List<KlineCandle>,
        indicators: V2IndicatorSeries,
        c0Idx: Int,
        match: V2RuleMatch,
        tpPercent: Double,
        applyCrossoverAnchorFilter: Boolean
    ): V2EvaluationResult {
        val c0 = closed[c0Idx]
        val anchor = nearestAnchor(
            close = c0.close,
            ema20 = indicators.ema20[c0Idx],
            ema50 = indicators.ema50[c0Idx],
            ema100 = indicators.ema100[c0Idx],
            vwap1w = indicators.vwap1w[c0Idx]
        )

        val filteredHits = if (applyCrossoverAnchorFilter) {
            match.hits.filter { hit ->
                if (hit.code == "+TC" || hit.code == "-TC") {
                    passesCrossoverAnchorFilter(
                        isBullish = hit.isBullish,
                        close = c0.close,
                        ema20 = indicators.ema20[c0Idx],
                        ema50 = indicators.ema50[c0Idx],
                        ema100 = indicators.ema100[c0Idx],
                        vwap1w = indicators.vwap1w[c0Idx]
                    )
                } else {
                    true
                }
            }
        } else {
            match.hits
        }

        if (filteredHits.isEmpty()) {
            return V2EvaluationResult(
                hasSignal = false,
                closePrice = c0.close,
                adx = indicators.adx[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                plusDi = indicators.plusDi[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                minusDi = indicators.minusDi[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                atr = indicators.atr[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                atrDiff = match.atrDelta,
                atrPct = match.atrPct,
                anchor = anchor,
                ema20 = indicators.ema20[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                ema50 = indicators.ema50[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                ema100 = indicators.ema100[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                vwap1w = indicators.vwap1w[c0Idx].takeIf { it.isFinite() } ?: 0.0,
                candleTimeIst = formatCandleTimeIst(c0.openTime, c0.closeTime)
            )
        }

        val (swingHighs, swingLows) = computeConfirmedSwings(closed, leftRight = V2_SWING_LOOKBACK)
        val maxConfirmIdx = c0Idx - V2_SWING_LOOKBACK
        val primaryIsBull = filteredHits.any { it.isBullish }
        val bullSl = swingLows.lastOrNull { it.first <= maxConfirmIdx }?.second ?: 0.0
        val bearSl = swingHighs.lastOrNull { it.first <= maxConfirmIdx }?.second ?: 0.0
        val swingSl = if (primaryIsBull) bullSl else bearSl

        val entryPrice = if (anchor.price > 0.0 && anchor.price.isFinite()) anchor.price else c0.close
        val safeTpPct = tpPercent.coerceIn(0.05, 100.0)
        val tpPrice = if (primaryIsBull) {
            entryPrice * (1.0 + safeTpPct / 100.0)
        } else {
            entryPrice * (1.0 - safeTpPct / 100.0)
        }

        return V2EvaluationResult(
            hasSignal = true,
            signalNames = filteredHits.joinToString(", ") { it.name },
            signalCode = filteredHits.joinToString(", ") { it.code },
            isBullish = primaryIsBull,
            closePrice = c0.close,
            adx = indicators.adx[c0Idx],
            plusDi = indicators.plusDi[c0Idx],
            minusDi = indicators.minusDi[c0Idx],
            atr = indicators.atr[c0Idx],
            atrDiff = match.atrDelta,
            atrPct = match.atrPct,
            anchor = anchor,
            entryPrice = entryPrice,
            swingSl = swingSl,
            tpPrice = tpPrice,
            ema20 = indicators.ema20[c0Idx].takeIf { it.isFinite() } ?: 0.0,
            ema50 = indicators.ema50[c0Idx].takeIf { it.isFinite() } ?: 0.0,
            ema100 = indicators.ema100[c0Idx].takeIf { it.isFinite() } ?: 0.0,
            vwap1w = indicators.vwap1w[c0Idx].takeIf { it.isFinite() } ?: 0.0,
            candleTimeIst = formatCandleTimeIst(c0.openTime, c0.closeTime)
        )
    }

    /**
     * Formats candle range in IST so open AND close times are unmistakable:
     * e.g. "20 Dec, 11:00–11:15 AM IST" instead of just "20 Dec, 11:00 AM IST".
     */
    fun formatCandleTimeIst(openTimeMs: Long, closeTimeMs: Long = 0L): String {
        if (openTimeMs <= 0L) return ""
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        val openDate = Date(openTimeMs)
        if (closeTimeMs <= openTimeMs) {
            val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).apply { timeZone = ist }
            return "${sdf.format(openDate)} IST"
        }
        val endMs = if (closeTimeMs % 1000L == 999L) closeTimeMs + 1L else closeTimeMs
        val closeDate = Date(endMs)
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = ist }
        val amPmFmt = SimpleDateFormat("a", Locale.US).apply { timeZone = ist }
        val datePrefixFmt = SimpleDateFormat("dd MMM", Locale.US).apply { timeZone = ist }
        val timeNoAmPmFmt = SimpleDateFormat("hh:mm", Locale.US).apply { timeZone = ist }
        val timeWithAmPmFmt = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = ist }

        return if (dayFmt.format(openDate) == dayFmt.format(closeDate)) {
            if (amPmFmt.format(openDate) == amPmFmt.format(closeDate)) {
                "${datePrefixFmt.format(openDate)}, ${timeNoAmPmFmt.format(openDate)}–${timeWithAmPmFmt.format(closeDate)} IST"
            } else {
                "${datePrefixFmt.format(openDate)}, ${timeWithAmPmFmt.format(openDate)}–${timeWithAmPmFmt.format(closeDate)} IST"
            }
        } else {
            val fullFmt = SimpleDateFormat("dd MMM hh:mm a", Locale.US).apply { timeZone = ist }
            "${fullFmt.format(openDate)} – ${fullFmt.format(closeDate)} IST"
        }
    }

    /*
    // =========================================================================
    // TEMPORARY COMMENT: Previous DMI/RSI/ADX/Crossover signal logic replaced
    // by v2.py formulas above (kept commented for reference/rollback).
    // =========================================================================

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
        if (size > 0) trList[0] = highs[0] - lows[0]
        for (i in 1 until size) {
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            if (upMove > downMove && upMove > 0) plusDm[i] = upMove
            if (downMove > upMove && downMove > 0) minusDm[i] = downMove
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
        return DmiResult(plusDi = plusDi, minusDi = minusDi, dx = dxList, adx = adx, atr = atr)
    }

    internal fun evaluateCrossoverStatus(
        prevPrevPlus: Double,
        prevPrevMinus: Double,
        prevPlus: Double,
        prevMinus: Double,
        currPlus: Double,
        currMinus: Double
    ): String {
        val bullish = (
            prevPrevPlus <= prevPrevMinus &&
            prevPlus > prevMinus &&
            (currPlus > prevPlus || (prevPrevPlus - currPlus) <= 10.0)
        )
        val bearish = (
            prevPrevPlus >= prevPrevMinus &&
            prevPlus < prevMinus &&
            (currMinus > prevMinus || (prevPrevMinus - currMinus) <= 10.0)
        )
        return when {
            bullish -> "BULLISH"
            bearish -> "BEARISH"
            else -> "NONE"
        }
    }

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
        val values = listOf(currPlus, currMinus, currAdx, prevPlus, prevMinus, prevAdx, prevPrevPlus, prevPrevMinus, prevPrevAdx)
        if (values.any { it.isNaN() }) {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }
        if (!(currAdx > adxMin && currAdx > prevAdx && prevAdx > prevPrevAdx)) {
            return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        }
        val delta1 = currAdx - prevAdx
        val delta2 = prevAdx - prevPrevAdx
        val extraAdxCondition = false
        var status = evaluateCrossoverStatus(prevPrevPlus, prevPrevMinus, prevPlus, prevMinus, currPlus, currMinus)
        if ((status == "BULLISH" || status == "BULL$") && rsiVal > 85.0) status = "NONE"
        else if ((status == "BEARISH" || status == "BEAR$") && rsiVal < 20.0) status = "NONE"
        if (status == "NONE") return DmiEvaluationResult("NONE", currAdx, currPlus, currMinus, rsiVal, 0.0)
        val candle1 = candles[candles.size - 3]
        val candle2 = candles[candles.size - 2]
        val slVal = if (status == "BULLISH" || status == "BULL$") kotlin.math.min(candle1.low, candle2.low) else kotlin.math.max(candle1.high, candle2.high)
        return DmiEvaluationResult(status, currAdx, currPlus, currMinus, rsiVal, slVal, extraAdxCondition, delta1, delta2)
    }
    */
}

data class V2IndicatorSeries(
    val atr: List<Double>,
    val plusDi: List<Double>,
    val minusDi: List<Double>,
    val adx: List<Double>,
    val ema20: List<Double>,
    val ema50: List<Double>,
    val ema100: List<Double>,
    val vwap1w: List<Double>
)

data class V2AnchorInfo(
    val label: String,
    val price: Double,
    val diffPct: Double
)

data class V2SignalHit(
    val name: String,
    val code: String,
    val isBullish: Boolean
)

data class V2RuleMatch(
    val hits: List<V2SignalHit>,
    val atrDelta: Double,
    val atrPct: Double,
    val atrDiffPct: Double
)

data class V2EvaluationResult(
    val hasSignal: Boolean,
    val signalNames: String = "NONE",
    val signalCode: String = "",
    val isBullish: Boolean = true,
    val closePrice: Double = 0.0,
    val adx: Double = 0.0,
    val plusDi: Double = 0.0,
    val minusDi: Double = 0.0,
    val atr: Double = 0.0,
    val atrDiff: Double = 0.0,
    val atrPct: Double = 0.0,
    val anchor: V2AnchorInfo = V2AnchorInfo("CLOSE", 0.0, 0.0),
    val entryPrice: Double = 0.0,
    val swingSl: Double = 0.0,
    val tpPrice: Double = 0.0,
    val ema20: Double = 0.0,
    val ema50: Double = 0.0,
    val ema100: Double = 0.0,
    val vwap1w: Double = 0.0,
    val candleTimeIst: String = ""
)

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
