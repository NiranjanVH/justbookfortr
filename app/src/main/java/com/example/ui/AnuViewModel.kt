package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.engine.TrailingExecutionManager
import com.example.data.model.ActivityLog
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingSlPlan
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AnuUiState(
    val plans: List<TrailingSlPlan> = emptyList(),
    val logs: List<ActivityLog> = emptyList(),
    val isLoading: Boolean = false,
    val apiKey: String = "",
    val apiSecret: String = "",
    val proxyUrl: String = AppPreferences.DEFAULT_PROXY_URL,
    val config: TrailingConfig = TrailingConfig(),
    val isAutoTrailing: Boolean = false,
    val selectedCurrencyFilter: String = "ALL",
    val showSettingsDialog: Boolean = false,
    val snackbarMessage: String? = null,
    val lastCheckTime: String = "--:--:--"
) {
    val totalPositions: Int
        get() = plans.size

    val recommendedUpdatesCount: Int
        get() = plans.count { it.isSlChangeRecommended }

    val pendingSlUpdateCount: Int
        get() = plans.count { it.isSlChangeRecommended }

    val totalPnl: Double
        get() = plans.sumOf { it.position.pnl }

    val totalMargin: Double
        get() = plans.sumOf { it.position.marginInvested }

    val filteredPlans: List<TrailingSlPlan>
        get() {
            return when (selectedCurrencyFilter.uppercase()) {
                "USDT" -> plans.filter {
                    (it.position.pair ?: "").contains("USDT", ignoreCase = true) ||
                    (it.position.marginCurrency ?: "").contains("USDT", ignoreCase = true)
                }
                "INR" -> plans.filter {
                    (it.position.pair ?: "").contains("INR", ignoreCase = true) ||
                    (it.position.marginCurrency ?: "").contains("INR", ignoreCase = true)
                }
                "LONG" -> plans.filter { it.position.positionSide.equals("LONG", ignoreCase = true) }
                "SHORT" -> plans.filter { it.position.positionSide.equals("SHORT", ignoreCase = true) }
                "ACTION NEEDED" -> plans.filter { it.isSlChangeRecommended }
                "AUTO-SL ON" -> plans.filter { it.isAutoSlEnabled }
                else -> plans
            }
        }

    val autoSlEnabledCount: Int
        get() = plans.count { it.isAutoSlEnabled }

    val autoSlDisabledCount: Int
        get() = plans.count { !it.isAutoSlEnabled }
}

class AnuViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = AppPreferences(application)

    private val _uiState = MutableStateFlow(
        AnuUiState(
            apiKey = preferences.apiKey,
            apiSecret = preferences.apiSecret,
            proxyUrl = preferences.proxyUrl,
            config = preferences.getTrailingConfig(),
            isAutoTrailing = preferences.isBackgroundServiceEnabled
        )
    )
    val uiState: StateFlow<AnuUiState> = _uiState.asStateFlow()

    init {
        TrailingExecutionManager.init(application)

        // Observe shared state from TrailingExecutionManager
        viewModelScope.launch {
            TrailingExecutionManager.plans.collect { plans ->
                _uiState.update { it.copy(plans = plans) }
            }
        }

        viewModelScope.launch {
            TrailingExecutionManager.logs.collect { logs ->
                _uiState.update { it.copy(logs = logs) }
            }
        }

        viewModelScope.launch {
            TrailingExecutionManager.isSyncing.collect { isSyncing ->
                _uiState.update { it.copy(isLoading = isSyncing) }
            }
        }

        viewModelScope.launch {
            TrailingExecutionManager.lastSyncTime.collect { time ->
                _uiState.update { it.copy(lastCheckTime = time) }
            }
        }

        viewModelScope.launch {
            TrailingExecutionManager.isBackgroundEnabled.collect { enabled ->
                _uiState.update { it.copy(isAutoTrailing = enabled) }
            }
        }

        // Initial scan on app launch
        checkAndSyncPositions(autoApplySl = false)

        // Ensure service is running if background mode is enabled
        if (preferences.isBackgroundServiceEnabled) {
            TrailingExecutionManager.startBackgroundService(application, fromUi = true)
        }
    }

    /**
     * Called whenever user returns to the app from the background or switches from another app.
     */
    fun onAppResume() {
        viewModelScope.launch {
            TrailingExecutionManager.executeSync(
                context = getApplication(),
                isManual = false,
                forceApplySl = false
            )
        }
    }

    /**
     * Primary position scanning and SL evaluation engine.
     */
    fun checkAndSyncPositions(autoApplySl: Boolean = false) {
        viewModelScope.launch {
            val result = TrailingExecutionManager.executeSync(
                context = getApplication(),
                isManual = true,
                forceApplySl = autoApplySl
            )

            if (result.errorMessage != null) {
                _uiState.update { it.copy(snackbarMessage = result.errorMessage) }
            } else if (result.autoUpdatedCount > 0) {
                _uiState.update { it.copy(snackbarMessage = "Auto-updated SL for ${result.autoUpdatedCount} position(s)") }
            }
        }
    }

    /**
     * Toggles individual position Auto-Update SL preference.
     */
    fun togglePositionAutoSl(plan: TrailingSlPlan, enabled: Boolean) {
        TrailingExecutionManager.togglePositionAutoSl(plan, enabled)
        val symbol = plan.position.normalizedSymbol
        _uiState.update {
            it.copy(
                snackbarMessage = "$symbol Auto-SL ${if (enabled) "ENABLED" else "DISABLED"}"
            )
        }
    }

    /**
     * Bulk enable or disable auto-SL for all open positions.
     */
    fun setAllPositionsAutoSl(enabled: Boolean) {
        TrailingExecutionManager.setAllPositionsAutoSl(enabled)
        _uiState.update {
            it.copy(
                snackbarMessage = if (enabled) "Auto-SL ENABLED for all open positions"
                                  else "Auto-SL DISABLED for all positions (Manual mode)"
            )
        }
    }

    /**
     * Applies proposed Stop Loss to CoinDCX for a single position.
     */
    fun applySlForPlan(plan: TrailingSlPlan) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val log = TrailingExecutionManager.applySlForPlan(plan)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    snackbarMessage = log.message
                )
            }
        }
    }

    /**
     * Applies Stop Loss updates to all positions where an update is recommended.
     */
    fun applySlForAllRecommended() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val executionLogs = TrailingExecutionManager.applySlForAllRecommended()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    snackbarMessage = "Updated SL for ${executionLogs.size} position(s)"
                )
            }
        }
    }

    /**
     * Toggles continuous auto-refresh polling loop & background service.
     */
    fun toggleAutoTrailing(enabled: Boolean) {
        TrailingExecutionManager.toggleAutoTrailing(getApplication(), enabled)
        val updatedConfig = _uiState.value.config.copy(autoTrailingEnabled = enabled)
        _uiState.update {
            it.copy(
                isAutoTrailing = enabled,
                config = updatedConfig,
                snackbarMessage = if (enabled) "Background Auto-Trailing active (${updatedConfig.pollIntervalSeconds}s interval)"
                                  else "Background Auto-Trailing paused."
            )
        }
    }

    /**
     * Toggles setting SL automatically on its own (master switch).
     */
    fun toggleAutoExecuteSl(enabled: Boolean) {
        TrailingExecutionManager.toggleAutoExecuteSl(enabled)
        val updatedConfig = _uiState.value.config.copy(autoExecuteSl = enabled)
        _uiState.update {
            it.copy(
                config = updatedConfig,
                snackbarMessage = if (enabled) "Auto-Set SL turned ON for all positions."
                                  else "Auto-Set SL turned OFF (manual confirmation mode)."
            )
        }
    }

    fun setCurrencyFilter(filter: String) {
        _uiState.update { it.copy(selectedCurrencyFilter = filter) }
    }

    fun setShowSettings(show: Boolean) {
        _uiState.update { it.copy(showSettingsDialog = show) }
    }

    fun saveApiCredentials(key: String, secret: String, proxyUrl: String = _uiState.value.proxyUrl) {
        val cleanProxy = proxyUrl.trim().trimEnd('/')
        TrailingExecutionManager.updateApiCredentials(key, secret, cleanProxy)
        _uiState.update {
            it.copy(
                apiKey = key,
                apiSecret = secret,
                proxyUrl = cleanProxy,
                snackbarMessage = "API Credentials & connection saved!"
            )
        }
        checkAndSyncPositions(autoApplySl = false)
    }

    fun saveConfig(config: TrailingConfig) {
        TrailingExecutionManager.saveConfig(config)
        _uiState.update {
            it.copy(
                config = config,
                isAutoTrailing = config.autoTrailingEnabled,
                snackbarMessage = "Strategy settings updated!"
            )
        }

        if (config.autoTrailingEnabled) {
            TrailingExecutionManager.startBackgroundService(getApplication(), fromUi = true)
        } else {
            TrailingExecutionManager.stopBackgroundService(getApplication())
        }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
