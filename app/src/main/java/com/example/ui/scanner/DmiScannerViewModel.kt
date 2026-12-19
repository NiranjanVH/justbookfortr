package com.example.ui.scanner

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.DmiScannerRepository
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScannerUiState
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.ScheduledScanStatus
import com.example.data.scanner.ScheduledScannerManager
import com.example.service.TrailingForegroundService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
        ScannerUiState(config = prefs.getScannerConfig())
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

    private var scanJob: Job? = null
    private var autoScanLoopJob: Job? = null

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

        if (_uiState.value.config.isAutoScanEnabled) {
            startAutoScanLoop()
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
     * Executes a scan restricted strictly to active CoinDCX Futures symbols based on selected target mode
     * (Top Volume, Top Gainers, Top Losers, Gainers & Losers) and active timeframes.
     */
    fun startScan() {
        if (_uiState.value.isScanning) return

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            ScheduledScannerManager.setUiLiveScanActive(true)
            try {
                val config = _uiState.value.config
                val modeDescription = ScanTargetMode.summarize(
                    modes = config.effectiveTargetModes,
                    topGainersCount = config.topGainersCount,
                    topLosersCount = config.topLosersCount,
                    topVolumeCount = config.topSymbolsCount
                )

                val tfDescription = if (config.requireMultiTimeframeConfluence && config.timeframes.size >= 2) {
                    "Confluence [${config.timeframes.joinToString(" + ")}]"
                } else {
                    "[${config.timeframes.joinToString(", ")}]"
                }

                _uiState.update {
                    it.copy(
                        isScanning = true,
                        currentProgress = 0f,
                        scannedCount = 0,
                        statusMessage = "Fetching active CoinDCX Futures pairs ($modeDescription)..."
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
                                ?: "Failed to fetch CoinDCX Futures tickers. Check internet connection."
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        totalSymbolsToScan = targetTickers.size,
                        activeCoinDcxCount = targetResult.totalCoinDcxPairs,
                        statusMessage = "Scanning ${targetTickers.size} of ${targetResult.totalCoinDcxPairs} CoinDCX Futures ($modeDescription) for $tfDescription..."
                    )
                }

                var newSignalsFoundInPass = 0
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
                            timeframes = config.timeframes,
                            config = config,
                            dayChangePercent = ticker.priceChangePercent,
                            scheduledConfig = scheduledConfig.value
                        ).map { it.copy(sourceLabel = "Live Scanner") }
                        if (found.isNotEmpty()) {
                            repository.addDiscoveredSignals(found)
                            discoveredInPass.addAll(found)
                            newSignalsFoundInPass += found.size

                            if (config.isSoundAlertEnabled) {
                                repository.playSoundAlert()
                            }
                        }
                    } catch (_: Exception) {
                        // ignore symbol error and continue
                    }
                }

                if (discoveredInPass.isNotEmpty()) {
                    ScheduledScannerManager.sendLiveSignalsIfEnabled(
                        context = getApplication(),
                        discovered = discoveredInPass
                    )
                }

                val timestampIst = DmiSignalSetup.getCurrentIstTimestamp()
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        currentProgress = 1f,
                        lastScanTimeIst = timestampIst,
                        statusMessage = "CoinDCX Futures scan complete (${targetTickers.size}/${targetResult.totalCoinDcxPairs} pairs • $tfDescription). Found $newSignalsFoundInPass setup(s) at $timestampIst."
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
                statusMessage = "Scan stopped by user."
            )
        }
    }

    fun setScanTargetMode(mode: ScanTargetMode) {
        toggleScanTargetMode(mode)
    }

    fun toggleScanTargetMode(mode: ScanTargetMode) {
        updateAndPersistConfig { current ->
            val updated = ScanTargetMode.toggleMode(current.effectiveTargetModes, mode)
            current.copy(
                scanTargetMode = updated.firstOrNull() ?: current.scanTargetMode,
                scanTargetModes = updated
            )
        }
    }

    fun toggleMultiTimeframeConfluence(enabled: Boolean) {
        updateAndPersistConfig { it.copy(requireMultiTimeframeConfluence = enabled) }
    }

    fun toggleExtraAdx(enabled: Boolean) {
        updateAndPersistConfig { it.copy(extraAdxEnabled = enabled) }
    }

    fun setExtraAdxPreset(delta1: Double, delta2: Double, requireBoth: Boolean, strictFilter: Boolean) {
        updateAndPersistConfig {
            it.copy(
                extraAdxEnabled = true,
                extraAdxDelta1 = delta1,
                extraAdxDelta2 = delta2,
                extraAdxRequireBothCandles = requireBoth,
                extraAdxAsStrictFilter = strictFilter
            )
        }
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
        extraAdxAsStrictFilter: Boolean
    ) {
        val normalizedModes = ScanTargetMode.normalizeModes(targetModes, targetMode)
        updateAndPersistConfig {
            it.copy(
                scanTargetMode = normalizedModes.firstOrNull() ?: targetMode,
                scanTargetModes = normalizedModes,
                topSymbolsCount = topSymbolsCount.coerceIn(5, 300),
                topGainersCount = topGainersCount.coerceIn(1, 100),
                topLosersCount = topLosersCount.coerceIn(1, 100),
                requireMultiTimeframeConfluence = requireConfluence,
                adxMin = adxMin.coerceIn(5.0, 50.0),
                scanIntervalSeconds = scanIntervalSeconds.coerceIn(5, 300),
                extraAdxEnabled = extraAdxEnabled,
                extraAdxDelta1 = extraAdxDelta1.coerceIn(0.0, 20.0),
                extraAdxDelta2 = extraAdxDelta2.coerceIn(0.0, 20.0),
                extraAdxRequireBothCandles = extraAdxRequireBothCandles,
                extraAdxAsStrictFilter = extraAdxAsStrictFilter
            )
        }
    }

    private fun startAutoScanLoop() {
        autoScanLoopJob?.cancel()
        autoScanLoopJob = viewModelScope.launch {
            while (isActive) {
                startScan()
                scanJob?.join()
                val interval = _uiState.value.config.scanIntervalSeconds.coerceIn(5, 300)
                delay(interval * 1000L)
            }
        }
    }

    fun toggleAutoScan(enabled: Boolean) {
        updateAndPersistConfig { it.copy(isAutoScanEnabled = enabled) }

        autoScanLoopJob?.cancel()
        autoScanLoopJob = null

        if (enabled) {
            startAutoScanLoop()
            if (isBackgroundEnabled.value) {
                TrailingForegroundService.refreshNow(getApplication())
            }
        }
    }

    fun toggleSoundAlert(enabled: Boolean) {
        updateAndPersistConfig { it.copy(isSoundAlertEnabled = enabled) }
    }

    fun setTimeframeFilter(filter: String) {
        _uiState.update { it.copy(selectedTimeframeFilter = filter) }
    }

    fun setSignalFilter(filter: String) {
        _uiState.update { it.copy(selectedSignalFilter = filter) }
    }

    fun setTimeframes(timeframes: List<String>) {
        updateAndPersistConfig { it.copy(timeframes = timeframes) }
    }

    fun toggleTimeframeSelection(timeframe: String) {
        val currentTfs = _uiState.value.config.timeframes.toMutableList()
        if (currentTfs.contains(timeframe)) {
            if (currentTfs.size > 1) currentTfs.remove(timeframe)
        } else {
            currentTfs.add(timeframe)
        }
        updateAndPersistConfig { it.copy(timeframes = currentTfs) }
    }

    fun clearSignals() {
        repository.clearSignals()
    }

    fun setShowScheduleSettings(show: Boolean) {
        _showScheduleSettings.value = show
    }

    fun saveScheduledConfig(newConfig: ScheduledScanConfig) {
        ScheduledScannerManager.updateConfig(getApplication(), newConfig)
    }

    fun runScheduledScanNow() {
        viewModelScope.launch {
            ScheduledScannerManager.executeScheduledScan(
                context = getApplication(),
                isManualTrigger = true,
                scannerRules = _uiState.value.config,
                repositoryOverride = repository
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

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        TrailingExecutionManager.setBackgroundServiceEnabled(getApplication(), enabled)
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
            val restoredScanner = prefs.getScannerConfig()
            _uiState.update { it.copy(config = restoredScanner) }
            if (restoredScanner.isAutoScanEnabled) {
                startAutoScanLoop()
            } else {
                autoScanLoopJob?.cancel()
                autoScanLoopJob = null
            }
            ScheduledScannerManager.reloadFromPrefs(app)
            TrailingExecutionManager.setBackgroundServiceEnabled(app, prefs.isBackgroundServiceEnabled)
        }
        return result
    }

    override fun onCleared() {
        super.onCleared()
        ScheduledScannerManager.setUiLiveScanActive(false)
        scanJob?.cancel()
        autoScanLoopJob?.cancel()
    }
}
