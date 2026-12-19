package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.ScheduledScannerManager

class ScheduledScanReceiver : BroadcastReceiver() {

    companion object {
        const val TAG = "ScheduledScanReceiver"
        const val ACTION_SCHEDULED_SCAN = "com.example.service.action.SCHEDULED_DMI_SCAN"
        const val ACTION_RESTART_BG_SERVICE = "com.example.service.action.RESTART_BG_SERVICE"
        private const val RESTART_REQUEST_CODE = 6099

        fun scheduleServiceRestart(context: Context, delayMs: Long = 1000L) {
            val appContext = context.applicationContext
            if (!AppPreferences(appContext).isBackgroundServiceEnabled) return
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appContext, ScheduledScanReceiver::class.java).apply {
                action = ACTION_RESTART_BG_SERVICE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                RESTART_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
                }
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            } catch (_: Exception) {
                // ignore
            }
        }

        fun cancelRestartAlarm(context: Context) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appContext, ScheduledScanReceiver::class.java).apply {
                action = ACTION_RESTART_BG_SERVICE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                RESTART_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val action = intent?.action.orEmpty()
        Log.i(TAG, "onReceive action=$action")

        ScheduledScannerManager.init(appContext)
        val bgEnabled = AppPreferences(appContext).isBackgroundServiceEnabled
        if (!bgEnabled) {
            Log.i(TAG, "Background service disabled by user; ignoring $action")
            ScheduledScannerManager.cancelDailyAlarm(appContext)
            cancelRestartAlarm(appContext)
            BackgroundScanJobService.cancelAllJobs(appContext)
            return
        }

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == ACTION_RESTART_BG_SERVICE
        ) {
            ScheduledScannerManager.scheduleDailyAlarm(appContext)
            BackgroundScanJobService.schedulePeriodicWatchdog(appContext)
            BackgroundScanJobService.scheduleImmediateCheck(appContext)
            TrailingForegroundService.startIfAllowedFromBackground(
                context = appContext,
                isBootCompleted = (action == Intent.ACTION_BOOT_COMPLETED)
            )
            return
        }

        if (action == ACTION_SCHEDULED_SCAN) {
            BackgroundScanJobService.scheduleImmediateCheck(appContext)
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val canExact = alarmManager != null &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms())
            TrailingForegroundService.startIfAllowedFromBackground(
                context = appContext,
                isBootCompleted = false,
                allowExactAlarmTry = canExact
            )
        }
    }
}
