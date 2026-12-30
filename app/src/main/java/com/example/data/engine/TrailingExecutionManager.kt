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
import kotlinx.coroutines.CancellationException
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
        val client = ApiClient(prefs.apiKey, prefs.apiSecret, prefs.proxyUrl)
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

    fun updateApiCredentials(key: String, secret: String, proxyUrl: String = preferences?.proxyUrl ?: ApiClient.DEFAULT_PROXY_URL) {
        val cleanProxy = proxyUrl.trim().trimEnd('/')
        preferences?.apiKey = key
        preferences?.apiSecret = secret
        preferences?.proxyUrl = cleanProxy
        apiClient?.updateCredentials(key, secret, cleanProxy)
        val mode = if (cleanProxy.isBlank()) "Direct (api.coindcx.com)" else "Proxy ($cleanProxy)"
        addLog("API credentials & connection updated: $mode", isSuccess = true)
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
        val config = prefs.getTrailingConfig()
        val isExcluded = plan.isExcludedFromTrailing ||
            TrailingSlEngine.isSymbolExcluded(pos.normalizedSymbol, pos.pair, config.excludedSymbols)
        if (isExcluded) {
            val key = pos.positionKey
            prefs.setPositionAutoSlEnabled(key, false)
            pos.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, false) }
            _plans.value = _plans.value.map { p ->
                if (p.position.positionKey == key || p.position.actualPositionId == pos.actualPositionId) {
                    p.copy(
                        isExcludedFromTrailing = true,
                        isAutoSlEnabled = false,
                        isSlChangeRecommended = false,
                        status = com.example.data.model.TrailingStatus.EXCLUDED
                    )
                } else {
                    p
                }
            }
            addLog(
                "${pos.normalizedSymbol}: Trailing SL skipped (symbol is excluded in Settings).",
                isSuccess = true
            )
            return
        }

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
        val config = prefs.getTrailingConfig()
        val currentPlans = _plans.value
        val eligible = currentPlans.filterNot {
            it.isExcludedFromTrailing ||
                TrailingSlEngine.isSymbolExcluded(it.position.normalizedSymbol, it.position.pair, config.excludedSymbols)
        }
        val excludedCount = currentPlans.size - eligible.size
        val keys = eligible.map { it.position.positionKey }
        prefs.setAllPositionsAutoSl(keys, enabled)
        eligible.forEach { p ->
            p.position.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, enabled) }
        }

        _plans.value = currentPlans.map { p ->
            val excluded = p.isExcludedFromTrailing ||
                TrailingSlEngine.isSymbolExcluded(p.position.normalizedSymbol, p.position.pair, config.excludedSymbols)
            if (excluded) {
                p.copy(
                    isExcludedFromTrailing = true,
                    isAutoSlEnabled = false,
                    isSlChangeRecommended = false,
                    status = com.example.data.model.TrailingStatus.EXCLUDED
                )
            } else {
                p.copy(isAutoSlEnabled = enabled, isExcludedFromTrailing = false)
            }
        }
        val skippedNote = if (excludedCount > 0) " ($excludedCount excluded skipped)" else ""
        addLog(
            "Auto-Update SL ${if (enabled) "enabled" else "disabled"} for ${eligible.size} eligible position(s)$skippedNote.",
            isSuccess = true
        )
    }

    fun toggleAutoExecuteSl(enabled: Boolean) {
        val prefs = preferences ?: return
        prefs.isAutoExecuteSlEnabled = enabled
        val config = prefs.getTrailingConfig()

        val currentPlans = _plans.value
        val eligible = currentPlans.filterNot {
            it.isExcludedFromTrailing ||
                TrailingSlEngine.isSymbolExcluded(it.position.normalizedSymbol, it.position.pair, config.excludedSymbols)
        }
        val keys = eligible.map { it.position.positionKey }
        prefs.setAllPositionsAutoSl(keys, enabled)
        eligible.forEach { p ->
            p.position.actualPositionId?.let { prefs.setPositionAutoSlEnabled(it, enabled) }
        }

        _plans.value = currentPlans.map { p ->
            val excluded = p.isExcludedFromTrailing ||
                TrailingSlEngine.isSymbolExcluded(p.position.normalizedSymbol, p.position.pair, config.excludedSymbols)
            if (excluded) {
                p.copy(
                    isExcludedFromTrailing = true,
                    isAutoSlEnabled = false,
                    isSlChangeRecommended = false,
                    status = com.example.data.model.TrailingStatus.EXCLUDED
                )
            } else {
                p.copy(isAutoSlEnabled = enabled, isExcludedFromTrailing = false)
            }
        }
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

                // Map per-position auto-SL preferences & enforce excluded symbol skip list
                val mappedPlans = applyExcludedAndAutoSlFlags(rawPlans, prefs, config)

                val newLogs = mutableListOf<ActivityLog>()
                if (isManual || fetchLog.isAlert) {
                    newLogs.add(fetchLog)
                }

                var finalPlans = mappedPlans
                val autoExecutionCandidates = mappedPlans.filter {
                    !it.isExcludedFromTrailing && it.isSlChangeRecommended && it.isAutoSlEnabled
                }
                val manualCandidates = mappedPlans.filter {
                    !it.isExcludedFromTrailing && it.isSlChangeRecommended && !it.isAutoSlEnabled
                }

                val shouldExecute = (forceApplySl || config.autoExecuteSl || autoExecutionCandidates.isNotEmpty()) && autoExecutionCandidates.isNotEmpty()

                var autoUpdatedCount = 0
                if (shouldExecute) {
                    val executionLogs = repo.applyTrailingSlToAll(autoExecutionCandidates)
                    autoUpdatedCount = autoExecutionCandidates.size
                    newLogs.addAll(executionLogs)

                    // Re-query CoinDCX to get confirmed live SL values
                    val (updatedRawPlans, _) = repo.checkOpenPositions(config)
                    finalPlans = applyExcludedAndAutoSlFlags(updatedRawPlans, prefs, config)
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
            } catch (ce: CancellationException) {
                throw ce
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
        val config = prefs.getTrailingConfig()
        if (TrailingSlEngine.isSymbolExcluded(plan.position.normalizedSymbol, plan.position.pair, config.excludedSymbols)) {
            val skipLog = ActivityLog(
                timestamp = formatNow(),
                message = "${plan.position.normalizedSymbol}: Trailing SL skipped (symbol is excluded in Settings).",
                isSuccess = true
            )
            addLog(skipLog)
            return skipLog
        }

        val log = repo.applyTrailingSl(plan)
        addLog(log)

        // Refresh plans to show confirmed live SL
        val (updatedPlans, _) = repo.checkOpenPositions(config)
        _plans.value = applyExcludedAndAutoSlFlags(updatedPlans, prefs, config)

        return log
    }

    suspend fun applySlForAllRecommended(): List<ActivityLog> {
        val repo = repository ?: error("Repository not initialized")
        val prefs = preferences ?: error("Preferences not initialized")
        val config = prefs.getTrailingConfig()
        val currentPlans = _plans.value
        val recommended = currentPlans.filter { !it.isExcludedFromTrailing && it.isSlChangeRecommended }

        val executionLogs = repo.applyTrailingSlToAll(recommended)
        executionLogs.forEach { addLog(it) }

        // Refresh plans
        val (updatedPlans, _) = repo.checkOpenPositions(config)
        _plans.value = applyExcludedAndAutoSlFlags(updatedPlans, prefs, config)

        return executionLogs
    }

    private fun applyExcludedAndAutoSlFlags(
        rawPlans: List<TrailingSlPlan>,
        prefs: AppPreferences,
        config: TrailingConfig
    ): List<TrailingSlPlan> {
        return rawPlans.map { plan ->
            val excluded = TrailingSlEngine.isSymbolExcluded(
                positionSymbol = plan.position.normalizedSymbol,
                positionPair = plan.position.pair,
                excludedSymbols = config.excludedSymbols
            )
            if (excluded) {
                plan.copy(
                    isExcludedFromTrailing = true,
                    isAutoSlEnabled = false,
                    isSlChangeRecommended = false,
                    updateReason = "Skipped (excluded in Settings)",
                    status = com.example.data.model.TrailingStatus.EXCLUDED
                )
            } else {
                val isEnabled = prefs.isPositionAutoSlEnabled(
                    positionKey = plan.position.positionKey,
                    defaultIfUnset = config.autoExecuteSl
                )
                plan.copy(isAutoSlEnabled = isEnabled, isExcludedFromTrailing = false)
            }
        }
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
