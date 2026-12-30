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
import kotlinx.coroutines.Dispatchers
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Dedicated BTCUSDT (B-BTC_USDT) scanner manager for:
 * - 15m: Every 15 minutes + 2m (:02, :17, :32, :47 IST)
 * - 4H: Every 4 hours at :46 IST (01:46 AM, 05:46 AM, 09:46 AM, 01:46 PM, 05:46 PM, 09:46 PM IST)
 * - 1D: Every day at 05:46 AM IST (16 min after 05:30 AM IST daily close)
 *
 * Uses the exact v2bkp_cc8be9d0.py rules with user-configurable parameters (ATR, ΔATR, ADX, DI, Kiss spread),
 * triggers a soft-volume / vibrate alert, posts per-timeframe high-priority notifications, and sends to Telegram.
 */
object BtcScannerManager {
    private const val TAG = "BtcScannerManager"
    const val BTC_SYMBOL = "BTCUSDT"
    const val BTC_PAIR = "B-BTC_USDT"
    private const val CHANNEL_ID = "anu_btc_signal_alerts"
    private const val NOTIFICATION_ID_15M = 1091
    private const val NOTIFICATION_ID_4H = 1092
    private const val NOTIFICATION_ID_1D = 1093
    private const val MAX_HISTORY = 50

    // Exact 4H + 16m trigger hours in IST (UTC 00:00, 04:00, 08:00, 12:00, 16:00, 20:00 + 16m)
    val FOUR_HOUR_TRIGGER_HOURS_IST = listOf(1, 5, 9, 13, 17, 21)
    const val TRIGGER_MINUTE_IST = 46
    const val DAILY_TRIGGER_HOUR_IST = 5

    private val istTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val scanMutex = Mutex()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _config = MutableStateFlow(BtcScanConfig())
    val config: StateFlow<BtcScanConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(BtcScannerStatus())
    val status: StateFlow<BtcScannerStatus> = _status.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        val appContext = context.applicationContext
        ensureNotificationChannel(appContext)
        if (initialized) return
        val prefs = AppPreferences(appContext)
        val cfg = BtcScanConfig.fromJson(prefs.btcConfigJson)
        val s15m = BtcTimeframeSnapshot.fromJson(prefs.btcLatest15mJson)
        val s1d = BtcTimeframeSnapshot.fromJson(prefs.btcLatest1dJson)
        val s4h = BtcTimeframeSnapshot.fromJson(prefs.btcLatest4hJson)
        val history = BtcHistorySignal.parseList(prefs.btcHistoryJson)

        _config.value = cfg
        _status.value = BtcScannerStatus(
            isScanning = false,
            statusMessage = prefs.btcLastStatusMessage,
            next15mIst = formatNext15mLabel(cfg),
            next1dIst = formatNext1dLabel(cfg),
            next4hIst = formatNext4hLabel(cfg),
            latest15m = s15m,
            latest1d = s1d,
            latest4h = s4h,
            history = history
        )
        initialized = true
    }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "BTC 15m / 4H / 1D Signal Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for BTC 15m, 4H, and 1D crossover & kiss signals"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun updateConfig(context: Context, newConfig: BtcScanConfig) {
        init(context)
        val prefs = AppPreferences(context.applicationContext)
        val cleaned = newConfig.copy(
            tpPercent = newConfig.tpPercent.coerceIn(0.05, 100.0),
            diLen = newConfig.diLen.coerceIn(2, 100),
            adxLen = newConfig.adxLen.coerceIn(2, 100),
            adxKissMin = newConfig.adxKissMin.coerceIn(0.0, 100.0),
            adxCrossMin = newConfig.adxCrossMin.coerceIn(0.0, 100.0),
            atrMin = newConfig.atrMin.coerceAtLeast(0.0),
            atrDiffMin = newConfig.atrDiffMin.coerceAtLeast(0.0),
            diApprox = newConfig.diApprox.coerceIn(0.0, 100.0),
            diApproxTol = newConfig.diApproxTol.coerceIn(0.0, 100.0),
            kissMinSpread = newConfig.kissMinSpread.coerceAtLeast(0.0),
            kissMaxSpread = newConfig.kissMaxSpread.coerceAtLeast(0.1),
            autoOrderWalletPct = newConfig.autoOrderWalletPct.coerceIn(1.0, 100.0),
            autoOrderLeverage = newConfig.autoOrderLeverage.coerceIn(1, 100),
            autoOrderSlPct = newConfig.autoOrderSlPct.coerceIn(0.5, 95.0)
        )
        prefs.btcConfigJson = cleaned.toJson()
        _config.value = cleaned
        _status.update {
            it.copy(
                next15mIst = formatNext15mLabel(cleaned),
                next1dIst = formatNext1dLabel(cleaned),
                next4hIst = formatNext4hLabel(cleaned)
            )
        }
        ScheduledScannerManager.scheduleDailyAlarm(context.applicationContext)
    }

    fun clearHistory(context: Context) {
        init(context)
        val prefs = AppPreferences(context.applicationContext)
        prefs.btcHistoryJson = "[]"
        _status.update { it.copy(history = emptyList()) }
    }

    // =========================================================================
    // PURE IST SCHEDULE HELPERS (UNIT-TESTABLE)
    // =========================================================================

    fun isInBlackout(
        nowEpochMs: Long = System.currentTimeMillis(),
        cfg: BtcScanConfig = _config.value
    ): Boolean {
        if (cfg.blackoutWindows.none { it.isEnabled }) return false
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = nowEpochMs }
        return BlackoutWindow.isWithinAny(
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            cfg.blackoutWindows
        )
    }

    fun computeNext15mTriggerEpoch(
        afterEpochMs: Long,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Long? {
        return ScheduledScannerManager.computeNext15mPlus2TriggerEpoch(afterEpochMs, blackoutWindows)
    }

    fun is15mSlotDue(
        nowEpochMs: Long,
        lastSlotEpochMs: Long,
        isFromAlarm: Boolean = false,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Boolean {
        return ScheduledScannerManager.is15mPlus2SlotDue(
            nowEpochMs = nowEpochMs,
            lastSlotEpochMs = lastSlotEpochMs,
            blackoutWindows = blackoutWindows,
            isFromAlarm = isFromAlarm
        )
    }

    fun computeLatest1dSlotEpoch(refEpochMs: Long): Long {
        val cal = Calendar.getInstance(istTimeZone).apply {
            timeInMillis = refEpochMs
            set(Calendar.HOUR_OF_DAY, DAILY_TRIGGER_HOUR_IST)
            set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis > refEpochMs) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return cal.timeInMillis
    }

    fun computeNext1dTriggerEpoch(
        afterEpochMs: Long,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Long {
        val cal = Calendar.getInstance(istTimeZone).apply {
            timeInMillis = afterEpochMs
            set(Calendar.HOUR_OF_DAY, DAILY_TRIGGER_HOUR_IST)
            set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= afterEpochMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        for (attempt in 0 until 7) {
            if (!BlackoutWindow.isWithinAny(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), blackoutWindows)) {
                return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun computeLatest4hSlotEpoch(refEpochMs: Long): Long {
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = refEpochMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        val candidateHour = FOUR_HOUR_TRIGGER_HOURS_IST
            .filter { it < h || (it == h && m >= TRIGGER_MINUTE_IST) }
            .maxOrNull()
        if (candidateHour != null) {
            cal.set(Calendar.HOUR_OF_DAY, candidateHour)
            cal.set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
        } else {
            cal.add(Calendar.DAY_OF_YEAR, -1)
            cal.set(Calendar.HOUR_OF_DAY, FOUR_HOUR_TRIGGER_HOURS_IST.last())
            cal.set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
        }
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun computeNext4hTriggerEpoch(
        afterEpochMs: Long,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Long {
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = afterEpochMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        val nextHour = FOUR_HOUR_TRIGGER_HOURS_IST
            .firstOrNull { it > h || (it == h && m < TRIGGER_MINUTE_IST) }
        if (nextHour != null) {
            cal.set(Calendar.HOUR_OF_DAY, nextHour)
            cal.set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
        } else {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, FOUR_HOUR_TRIGGER_HOURS_IST.first())
            cal.set(Calendar.MINUTE, TRIGGER_MINUTE_IST)
        }
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        for (attempt in 0 until 24) {
            if (!BlackoutWindow.isWithinAny(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), blackoutWindows)) {
                return cal.timeInMillis
            }
            cal.add(Calendar.HOUR_OF_DAY, 4)
        }
        return cal.timeInMillis
    }

    fun is1dSlotDue(
        nowEpochMs: Long,
        lastSlotEpochMs: Long,
        isFromAlarm: Boolean = false,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Boolean {
        val jitter = if (isFromAlarm) 20_000L else 0L
        val activeSlot = computeLatest1dSlotEpoch(nowEpochMs + jitter)
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = activeSlot }
        if (BlackoutWindow.isWithinAny(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), blackoutWindows)) {
            return false
        }
        val graceMs = 20 * 60_000L
        if (nowEpochMs < activeSlot - jitter || nowEpochMs > activeSlot + graceMs) return false
        return lastSlotEpochMs < activeSlot - 20_000L
    }

    fun is4hSlotDue(
        nowEpochMs: Long,
        lastSlotEpochMs: Long,
        isFromAlarm: Boolean = false,
        blackoutWindows: List<BlackoutWindow> = emptyList()
    ): Boolean {
        val jitter = if (isFromAlarm) 20_000L else 0L
        val activeSlot = computeLatest4hSlotEpoch(nowEpochMs + jitter)
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = activeSlot }
        if (BlackoutWindow.isWithinAny(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), blackoutWindows)) {
            return false
        }
        val graceMs = 20 * 60_000L
        if (nowEpochMs < activeSlot - jitter || nowEpochMs > activeSlot + graceMs) return false
        return lastSlotEpochMs < activeSlot - 20_000L
    }

    fun computeEarliestNextTriggerEpoch(afterEpochMs: Long, cfg: BtcScanConfig): Long? {
        return computeEarliestNextTriggerEpoch(
            ref15mMs = afterEpochMs,
            ref4hMs = afterEpochMs,
            ref1dMs = afterEpochMs,
            cfg = cfg
        )
    }

    fun computeEarliestNextTriggerEpoch(
        ref15mMs: Long,
        ref4hMs: Long,
        ref1dMs: Long,
        cfg: BtcScanConfig
    ): Long? {
        val candidates = mutableListOf<Long>()
        if (cfg.auto15mEnabled) computeNext15mTriggerEpoch(ref15mMs, cfg.blackoutWindows)?.let { candidates.add(it) }
        if (cfg.auto4hEnabled) {
            val t4h = computeNext4hTriggerEpoch(ref4hMs, cfg.blackoutWindows)
            val c4h = Calendar.getInstance(istTimeZone).apply { timeInMillis = t4h }
            if (!BlackoutWindow.isWithinAny(c4h.get(Calendar.HOUR_OF_DAY), c4h.get(Calendar.MINUTE), cfg.blackoutWindows)) {
                candidates.add(t4h)
            }
        }
        if (cfg.auto1dEnabled) {
            val t1d = computeNext1dTriggerEpoch(ref1dMs, cfg.blackoutWindows)
            val c1d = Calendar.getInstance(istTimeZone).apply { timeInMillis = t1d }
            if (!BlackoutWindow.isWithinAny(c1d.get(Calendar.HOUR_OF_DAY), c1d.get(Calendar.MINUTE), cfg.blackoutWindows)) {
                candidates.add(t1d)
            }
        }
        return candidates.minOrNull()
    }

    private fun formatNext15mLabel(cfg: BtcScanConfig): String {
        if (!cfg.auto15mEnabled) return "Off"
        val nowMs = System.currentTimeMillis()
        val next = computeNext15mTriggerEpoch(nowMs, cfg.blackoutWindows) ?: return "Blackout (24h)"
        val sdf = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = istTimeZone }
        return if (isInBlackout(nowMs, cfg)) "Paused • ${sdf.format(Date(next))} IST"
        else "${sdf.format(Date(next))} IST"
    }

    private fun formatNext1dLabel(cfg: BtcScanConfig): String {
        if (!cfg.auto1dEnabled) return "Off"
        val nowMs = System.currentTimeMillis()
        val next = computeNext1dTriggerEpoch(nowMs, cfg.blackoutWindows)
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).apply { timeZone = istTimeZone }
        return if (isInBlackout(nowMs, cfg)) "Paused • ${sdf.format(Date(next))} IST"
        else "${sdf.format(Date(next))} IST"
    }

    private fun formatNext4hLabel(cfg: BtcScanConfig): String {
        if (!cfg.auto4hEnabled) return "Off"
        val nowMs = System.currentTimeMillis()
        val next = computeNext4hTriggerEpoch(nowMs, cfg.blackoutWindows)
        val sdf = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = istTimeZone }
        return if (isInBlackout(nowMs, cfg)) "Paused • ${sdf.format(Date(next))} IST"
        else "${sdf.format(Date(next))} IST"
    }

    private fun formatNowIst(): String {
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).apply { timeZone = istTimeZone }
        return "${sdf.format(Date())} IST"
    }

    // =========================================================================
    // SCHEDULE CHECK & SCAN EXECUTION
    // =========================================================================

    suspend fun checkAndRunIfDue(context: Context, isFromAlarm: Boolean = false): Boolean {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val cfg = _config.value
        val nowMs = System.currentTimeMillis()

        if (isInBlackout(nowMs, cfg)) {
            _status.update {
                it.copy(
                    next15mIst = formatNext15mLabel(cfg),
                    next4hIst = formatNext4hLabel(cfg),
                    next1dIst = formatNext1dLabel(cfg)
                )
            }
            return false
        }

        val due15m = cfg.auto15mEnabled && is15mSlotDue(nowMs, prefs.btcLast15mSlotEpochMs, isFromAlarm, cfg.blackoutWindows)
        val due4h = cfg.auto4hEnabled && is4hSlotDue(nowMs, prefs.btcLast4hSlotEpochMs, isFromAlarm, cfg.blackoutWindows)
        val due1d = cfg.auto1dEnabled && is1dSlotDue(nowMs, prefs.btcLast1dSlotEpochMs, isFromAlarm, cfg.blackoutWindows)
        if (!due15m && !due4h && !due1d) return false

        val tfs = buildList {
            if (due15m) add("15m")
            if (due4h) add("4h")
            if (due1d) add("1d")
        }
        val active15mSlot = if (due15m) {
            ScheduledScannerManager.computeLatest15mPlus2SlotEpoch(nowMs + 15_000L)
        } else null
        val active4hSlot = if (due4h) computeLatest4hSlotEpoch(nowMs + 20_000L) else null
        val active1dSlot = if (due1d) computeLatest1dSlotEpoch(nowMs + 20_000L) else null

        val ok = scanBtc(appContext, timeframes = tfs, isManual = false)
        if (ok) {
            if (active15mSlot != null) prefs.btcLast15mSlotEpochMs = active15mSlot
            if (active4hSlot != null) prefs.btcLast4hSlotEpochMs = active4hSlot
            if (active1dSlot != null) prefs.btcLast1dSlotEpochMs = active1dSlot
        }
        if (prefs.isBackgroundServiceEnabled) {
            ScheduledScannerManager.scheduleDailyAlarm(appContext)
        }
        return !ok
    }

    suspend fun scanBtc(
        context: Context,
        timeframes: List<String> = listOf("15m", "4h", "1d"),
        isManual: Boolean = true
    ): Boolean = scanMutex.withLock {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val cfg = _config.value
        if (!isManual && isInBlackout(System.currentTimeMillis(), cfg)) {
            _status.update {
                it.copy(
                    isScanning = false,
                    statusMessage = "BTC paused (blackout window)",
                    next15mIst = formatNext15mLabel(cfg),
                    next1dIst = formatNext1dLabel(cfg),
                    next4hIst = formatNext4hLabel(cfg)
                )
            }
            return@withLock true
        }
        val nowLabel = formatNowIst()

        _status.update {
            it.copy(
                isScanning = true,
                statusMessage = "Scanning BTC (${timeframes.joinToString("/") { tf -> tf.uppercase(Locale.US) }})…"
            )
        }

        val triggeredSnapshots = mutableListOf<BtcTimeframeSnapshot>()
        var updated15m = _status.value.latest15m
        var updated1d = _status.value.latest1d
        var updated4h = _status.value.latest4h
        var updatedHistory = _status.value.history.toMutableList()
        var hadError = false

        try {
            for (tfRaw in timeframes) {
                val tf = tfRaw.lowercase(Locale.US)
                val candles = fetchBtcKlinesWithFallback(BTC_SYMBOL, tf, limit = 1000)
                if (candles.size < 40) {
                    hadError = true
                    Log.w(TAG, "Insufficient BTCUSDT $tf candles (${candles.size})")
                    continue
                }

                val closedCandles = DmiScannerEngine.selectClosedCandles(candles, dropFormingCandle = true)
                val eval = DmiScannerEngine.evaluateBtcV2BkpSignal(
                    candles = candles,
                    diLen = cfg.diLen,
                    adxLen = cfg.adxLen,
                    adxMin = cfg.adxKissMin,
                    adxCrossMin = cfg.adxCrossMin,
                    atrMin = cfg.atrMin,
                    atrDiffMin = cfg.atrDiffMin,
                    diApprox = cfg.diApprox,
                    diApproxTol = cfg.diApproxTol,
                    kissMinSpread = cfg.kissMinSpread,
                    kissMaxSpread = cfg.kissMaxSpread,
                    tpPercent = cfg.tpPercent,
                    useCrossoverAnchorFilter = cfg.useCrossoverAnchorFilter,
                    dropFormingCandle = true
                )

                val fallbackClose = closedCandles.lastOrNull()?.close ?: candles.last().close
                val snap = BtcTimeframeSnapshot(
                    timeframe = tf,
                    hasSignal = eval.hasSignal,
                    signalCode = eval.signalCode,
                    signalNames = eval.signalNames,
                    isBullish = eval.isBullish,
                    closePrice = if (eval.closePrice > 0.0) eval.closePrice else fallbackClose,
                    entryPrice = if (eval.entryPrice > 0.0) eval.entryPrice else eval.anchor.price,
                    anchorLabel = eval.anchor.label,
                    anchorDiffPct = eval.anchor.diffPct,
                    swingSl = eval.swingSl,
                    tpPrice = eval.tpPrice,
                    adx = eval.adx,
                    plusDi = eval.plusDi,
                    minusDi = eval.minusDi,
                    atr = eval.atr,
                    atrDiff = eval.atrDiff,
                    atrPct = eval.atrPct,
                    ema20 = eval.ema20,
                    ema50 = eval.ema50,
                    ema100 = eval.ema100,
                    vwap1w = eval.vwap1w,
                    candleTimeIst = eval.candleTimeIst,
                    scannedAtIst = nowLabel
                )

                when (tf) {
                    "15m" -> {
                        updated15m = snap
                        prefs.btcLatest15mJson = snap.toJson()
                    }
                    "1d" -> {
                        updated1d = snap
                        prefs.btcLatest1dJson = snap.toJson()
                    }
                    else -> {
                        updated4h = snap
                        prefs.btcLatest4hJson = snap.toJson()
                    }
                }

                if (snap.hasSignal) {
                    triggeredSnapshots.add(snap)
                    val hist = BtcHistorySignal(
                        timeframe = snap.timeframe,
                        signalCode = snap.signalCode,
                        signalNames = snap.signalNames,
                        isBullish = snap.isBullish,
                        closePrice = snap.closePrice,
                        entryPrice = snap.entryPrice,
                        anchorLabel = snap.anchorLabel,
                        swingSl = snap.swingSl,
                        tpPrice = snap.tpPrice,
                        adx = snap.adx,
                        plusDi = snap.plusDi,
                        minusDi = snap.minusDi,
                        atrPct = snap.atrPct,
                        candleTimeIst = snap.candleTimeIst,
                        detectedAtIst = nowLabel,
                        atr = snap.atr,
                        atrDiff = snap.atrDiff
                    )
                    if (updatedHistory.none { it.dedupeKey == hist.dedupeKey }) {
                        updatedHistory.add(0, hist)
                        if (updatedHistory.size > MAX_HISTORY) {
                            updatedHistory = updatedHistory.take(MAX_HISTORY).toMutableList()
                        }
                    }
                }
            }

            prefs.btcHistoryJson = BtcHistorySignal.serializeList(updatedHistory)

            val autoOrderStatus = if (triggeredSnapshots.isNotEmpty() && cfg.autoOrderEnabled) {
                executeAutoOrderIfEligible(prefs, cfg, triggeredSnapshots)
            } else {
                ""
            }

            val tgStatus = if (triggeredSnapshots.isNotEmpty()) {
                postBtcNotification(appContext, triggeredSnapshots, autoOrderStatus)
                if (cfg.soundAlertEnabled) {
                    SignalSoundAlertHelper.playBtcLoudBeep(appContext)
                }
                if (cfg.telegramEnabled) {
                    sendBtcTelegramAlerts(appContext, triggeredSnapshots, autoOrderStatus)
                } else {
                    "TG off"
                }
            } else {
                ""
            }

            val summaryMsg = when {
                hadError && triggeredSnapshots.isEmpty() -> "BTC scan error ($nowLabel)"
                triggeredSnapshots.isNotEmpty() -> {
                    val labels = triggeredSnapshots.joinToString(" • ") {
                        "${it.displayTf} ${it.signalCode.ifBlank { it.directionLabel }}"
                    }
                    val orderPart = if (autoOrderStatus.isNotBlank()) " • $autoOrderStatus" else ""
                    val tgPart = if (tgStatus.isNotBlank()) " • $tgStatus" else ""
                    "Signal: $labels$orderPart$tgPart ($nowLabel)"
                }
                else -> "Checked ${timeframes.joinToString("/") { it.uppercase(Locale.US) }} • No signal ($nowLabel)"
            }
            prefs.btcLastStatusMessage = summaryMsg

            _status.update {
                it.copy(
                    isScanning = false,
                    statusMessage = summaryMsg,
                    next15mIst = formatNext15mLabel(cfg),
                    next1dIst = formatNext1dLabel(cfg),
                    next4hIst = formatNext4hLabel(cfg),
                    latest15m = updated15m,
                    latest1d = updated1d,
                    latest4h = updated4h,
                    history = updatedHistory
                )
            }

            return !hadError || isManual
        } catch (e: Exception) {
            Log.e(TAG, "BTC scan failed: ${e.message}", e)
            val errMsg = "BTC error: ${e.message ?: "Network error"}"
            prefs.btcLastStatusMessage = errMsg
            _status.update {
                it.copy(
                    isScanning = false,
                    statusMessage = errMsg,
                    next15mIst = formatNext15mLabel(cfg),
                    next1dIst = formatNext1dLabel(cfg),
                    next4hIst = formatNext4hLabel(cfg)
                )
            }
            return false
        }
    }

    private suspend fun fetchBtcKlinesWithFallback(
        symbol: String,
        interval: String,
        limit: Int = 1000
    ): List<KlineCandle> = withContext(Dispatchers.IO) {
        val binanceEndpoints = listOf(
            "https://fapi.binance.com/fapi/v1/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api1.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api2.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api3.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit"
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
                        Log.w(TAG, "Binance klines HTTP ${resp.code} from $url")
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
                    if (parsed.size >= 40) return@withContext parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Binance mirror failed ($url): ${e.message}")
            }
        }

        // CoinDCX fallback for B-BTC_USDT
        try {
            val dcUrl = "https://public.coindcx.com/market_data/candles?pair=$BTC_PAIR&interval=$interval&limit=$limit"
            val req = Request.Builder()
                .url(dcUrl)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuTradingApp)")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "CoinDCX BTC klines HTTP ${resp.code}")
                    return@withContext emptyList()
                }
                val jsonArray = JSONArray(resp.body?.string() ?: "[]")
                val intervalMs = DmiScannerEngine.intervalToMs(interval)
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
                                closeTime = time + intervalMs - 1L
                            )
                        )
                    }
                }
                return@withContext candles.sortedBy { it.openTime }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CoinDCX BTC fallback failed: ${e.message}")
            emptyList()
        }
    }

    private suspend fun executeAutoOrderIfEligible(
        prefs: AppPreferences,
        cfg: BtcScanConfig,
        snapshots: List<BtcTimeframeSnapshot>
    ): String {
        // Prioritize highest timeframe if multiple triggered simultaneously (1D > 4H > 15m)
        val priorityOrder = mapOf("1d" to 3, "4h" to 2, "15m" to 1)
        val snap = snapshots.maxByOrNull { priorityOrder[it.timeframe.lowercase(Locale.US)] ?: 0 }
            ?: return ""
        val orderKey = "${snap.timeframe.lowercase(Locale.US)}_${snap.candleTimeIst}_${snap.signalCode}"
        if (prefs.btcLastAutoOrderKey == orderKey) {
            return "Auto skip: already handled"
        }
        val apiClient = ApiClient(
            apiKey = prefs.apiKey,
            apiSecret = prefs.apiSecret,
            proxyUrl = prefs.proxyUrl
        )
        val res = apiClient.placeBtcAutoOrderFromWallet(
            pair = BTC_PAIR,
            isBullish = snap.isBullish,
            isLimit = !cfg.autoOrderUseMarket,
            entryPrice = if (snap.entryPrice > 0.0) snap.entryPrice else snap.closePrice,
            currentPrice = snap.closePrice,
            walletAllocationPct = cfg.autoOrderWalletPct,
            leverage = cfg.autoOrderLeverage,
            slRoePercent = cfg.autoOrderSlPct
        )
        return if (res.isSuccess) {
            prefs.btcLastAutoOrderKey = orderKey
            "Auto OK: ${res.getOrNull().orEmpty()}"
        } else {
            val err = res.exceptionOrNull()?.message ?: "Auto order failed"
            if (err.startsWith("Skipped:", ignoreCase = true)) {
                prefs.btcLastAutoOrderKey = orderKey
            }
            Log.w(TAG, "BTC auto-order result: $err")
            "Auto: $err"
        }
    }

    private suspend fun sendBtcTelegramAlerts(
        context: Context,
        snapshots: List<BtcTimeframeSnapshot>,
        autoOrderStatus: String = ""
    ): String {
        val schedCfg = AppPreferences(context).getScheduledScanConfig()
        val token = schedCfg.telegramBotToken.trim()
        val chatId = schedCfg.telegramChatId.trim()
        if (token.isBlank() || chatId.isBlank()) {
            return "TG missing token/chat ID"
        }

        var sentCount = 0
        var lastError = ""
        for (snap in snapshots) {
            val emoji = if (snap.isBullish) "🟢" else "🔴"
            val text = buildString {
                append("$emoji <b>BTCUSDT [${snap.displayTf}] — ${snap.directionLabel} (${snap.signalCode})</b>\n")
                if (snap.candleTimeIst.isNotBlank()) {
                    append("🕒 Candle: ${snap.candleTimeIst}\n")
                }
                append("• Entry (${snap.anchorLabel}): <code>${String.format(Locale.US, "%.2f", snap.entryPrice)}</code>\n")
                append("• Swing SL: <code>${if (snap.swingSl > 0) String.format(Locale.US, "%.2f", snap.swingSl) else "NA"}</code>\n")
                append("• ADX: ${String.format(Locale.US, "%.1f", snap.adx)} | +DI: ${String.format(Locale.US, "%.1f", snap.plusDi)} | -DI: ${String.format(Locale.US, "%.1f", snap.minusDi)}\n")
                append("• ATR: ${String.format(Locale.US, "%.2f", snap.atr)} | ΔATR: ${String.format(Locale.US, "%+.2f", snap.atrDiff)} (${String.format(Locale.US, "%.2f%%", snap.atrPct)})")
                if (autoOrderStatus.isNotBlank()) {
                    append("\n🤖 <b>$autoOrderStatus</b>")
                }
            }
            val res = TelegramApiClient.sendMessage(token, chatId, text)
            if (res.isSuccess) {
                sentCount++
            } else {
                lastError = res.exceptionOrNull()?.message ?: "Send failed"
                Log.w(TAG, "BTC Telegram send failed (${snap.displayTf}): $lastError")
            }
        }
        return when {
            sentCount == snapshots.size -> "TG sent $sentCount"
            sentCount > 0 -> "TG $sentCount/${snapshots.size} ($lastError)"
            else -> "TG err: $lastError"
        }
    }

    private fun notificationIdForTimeframe(timeframe: String): Int = when (timeframe.lowercase(Locale.US)) {
        "15m" -> NOTIFICATION_ID_15M
        "1d" -> NOTIFICATION_ID_1D
        else -> NOTIFICATION_ID_4H
    }

    private fun postBtcNotification(
        context: Context,
        snapshots: List<BtcTimeframeSnapshot>,
        autoOrderStatus: String = ""
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureNotificationChannel(context)

        for (snap in snapshots) {
            val notifId = notificationIdForTimeframe(snap.timeframe)
            val title = "BTC ${snap.displayTf} • ${snap.directionLabel} ${snap.signalCode}"
            val baseSummary = "Entry ${String.format(Locale.US, "%.1f", snap.entryPrice)} | ADX ${String.format(Locale.US, "%.1f", snap.adx)} | ATR ${String.format(Locale.US, "%.1f", snap.atr)} (Δ${String.format(Locale.US, "%+.1f", snap.atrDiff)})"
            val summary = if (autoOrderStatus.isNotBlank()) "$baseSummary\n$autoOrderStatus" else baseSummary
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                notifId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(notifId, notification)
        }
    }
}
