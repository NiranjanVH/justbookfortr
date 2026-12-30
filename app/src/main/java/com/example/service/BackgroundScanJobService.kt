package com.example.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.ScheduledScannerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * JobScheduler-backed background runner so scheduled scans and continuous background Loop scans
 * still execute reliably when the app is closed or swiped from Recents, without hitting the
 * 10-second BroadcastReceiver ANR timeout or Android 14+ background FGS restrictions.
 */
class BackgroundScanJobService : JobService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var activeJob: Job? = null

    companion object {
        private const val TAG = "BgScanJobService"
        private const val JOB_ID_IMMEDIATE = 7001
        private const val JOB_ID_PERIODIC = 7002
        private const val PERIODIC_INTERVAL_MS = 15L * 60L * 1000L

        fun scheduleImmediateCheck(context: Context) {
            val appContext = context.applicationContext
            if (!AppPreferences(appContext).isBackgroundServiceEnabled) return
            val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val component = ComponentName(appContext, BackgroundScanJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_IMMEDIATE, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(0L)
                .setOverrideDeadline(5_000L)
                .build()
            try {
                scheduler.schedule(info)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule immediate JobScheduler check: ${e.message}")
            }
        }

        fun schedulePeriodicWatchdog(context: Context) {
            val appContext = context.applicationContext
            if (!AppPreferences(appContext).isBackgroundServiceEnabled) {
                cancelAllJobs(appContext)
                return
            }
            val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val existing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                scheduler.getPendingJob(JOB_ID_PERIODIC)
            } else {
                scheduler.allPendingJobs.firstOrNull { it.id == JOB_ID_PERIODIC }
            }
            if (existing != null) return

            val component = ComponentName(appContext, BackgroundScanJobService::class.java)
            val builder = JobInfo.Builder(JOB_ID_PERIODIC, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setPeriodic(PERIODIC_INTERVAL_MS, 5L * 60L * 1000L)
            } else {
                builder.setPeriodic(PERIODIC_INTERVAL_MS)
            }
            try {
                scheduler.schedule(builder.build())
                Log.i(TAG, "Scheduled 15-min JobScheduler background watchdog.")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule periodic watchdog job: ${e.message}")
            }
        }

        fun cancelAllJobs(context: Context) {
            val appContext = context.applicationContext
            val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            scheduler.cancel(JOB_ID_IMMEDIATE)
            scheduler.cancel(JOB_ID_PERIODIC)
        }
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        val appContext = applicationContext
        val prefs = AppPreferences(appContext)
        if (!prefs.isBackgroundServiceEnabled) {
            cancelAllJobs(appContext)
            return false
        }

        activeJob?.cancel()
        activeJob = serviceScope.launch {
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Anu::JobSchedulerScanWakeLock"
            )?.apply { setReferenceCounted(false) }

            var needsRetry = false
            try {
                wakeLock?.acquire(150_000L)
                ScheduledScannerManager.init(appContext)
                BtcScannerManager.init(appContext)
                needsRetry = ScheduledScannerManager.checkAndRunIfDue(
                    context = appContext,
                    isFromAlarm = true
                )
                val btcRetry = BtcScannerManager.checkAndRunIfDue(
                    context = appContext,
                    isFromAlarm = true
                )
                needsRetry = needsRetry || btcRetry

                /*
                // TEMPORARY COMMENT: Replaced arbitrary live loop scan with fixed 15m+2m (:02/:17/:32/:47 IST) auto-scan
                val scannerCfg = prefs.getScannerConfig()
                if (scannerCfg.isAutoScanEnabled && !ScheduledScannerManager.isUiLiveScanActive()) {
                    ScheduledScannerManager.executeLiveBackgroundScan(appContext)
                }
                */

                if (prefs.apiKey.isNotBlank() && prefs.apiSecret.isNotBlank()) {
                    TrailingExecutionManager.executeSync(
                        context = appContext,
                        isManual = false,
                        forceApplySl = false
                    )
                }

                ScheduledScannerManager.scheduleDailyAlarm(appContext)
                TrailingForegroundService.startIfAllowedFromBackground(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "BackgroundScanJobService execution failed", e)
                needsRetry = true
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (_: Exception) {
                    // ignore
                }
                if (params != null) {
                    jobFinished(params, needsRetry && params.jobId == JOB_ID_IMMEDIATE)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        return AppPreferences(applicationContext).isBackgroundServiceEnabled
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
