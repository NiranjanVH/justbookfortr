package com.example.data.scanner

import android.Manifest
import android.app.AlarmManager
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
import com.example.data.api.TelegramApiClient
import com.example.data.preferences.AppPreferences
import com.example.service.BackgroundScanJobService
import com.example.service.ScheduledScanReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

object ScheduledScannerManager {

    private const val TAG = "ScheduledScannerMgr"
    private const val ALARM_REQUEST_CODE = 6001
    private const val ALERT_CHANNEL_ID = "anu_signal_alerts_channel"
    private const val ALERT_NOTIFICATION_ID = 1002

    private val scanMutex = Mutex()
    private val uiLiveScanActive = AtomicBoolean(false)
    private val istTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private val _config = MutableStateFlow(ScheduledScanConfig())
    val config: StateFlow<ScheduledScanConfig> = _config.asStateFlow()

    private val _status = MutableStateFlow(ScheduledScanStatus())
    val status: StateFlow<ScheduledScanStatus> = _status.asStateFlow()

    private val _discoveredSignalsFlow = MutableSharedFlow<List<DmiSignalSetup>>(extraBufferCapacity = 16)
    val discoveredSignalsFlow: SharedFlow<List<DmiSignalSetup>> = _discoveredSignalsFlow.asSharedFlow()

    @Volatile
    private var isInitialized = false

    fun init(context: Context) {
        if (isInitialized) return
        val prefs = AppPreferences(context.applicationContext)
        val savedConfig = prefs.getScheduledScanConfig()
        val pending = prefs.getPendingTelegramSignals()

        _config.value = savedConfig
        _status.value = ScheduledScanStatus(
            isRunning = false,
            pendingSignals = pending,
            lastRunTimeIst = prefs.lastScheduledRunTimeIst,
            lastRunDateIst = prefs.lastScheduledRunDateIst,
            lastTelegramSentTimeIst = prefs.lastTelegramSentTimeIst,
            nextScheduledTimeIst = nextScheduleLabel(savedConfig, prefs),
            statusMessage = prefs.lastScheduledStatusMessage
        )
        isInitialized = true
    }

    fun updateConfig(context: Context, newConfig: ScheduledScanConfig) {
        init(context)
        val appContext = context.applicationContext
        val previousRulesById = _config.value.rules.associateBy { it.id }
        val prefs = AppPreferences(appContext)
        val nowCal = Calendar.getInstance(istTimeZone)
        val currentMinutesIst = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        var triggerImmediateIntervalCheck = false

        val sanitizedRules = newConfig.rules.ifEmpty { listOf(ScheduledScanConfig.defaultMorningRule()) }.map { r ->
            val primaryTf = r.timeframe.trim().lowercase(Locale.US).ifBlank { "1d" }
            val cleanedTfs = (listOf(primaryTf) + r.timeframes.map { it.trim().lowercase(Locale.US) })
                .filter { it.isNotBlank() }
                .distinct()
            val finalTfs = if (r.requireConfluence) {
                if (cleanedTfs.size >= 2) {
                    cleanedTfs
                } else {
                    val secondary = if (primaryTf == "1d") "4h" else "1d"
                    listOf(primaryTf, secondary)
                }
            } else {
                listOf(primaryTf)
            }
            val normalizedModes = ScanTargetMode.normalizeModes(r.targetModes, r.targetMode)
            val normHours = r.effectiveRepeatHours.coerceIn(0, 24)
            val normMinutes = r.effectiveRepeatMinutes.coerceIn(0, 59)
            val totalRepeatMins = (normHours * 60 + normMinutes).coerceIn(0, 1499)
            val cleanedRule = r.copy(
                label = r.label.trim().ifBlank { "${r.timeframeDisplay} EMA${r.emaPeriod}" },
                hourIst = r.hourIst.coerceIn(0, 23),
                minuteIst = r.minuteIst.coerceIn(0, 59),
                repeatIntervalMinutes = totalRepeatMins,
                repeatHours = normHours,
                repeatMinutes = normMinutes,
                timeframe = primaryTf,
                requireConfluence = r.requireConfluence && finalTfs.size >= 2,
                timeframes = finalTfs,
                emaPeriod = r.emaPeriod.coerceIn(2, 500),
                targetMode = normalizedModes.firstOrNull() ?: r.targetMode,
                targetModes = normalizedModes,
                topGainersCount = r.topGainersCount.coerceIn(1, 100),
                topLosersCount = r.topLosersCount.coerceIn(1, 100),
                topVolumeCount = r.topVolumeCount.coerceIn(5, 300),
                tpPercent = r.tpPercent.coerceIn(0.05, 100.0),
                slPercent = r.slPercent.coerceIn(0.05, 100.0)
            )
            val prev = previousRulesById[cleanedRule.id]
            val newTargetMin = cleanedRule.hourIst * 60 + cleanedRule.minuteIst
            val scheduleChanged = prev == null ||
                prev.hourIst != cleanedRule.hourIst ||
                prev.minuteIst != cleanedRule.minuteIst ||
                prev.effectiveRepeatHours != cleanedRule.effectiveRepeatHours ||
                prev.effectiveRepeatMinutes != cleanedRule.effectiveRepeatMinutes ||
                (!prev.isEnabled && cleanedRule.isEnabled)
            if (cleanedRule.isIntervalMode) {
                if (scheduleChanged) {
                    val nowMs = nowCal.timeInMillis
                    val baselineSlot = computeLatestAlignedSlotEpoch(cleanedRule, nowMs) ?: nowMs
                    prefs.setRuleLastRunEpochMs(cleanedRule.id, baselineSlot)
                    if (newConfig.isEnabled && cleanedRule.isEnabled) {
                        triggerImmediateIntervalCheck = true
                    }
                }
            } else if (scheduleChanged && newTargetMin >= currentMinutesIst) {
                prefs.setRuleLastRunDateIst(cleanedRule.id, "")
            }
            cleanedRule
        }

        val sanitized = newConfig.copy(
            minSignalsToSend = newConfig.minSignalsToSend.coerceIn(1, 50),
            telegramBotToken = newConfig.telegramBotToken.trim(),
            telegramChatId = newConfig.telegramChatId.trim(),
            autoSendLiveScanToTelegram = newConfig.autoSendLiveScanToTelegram,
            rules = sanitizedRules
        )

        prefs.saveScheduledScanConfig(sanitized)
        _config.value = sanitized
        _status.update {
            it.copy(
                nextScheduledTimeIst = nextScheduleLabel(sanitized, prefs)
            )
        }
        if (prefs.isBackgroundServiceEnabled) {
            scheduleDailyAlarm(appContext)
            if (triggerImmediateIntervalCheck) {
                BackgroundScanJobService.scheduleImmediateCheck(appContext)
            }
        } else {
            cancelDailyAlarm(appContext)
        }
    }

    private fun nextScheduleLabel(cfg: ScheduledScanConfig, prefs: AppPreferences? = null): String {
        val enabled = cfg.activeRules
        if (!cfg.isEnabled || enabled.isEmpty()) return "Disabled"
        val next = computeNextTriggerRuleAndTime(
            rules = enabled,
            nowEpochMs = System.currentTimeMillis(),
            lastRunEpochLookup = { id -> prefs?.getRuleLastRunEpochMs(id) ?: 0L }
        ) ?: return "Disabled"
        val (rule, triggerMs) = next
        return if (rule.isIntervalMode) {
            val sdf = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = istTimeZone }
            "${rule.frequencyDisplay} • ${sdf.format(java.util.Date(triggerMs))} IST"
        } else {
            "${rule.formattedTimeIst} (${rule.timeframeDisplay})"
        }
    }

    internal fun computeLatestAlignedSlotEpoch(
        rule: ScheduleRule,
        referenceEpochMs: Long
    ): Long? {
        if (!rule.isIntervalMode) return null
        val hStep = rule.effectiveRepeatHours
        val mStep = rule.effectiveRepeatMinutes
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = referenceEpochMs }

        return if (hStep > 0) {
            cal.set(Calendar.MINUTE, mStep.coerceIn(0, 59))
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis > referenceEpochMs) {
                cal.add(Calendar.HOUR_OF_DAY, -1)
            }
            var guard = 0
            while (cal.get(Calendar.HOUR_OF_DAY) % hStep != 0 && guard < 24) {
                cal.add(Calendar.HOUR_OF_DAY, -1)
                guard++
            }
            cal.timeInMillis
        } else {
            val stepMin = mStep.coerceIn(1, 59)
            val minOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val alignedMin = (minOfDay / stepMin) * stepMin
            cal.set(Calendar.HOUR_OF_DAY, alignedMin / 60)
            cal.set(Calendar.MINUTE, alignedMin % 60)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis
        }
    }

    internal fun computeNextAlignedSlotEpoch(
        rule: ScheduleRule,
        afterEpochMs: Long
    ): Long? {
        if (!rule.isIntervalMode) return null
        val hStep = rule.effectiveRepeatHours
        val mStep = rule.effectiveRepeatMinutes
        val cal = Calendar.getInstance(istTimeZone).apply { timeInMillis = afterEpochMs }

        return if (hStep > 0) {
            cal.set(Calendar.MINUTE, mStep.coerceIn(0, 59))
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= afterEpochMs) {
                cal.add(Calendar.HOUR_OF_DAY, 1)
            }
            var guard = 0
            while (cal.get(Calendar.HOUR_OF_DAY) % hStep != 0 && guard < 24) {
                cal.add(Calendar.HOUR_OF_DAY, 1)
                guard++
            }
            cal.timeInMillis
        } else {
            val stepMin = mStep.coerceIn(1, 59)
            val minOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val nextAlignedMin = ((minOfDay / stepMin) + 1) * stepMin
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.MINUTE, nextAlignedMin)
            cal.timeInMillis
        }
    }

    internal fun computeNextTriggerRuleAndTime(
        rules: List<ScheduleRule>,
        nowEpochMs: Long = System.currentTimeMillis(),
        lastRunEpochLookup: (String) -> Long = { 0L }
    ): Pair<ScheduleRule, Long>? {
        if (rules.isEmpty()) return null
        var bestRule: ScheduleRule? = null
        var bestTime = Long.MAX_VALUE

        for (rule in rules) {
            val candidateMillis = if (rule.isIntervalMode) {
                val lastRun = lastRunEpochLookup(rule.id)
                val refMs = if (lastRun > 0L) maxOf(nowEpochMs, lastRun + 20_000L) else nowEpochMs
                computeNextAlignedSlotEpoch(rule, refMs) ?: (nowEpochMs + 60_000L)
            } else {
                val target = Calendar.getInstance(istTimeZone).apply {
                    timeInMillis = nowEpochMs
                    set(Calendar.HOUR_OF_DAY, rule.hourIst.coerceIn(0, 23))
                    set(Calendar.MINUTE, rule.minuteIst.coerceIn(0, 59))
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (target.timeInMillis <= nowEpochMs) {
                    target.add(Calendar.DAY_OF_MONTH, 1)
                }
                target.timeInMillis
            }
            if (candidateMillis < bestTime) {
                bestTime = candidateMillis
                bestRule = rule
            }
        }
        return bestRule?.let { it to bestTime }
    }

    fun cancelDailyAlarm(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appContext, ScheduledScanReceiver::class.java).apply {
            action = ScheduledScanReceiver.ACTION_SCHEDULED_SCAN
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    fun scheduleDailyAlarm(context: Context) {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        if (!prefs.isBackgroundServiceEnabled) {
            cancelDailyAlarm(appContext)
            return
        }

        val cfg = _config.value
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        val intent = Intent(appContext, ScheduledScanReceiver::class.java).apply {
            action = ScheduledScanReceiver.ACTION_SCHEDULED_SCAN
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val enabledRules = cfg.activeRules
        if (!cfg.isEnabled || enabledRules.isEmpty()) {
            alarmManager.cancel(pendingIntent)
            Log.i(TAG, "Scheduled scan disabled or no active rules; alarm cancelled.")
            return
        }

        val next = computeNextTriggerRuleAndTime(
            rules = enabledRules,
            nowEpochMs = System.currentTimeMillis(),
            lastRunEpochLookup = { id -> prefs.getRuleLastRunEpochMs(id) }
        ) ?: return
        val (nextRule, triggerAtMillis) = next

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                    BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
            Log.i(
                TAG,
                "Armed next alarm for rule '${nextRule.label}' (${nextRule.formattedTimeIst}, ${nextRule.timeframe}) at epoch=$triggerAtMillis"
            )
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm permission unavailable, falling back to inexact alarm: ${se.message}")
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
            BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule alarm", e)
        }
    }

    fun setUiLiveScanActive(active: Boolean) {
        uiLiveScanActive.set(active)
    }

    fun isUiLiveScanActive(): Boolean = uiLiveScanActive.get()

    internal fun resolveDueCycleDateIst(
        rule: ScheduleRule,
        currentMinutesIst: Int,
        todayIst: String,
        yesterdayIst: String,
        lastRunDateIst: String,
        isFromAlarm: Boolean
    ): String? {
        val targetMinutes = rule.hourIst * 60 + rule.minuteIst
        val minOffset = if (isFromAlarm) -1 else 0
        val maxWindowMinutes = if (isFromAlarm) 180 else 60
        val diff = currentMinutesIst - targetMinutes
        if (diff in minOffset..maxWindowMinutes && lastRunDateIst != todayIst) {
            return todayIst
        }
        val wrappedDiff = diff + 1440
        if (diff < minOffset && wrappedDiff in 0..maxWindowMinutes && lastRunDateIst != yesterdayIst) {
            return yesterdayIst
        }
        return null
    }

    internal fun isIntervalRuleDue(
        rule: ScheduleRule,
        nowEpochMs: Long,
        lastRunEpochMs: Long,
        isFromAlarm: Boolean
    ): Boolean {
        if (!rule.isIntervalMode) return false
        val alarmJitterMs = if (isFromAlarm) 15_000L else 0L
        val activeSlot = computeLatestAlignedSlotEpoch(rule, nowEpochMs + alarmJitterMs) ?: return false
        val stepIntervalMs = if (rule.effectiveRepeatHours > 0) {
            rule.effectiveRepeatHours * 3_600_000L
        } else {
            rule.effectiveRepeatMinutes.coerceIn(1, 59) * 60_000L
        }
        val graceMs = minOf(stepIntervalMs / 2L, 15 * 60_000L).coerceAtLeast(60_000L)
        val withinSlotWindow = nowEpochMs >= (activeSlot - alarmJitterMs) && nowEpochMs <= (activeSlot + graceMs)
        if (!withinSlotWindow) return false
        return lastRunEpochMs < (activeSlot - 20_000L)
    }

    /**
     * Checks whether any schedule rule is currently due and runs it.
     * Returns true ONLY if due rules encountered a transient failure and should be retried by JobScheduler.
     */
    suspend fun checkAndRunIfDue(context: Context, isFromAlarm: Boolean = false): Boolean {
        init(context)
        if (_status.value.isRunning || scanMutex.isLocked) return false

        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        if (!prefs.isBackgroundServiceEnabled) return false

        val cfg = prefs.getScheduledScanConfig()
        val enabledRules = cfg.activeRules
        if (!cfg.isEnabled || enabledRules.isEmpty()) return false

        val nowCal = Calendar.getInstance(istTimeZone)
        val nowMs = nowCal.timeInMillis
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = istTimeZone }
        val todayIst = dateFmt.format(nowCal.time)
        val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
        val yesterdayIst = dateFmt.format(yesterdayCal.time)
        val currentMinutesIst = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

        val dueRules = enabledRules.filter { rule ->
            if (rule.isIntervalMode) {
                isIntervalRuleDue(
                    rule = rule,
                    nowEpochMs = nowMs,
                    lastRunEpochMs = prefs.getRuleLastRunEpochMs(rule.id),
                    isFromAlarm = isFromAlarm
                )
            } else {
                resolveDueCycleDateIst(
                    rule = rule,
                    currentMinutesIst = currentMinutesIst,
                    todayIst = todayIst,
                    yesterdayIst = yesterdayIst,
                    lastRunDateIst = prefs.getRuleLastRunDateIst(rule.id),
                    isFromAlarm = isFromAlarm
                ) != null
            }
        }

        if (dueRules.isNotEmpty()) {
            val succeeded = executeScheduledScan(
                context = appContext,
                isManualTrigger = false,
                scannerRules = prefs.getScannerConfig(),
                specificRules = dueRules
            )
            scheduleDailyAlarm(appContext)
            return !succeeded
        }
        return false
    }

    internal fun isConfluenceSignal(signal: DmiSignalSetup): Boolean {
        return signal.isConfluence || signal.matchedTimeframes.size >= 2 || signal.timeframe.contains("+")
    }

    internal fun isConfluenceQueued(signal: QueuedTelegramSignal): Boolean {
        return signal.timeframe.contains("+")
    }

    internal fun mergeSignalsPreferringConfluence(
        targetBySymbol: LinkedHashMap<String, DmiSignalSetup>,
        candidates: List<DmiSignalSetup>,
        maxUniqueSymbols: Int = Int.MAX_VALUE
    ) {
        for (sig in candidates) {
            val key = sig.symbol.trim().uppercase(Locale.US)
            if (key.isEmpty()) continue
            val existing = targetBySymbol[key]
            if (existing != null) {
                val candidateConfluence = isConfluenceSignal(sig)
                val existingConfluence = isConfluenceSignal(existing)
                if (candidateConfluence || !existingConfluence) {
                    targetBySymbol[key] = sig
                }
            } else if (targetBySymbol.size < maxUniqueSymbols) {
                targetBySymbol[key] = sig
            }
        }
    }

    internal fun deduplicateBySymbolPreferringConfluence(signals: List<DmiSignalSetup>): List<DmiSignalSetup> {
        val deduped = linkedMapOf<String, DmiSignalSetup>()
        mergeSignalsPreferringConfluence(deduped, signals)
        return deduped.values.toList()
    }

    suspend fun executeScheduledScan(
        context: Context,
        isManualTrigger: Boolean,
        scannerRules: ScannerConfig = ScannerConfig(),
        repositoryOverride: DmiScannerRepository? = null,
        specificRules: List<ScheduleRule>? = null
    ): Boolean = withContext(Dispatchers.IO) {
        init(context)
        val appContext = context.applicationContext

        if (!scanMutex.tryLock()) {
            Log.i(TAG, "Scheduled scan already in progress, skipping duplicate invocation.")
            return@withContext false
        }

        try {
            val prefs = AppPreferences(appContext)
            val cfg = prefs.getScheduledScanConfig()
            val rulesToRun = (specificRules ?: cfg.activeRules.ifEmpty { cfg.rules })

            if (rulesToRun.isEmpty()) {
                val msg = "No active schedule rules enabled."
                prefs.lastScheduledStatusMessage = msg
                _status.update { it.copy(isRunning = false, statusMessage = msg) }
                return@withContext false
            }

            _config.value = cfg
            val repo = repositoryOverride ?: DmiScannerRepository(appContext)
            val todayIst = DmiSignalSetup.getCurrentIstDate()
            val nowCal = Calendar.getInstance(istTimeZone)
            val currentMinutesIst = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

            val allDiscoveredBySymbol = linkedMapOf<String, DmiSignalSetup>()
            val newQueuedByKey = linkedMapOf<String, QueuedTelegramSignal>()
            var lastError: String? = null

            for (rule in rulesToRun) {
                val slotNumber = cfg.rules.indexOfFirst { it.id == rule.id }.let { if (it >= 0) it + 1 else 1 }
                val slotSourceLabel = "Slot #$slotNumber: ${rule.label} (${rule.frequencyDisplay})"
                val primaryTf = rule.timeframe.trim().lowercase(Locale.US).ifBlank { "1d" }
                val tfs = rule.effectiveTimeframes
                val isConfluence = rule.requireConfluence && tfs.size >= 2
                _status.update {
                    it.copy(
                        isRunning = true,
                        nextScheduledTimeIst = nextScheduleLabel(cfg, prefs),
                        statusMessage = "Running Slot #$slotNumber '${rule.label}' (${rule.timeframeDisplay} • EMA ${rule.emaPeriod} • ${rule.targetSummary})..."
                    )
                }

                val ruleTargetModes = rule.effectiveTargetModes
                val effectiveScanConfig = scannerRules.copy(
                    scanTargetMode = ruleTargetModes.firstOrNull() ?: rule.targetMode,
                    scanTargetModes = ruleTargetModes,
                    topSymbolsCount = rule.topVolumeCount,
                    topGainersCount = rule.topGainersCount,
                    topLosersCount = rule.topLosersCount,
                    timeframes = tfs,
                    requireMultiTimeframeConfluence = isConfluence
                )

                val targetResult = repo.getTargetTickers(effectiveScanConfig)
                val tickers = targetResult.tickers

                if (tickers.isEmpty()) {
                    lastError = targetResult.errorMessage
                        ?: "Failed to fetch CoinDCX Futures 24h change list for Slot #$slotNumber (${rule.label})."
                    continue
                }

                val targetSignalLimit = cfg.minSignalsToSend.coerceIn(1, 50)
                val semaphore = Semaphore(4)
                val ruleFoundBySymbol = linkedMapOf<String, DmiSignalSetup>()
                var scannedCount = 0

                for (chunk in tickers.chunked(4)) {
                    if (ruleFoundBySymbol.size >= targetSignalLimit) break
                    val chunkResults = coroutineScope {
                        chunk.map { ticker ->
                            async {
                                semaphore.withPermit {
                                    try {
                                        repo.scanSymbol(
                                            symbol = ticker.symbol,
                                            coinDcxPair = ticker.coinDcxPair,
                                            timeframes = tfs,
                                            config = effectiveScanConfig,
                                            dayChangePercent = ticker.priceChangePercent,
                                            scheduledConfig = cfg,
                                            ruleOverride = rule,
                                            includePrimaryTimeframe = if (isConfluence) primaryTf else null
                                        )
                                    } catch (_: Exception) {
                                        emptyList()
                                    }
                                }
                            }
                        }.awaitAll().flatten()
                    }
                    scannedCount += chunk.size
                    mergeSignalsPreferringConfluence(
                        targetBySymbol = ruleFoundBySymbol,
                        candidates = chunkResults,
                        maxUniqueSymbols = targetSignalLimit
                    )
                    _status.update {
                        it.copy(
                            isRunning = true,
                            nextScheduledTimeIst = nextScheduleLabel(cfg, prefs),
                            statusMessage = "Scanning Slot #$slotNumber '${rule.label}': $scannedCount/${tickers.size} • ${ruleFoundBySymbol.size}/$targetSignalLimit symbol(s)..."
                        )
                    }
                    if (ruleFoundBySymbol.size >= targetSignalLimit) break
                }

                val ruleFound = ruleFoundBySymbol.values.map { it.copy(sourceLabel = slotSourceLabel) }
                mergeSignalsPreferringConfluence(allDiscoveredBySymbol, ruleFound)

                for (sig in ruleFound) {
                    val key = "${rule.id}::${sig.symbol.trim().uppercase(Locale.US)}"
                    val queued = QueuedTelegramSignal(
                        symbol = sig.symbol,
                        coinDcxPair = sig.coinDcxPair,
                        timeframe = sig.timeframe.uppercase(Locale.US),
                        dmiStatus = sig.dmiStatus,
                        signalType = sig.signalType,
                        currentPrice = sig.currentPrice,
                        entryEma = sig.entryEma,
                        emaPeriod = sig.emaPeriod,
                        tpPrice = sig.tpPrice,
                        slPrice = sig.calculatedSlPrice,
                        dmiCandleSl = sig.sl,
                        adx = sig.adx,
                        rsi = sig.rsi,
                        dayChangePercent = sig.dayChangePercent,
                        dateIst = todayIst,
                        timestampIst = sig.timestampIst,
                        tpPercent = rule.tpPercent,
                        slPercent = rule.slPercent,
                        ruleLabel = rule.label,
                        ruleId = rule.id,
                        ruleSlotNumber = slotNumber,
                        ruleFrequency = rule.frequencyDisplay,
                        ruleTargetSummary = rule.targetSummary
                    )
                    val existingItem = newQueuedByKey[key]
                    if (existingItem == null || isConfluenceQueued(queued) || !isConfluenceQueued(existingItem)) {
                        newQueuedByKey[key] = queued
                    }
                }

                if (rule.isIntervalMode) {
                    val nowExecMs = System.currentTimeMillis()
                    val activeSlot = computeLatestAlignedSlotEpoch(rule, nowExecMs + 15_000L) ?: nowExecMs
                    prefs.setRuleLastRunEpochMs(rule.id, maxOf(nowExecMs, activeSlot))
                } else {
                    val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = istTimeZone }
                    val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
                    val yesterdayIst = dateFmt.format(yesterdayCal.time)
                    val targetMinutesIst = rule.hourIst * 60 + rule.minuteIst
                    val cycleDate = resolveDueCycleDateIst(
                        rule = rule,
                        currentMinutesIst = currentMinutesIst,
                        todayIst = todayIst,
                        yesterdayIst = yesterdayIst,
                        lastRunDateIst = "",
                        isFromAlarm = true
                    ) ?: todayIst
                    if (!isManualTrigger || currentMinutesIst >= targetMinutesIst) {
                        prefs.setRuleLastRunDateIst(rule.id, cycleDate)
                    }
                }
            }

            val allDiscoveredSignals = allDiscoveredBySymbol.values.toList()
            val newQueuedSignals = newQueuedByKey.values.toList()

            if (allDiscoveredSignals.isNotEmpty()) {
                repo.addDiscoveredSignals(allDiscoveredSignals)
                _discoveredSignalsFlow.tryEmit(allDiscoveredSignals)
            }

            val nowTimestampIst = DmiSignalSetup.getCurrentIstTimestamp()
            prefs.lastScheduledRunTimeIst = nowTimestampIst
            prefs.lastScheduledRunDateIst = todayIst

            if (lastError != null && allDiscoveredSignals.isEmpty() && newQueuedSignals.isEmpty()) {
                prefs.lastScheduledStatusMessage = lastError
                _status.update {
                    it.copy(
                        isRunning = false,
                        lastRunTimeIst = nowTimestampIst,
                        lastRunDateIst = todayIst,
                        statusMessage = lastError
                    )
                }
                return@withContext false
            }

            val existingQueue = prefs.getPendingTelegramSignals().toMutableList()
            for (item in newQueuedSignals) {
                val itemConfluence = isConfluenceQueued(item)
                val sameSlotPredicate: (QueuedTelegramSignal) -> Boolean = { existing ->
                    val sameRule = (existing.ruleId.isNotBlank() && existing.ruleId == item.ruleId) ||
                        (existing.ruleId.isBlank() && existing.ruleLabel == item.ruleLabel)
                    sameRule &&
                        existing.symbol.equals(item.symbol, ignoreCase = true) &&
                        existing.dateIst == item.dateIst
                }
                val hasConfluenceSameDay = !itemConfluence && existingQueue.any {
                    sameSlotPredicate(it) && isConfluenceQueued(it)
                }
                if (hasConfluenceSameDay) continue

                existingQueue.removeAll(sameSlotPredicate)
                existingQueue.add(item)
            }

            var lastSentTime = prefs.lastTelegramSentTimeIst
            val finalStatusMsg: String
            val finalQueue: List<QueuedTelegramSignal>

            if (existingQueue.isNotEmpty()) {
                if (cfg.telegramBotToken.isNotBlank() && cfg.telegramChatId.isNotBlank()) {
                    val sendResult = TelegramApiClient.sendSignalsBatch(
                        botToken = cfg.telegramBotToken,
                        chatId = cfg.telegramChatId,
                        signals = existingQueue,
                        config = cfg
                    )
                    if (sendResult.isSuccess) {
                        lastSentTime = nowTimestampIst
                        prefs.lastTelegramSentTimeIst = lastSentTime
                        finalQueue = emptyList()
                        prefs.savePendingTelegramSignals(finalQueue)
                        finalStatusMsg = "Sent ${existingQueue.size} signal(s) to Telegram at $nowTimestampIst IST."
                        notifyTelegramSent(
                            context = appContext,
                            count = existingQueue.size,
                            symbolsPreview = existingQueue.joinToString(", ") { "${it.symbol}(${it.timeframe})" }
                        )
                    } else {
                        finalQueue = existingQueue
                        prefs.savePendingTelegramSignals(finalQueue)
                        val err = sendResult.exceptionOrNull()?.message ?: "Unknown error"
                        finalStatusMsg = "Telegram error ($err). ${finalQueue.size} signal(s) queued."
                    }
                } else {
                    finalQueue = existingQueue
                    prefs.savePendingTelegramSignals(finalQueue)
                    finalStatusMsg = "${finalQueue.size} signal(s) ready — add Telegram Token & Chat ID in Settings."
                }
            } else {
                finalQueue = emptyList()
                prefs.savePendingTelegramSignals(finalQueue)
                finalStatusMsg = "Scan complete at $nowTimestampIst IST — 0 signals found."
            }

            prefs.lastScheduledStatusMessage = finalStatusMsg
            _status.update {
                it.copy(
                    isRunning = false,
                    pendingSignals = finalQueue,
                    lastRunTimeIst = nowTimestampIst,
                    lastRunDateIst = todayIst,
                    lastTelegramSentTimeIst = lastSentTime,
                    nextScheduledTimeIst = nextScheduleLabel(cfg, prefs),
                    statusMessage = finalStatusMsg
                )
            }
            if (prefs.isBackgroundServiceEnabled) {
                scheduleDailyAlarm(appContext)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Scheduled scan failed", e)
            val errMsg = "Scheduled scan error: ${e.message ?: "Unknown error"}"
            prefsOrNull(appContext)?.lastScheduledStatusMessage = errMsg
            _status.update {
                it.copy(
                    isRunning = false,
                    statusMessage = errMsg
                )
            }
            false
        } finally {
            scanMutex.unlock()
        }
    }

    suspend fun sendPendingSignalsNow(context: Context): Result<Int> = withContext(Dispatchers.IO) {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val cfg = prefs.getScheduledScanConfig()
        val pending = prefs.getPendingTelegramSignals()

        if (pending.isEmpty()) {
            return@withContext Result.failure(Exception("No queued signals to send."))
        }
        if (cfg.telegramBotToken.isBlank() || cfg.telegramChatId.isBlank()) {
            return@withContext Result.failure(Exception("Enter Telegram Bot Token & Chat ID in Settings first."))
        }

        val res = TelegramApiClient.sendSignalsBatch(
            botToken = cfg.telegramBotToken,
            chatId = cfg.telegramChatId,
            signals = pending,
            config = cfg
        )
        if (res.isSuccess) {
            val nowIst = DmiSignalSetup.getCurrentIstTimestamp()
            prefs.savePendingTelegramSignals(emptyList())
            prefs.lastTelegramSentTimeIst = nowIst
            val msg = "Sent ${pending.size} queued signal(s) to Telegram at $nowIst IST."
            prefs.lastScheduledStatusMessage = msg
            _status.update {
                it.copy(
                    pendingSignals = emptyList(),
                    lastTelegramSentTimeIst = nowIst,
                    statusMessage = msg
                )
            }
        } else {
            val errMsg = "Telegram send failed: ${res.exceptionOrNull()?.message ?: "Unknown error"}"
            prefs.lastScheduledStatusMessage = errMsg
            _status.update { it.copy(statusMessage = errMsg) }
        }
        res
    }

    fun clearPendingSignals(context: Context) {
        init(context)
        val prefs = AppPreferences(context.applicationContext)
        prefs.savePendingTelegramSignals(emptyList())
        val msg = "Cleared Telegram signal queue."
        prefs.lastScheduledStatusMessage = msg
        _status.update {
            it.copy(
                pendingSignals = emptyList(),
                statusMessage = msg
            )
        }
    }

    suspend fun sendTestTelegramMessage(
        botToken: String,
        chatId: String,
        config: ScheduledScanConfig
    ): Result<Unit> {
        val rulesSummary = config.activeRules.mapIndexed { idx, r ->
            val confTag = if (r.requireConfluence) " [Confluence]" else ""
            "• Slot #${idx + 1}: ${r.label} | ${r.frequencyDisplay} | ${r.timeframeDisplay}$confTag | EMA ${r.emaPeriod} | ${r.targetSummary}"
        }.joinToString("\n").ifBlank { "• No active rules enabled" }

        val testText = buildString {
            appendLine("✅ <b>Anu Scanner Telegram Connected!</b>")
            appendLine("🕒 <b>Active Schedules (${config.activeRules.size}):</b>")
            appendLine(rulesSummary)
            appendLine("📦 Min Batch Signals: <b>${config.minSignalsToSend}</b>")
        }
        return TelegramApiClient.sendMessage(botToken, chatId, testText)
    }

    suspend fun sendLiveSignalsIfEnabled(
        context: Context,
        discovered: List<DmiSignalSetup>
    ) = withContext(Dispatchers.IO) {
        if (discovered.isEmpty()) return@withContext
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        val cfg = prefs.getScheduledScanConfig()
        if (!cfg.autoSendLiveScanToTelegram) return@withContext
        if (cfg.telegramBotToken.isBlank() || cfg.telegramChatId.isBlank()) return@withContext

        val todayIst = DmiSignalSetup.getCurrentIstDate()
        val deduped = deduplicateBySymbolPreferringConfluence(discovered)
        val keyMap = deduped.associateBy { sig ->
            "${sig.symbol}_${sig.timeframe.uppercase(Locale.US)}_${sig.signalType}"
        }
        val unsentKeys = prefs.filterUnsentLiveSignalsToday(keyMap.keys.toList(), todayIst)
        if (unsentKeys.isEmpty()) return@withContext

        val scannerCfg = prefs.getScannerConfig()
        val liveListSummary = ScanTargetMode.summarize(
            modes = scannerCfg.effectiveTargetModes,
            topGainersCount = scannerCfg.topGainersCount,
            topLosersCount = scannerCfg.topLosersCount,
            topVolumeCount = scannerCfg.topSymbolsCount
        )
        val liveFreqLabel = if (scannerCfg.isAutoScanEnabled) {
            "Live Auto-Loop (${scannerCfg.scanIntervalSeconds}s)"
        } else {
            "Manual Live Scan"
        }

        val toSendSignals = unsentKeys.mapNotNull { keyMap[it] }
        val queuedItems = toSendSignals.map { sig ->
            QueuedTelegramSignal(
                symbol = sig.symbol,
                coinDcxPair = sig.coinDcxPair,
                timeframe = sig.timeframe.uppercase(Locale.US),
                dmiStatus = sig.dmiStatus,
                signalType = sig.signalType,
                currentPrice = sig.currentPrice,
                entryEma = sig.entryEma,
                emaPeriod = sig.emaPeriod,
                tpPrice = sig.tpPrice,
                slPrice = sig.calculatedSlPrice,
                dmiCandleSl = sig.sl,
                adx = sig.adx,
                rsi = sig.rsi,
                dayChangePercent = sig.dayChangePercent,
                dateIst = todayIst,
                timestampIst = sig.timestampIst,
                tpPercent = cfg.tpPercent,
                slPercent = cfg.slPercent,
                ruleLabel = "Live Scanner",
                ruleId = "live_scanner",
                ruleSlotNumber = 0,
                ruleFrequency = liveFreqLabel,
                ruleTargetSummary = liveListSummary
            )
        }

        val res = TelegramApiClient.sendSignalsBatch(
            botToken = cfg.telegramBotToken,
            chatId = cfg.telegramChatId,
            signals = queuedItems,
            config = cfg
        )
        if (res.isSuccess) {
            prefs.markLiveSignalsSentToday(unsentKeys.toList(), todayIst)
            val nowIst = DmiSignalSetup.getCurrentIstTimestamp()
            prefs.lastTelegramSentTimeIst = nowIst
            val msg = "Sent ${queuedItems.size} live signal(s) to Telegram at $nowIst IST."
            prefs.lastScheduledStatusMessage = msg
            _status.update {
                it.copy(
                    lastTelegramSentTimeIst = nowIst,
                    statusMessage = msg
                )
            }
            notifyTelegramSent(
                context = appContext,
                count = queuedItems.size,
                symbolsPreview = queuedItems.joinToString(", ") { "${it.symbol}(${it.timeframe})" }
            )
        } else {
            val err = res.exceptionOrNull()?.message ?: "Unknown error"
            val msg = "Live Telegram error: $err"
            prefs.lastScheduledStatusMessage = msg
            _status.update { it.copy(statusMessage = msg) }
        }
    }

    /**
     * Runs a live scanner pass from background services (TrailingForegroundService / JobService)
     * when the user enabled Loop scanning and BG: ON, then auto-sends newly found signals to Telegram.
     */
    suspend fun executeLiveBackgroundScan(context: Context): Boolean = withContext(Dispatchers.IO) {
        init(context)
        val appContext = context.applicationContext
        val prefs = AppPreferences(appContext)
        if (!prefs.isBackgroundServiceEnabled) return@withContext false

        val scannerCfg = prefs.getScannerConfig()
        if (!scannerCfg.isAutoScanEnabled) return@withContext false

        if (!scanMutex.tryLock()) {
            return@withContext false
        }

        try {
            val schedCfg = prefs.getScheduledScanConfig()
            val repo = DmiScannerRepository(appContext)
            val targetResult = repo.getTargetTickers(scannerCfg)
            val tickers = targetResult.tickers
            if (tickers.isEmpty()) {
                return@withContext false
            }

            val semaphore = Semaphore(4)
            val discovered = mutableListOf<DmiSignalSetup>()

            for (chunk in tickers.chunked(4)) {
                val chunkFound = coroutineScope {
                    chunk.map { ticker ->
                        async {
                            semaphore.withPermit {
                                try {
                                    repo.scanSymbol(
                                        symbol = ticker.symbol,
                                        coinDcxPair = ticker.coinDcxPair,
                                        timeframes = scannerCfg.timeframes,
                                        config = scannerCfg,
                                        dayChangePercent = ticker.priceChangePercent,
                                        scheduledConfig = schedCfg
                                    )
                                } catch (_: Exception) {
                                    emptyList()
                                }
                            }
                        }
                    }.awaitAll().flatten()
                }
                discovered.addAll(chunkFound)
            }

            val dedupedDiscovered = deduplicateBySymbolPreferringConfluence(discovered)
                .map { it.copy(sourceLabel = "Live Scanner") }
            if (dedupedDiscovered.isNotEmpty()) {
                repo.addDiscoveredSignals(dedupedDiscovered)
                _discoveredSignalsFlow.tryEmit(dedupedDiscovered)
                sendLiveSignalsIfEnabled(appContext, dedupedDiscovered)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Background live loop scan error: ${e.message}")
            false
        } finally {
            scanMutex.unlock()
        }
    }

    private fun notifyTelegramSent(context: Context, count: Int, symbolsPreview: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Anu Telegram Signal Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Confirms when Anu sends scanned trading signals to Telegram"
                }
                manager.createNotificationChannel(channel)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingOpen = PendingIntent.getActivity(
                context,
                ALERT_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Sent $count Signal(s) to Telegram")
                .setContentText(symbolsPreview)
                .setStyle(NotificationCompat.BigTextStyle().bigText(symbolsPreview))
                .setContentIntent(pendingOpen)
                .setAutoCancel(true)
                .build()

            manager.notify(ALERT_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // ignore notification failure
        }
    }

    fun reloadFromPrefs(context: Context) {
        val prefs = AppPreferences(context.applicationContext)
        val savedConfig = prefs.getScheduledScanConfig()
        val pending = prefs.getPendingTelegramSignals()
        _config.value = savedConfig
        _status.update {
            it.copy(
                pendingSignals = pending,
                nextScheduledTimeIst = nextScheduleLabel(savedConfig, prefs),
                statusMessage = prefs.lastScheduledStatusMessage
            )
        }
        isInitialized = true
    }

    private fun prefsOrNull(context: Context): AppPreferences? = try {
        AppPreferences(context)
    } catch (_: Exception) {
        null
    }
}
