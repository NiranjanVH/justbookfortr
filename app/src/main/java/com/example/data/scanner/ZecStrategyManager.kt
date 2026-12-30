package com.example.data.scanner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.api.ApiClient
import com.example.data.api.TelegramApiClient
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Dedicated ZECUSDT (B-ZEC_USDT) 1m EMA100 strategy manager.
 *
 * On each newly closed 1m candle:
 * - Fetches 1000 candles (Binance Futures with mirrors + CoinDCX fallback)
 * - Evaluates EMA stack, EMA100 slope, opposite DI cap (<= 30), and resting limit side vs EMA100
 * - Entry price = aligned EMA100, SL = 1.0%, TP = 0.5% (both configurable)
 * - If autoOrderEnabled: manages resting B-ZEC_USDT limit order candle-by-candle (place, keep, replace, cancel stale)
 *   using ₹100 margin (or 100% of available wallet if < ₹100) at 25x leverage, WITH both TP and SL attached.
 */
object ZecStrategyManager {
    private const val TAG = "ZecStrategyManager"
    const val ZEC_SYMBOL = "ZECUSDT"
    const val ZEC_PAIR = "B-ZEC_USDT"
    private const val CHANNEL_ID = "anu_zec_signal_alerts"
    private const val NOTIFICATION_ID = 1095
    private const val MAX_LOGS = 40
    private const val ONE_MINUTE_MS = 60_000L
    private const val CANDLE_CLOSE_SETTLE_MS = 2_000L
    private const val DEFAULT_PRICE_INCREMENT = 0.01

    private val istTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val runMutex = Mutex()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _config = MutableStateFlow(ZecStrategyConfig())
    val config: StateFlow<ZecStrategyConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(ZecStrategyStatus())
    val status: StateFlow<ZecStrategyStatus> = _status.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var cachedPriceIncrement: Double = DEFAULT_PRICE_INCREMENT

    fun init(context: Context) {
        val appContext = context.applicationContext
        ensureNotificationChannel(appContext)
        if (initialized) return
        val prefs = AppPreferences(appContext)
        val cfg = ZecStrategyConfig.fromJson(prefs.zecConfigJson)
        val eval = ZecEmaEvaluation.fromJson(prefs.zecLatestEvalJson)
        val logs = ZecLogEntry.parseList(prefs.zecLogsJson)

        _config.value = cfg
        _status.value = ZecStrategyStatus(
            isChecking = false,
            statusMessage = prefs.zecLastStatusMessage,
            latestEval = eval,
            lastCandleOpenTime = prefs.zecLastCandleOpenTimeMs,
            logs = logs
        )
        initialized = true
    }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ZEC 1m EMA100 Strategy",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for ZECUSDT 1m EMA100 limit signals and auto-orders"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun updateConfig(context: Context, newConfig: ZecStrategyConfig) {
        init(context)
        val prefs = AppPreferences(context.applicationContext)
        val cleaned = newConfig.copy(
            targetEmaPeriod = newConfig.targetEmaPeriod.coerceIn(2, 500),
            marginInr = newConfig.marginInr.coerceIn(10.0, 1_000_000.0),
            leverage = newConfig.leverage.coerceIn(1, 100),
            slPercent = newConfig.slPercent.coerceIn(0.05, 50.0),
            tpPercent = newConfig.tpPercent.coerceIn(0.05, 50.0),
            minAdx = newConfig.minAdx.coerceIn(1.0, 100.0),
            maxOppositeDi = newConfig.maxOppositeDi.coerceIn(1.0, 100.0),
            maxDistancePct = newConfig.maxDistancePct.coerceIn(0.0, 20.0),
            autoTransferBaseInr = newConfig.autoTransferBaseInr.coerceIn(1.0, 10_000_000.0)
        )
        prefs.zecConfigJson = cleaned.toJson()
        _config.value = cleaned
    }

    fun clearLogs(context: Context) {
        init(context)
        val prefs = AppPreferences(context.applicationContext)
        prefs.zecLogsJson = "[]"
        _status.update { it.copy(logs = emptyList()) }
    }

    /**
     * Checks if a newly closed 1m candle is available and runs strategy evaluation.
     * Throttled by candle open timestamp so each closed 1m candle is processed exactly once.
     */
    suspend fun checkAndRunIfDue(context: Context, nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        init(context)
        val cfg = _config.value
        if (!cfg.monitorEnabled) return false

        // Wait a short buffer after minute boundary for exchange candle finalization
        if (nowEpochMs % ONE_MINUTE_MS < CANDLE_CLOSE_SETTLE_MS) return false

        val expectedClosedOpenMs = ((nowEpochMs / ONE_MINUTE_MS) - 1L) * ONE_MINUTE_MS
        val prefs = AppPreferences(context.applicationContext)
        if (expectedClosedOpenMs <= prefs.zecLastCandleOpenTimeMs) return false

        return evaluateNow(context.applicationContext, isManual = false)
    }

    suspend fun evaluateNow(context: Context, isManual: Boolean = true): Boolean = runMutex.withLock {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val cfg = _config.value
        val nowTimeStr = formatNowTimeIst()

        _status.update { it.copy(isChecking = true, statusMessage = "Checking ZEC 1m EMA${cfg.targetEmaPeriod}…") }

        try {
            val apiClient = ApiClient(
                apiKey = prefs.apiKey,
                apiSecret = prefs.apiSecret,
                proxyUrl = prefs.proxyUrl
            )

            // Fetch live ZEC tick size when possible (cached fallback = 0.01)
            if (isManual || cachedPriceIncrement <= 0.0) {
                val rules = apiClient.fetchInstrumentRules(ZEC_PAIR, marginCurrency = "INR")
                if (rules != null && rules.priceIncrement > 0.0) {
                    cachedPriceIncrement = rules.priceIncrement
                }
            }
            val priceStep = cachedPriceIncrement

            val candles = fetchZecKlinesWithFallback(limit = 1000)
            if (candles.size < ZecEmaEngine.MIN_CANDLES_REQUIRED) {
                val msg = "Insufficient ZEC 1m candles (${candles.size}/${ZecEmaEngine.MIN_CANDLES_REQUIRED})"
                prefs.zecLastStatusMessage = msg
                appendLog(prefs, "ERROR", msg, isSuccess = false, isError = true)
                _status.update { it.copy(isChecking = false, statusMessage = msg) }
                return@withLock false
            }

            val prevCandleOpenTime = prefs.zecLastCandleOpenTimeMs
            val eval = ZecEmaEngine.evaluateLatestClosedCandle(
                candles = candles,
                config = cfg,
                priceIncrement = priceStep,
                evaluatedAtIst = nowTimeStr,
                dropFormingCandle = true
            )
            val isNewCandle = eval.candleOpenTime > prevCandleOpenTime

            prefs.zecLatestEvalJson = eval.toJson()
            if (eval.candleOpenTime > 0L && eval.candleOpenTime > prevCandleOpenTime) {
                prefs.zecLastCandleOpenTimeMs = eval.candleOpenTime
            }

            // Skip duplicate background execution if exchange returned the exact same candle
            if (!isManual && !isNewCandle) {
                _status.update { it.copy(isChecking = false, latestEval = eval) }
                return@withLock false
            }

            // Query account exposure if credentials are available
            var hasOpenPos = false
            var hasAnyOpenPos = false
            var openPosSummary = ""
            var activeOrderInfo: ZecActiveOrderInfo? = _status.value.activeOrder
            var existingRefs: List<ZecExistingOrderRef> = emptyList()
            var canManageOrders = prefs.apiKey.isNotBlank() && prefs.apiSecret.isNotBlank()

            if (canManageOrders) {
                val posRes = apiClient.getOpenPositions()
                if (posRes.isSuccess) {
                    val allOpenPositions = posRes.getOrNull().orEmpty()
                    hasAnyOpenPos = allOpenPositions.isNotEmpty()
                    val zecPos = allOpenPositions.firstOrNull {
                        it.pair.orEmpty().equals(ZEC_PAIR, ignoreCase = true) && it.quantity != 0.0
                    }
                    if (zecPos != null) {
                        hasOpenPos = true
                        val dir = if (zecPos.quantity > 0) "LONG" else "SHORT"
                        openPosSummary = "$dir ${String.format(Locale.US, "%.3f", kotlin.math.abs(zecPos.quantity))} ZEC @ ${zecPos.avgPrice ?: "--"}"
                    }

                    // Auto-transfer Futures -> Spot when enabled, NO position is open, and wallet >= 2× base amount
                    if (cfg.autoTransferEnabled && cfg.autoTransferBaseInr > 0.0 && !hasAnyOpenPos) {
                        val walletBal = apiClient.fetchFuturesInrBalance().getOrNull()
                        val transferAmt = if (walletBal != null) {
                            ApiClient.resolveAutoTransferAmountInr(walletBal, cfg.autoTransferBaseInr)
                        } else {
                            0.0
                        }
                        if (transferAmt > 0.0) {
                            val txRes = apiClient.transferFuturesToSpot(amount = transferAmt, currency = "INR")
                            if (txRes.isSuccess) {
                                val txMsg = "${txRes.getOrNull()} (wallet was ₹${String.format(Locale.US, "%.2f", walletBal)})"
                                appendLog(prefs, "TRANSFER", txMsg, isSuccess = true, isError = false)
                                if (cfg.telegramEnabled) {
                                    sendZecSimpleTelegram(appContext, "💸 <b>ZEC Auto-Transfer</b>\n$txMsg")
                                }
                            } else {
                                val txErr = "Auto-transfer failed: ${txRes.exceptionOrNull()?.message}"
                                appendLog(prefs, "TRANSFER ERR", txErr, isSuccess = false, isError = true)
                            }
                        }
                    }
                } else {
                    canManageOrders = false
                    if (cfg.autoOrderEnabled) {
                        val err = "Pos check failed: ${posRes.exceptionOrNull()?.message}"
                        appendLog(prefs, "WARN", err, isSuccess = false, isError = true)
                    }
                }

                if (canManageOrders) {
                    val ordRes = apiClient.getOpenOrdersForPair(ZEC_PAIR, status = "open,partially_filled")
                    if (ordRes.isSuccess) {
                        val rawOrders = ordRes.getOrNull().orEmpty()
                        existingRefs = rawOrders.map { parseOrderRef(it) }
                        activeOrderInfo = rawOrders.firstOrNull()?.let { parseActiveOrderInfo(it, nowTimeStr) }
                    } else {
                        canManageOrders = false
                        if (cfg.autoOrderEnabled) {
                            val err = "Open order check failed: ${ordRes.exceptionOrNull()?.message}"
                            appendLog(prefs, "WARN", err, isSuccess = false, isError = true)
                        }
                    }
                }
            }

            var actionSummary = eval.reason
            var shouldAlert = false
            var alertTitle = ""

            if (cfg.autoOrderEnabled && canManageOrders) {
                val action = ZecEmaEngine.decideOrderAction(
                    eval = eval,
                    hasOpenPosition = hasOpenPos,
                    existingOrders = existingRefs,
                    priceIncrement = priceStep
                )
                when (action) {
                    is ZecOrderAction.Skip -> {
                        actionSummary = action.reason
                        if (isManual) {
                            appendLog(prefs, "SKIP", action.reason, isSuccess = true, isError = false)
                        }
                    }
                    is ZecOrderAction.KeepExisting -> {
                        actionSummary = "Keeping ${eval.direction} limit @ ${action.price}"
                        if (isManual) {
                            appendLog(prefs, "KEEP", actionSummary, isSuccess = true, isError = false)
                        }
                    }
                    is ZecOrderAction.CancelStale -> {
                        var allCancelled = true
                        for (oid in action.cancelOrderIds) {
                            val cRes = apiClient.cancelOrder(oid)
                            if (cRes.isFailure) {
                                allCancelled = false
                                appendLog(
                                    prefs,
                                    "CANCEL ERR",
                                    "Failed to cancel ${oid.take(8)}: ${cRes.exceptionOrNull()?.message}",
                                    isSuccess = false,
                                    isError = true
                                )
                            }
                        }
                        if (allCancelled) {
                            activeOrderInfo = null
                            actionSummary = "Cancelled stale order(s) • ${eval.reason}"
                            appendLog(prefs, "CANCEL", actionSummary, isSuccess = true, isError = false)
                        } else {
                            actionSummary = "Partial cancel failure — check CoinDCX"
                        }
                    }
                    is ZecOrderAction.ReplaceExisting -> {
                        var allCancelled = true
                        for (oid in action.cancelOrderIds) {
                            val cRes = apiClient.cancelOrder(oid)
                            if (cRes.isFailure) {
                                allCancelled = false
                                appendLog(
                                    prefs,
                                    "CANCEL ERR",
                                    "Cancel failed (${oid.take(8)}): ${cRes.exceptionOrNull()?.message}",
                                    isSuccess = false,
                                    isError = true
                                )
                            }
                        }
                        if (!allCancelled) {
                            // Never stack duplicate orders if previous order failed to cancel
                            actionSummary = "Replace aborted: old order could not be cancelled"
                        } else {
                            activeOrderInfo = null
                            delay(350L)
                            val placeRes = apiClient.placeZecEmaLimitOrder(
                                pair = ZEC_PAIR,
                                isBullish = eval.isBullish,
                                entryPrice = eval.entryPrice,
                                slPrice = eval.slPrice,
                                tpPrice = eval.tpPrice,
                                targetMarginInr = cfg.marginInr,
                                leverage = cfg.leverage
                            )
                            if (placeRes.isSuccess) {
                                val detail = placeRes.getOrNull().orEmpty()
                                actionSummary = "Replaced -> ${eval.direction} @ ${eval.entryPrice} | $detail"
                                activeOrderInfo = fetchLatestActiveOrder(apiClient, nowTimeStr)
                                    ?: ZecActiveOrderInfo(
                                        orderId = "placed",
                                        side = if (eval.isBullish) "buy" else "sell",
                                        price = eval.entryPrice,
                                        slPrice = eval.slPrice,
                                        tpPrice = eval.tpPrice,
                                        updatedAtIst = nowTimeStr
                                    )
                                appendLog(prefs, "REPLACE", actionSummary, isSuccess = true, isError = false)
                                shouldAlert = true
                                alertTitle = "ZEC ${eval.direction} Limit Updated @ ${eval.entryPrice}"
                            } else {
                                val err = placeRes.exceptionOrNull()?.message ?: "Order failed"
                                actionSummary = "Replace failed: $err"
                                appendLog(prefs, "ORDER ERR", actionSummary, isSuccess = false, isError = true)
                            }
                        }
                    }
                    is ZecOrderAction.PlaceNew -> {
                        val placeRes = apiClient.placeZecEmaLimitOrder(
                            pair = ZEC_PAIR,
                            isBullish = eval.isBullish,
                            entryPrice = eval.entryPrice,
                            slPrice = eval.slPrice,
                            tpPrice = eval.tpPrice,
                            targetMarginInr = cfg.marginInr,
                            leverage = cfg.leverage
                        )
                        if (placeRes.isSuccess) {
                            val detail = placeRes.getOrNull().orEmpty()
                            actionSummary = "Placed ${eval.direction} @ ${eval.entryPrice} | $detail"
                            activeOrderInfo = fetchLatestActiveOrder(apiClient, nowTimeStr)
                                ?: ZecActiveOrderInfo(
                                    orderId = "placed",
                                    side = if (eval.isBullish) "buy" else "sell",
                                    price = eval.entryPrice,
                                    slPrice = eval.slPrice,
                                    tpPrice = eval.tpPrice,
                                    updatedAtIst = nowTimeStr
                                )
                            appendLog(prefs, "ORDER", actionSummary, isSuccess = true, isError = false)
                            shouldAlert = true
                            alertTitle = "ZEC ${eval.direction} Limit Placed @ ${eval.entryPrice}"
                        } else {
                            val err = placeRes.exceptionOrNull()?.message ?: "Order failed"
                            actionSummary = "Order failed: $err"
                            appendLog(prefs, "ORDER ERR", actionSummary, isSuccess = false, isError = true)
                        }
                    }
                }
            } else {
                if (cfg.autoOrderEnabled && !canManageOrders) {
                    val missingMsg = if (prefs.apiKey.isBlank() || prefs.apiSecret.isBlank()) {
                        "Auto skipped: save CoinDCX API key in CoinDCX SL Settings"
                    } else {
                        "Auto paused: could not verify CoinDCX positions/orders"
                    }
                    actionSummary = missingMsg
                    appendLog(prefs, "WARN", missingMsg, isSuccess = false, isError = true)
                } else if (eval.hasSignal) {
                    shouldAlert = isNewCandle
                    alertTitle = "ZEC ${eval.direction} EMA${eval.targetEmaPeriod} Ready @ ${eval.entryPrice}"
                    if (isManual || isNewCandle) {
                        appendLog(prefs, "SIGNAL", eval.reason, isSuccess = true, isError = false)
                    }
                } else if (isManual) {
                    appendLog(prefs, "CHECK", eval.reason, isSuccess = true, isError = false)
                }
            }

            if (shouldAlert) {
                postZecNotification(appContext, alertTitle, buildAlertBody(eval, actionSummary))
                if (cfg.soundAlertEnabled) {
                    SignalSoundAlertHelper.playBtcLoudBeep(appContext)
                }
                if (cfg.telegramEnabled) {
                    sendZecTelegramAlert(appContext, eval, actionSummary)
                }
            }

            val finalStatus = "$actionSummary ($nowTimeStr)"
            prefs.zecLastStatusMessage = finalStatus
            _status.update {
                it.copy(
                    isChecking = false,
                    statusMessage = finalStatus,
                    latestEval = eval,
                    activeOrder = activeOrderInfo,
                    hasOpenPosition = hasOpenPos,
                    openPositionSummary = openPosSummary,
                    lastCandleOpenTime = prefs.zecLastCandleOpenTimeMs
                )
            }
            return@withLock true
        } catch (ce: CancellationException) {
            _status.update { it.copy(isChecking = false) }
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "ZEC evaluation failed: ${e.message}", e)
            val errMsg = "ZEC error: ${e.message ?: "Network error"}"
            prefs.zecLastStatusMessage = errMsg
            appendLog(prefs, "ERROR", errMsg, isSuccess = false, isError = true)
            _status.update { it.copy(isChecking = false, statusMessage = errMsg) }
            return@withLock false
        }
    }

    suspend fun cancelOpenOrdersNow(context: Context): Result<String> = runMutex.withLock {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val nowTimeStr = formatNowTimeIst()

        if (prefs.apiKey.isBlank() || prefs.apiSecret.isBlank()) {
            return@withLock Result.failure(Exception("Missing CoinDCX API key in CoinDCX SL Settings"))
        }

        val apiClient = ApiClient(
            apiKey = prefs.apiKey,
            apiSecret = prefs.apiSecret,
            proxyUrl = prefs.proxyUrl
        )
        val ordRes = apiClient.getOpenOrdersForPair(ZEC_PAIR, status = "open,partially_filled")
        if (ordRes.isFailure) {
            val err = ordRes.exceptionOrNull()?.message ?: "Failed to fetch open orders"
            appendLog(prefs, "CANCEL ERR", err, isSuccess = false, isError = true)
            return@withLock Result.failure(Exception(err))
        }
        val orders = ordRes.getOrNull().orEmpty()
        if (orders.isEmpty()) {
            _status.update { it.copy(activeOrder = null, statusMessage = "No open ZEC orders ($nowTimeStr)") }
            appendLog(prefs, "CANCEL", "No open ZEC orders found", isSuccess = true, isError = false)
            return@withLock Result.success("No open ZEC orders")
        }

        var cancelled = 0
        val errors = mutableListOf<String>()
        for (ord in orders) {
            val oid = ord.optString("id")
            if (oid.isBlank()) continue
            val cRes = apiClient.cancelOrder(oid)
            if (cRes.isSuccess) {
                cancelled++
            } else {
                errors.add("${oid.take(8)}: ${cRes.exceptionOrNull()?.message}")
            }
        }
        val msg = if (errors.isEmpty()) {
            "Cancelled $cancelled ZEC order(s)"
        } else {
            "Cancelled $cancelled, errors: ${errors.joinToString("; ")}"
        }
        if (errors.isEmpty()) {
            _status.update { it.copy(activeOrder = null, statusMessage = "$msg ($nowTimeStr)") }
            appendLog(prefs, "CANCEL", msg, isSuccess = true, isError = false)
            Result.success(msg)
        } else {
            _status.update { it.copy(statusMessage = "$msg ($nowTimeStr)") }
            appendLog(prefs, "CANCEL ERR", msg, isSuccess = false, isError = true)
            Result.failure(Exception(msg))
        }
    }

    private suspend fun fetchLatestActiveOrder(apiClient: ApiClient, nowTimeStr: String): ZecActiveOrderInfo? {
        return try {
            val res = apiClient.getOpenOrdersForPair(ZEC_PAIR, status = "open,partially_filled")
            res.getOrNull()?.firstOrNull()?.let { parseActiveOrderInfo(it, nowTimeStr) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun parseOrderRef(obj: JSONObject): ZecExistingOrderRef {
        val price = extractPositiveDouble(obj, "price_per_unit", "price")
        return ZecExistingOrderRef(
            id = obj.optString("id", ""),
            side = obj.optString("side", ""),
            price = price,
            status = obj.optString("status", "")
        )
    }

    private fun parseActiveOrderInfo(obj: JSONObject, updatedAtIst: String): ZecActiveOrderInfo {
        return ZecActiveOrderInfo(
            orderId = obj.optString("id", ""),
            side = obj.optString("side", "").uppercase(Locale.US),
            price = extractPositiveDouble(obj, "price_per_unit", "price"),
            quantity = extractPositiveDouble(obj, "total_quantity", "remaining_quantity"),
            slPrice = extractPositiveDouble(obj, "stop_loss_price", "stop_loss_trigger_price"),
            tpPrice = extractPositiveDouble(obj, "take_profit_price", "take_profit_trigger_price"),
            updatedAtIst = updatedAtIst
        )
    }

    private fun extractPositiveDouble(obj: JSONObject, vararg keys: String): Double {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val d = obj.optDouble(key, Double.NaN)
            if (d.isFinite() && d > 0.0) return d
            val s = obj.optString(key, "").toDoubleOrNull()
            if (s != null && s.isFinite() && s > 0.0) return s
        }
        return 0.0
    }

    private suspend fun fetchZecKlinesWithFallback(limit: Int = 1000): List<KlineCandle> = withContext(Dispatchers.IO) {
        val binanceEndpoints = listOf(
            "https://fapi.binance.com/fapi/v1/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit",
            "https://data-api.binance.vision/api/v3/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit",
            "https://api.binance.com/api/v3/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit",
            "https://api1.binance.com/api/v3/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit",
            "https://api2.binance.com/api/v3/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit",
            "https://api3.binance.com/api/v3/klines?symbol=$ZEC_SYMBOL&interval=1m&limit=$limit"
        )
        for (url in binanceEndpoints) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuTradingApp)")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Binance ZEC klines HTTP ${resp.code} from $url")
                        return@use
                    }
                    val arr = JSONArray(resp.body?.string() ?: "[]")
                    val parsed = buildList {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONArray(i) ?: continue
                            if (item.length() < 7) continue
                            add(
                                KlineCandle(
                                    openTime = item.optLong(0, 0L),
                                    open = item.optString(1).toDoubleOrNull() ?: 0.0,
                                    high = item.optString(2).toDoubleOrNull() ?: 0.0,
                                    low = item.optString(3).toDoubleOrNull() ?: 0.0,
                                    close = item.optString(4).toDoubleOrNull() ?: 0.0,
                                    volume = item.optString(5).toDoubleOrNull() ?: 0.0,
                                    closeTime = item.optLong(6, 0L)
                                )
                            )
                        }
                    }
                    if (parsed.size >= ZecEmaEngine.MIN_CANDLES_REQUIRED) return@withContext parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Binance ZEC mirror failed ($url): ${e.message}")
            }
        }

        // CoinDCX fallback for B-ZEC_USDT
        try {
            val dcUrl = "https://public.coindcx.com/market_data/candles?pair=$ZEC_PAIR&interval=1m&limit=$limit"
            val req = Request.Builder()
                .url(dcUrl)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuTradingApp)")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val jsonArray = JSONArray(resp.body?.string() ?: "[]")
                val candles = mutableListOf<KlineCandle>()
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.optJSONObject(i) ?: continue
                    val time = obj.optLong("time", 0L)
                    val open = obj.optDouble("open", -1.0)
                    val high = obj.optDouble("high", -1.0)
                    val low = obj.optDouble("low", -1.0)
                    val close = obj.optDouble("close", -1.0)
                    val volume = obj.optDouble("volume", 0.0).takeIf { !it.isNaN() } ?: 0.0
                    if (time > 0L && open > 0 && high > 0 && low > 0 && close > 0) {
                        candles.add(
                            KlineCandle(
                                openTime = time,
                                open = open,
                                high = high,
                                low = low,
                                close = close,
                                volume = volume,
                                closeTime = time + ONE_MINUTE_MS - 1L
                            )
                        )
                    }
                }
                return@withContext candles.sortedBy { it.openTime }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CoinDCX ZEC fallback failed: ${e.message}")
            emptyList()
        }
    }

    private fun appendLog(
        prefs: AppPreferences,
        action: String,
        message: String,
        isSuccess: Boolean,
        isError: Boolean
    ) {
        val entry = ZecLogEntry(
            timestampIst = formatNowTimeIst(),
            action = action,
            message = message,
            isSuccess = isSuccess,
            isError = isError
        )
        val updated = (listOf(entry) + _status.value.logs).take(MAX_LOGS)
        prefs.zecLogsJson = ZecLogEntry.serializeList(updated)
        _status.update { it.copy(logs = updated) }
    }

    private fun formatNowTimeIst(): String {
        val sdf = SimpleDateFormat("hh:mm:ss a", Locale.US).apply { timeZone = istTimeZone }
        return sdf.format(Date())
    }

    private fun buildAlertBody(eval: ZecEmaEvaluation, actionSummary: String): String {
        return "Entry ${String.format(Locale.US, "%.2f", eval.entryPrice)} | TP ${String.format(Locale.US, "%.2f", eval.tpPrice)} | SL ${String.format(Locale.US, "%.2f", eval.slPrice)}\n$actionSummary"
    }

    private suspend fun sendZecTelegramAlert(
        context: Context,
        eval: ZecEmaEvaluation,
        actionSummary: String
    ) {
        val schedCfg = AppPreferences(context).getScheduledScanConfig()
        val token = schedCfg.telegramBotToken.trim()
        val chatId = schedCfg.telegramChatId.trim()
        if (token.isBlank() || chatId.isBlank()) return
        val emoji = if (eval.isBullish) "🟢" else "🔴"
        val text = buildString {
            append("$emoji <b>ZECUSDT [1m EMA${eval.targetEmaPeriod}] — ${eval.direction}</b>\n")
            if (eval.candleTimeIst.isNotBlank()) append("🕒 ${eval.candleTimeIst}\n")
            append("• Entry (EMA${eval.targetEmaPeriod}): <code>${String.format(Locale.US, "%.2f", eval.entryPrice)}</code>\n")
            append("• TP: <code>${String.format(Locale.US, "%.2f", eval.tpPrice)}</code> | SL: <code>${String.format(Locale.US, "%.2f", eval.slPrice)}</code>\n")
            append("• Close: ${String.format(Locale.US, "%.2f", eval.closePrice)} (${String.format(Locale.US, "%.2f%%", eval.distancePct)})\n")
            append("• ADX: ${String.format(Locale.US, "%.1f", eval.adx)} | +DI: ${String.format(Locale.US, "%.1f", eval.plusDi)} | -DI: ${String.format(Locale.US, "%.1f", eval.minusDi)}\n")
            append("🤖 $actionSummary")
        }
        try {
            TelegramApiClient.sendMessage(token, chatId, text)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "ZEC Telegram alert failed: ${e.message}")
        }
    }

    private suspend fun sendZecSimpleTelegram(context: Context, htmlMessage: String) {
        val schedCfg = AppPreferences(context).getScheduledScanConfig()
        val token = schedCfg.telegramBotToken.trim()
        val chatId = schedCfg.telegramChatId.trim()
        if (token.isBlank() || chatId.isBlank()) return
        try {
            TelegramApiClient.sendMessage(token, chatId, htmlMessage)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "ZEC transfer Telegram alert failed: ${e.message}")
        }
    }

    private fun postZecNotification(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureNotificationChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }
}
