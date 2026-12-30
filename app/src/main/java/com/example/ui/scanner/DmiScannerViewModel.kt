package com.example.ui.scanner

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.api.ApiClient
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.BlackoutWindow
import com.example.data.scanner.DmiScannerEngine
import com.example.data.scanner.DmiScannerRepository
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScannerUiState
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.ScheduledScanStatus
import com.example.data.scanner.ScheduledScannerManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DmiScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = DmiScannerRepository(application)
    private val prefs = AppPreferences(application)

    private val _uiState = MutableStateFlow(
        ScannerUiState(
            config = prefs.getScannerConfig().copy(
                timeframes = listOf(DmiScannerEngine.V2_INTERVAL),
                requireMultiTimeframeConfluence = false
            )
        )
    )
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    val scheduledConfig: StateFlow<ScheduledScanConfig> = ScheduledScannerManager.config
    val scheduledStatus: StateFlow<ScheduledScanStatus> = ScheduledScannerManager.status
    val isBackgroundEnabled: StateFlow<Boolean> = TrailingExecutionManager.isBackgroundEnabled

    private val _showScheduleSettings = MutableStateFlow(false)
    val showScheduleSettings: StateFlow<Boolean> = _showScheduleSettings.asStateFlow()

    private val _telegramTestMessage = MutableStateFlow<String?>(null)
    val telegramTestMessage: StateFlow<String?> = _telegramTestMessage.asStateFlow()

    private val _isTestingTelegram = MutableStateFlow(false)
    val isTestingTelegram: StateFlow<Boolean> = _isTestingTelegram.asStateFlow()

    // Manual CoinDCX order placement state (NEVER auto-places orders)
    private val _isPlacingOrder = MutableStateFlow(false)
    val isPlacingOrder: StateFlow<Boolean> = _isPlacingOrder.asStateFlow()

    private val _orderFeedback = MutableStateFlow<Pair<Boolean, String>?>(null)
    val orderFeedback: StateFlow<Pair<Boolean, String>?> = _orderFeedback.asStateFlow()

    private var scanJob: Job? = null

    init {
        TrailingExecutionManager.init(application)
        ScheduledScannerManager.init(application)

        viewModelScope.launch {
            repository.signals.collect { signals ->
                _uiState.update { it.copy(signals = signals) }
            }
        }

        viewModelScope.launch {
            ScheduledScannerManager.discoveredSignalsFlow.collect { discovered ->
                repository.addDiscoveredSignals(discovered)
            }
        }
    }

    private fun updateAndPersistConfig(transform: (ScannerConfig) -> ScannerConfig) {
        var updatedConfig: ScannerConfig? = null
        _uiState.update { state ->
            val next = transform(state.config)
            updatedConfig = next
            state.copy(config = next)
        }
        updatedConfig?.let { prefs.saveScannerConfig(it) }
    }

    /**
     * Manual trigger: immediately scans the constant multi-select Gain/Lose/Vol list
     * on 15m closed candles using v2.py formulas (ignores blackout windows).
     */
    fun startScan() {
        if (_uiState.value.isScanning) return

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            ScheduledScannerManager.setUiLiveScanActive(true)
            try {
                val config = _uiState.value.config.copy(
                    timeframes = listOf(DmiScannerEngine.V2_INTERVAL),
                    requireMultiTimeframeConfluence = false
                )
                val modeDescription = ScanTargetMode.summarize(
                    modes = config.effectiveTargetModes,
                    topGainersCount = config.topGainersCount,
                    topLosersCount = config.topLosersCount,
                    topVolumeCount = config.topSymbolsCount
                )

                _uiState.update {
                    it.copy(
                        isScanning = true,
                        currentProgress = 0f,
                        scannedCount = 0,
                        statusMessage = "Fetching CoinDCX Futures ($modeDescription)..."
                    )
                }

                val targetResult = repository.getTargetTickers(config)
                val targetTickers = targetResult.tickers

                if (targetTickers.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isScanning = false,
                            activeCoinDcxCount = targetResult.totalCoinDcxPairs,
                            statusMessage = targetResult.errorMessage
                                ?: "Failed to fetch CoinDCX Futures list."
                        )
                    }
                    return@launch
                }

                val overlapNote = buildString {
                    if (targetResult.overlapCount > 0) append(" • ${targetResult.overlapCount} overlap")
                    if (targetResult.blockedSkippedCount > 0) append(" • ${targetResult.blockedSkippedCount} blocked")
                }

                _uiState.update {
                    it.copy(
                        totalSymbolsToScan = targetTickers.size,
                        activeCoinDcxCount = targetResult.totalCoinDcxPairs,
                        statusMessage = "Scanning ${targetTickers.size} unique/${targetResult.totalCoinDcxPairs} ($modeDescription$overlapNote)..."
                    )
                }

                var newSignalsFoundInPass = 0
                var beepPlayedInPass = false
                val discoveredInPass = mutableListOf<DmiSignalSetup>()

                targetTickers.forEachIndexed { index, ticker ->
                    if (!isActive) return@launch

                    _uiState.update {
                        it.copy(
                            currentScanningSymbol = ticker.coinDcxPair.ifBlank { ticker.symbol },
                            scannedCount = index + 1,
                            currentProgress = (index + 1).toFloat() / targetTickers.size.toFloat()
                        )
                    }

                    try {
                        val found = repository.scanSymbol(
                            symbol = ticker.symbol,
                            coinDcxPair = ticker.coinDcxPair,
                            timeframes = listOf(DmiScannerEngine.V2_INTERVAL),
                            config = config,
                            dayChangePercent = ticker.priceChangePercent,
                            scheduledConfig = scheduledConfig.value
                        ).map { it.copy(sourceLabel = "Manual 15m V2") }
                        if (found.isNotEmpty()) {
                            repository.addDiscoveredSignals(found)
                            discoveredInPass.addAll(found)
                            newSignalsFoundInPass += found.size
                            if (config.isSoundAlertEnabled && !beepPlayedInPass) {
                                beepPlayedInPass = true
                                launch { repository.playSoundAlert() }
                            }
                        }
                    } catch (_: Exception) {
                        // continue with next symbol
                    }
                }

                val tgStatus = if (discoveredInPass.isNotEmpty()) {
                    ScheduledScannerManager.sendLiveSignalsIfEnabled(
                        context = getApplication(),
                        discovered = discoveredInPass
                    )
                } else {
                    ""
                }
                val tgSuffix = if (tgStatus.isNotBlank()) " • $tgStatus" else ""

                val timestampIst = DmiSignalSetup.getCurrentIstTimestamp()
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        currentProgress = 1f,
                        lastScanTimeIst = timestampIst,
                        statusMessage = "Done (${targetTickers.size} unique$overlapNote • 15m V2): $newSignalsFoundInPass signal(s)$tgSuffix @ ${timestampIst.substringAfter(' ')} IST"
                    )
                }
            } finally {
                ScheduledScannerManager.setUiLiveScanActive(false)
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _uiState.update {
            it.copy(
                isScanning = false,
                statusMessage = "Scan stopped."
            )
        }
    }

    /**
     * Multi-select toggle restricted to Top Gainers, Top Losers, Top Vol (constant across all scans).
     */
    fun toggleScanTargetMode(mode: ScanTargetMode) {
        updateAndPersistConfig { current ->
            val updated = ScanTargetMode.toggleMode(current.effectiveTargetModes, mode)
            current.copy(
                scanTargetMode = updated.firstOrNull() ?: current.scanTargetMode,
                scanTargetModes = updated
            )
        }
    }

    fun updateFilterCountsAndParams(
        topGainersCount: Int? = null,
        topLosersCount: Int? = null,
        topVolumeCount: Int? = null,
        tpPercent: Double? = null,
        atrPctMin: Double? = null,
        atrDiffPctMin: Double? = null,
        defaultOrderQty: Double? = null,
        defaultOrderLeverage: Int? = null
    ) {
        updateAndPersistConfig { current ->
            current.copy(
                topGainersCount = (topGainersCount ?: current.topGainersCount).coerceIn(1, 100),
                topLosersCount = (topLosersCount ?: current.topLosersCount).coerceIn(1, 100),
                topSymbolsCount = (topVolumeCount ?: current.topSymbolsCount).coerceIn(1, 300),
                v2TpPercent = (tpPercent ?: current.v2TpPercent).coerceIn(0.05, 100.0),
                v2AtrPctMin = (atrPctMin ?: current.v2AtrPctMin).coerceIn(0.01, 20.0),
                v2AtrDiffPctMin = (atrDiffPctMin ?: current.v2AtrDiffPctMin).coerceIn(0.005, 10.0),
                defaultOrderQty = (defaultOrderQty ?: current.defaultOrderQty).coerceAtLeast(0.00001),
                defaultOrderLeverage = (defaultOrderLeverage ?: current.defaultOrderLeverage).coerceIn(1, 100)
            )
        }
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        TrailingExecutionManager.setBackgroundServiceEnabled(getApplication(), enabled)
    }

    fun toggleAutoScan15m(enabled: Boolean) {
        val current = scheduledConfig.value
        ScheduledScannerManager.updateConfig(
            context = getApplication(),
            newConfig = current.copy(autoScan15mEnabled = enabled)
        )
    }

    fun addBlackoutWindow(fromHour: Int, fromMinute: Int, toHour: Int, toMinute: Int) {
        val current = scheduledConfig.value
        val newWindow = BlackoutWindow(
            fromHourIst = fromHour.coerceIn(0, 23),
            fromMinuteIst = fromMinute.coerceIn(0, 59),
            toHourIst = toHour.coerceIn(0, 23),
            toMinuteIst = toMinute.coerceIn(0, 59),
            isEnabled = true
        )
        ScheduledScannerManager.updateConfig(
            context = getApplication(),
            newConfig = current.copy(blackoutWindows = current.blackoutWindows + newWindow)
        )
    }

    fun toggleBlackoutWindow(windowId: String, enabled: Boolean) {
        val current = scheduledConfig.value
        val updated = current.blackoutWindows.map { w ->
            if (w.id == windowId) w.copy(isEnabled = enabled) else w
        }
        ScheduledScannerManager.updateConfig(
            context = getApplication(),
            newConfig = current.copy(blackoutWindows = updated)
        )
    }

    fun removeBlackoutWindow(windowId: String) {
        val current = scheduledConfig.value
        val updated = current.blackoutWindows.filterNot { it.id == windowId }
        ScheduledScannerManager.updateConfig(
            context = getApplication(),
            newConfig = current.copy(blackoutWindows = updated)
        )
    }

    fun toggleSoundAlert(enabled: Boolean) {
        updateAndPersistConfig { it.copy(isSoundAlertEnabled = enabled) }
    }

    fun testSoundAlert() {
        viewModelScope.launch {
            repository.playSoundAlert()
        }
    }

    fun setSignalFilter(filter: String) {
        _uiState.update { it.copy(selectedSignalFilter = filter) }
    }

    fun setTimeframeFilter(filter: String) {
        _uiState.update { it.copy(selectedTimeframeFilter = filter) }
    }

    fun clearSignals() {
        repository.clearSignals()
    }

    /**
     * Strictly manual CoinDCX Futures order placement via the configured proxy server.
     * Supports USDT or INR margin currency. Trailing SL automatically picks up any resulting
     * open position on its next poll cycle.
     */
    fun placeManualOrder(
        signal: DmiSignalSetup,
        marginCurrency: String,
        orderType: String,
        quantity: Double,
        leverage: Int,
        entryPrice: Double?,
        stopLossPrice: Double?,
        takeProfitPrice: Double?
    ) {
        if (_isPlacingOrder.value) return
        viewModelScope.launch {
            _isPlacingOrder.value = true
            _orderFeedback.value = null
            try {
                // Save last used qty/leverage as convenience defaults
                updateFilterCountsAndParams(
                    defaultOrderQty = quantity,
                    defaultOrderLeverage = leverage
                )
                val apiClient = ApiClient(
                    apiKey = prefs.apiKey,
                    apiSecret = prefs.apiSecret,
                    proxyUrl = prefs.proxyUrl
                )
                val side = if (signal.isBullish) "buy" else "sell"
                val pair = signal.coinDcxPair.ifBlank { signal.symbol }
                val res = apiClient.placeFuturesOrder(
                    pair = pair,
                    side = side,
                    orderType = orderType,
                    totalQuantity = quantity,
                    leverage = leverage,
                    marginCurrency = marginCurrency,
                    price = if (orderType == "limit_order") entryPrice else null,
                    stopLossPrice = stopLossPrice?.takeIf { it > 0.0 },
                    takeProfitPrice = null
                )
                _orderFeedback.value = if (res.isSuccess) {
                    true to "${signal.symbol} ($marginCurrency): ${res.getOrNull() ?: "Order placed"}"
                } else {
                    false to (res.exceptionOrNull()?.message ?: "Order placement failed")
                }
            } finally {
                _isPlacingOrder.value = false
            }
        }
    }

    /**
     * Quick manual CoinDCX INR-margined USDT-M Futures order:
     * Fixed ₹100 margin and 25x leverage. Supports Limit (signal entry) or Market (current price).
     */
    fun placeQuickInrOrder(
        signal: DmiSignalSetup,
        isLimit: Boolean
    ) {
        if (_isPlacingOrder.value) return
        viewModelScope.launch {
            _isPlacingOrder.value = true
            _orderFeedback.value = null
            try {
                val apiClient = ApiClient(
                    apiKey = prefs.apiKey,
                    apiSecret = prefs.apiSecret,
                    proxyUrl = prefs.proxyUrl
                )
                val side = if (signal.isBullish) "buy" else "sell"
                val pair = signal.coinDcxPair.ifBlank { signal.symbol }
                val res = apiClient.placeFixedInrFuturesOrder(
                    pair = pair,
                    side = side,
                    isLimit = isLimit,
                    signalEntryPrice = signal.effectiveEntryPrice,
                    currentPrice = signal.currentPrice,
                    stopLossPrice = signal.effectiveSlPrice.takeIf { it > 0.0 },
                    takeProfitPrice = null,
                    marginInr = ApiClient.FIXED_INR_MARGIN_RS,
                    leverage = ApiClient.FIXED_INR_LEVERAGE
                )
                _orderFeedback.value = if (res.isSuccess) {
                    true to "${signal.symbol}: ${res.getOrNull() ?: "Order placed"}"
                } else {
                    false to (res.exceptionOrNull()?.message ?: "Order placement failed")
                }
            } finally {
                _isPlacingOrder.value = false
            }
        }
    }

    fun clearOrderFeedback() {
        _orderFeedback.value = null
    }

    fun setShowScheduleSettings(show: Boolean) {
        _showScheduleSettings.value = show
    }

    fun saveScheduledConfig(newConfig: ScheduledScanConfig) {
        ScheduledScannerManager.updateConfig(getApplication(), newConfig)
    }

    fun updateScannerConfig(
        targetMode: ScanTargetMode,
        targetModes: List<ScanTargetMode> = ScanTargetMode.normalizeModes(emptyList(), targetMode),
        topSymbolsCount: Int,
        topGainersCount: Int,
        topLosersCount: Int,
        requireConfluence: Boolean,
        adxMin: Double,
        scanIntervalSeconds: Int,
        extraAdxEnabled: Boolean,
        extraAdxDelta1: Double,
        extraAdxDelta2: Double,
        extraAdxRequireBothCandles: Boolean,
        extraAdxAsStrictFilter: Boolean,
        v2UsePercentAtr: Boolean = _uiState.value.config.v2UsePercentAtr,
        v2AtrPctMin: Double = _uiState.value.config.v2AtrPctMin,
        v2AtrDiffPctMin: Double = _uiState.value.config.v2AtrDiffPctMin,
        v2TpPercent: Double = _uiState.value.config.v2TpPercent,
        blockedSymbols: List<String> = _uiState.value.config.blockedSymbols
    ) {
        val normalizedModes = ScanTargetMode.normalizeModes(targetModes, targetMode)
        updateAndPersistConfig {
            it.copy(
                scanTargetMode = normalizedModes.firstOrNull() ?: targetMode,
                scanTargetModes = normalizedModes,
                topSymbolsCount = topSymbolsCount.coerceIn(1, 300),
                topGainersCount = topGainersCount.coerceIn(1, 100),
                topLosersCount = topLosersCount.coerceIn(1, 100),
                timeframes = listOf(DmiScannerEngine.V2_INTERVAL),
                requireMultiTimeframeConfluence = false,
                adxMin = adxMin.coerceIn(5.0, 50.0),
                scanIntervalSeconds = scanIntervalSeconds.coerceIn(5, 300),
                extraAdxEnabled = extraAdxEnabled,
                extraAdxDelta1 = extraAdxDelta1.coerceIn(0.0, 20.0),
                extraAdxDelta2 = extraAdxDelta2.coerceIn(0.0, 20.0),
                extraAdxRequireBothCandles = extraAdxRequireBothCandles,
                extraAdxAsStrictFilter = extraAdxAsStrictFilter,
                v2UsePercentAtr = v2UsePercentAtr,
                v2AtrPctMin = v2AtrPctMin.coerceIn(0.01, 20.0),
                v2AtrDiffPctMin = v2AtrDiffPctMin.coerceIn(0.005, 10.0),
                v2TpPercent = v2TpPercent.coerceIn(0.05, 100.0),
                blockedSymbols = blockedSymbols
            )
        }
    }

    fun sendPendingTelegramNow() {
        viewModelScope.launch {
            ScheduledScannerManager.sendPendingSignalsNow(getApplication())
        }
    }

    fun clearPendingTelegram() {
        ScheduledScannerManager.clearPendingSignals(getApplication())
    }

    fun testTelegramConnection(botToken: String, chatId: String, draftConfig: ScheduledScanConfig) {
        viewModelScope.launch {
            _isTestingTelegram.value = true
            _telegramTestMessage.value = null
            val res = ScheduledScannerManager.sendTestTelegramMessage(botToken, chatId, draftConfig)
            _telegramTestMessage.value = if (res.isSuccess) {
                "Success: Test message delivered to Telegram!"
            } else {
                "Failed: ${res.exceptionOrNull()?.message ?: "Unknown Telegram error"}"
            }
            _isTestingTelegram.value = false
        }
    }

    fun clearTelegramTestMessage() {
        _telegramTestMessage.value = null
    }

    fun exportSettingsBackupJson(draftConfig: ScheduledScanConfig? = null): String {
        if (draftConfig != null) {
            ScheduledScannerManager.updateConfig(getApplication(), draftConfig)
        }
        return AppPreferences(getApplication()).exportAllSettingsJson()
    }

    fun restoreSettingsBackupJson(rawJson: String): Result<ScheduledScanConfig> {
        val app = getApplication<Application>()
        val result = prefs.importAllSettingsJson(rawJson)
        if (result.isSuccess) {
            val restoredScanner = prefs.getScannerConfig().copy(
                timeframes = listOf(DmiScannerEngine.V2_INTERVAL),
                requireMultiTimeframeConfluence = false
            )
            _uiState.update { it.copy(config = restoredScanner) }
            ScheduledScannerManager.reloadFromPrefs(app)
            TrailingExecutionManager.setBackgroundServiceEnabled(app, prefs.isBackgroundServiceEnabled)
        }
        return result
    }

    override fun onCleared() {
        super.onCleared()
        ScheduledScannerManager.setUiLiveScanActive(false)
        scanJob?.cancel()
    }
}
