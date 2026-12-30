package com.example.service

import android.app.ActivityManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.ScheduledScannerManager
import com.example.data.scanner.ZecStrategyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TrailingForegroundService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var loopJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        const val TAG = "TrailingFgService"
        const val CHANNEL_ID = "anu_trailing_bg_channel"
        const val CHANNEL_NAME = "Anu Trailing SL Service"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.example.service.action.START"
        const val ACTION_STOP = "com.example.service.action.STOP"
        const val ACTION_DISABLE_BG = "com.example.service.action.DISABLE_BG"
        const val ACTION_REFRESH_NOW = "com.example.service.action.REFRESH_NOW"

        internal fun shouldAllowForegroundStart(
            sdkInt: Int,
            isBackgroundEnabled: Boolean,
            isAlreadyRunning: Boolean,
            fromUi: Boolean,
            isProcessForeground: Boolean,
            isIgnoringBatteryOptimizations: Boolean,
            isBootCompleted: Boolean,
            allowExactAlarmTry: Boolean
        ): Boolean {
            if (!isBackgroundEnabled) return false
            if (isAlreadyRunning) return true
            if (fromUi || isProcessForeground) return true
            if (sdkInt < Build.VERSION_CODES.S) return true
            if (isBootCompleted && sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
            if (isIgnoringBatteryOptimizations) return true
            return allowExactAlarmTry
        }

        private fun isProcessForeground(): Boolean {
            return try {
                val info = ActivityManager.RunningAppProcessInfo()
                ActivityManager.getMyMemoryState(info)
                info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            } catch (_: Exception) {
                false
            }
        }

        private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
            return try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            } catch (_: Exception) {
                false
            }
        }

        fun startService(context: Context, fromUi: Boolean = false) {
            startInternal(
                context = context,
                action = ACTION_START,
                fromUi = fromUi,
                isBootCompleted = false,
                allowExactAlarmTry = false
            )
        }

        fun startIfAllowedFromBackground(
            context: Context,
            isBootCompleted: Boolean = false,
            allowExactAlarmTry: Boolean = false
        ) {
            startInternal(
                context = context,
                action = ACTION_START,
                fromUi = false,
                isBootCompleted = isBootCompleted,
                allowExactAlarmTry = allowExactAlarmTry
            )
        }

        private fun startInternal(
            context: Context,
            action: String,
            fromUi: Boolean,
            isBootCompleted: Boolean,
            allowExactAlarmTry: Boolean
        ) {
            val appContext = context.applicationContext
            val bgEnabled = AppPreferences(appContext).isBackgroundServiceEnabled
            val alreadyRunning = TrailingExecutionManager.isServiceRunning.value

            if (!bgEnabled) return
            if (action == ACTION_START && alreadyRunning) return

            val allowed = shouldAllowForegroundStart(
                sdkInt = Build.VERSION.SDK_INT,
                isBackgroundEnabled = bgEnabled,
                isAlreadyRunning = alreadyRunning,
                fromUi = fromUi,
                isProcessForeground = isProcessForeground(),
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(appContext),
                isBootCompleted = isBootCompleted,
                allowExactAlarmTry = allowExactAlarmTry
            )

            if (!allowed) {
                Log.d(
                    TAG,
                    "Skipping background startForegroundService (mAllowStartForeground restricted); relying on JobScheduler & AlarmManager."
                )
                BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
                return
            }

            val intent = Intent(appContext, TrailingForegroundService::class.java).apply {
                this.action = action
            }
            try {
                if (alreadyRunning) {
                    appContext.startService(intent)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w(
                        TAG,
                        "Foreground service start deferred by OS (background restriction); JobScheduler & AlarmManager remain active."
                    )
                    BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
                } else if (e is IllegalStateException) {
                    Log.w(TAG, "Service start skipped in background state: ${e.message}")
                    BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
                } else {
                    Log.w(TAG, "Failed to start TrailingForegroundService: ${e.message}")
                }
            }
        }

        fun stopService(context: Context) {
            val appContext = context.applicationContext
            TrailingExecutionManager.setServiceRunning(false)
            try {
                val intent = Intent(appContext, TrailingForegroundService::class.java)
                appContext.stopService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to stop TrailingForegroundService: ${e.message}")
            }
        }

        fun refreshNow(context: Context) {
            startInternal(
                context = context,
                action = ACTION_REFRESH_NOW,
                fromUi = true,
                isBootCompleted = false,
                allowExactAlarmTry = false
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        TrailingExecutionManager.init(applicationContext)
        ScheduledScannerManager.init(applicationContext)
        BtcScannerManager.init(applicationContext)
        ZecStrategyManager.init(applicationContext)

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Anu::TrailingBackgroundWakeLock"
        )?.apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START

        when (action) {
            ACTION_DISABLE_BG -> {
                Log.i(TAG, "Received ACTION_DISABLE_BG from notification")
                TrailingExecutionManager.setBackgroundServiceEnabled(applicationContext, false)
                stopTrailingLoop()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                Log.i(TAG, "Received ACTION_STOP")
                stopTrailingLoop()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_NOW -> {
                if (!AppPreferences(applicationContext).isBackgroundServiceEnabled) {
                    stopTrailingLoop()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!startForegroundNotification("Refreshing background scanner...")) {
                    stopTrailingLoop()
                    stopSelf()
                    return START_NOT_STICKY
                }
                TrailingExecutionManager.setServiceRunning(true)
                startTrailingLoop()
                serviceScope.launch {
                    try {
                        wakeLock?.acquire(150_000L)
                        val summary = runSyncCycle()
                        updateNotification(summary)
                    } finally {
                        try {
                            if (wakeLock?.isHeld == true) wakeLock?.release()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            ACTION_START -> {
                if (!AppPreferences(applicationContext).isBackgroundServiceEnabled) {
                    Log.i(TAG, "Background service disabled by user; refusing start")
                    stopTrailingLoop()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                Log.i(TAG, "Received ACTION_START")
                if (!startForegroundNotification("Background scanner & SL active...")) {
                    stopTrailingLoop()
                    stopSelf()
                    return START_NOT_STICKY
                }
                TrailingExecutionManager.setServiceRunning(true)
                startTrailingLoop()
            }
        }

        return START_STICKY
    }

    private fun startForegroundNotification(statusText: String): Boolean {
        val notification = buildNotification(statusText)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w(TAG, "startForeground rejected by OS (background restriction): ${e.message}")
            } else {
                Log.w(TAG, "Error calling startForeground: ${e.message}")
            }
            TrailingExecutionManager.setServiceRunning(false)
            BackgroundScanJobService.schedulePeriodicWatchdog(applicationContext)
            false
        }
    }

    @Volatile
    private var lastLiveLoopScanAtMs: Long = 0L

    private fun startTrailingLoop() {
        if (loopJob?.isActive == true) return

        loopJob = serviceScope.launch {
            Log.i(TAG, "Trailing loop coroutine started in background")
            while (isActive) {
                try {
                    // Keep partial wake lock held across the entire sync + scheduled/loop scan + Telegram send
                    wakeLock?.acquire(150_000L)
                    val summary = runSyncCycle()
                    updateNotification(summary)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.e(TAG, "Error in trailing loop", e)
                    updateNotification("Sync error: ${e.localizedMessage ?: "Unknown error"}")
                } finally {
                    try {
                        if (wakeLock?.isHeld == true) {
                            wakeLock?.release()
                        }
                    } catch (_: Exception) {
                        // ignore
                    }
                }

                val prefs = AppPreferences(applicationContext)
                val scannerCfg = prefs.getScannerConfig()
                val schedCfg = prefs.getScheduledScanConfig()
                val minRuleIntervalSecs = if (schedCfg.isEnabled) {
                    schedCfg.activeRules
                        .filter { it.isIntervalMode }
                        .minOfOrNull { rule ->
                            if (rule.effectiveRepeatHours > 0) 60 else (rule.effectiveRepeatMinutes * 60)
                        }
                } else {
                    null
                }
                val pollSecs = TrailingExecutionManager.getPollIntervalSeconds().coerceIn(3, 3600)
                val btcCfg = BtcScannerManager.config.value
                val zecCfg = ZecStrategyManager.config.value
                var waitSecs = pollSecs
                if (zecCfg.monitorEnabled) {
                    waitSecs = minOf(waitSecs, 10)
                } else if (schedCfg.autoScan15mEnabled || btcCfg.auto15mEnabled || btcCfg.auto1dEnabled || btcCfg.auto4hEnabled) {
                    waitSecs = minOf(waitSecs, 25)
                } else if (minRuleIntervalSecs != null) {
                    waitSecs = minOf(waitSecs, minRuleIntervalSecs.coerceIn(10, 45))
                }
                delay(waitSecs * 1000L)
            }
        }
    }

    private suspend fun runSyncCycle(): String {
        val appContext = applicationContext
        val prefs = AppPreferences(appContext)
        if (!prefs.isBackgroundServiceEnabled) {
            return "Background disabled"
        }

        try {
            ScheduledScannerManager.checkAndRunIfDue(appContext, isFromAlarm = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Scheduled scan check failed: ${e.message}")
        }

        try {
            BtcScannerManager.checkAndRunIfDue(appContext, isFromAlarm = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "BTC scan check failed: ${e.message}")
        }

        try {
            ZecStrategyManager.checkAndRunIfDue(appContext)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "ZEC 1m strategy check failed: ${e.message}")
        }

        /*
        // TEMPORARY COMMENT: Replaced arbitrary live loop scanning with fixed 15m+2m (:02/:17/:32/:47 IST) auto-scan
        val scannerCfg = prefs.getScannerConfig()
        if (scannerCfg.isAutoScanEnabled && !ScheduledScannerManager.isUiLiveScanActive()) {
            val nowMs = System.currentTimeMillis()
            val intervalMs = scannerCfg.scanIntervalSeconds.coerceIn(5, 300) * 1000L
            if (nowMs - lastLiveLoopScanAtMs >= intervalMs) {
                lastLiveLoopScanAtMs = nowMs
                try {
                    ScheduledScannerManager.executeLiveBackgroundScan(appContext)
                } catch (e: Exception) {
                    Log.w(TAG, "Background loop scan failed: ${e.message}")
                }
            }
        }
        */

        val status = ScheduledScannerManager.status.value
        val nextSched = status.nextScheduledTimeIst
        val btcCfg = BtcScannerManager.config.value
        val zecCfg = ZecStrategyManager.config.value
        val loopSuffix = buildString {
            if (prefs.getScheduledScanConfig().autoScan15mEnabled) append(" • 15m V2")
            if (btcCfg.auto15mEnabled || btcCfg.auto1dEnabled || btcCfg.auto4hEnabled) append(" • BTC")
            if (zecCfg.monitorEnabled) append(" • ZEC")
        }
        val tgSuffix = if (status.lastTelegramSentTimeIst != "--:--:--") " • TG ${status.lastTelegramSentTimeIst}" else ""

        if (prefs.apiKey.isBlank() || prefs.apiSecret.isBlank()) {
            return "BG Active$loopSuffix • Next: $nextSched$tgSuffix"
        }

        val result = TrailingExecutionManager.executeSync(
            context = appContext,
            isManual = false,
            forceApplySl = false
        )

        return when {
            result.errorMessage != null -> "Sync: ${result.errorMessage}$loopSuffix"
            result.plansCount == 0 -> "No open positions$loopSuffix • Next: $nextSched$tgSuffix"
            result.autoUpdatedCount > 0 -> "Auto-Updated SL (${result.autoUpdatedCount}/${result.plansCount}) | ${result.timestamp}"
            result.recommendedCount > 0 -> "${result.recommendedCount} manual SL pending | ${result.plansCount} active"
            else -> "${result.plansCount} positions active (SL optimal) | ${result.timestamp}"
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disableIntent = Intent(this, TrailingForegroundService::class.java).apply {
            action = ACTION_DISABLE_BG
        }
        val pendingDisable = PendingIntent.getService(
            this,
            1,
            disableIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Anu Background Active")
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disable", pendingDisable)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val notification = buildNotification(statusText)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

    private fun stopTrailingLoop() {
        loopJob?.cancel()
        loopJob = null
        TrailingExecutionManager.setServiceRunning(false)
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Anu trailing stop loss running continuously in the background"
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (AppPreferences(applicationContext).isBackgroundServiceEnabled) {
            Log.i(TAG, "Task removed while BG enabled; arming restart alarm & JobScheduler.")
            ScheduledScanReceiver.scheduleServiceRestart(applicationContext)
            BackgroundScanJobService.schedulePeriodicWatchdog(applicationContext)
            BackgroundScanJobService.scheduleImmediateCheck(applicationContext)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTrailingLoop()
        serviceScope.cancel()
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
