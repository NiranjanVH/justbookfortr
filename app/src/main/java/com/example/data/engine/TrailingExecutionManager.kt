package com.example.data.engine

import android.content.Context
import android.util.Log
import com.example.data.api.ApiClient
import com.example.data.model.ActivityLog
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingSlPlan
import com.example.data.preferences.AppPreferences
import com.example.data.repository.TradingRepository
import com.example.data.scanner.ScheduledScannerManager
import com.example.service.BackgroundScanJobService
import com.example.service.ScheduledScanReceiver
import com.example.service.TrailingForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SyncResult(
    val plansCount: Int,
    val recommendedCount: Int,
    val autoUpdatedCount: Int,
    val timestamp: String,
    val errorMessage: String? = null
)

object TrailingExecutionManager {

    private const val TAG = "TrailingExecManager"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val syncMutex = Mutex()
    private fun formatNow(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    private var appContext: Context? = null
    private var preferences: AppPreferences? = null
    private var apiClient: ApiClient? = null
    private var repository: TradingRepository? = null

    private val _plans = MutableStateFlow<List<TrailingSlPlan>>(emptyList())
    val plans: StateFlow<List<TrailingSlPlan>> = _plans.asStateFlow()

    private val _logs = MutableStateFlow<List<ActivityLog>>(emptyList())
    val logs: StateFlow<List<ActivityLog>> = _logs.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isBackgroundEnabled = MutableStateFlow(true)
    val isBackgroundEnabled: StateFlow<Boolean> = _isBackgroundEnabled.asStateFlow()

    private val _lastSyncTime = MutableStateFlow("--:--:--")
    val lastSyncTime: StateFlow<String> = _lastSyncTime.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val prefs = AppPreferences(app)
        preferences = prefs
        _isBackgroundEnabled.value = prefs.isBackgroundServiceEnabled
        val client = ApiClient(prefs.apiKey, prefs.apiSecret)
        apiClient = client
        repository = TradingRepository(client)
    }

    fun getPreferences(): AppPreferences {
        return preferences ?: error("TrailingExecutionManager not initialized")
    }

    fun getRepository(): TradingRepository {
        return repository ?: error("TrailingExecutionManager not initialized")
    }

    fun getPollIntervalSeconds(): Int {
        return preferences?.pollIntervalSeconds ?: 10
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
    }

    fun updateApiCredentials(key: String, secret: String) {
        preferences?.apiKey = key
        preferences?.apiSecret = secret
        apiClient?.updateCredentials(key, secret)
        addLog("API credentials updated.", isSuccess = true)
    }

    fun saveConfig(config: TrailingConfig) {
        preferences?.saveTrailingConfig(config)
        addLog("Trailing strategy configuration updated.", isSuccess = true)
    }

    fun startBackgroundService(context: Context, fromUi: Boolean = false) {
        TrailingForegroundService.startService(context, fromUi = fromUi)
    }

    fun stopBackgroundService(context: Context) {
        TrailingForegroundService.stopService(context)
    }

    fun setBackgroundServiceEnabled(context: Context, enabled: Boolean, fromUi: Boolean = true) {
        init(context)
        val app = context.applicationContext
        val prefs = preferences ?: AppPreferences(app)
        prefs.isBackgroundServiceEnabled = enabled
        prefs.isAutoTrailingEnabled = enabled
        _isBackgroundEnabled.value = enabled

        if (enabled) {
            ScheduledScannerManager.scheduleDailyAlarm(app)
            BackgroundScanJobService.schedulePeriodicWatchdog(app)
            BackgroundScanJobService.scheduleImmediateCheck(app)
            startBackgroundService(app, fromUi = fromUi)
            addLog("Background service ENABLED (stays active even after closing app).", isSuccess = true)
        } else {
            ScheduledScanReceiver.cancelRestartAlarm(app)
            ScheduledScannerManager.cancelDailyAlarm(app)
            BackgroundScanJobService.cancelAllJobs(app)
            stopBackgroundService(app)
            addLog("Background service DISABLED (stopped completely).", isSuccess = true)
        }
    }

    fun toggleAutoTrailing(context: Context, enabled: Boolean) {
        setBackgroundServiceEnabled(context, enabled, fromUi = true)
    }

    fun togglePositionAutoSl(plan: TrailingSlPlan, enabled: Boolean) {
        val prefs = preferences ?: return
        val pos = plan.position
        val key = pos.positionKey
        prefs.setPositionAutoSlEnabled(key, enabled)
        pos.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, enabled) }

        _plans.value = _plans.value.map { p ->
            if (p.position.positionKey == key || p.position.actualPositionId == pos.actualPositionId) {
                p.copy(isAutoSlEnabled = enabled)
            } else {
                p
            }
        }

        addLog(
            "${pos.normalizedSymbol} (${pos.positionSide}): Auto-Update SL turned ${if (enabled) "ON" else "OFF"}.",
            isSuccess = true
        )
    }

    fun setAllPositionsAutoSl(enabled: Boolean) {
        val prefs = preferences ?: return
        val currentPlans = _plans.value
        val keys = currentPlans.map { it.position.positionKey }
        prefs.setAllPositionsAutoSl(keys, enabled)
        currentPlans.forEach { p ->
            p.position.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, enabled) }
        }

        _plans.value = currentPlans.map { it.copy(isAutoSlEnabled = enabled) }
        addLog(
            "Auto-Update SL ${if (enabled) "enabled" else "disabled"} for all ${currentPlans.size} position(s).",
            isSuccess = true
        )
    }

    fun toggleAutoExecuteSl(enabled: Boolean) {
        val prefs = preferences ?: return
        prefs.isAutoExecuteSlEnabled = enabled

        val currentPlans = _plans.value
        val keys = currentPlans.map { it.position.positionKey }
        prefs.setAllPositionsAutoSl(keys, enabled)
        currentPlans.forEach { p ->
            p.position.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, enabled) }
        }

        _plans.value = currentPlans.map { it.copy(isAutoSlEnabled = enabled) }
        addLog(
            if (enabled) "Master Auto-Set SL turned ON: Eligible positions will auto-execute without interaction."
            else "Master Auto-Set SL turned OFF: Manual confirmation mode.",
            isSuccess = true
        )
    }

    fun refreshOnResume(context: Context) {
        init(context)
        scope.launch {
            try {
                executeSync(context, isManual = false, forceApplySl = false)
            } catch (e: Exception) {
                Log.e(TAG, "Error in refreshOnResume", e)
            }
        }
    }

    suspend fun executeSync(
        context: Context,
        isManual: Boolean,
        forceApplySl: Boolean = false
    ): SyncResult {
        init(context)
        val prefs = preferences ?: return SyncResult(0, 0, 0, formatNow(), "Preferences null")
        val repo = repository ?: return SyncResult(0, 0, 0, formatNow(), "Repository null")

        return syncMutex.withLock {
            _isSyncing.value = true
            val nowTime = formatNow()
            _lastSyncTime.value = nowTime

            try {
                val config = prefs.getTrailingConfig()
                val (rawPlans, fetchLog) = repo.checkOpenPositions(config)

                // Map per-position auto-SL preferences
                val mappedPlans = rawPlans.map { plan ->
                    val isEnabled = prefs.isPositionAutoSlEnabled(
                        positionKey = plan.position.positionKey,
                        defaultIfUnset = config.autoExecuteSl
                    )
                    plan.copy(isAutoSlEnabled = isEnabled)
                }

                val newLogs = mutableListOf<ActivityLog>()
                if (isManual || fetchLog.isAlert) {
                    newLogs.add(fetchLog)
                }

                var finalPlans = mappedPlans
                val autoExecutionCandidates = mappedPlans.filter { it.isSlChangeRecommended && it.isAutoSlEnabled }
                val manualCandidates = mappedPlans.filter { it.isSlChangeRecommended && !it.isAutoSlEnabled }

                val shouldExecute = (forceApplySl || config.autoExecuteSl || autoExecutionCandidates.isNotEmpty()) && autoExecutionCandidates.isNotEmpty()

                var autoUpdatedCount = 0
                if (shouldExecute) {
                    val executionLogs = repo.applyTrailingSlToAll(autoExecutionCandidates)
                    autoUpdatedCount = autoExecutionCandidates.size
                    newLogs.addAll(executionLogs)

                    // Re-query CoinDCX to get confirmed live SL values
                    val (updatedRawPlans, _) = repo.checkOpenPositions(config)
                    finalPlans = updatedRawPlans.map { plan ->
                        val isEnabled = prefs.isPositionAutoSlEnabled(
                            positionKey = plan.position.positionKey,
                            defaultIfUnset = config.autoExecuteSl
                        )
                        plan.copy(isAutoSlEnabled = isEnabled)
                    }
                }

                if (manualCandidates.isNotEmpty() && !isManual) {
                    newLogs.add(
                        ActivityLog(
                            timestamp = nowTime,
                            message = "${manualCandidates.size} position(s) pending manual SL confirmation (${manualCandidates.joinToString { it.position.normalizedSymbol }}).",
                            isSuccess = true
                        )
                    )
                }

                _plans.value = finalPlans
                if (newLogs.isNotEmpty()) {
                    _logs.value = (newLogs + _logs.value).take(100)
                }

                val recommendedCount = finalPlans.count { it.isSlChangeRecommended }
                SyncResult(
                    plansCount = finalPlans.size,
                    recommendedCount = recommendedCount,
                    autoUpdatedCount = autoUpdatedCount,
                    timestamp = nowTime,
                    errorMessage = if (!fetchLog.isSuccess) fetchLog.message else null
                )
            } catch (e: Exception) {
                Log.e(TAG, "Exception during executeSync", e)
                val errLog = ActivityLog(
                    timestamp = nowTime,
                    message = "Sync error: ${e.localizedMessage ?: "Unknown error"}",
                    isSuccess = false,
                    isAlert = true
                )
                _logs.value = (listOf(errLog) + _logs.value).take(100)
                SyncResult(
                    plansCount = _plans.value.size,
                    recommendedCount = _plans.value.count { it.isSlChangeRecommended },
                    autoUpdatedCount = 0,
                    timestamp = nowTime,
                    errorMessage = e.localizedMessage
                )
            } finally {
                _isSyncing.value = false
            }
        }
    }

    suspend fun applySlForPlan(plan: TrailingSlPlan): ActivityLog {
        val repo = repository ?: error("Repository not initialized")
        val prefs = preferences ?: error("Preferences not initialized")

        val log = repo.applyTrailingSl(plan)
        addLog(log)

        // Refresh plans to show confirmed live SL
        val config = prefs.getTrailingConfig()
        val (updatedPlans, _) = repo.checkOpenPositions(config)
        _plans.value = updatedPlans.map { p ->
            val isEnabled = prefs.isPositionAutoSlEnabled(
                positionKey = p.position.positionKey,
                defaultIfUnset = config.autoExecuteSl
            )
            p.copy(isAutoSlEnabled = isEnabled)
        }

        return log
    }

    suspend fun applySlForAllRecommended(): List<ActivityLog> {
        val repo = repository ?: error("Repository not initialized")
        val prefs = preferences ?: error("Preferences not initialized")
        val currentPlans = _plans.value
        val recommended = currentPlans.filter { it.isSlChangeRecommended }

        val executionLogs = repo.applyTrailingSlToAll(recommended)
        executionLogs.forEach { addLog(it) }

        // Refresh plans
        val config = prefs.getTrailingConfig()
        val (updatedPlans, _) = repo.checkOpenPositions(config)
        _plans.value = updatedPlans.map { p ->
            val isEnabled = prefs.isPositionAutoSlEnabled(
                positionKey = p.position.positionKey,
                defaultIfUnset = config.autoExecuteSl
            )
            p.copy(isAutoSlEnabled = isEnabled)
        }

        return executionLogs
    }

    fun addLog(message: String, isSuccess: Boolean = true, isAlert: Boolean = false) {
        val log = ActivityLog(
            timestamp = formatNow(),
            message = message,
            isSuccess = isSuccess,
            isAlert = isAlert
        )
        addLog(log)
    }

    private fun addLog(log: ActivityLog) {
        _logs.value = (listOf(log) + _logs.value).take(100)
    }
}
