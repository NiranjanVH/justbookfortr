package com.example.service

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
        const val ACTION_REFRESH_NOW = "com.example.service.action.REFRESH_NOW"

        fun startService(context: Context) {
            try {
                val intent = Intent(context, TrailingForegroundService::class.java).apply {
                    action = ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start TrailingForegroundService", e)
            }
        }

        fun stopService(context: Context) {
            try {
                val intent = Intent(context, TrailingForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stop TrailingForegroundService", e)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        TrailingExecutionManager.init(applicationContext)

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Anu::TrailingBackgroundWakeLock"
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START

        when (action) {
            ACTION_STOP -> {
                Log.i(TAG, "Received ACTION_STOP")
                stopTrailingLoop()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_NOW -> {
                serviceScope.launch {
                    runSyncCycle()
                }
            }
            ACTION_START -> {
                Log.i(TAG, "Received ACTION_START")
                startForegroundNotification("Initializing Trailing SL loop...")
                TrailingExecutionManager.setServiceRunning(true)
                startTrailingLoop()
            }
        }

        return START_STICKY
    }

    private fun startForegroundNotification(statusText: String) {
        val notification = buildNotification(statusText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error calling startForeground", e)
        }
    }

    private fun startTrailingLoop() {
        if (loopJob?.isActive == true) return

        loopJob = serviceScope.launch {
            Log.i(TAG, "Trailing loop coroutine started in background")
            while (isActive) {
                try {
                    // Acquire partial wake lock briefly during network fetch so device doesn't sleep mid-request
                    wakeLock?.acquire(15000L) // max 15 seconds
                    val summary = runSyncCycle()
                    updateNotification(summary)
                } catch (e: Exception) {
                    Log.e(TAG, "Error in trailing loop", e)
                    updateNotification("Sync error: ${e.localizedMessage ?: "Unknown error"}")
                } finally {
                    try {
                        if (wakeLock?.isHeld == true) {
                            wakeLock?.release()
                        }
                    } catch (e: Exception) {
                        // ignore
                    }
                }

                val intervalSeconds = TrailingExecutionManager.getPollIntervalSeconds().coerceIn(3, 3600)
                delay(intervalSeconds * 1000L)
            }
        }
    }

    private suspend fun runSyncCycle(): String {
        val result = TrailingExecutionManager.executeSync(
            context = applicationContext,
            isManual = false,
            forceApplySl = false
        )

        return when {
            result.errorMessage != null -> "Failed: ${result.errorMessage}"
            result.plansCount == 0 -> "No open positions on CoinDCX (${result.timestamp})"
            result.autoUpdatedCount > 0 -> "Auto-Updated SL for ${result.autoUpdatedCount} pos | ${result.plansCount} active (${result.timestamp})"
            result.recommendedCount > 0 -> "${result.recommendedCount} manual SL pending | ${result.plansCount} active (${result.timestamp})"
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

        val stopIntent = Intent(this, TrailingForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Anu Trailing SL: Active")
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", pendingStop)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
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
