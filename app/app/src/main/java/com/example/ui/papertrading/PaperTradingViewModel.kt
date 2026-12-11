package com.example.ui.papertrading

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.papertrading.PaperTradeLogEvent
import com.example.data.papertrading.PaperTradePosition
import com.example.data.papertrading.PaperTradingConfig
import com.example.data.papertrading.PaperTradingRepository
import com.example.data.papertrading.PaperTradingSummary
import com.example.data.papertrading.PositionSide
import com.example.data.scanner.DmiSignalSetup
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PaperTradingViewModel(application: Application) : AndroidViewModel(application) {

    val repository = PaperTradingRepository.getInstance(application)

    val positions: StateFlow<List<PaperTradePosition>> = repository.positions
    val closedPositions: StateFlow<List<PaperTradePosition>> = repository.closedPositions
    val config: StateFlow<PaperTradingConfig> = repository.config
    val summary: StateFlow<PaperTradingSummary> = repository.summary
    val activityLogs: StateFlow<List<PaperTradeLogEvent>> = repository.activityLogs

    private val _isMonitoring = MutableStateFlow(true)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _lastUpdateIst = MutableStateFlow("--:--:--")
    val lastUpdateIst: StateFlow<String> = _lastUpdateIst.asStateFlow()

    private val _selectedTab = MutableStateFlow(0) // 0 = Active Trades, 1 = Closed Journal, 2 = Event Logs
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private var monitorJob: Job? = null

    init {
        startBackgroundMonitoring()
    }

    fun setSelectedTab(tabIndex: Int) {
        _selectedTab.value = tabIndex
    }

    /**
     * Starts continuous background polling of Binance mark prices, evaluating Trailing SL ratchets,
     * Liquidation triggers, and Take Profit hits.
     */
    fun startBackgroundMonitoring() {
        monitorJob?.cancel()
        _isMonitoring.value = true

        monitorJob = viewModelScope.launch {
            while (isActive) {
                try {
                    if (repository.positions.value.any { it.isOpen }) {
                        repository.checkAndProcessLivePrices()
                        _lastUpdateIst.value = PaperTradePosition.getCurrentIstTimestamp()
                    }
                } catch (e: Exception) {
                    // silently handle transient network blips and retry next tick
                }
                val interval = repository.config.value.pollIntervalSeconds.coerceIn(2, 60)
                delay(interval * 1000L)
            }
        }
    }

    fun stopBackgroundMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        _isMonitoring.value = false
    }

    fun toggleBackgroundMonitoring(enabled: Boolean) {
        if (enabled) {
            startBackgroundMonitoring()
        } else {
            stopBackgroundMonitoring()
        }
    }

    fun toggleAutoPaperTradeOnSignal(enabled: Boolean) {
        val current = repository.config.value
        repository.updateConfig(current.copy(isAutoPaperTradeOnSignal = enabled))
    }

    fun openTradeFromSignal(
        signal: DmiSignalSetup,
        customMargin: Double? = null,
        customLeverage: Int? = null
    ) {
        viewModelScope.launch {
            repository.openTradeFromSignal(signal, customMargin, customLeverage)
        }
    }

    fun openManualTrade(
        symbol: String,
        side: PositionSide,
        entryPrice: Double,
        margin: Double,
        leverage: Int,
        customSl: Double?,
        customTp: Double?
    ) {
        viewModelScope.launch {
            repository.openManualTrade(symbol, side, entryPrice, margin, leverage, customSl, customTp)
        }
    }

    fun closePosition(positionId: String) {
        viewModelScope.launch {
            repository.closePosition(positionId)
        }
    }

    fun closeAllPositions() {
        viewModelScope.launch {
            repository.closeAllPositions()
        }
    }

    fun updatePositionSlTp(positionId: String, newSl: Double?, newTp: Double?) {
        repository.updatePositionSlTp(positionId, newSl, newTp)
    }

    fun updateConfig(
        autoTrade: Boolean,
        tradeMargin: Double,
        leverage: Int,
        useSignalSl: Boolean,
        customSlOffset: Double,
        trailingActivationRoi: Double,
        trailingCallback: Double,
        moveSlBreakeven: Boolean,
        takeProfitPct: Double,
        pollIntervalSeconds: Int,
        soundAlert: Boolean
    ) {
        val newCfg = PaperTradingConfig(
            isAutoPaperTradeOnSignal = autoTrade,
            isBackgroundMonitorActive = _isMonitoring.value,
            tradeMargin = tradeMargin.coerceIn(5.0, 100000.0),
            defaultLeverage = leverage.coerceIn(1, 125),
            useSignalSl = useSignalSl,
            customSlOffsetPercent = customSlOffset.coerceIn(0.1, 50.0),
            trailingActivationRoi = trailingActivationRoi.coerceIn(0.1, 100.0),
            trailingCallbackPercent = trailingCallback.coerceIn(0.1, 50.0),
            moveSlToBreakeven = moveSlBreakeven,
            takeProfitPercent = takeProfitPct.coerceIn(0.0, 1000.0),
            pollIntervalSeconds = pollIntervalSeconds.coerceIn(2, 60),
            isSoundAlertEnabled = soundAlert
        )
        repository.updateConfig(newCfg)
    }

    fun resetWallet(newBalance: Double = 10000.0) {
        repository.resetPaperWallet(newBalance)
    }

    override fun onCleared() {
        super.onCleared()
        monitorJob?.cancel()
    }
}
