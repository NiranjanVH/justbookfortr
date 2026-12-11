package com.example.ui.scanner

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.papertrading.PaperTradingRepository
import com.example.data.scanner.DmiScannerRepository
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScannerUiState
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
    val paperTradingRepo = PaperTradingRepository.getInstance(application)

    private val _uiState = MutableStateFlow(ScannerUiState())
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var autoScanLoopJob: Job? = null

    init {
        viewModelScope.launch {
            repository.signals.collect { signals ->
                _uiState.update { it.copy(signals = signals) }
            }
        }
    }

    /**
     * Executes a scan based on selected target mode (Top Volume, Top Gainers, Top Losers, Gainers & Losers)
     * and active timeframes (checking for multi-timeframe confluence and extra_adx acceleration).
     * If auto paper trading is enabled, immediately opens simulated trades on all new signals.
     */
    fun startScan() {
        if (_uiState.value.isScanning) return

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val config = _uiState.value.config
            val modeDescription = when (config.scanTargetMode) {
                ScanTargetMode.TOP_VOLUME -> "Top ${config.topSymbolsCount} Volume"
                ScanTargetMode.TOP_GAINERS -> "Top ${config.topGainersCount} Gainers (00:00 UTC)"
                ScanTargetMode.TOP_LOSERS -> "Top ${config.topLosersCount} Losers (00:00 UTC)"
                ScanTargetMode.GAINERS_AND_LOSERS -> "Top ${config.topGainersCount} Gainers & Top ${config.topLosersCount} Losers"
            }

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
                    statusMessage = "Fetching $modeDescription tickers from Binance..."
                )
            }

            val targetTickers = repository.getTargetTickers(config)

            if (targetTickers.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        statusMessage = "Failed to fetch Binance Futures tickers. Check internet connection."
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    totalSymbolsToScan = targetTickers.size,
                    statusMessage = "Scanning ${targetTickers.size} symbols ($modeDescription) for $tfDescription..."
                )
            }

            var newSignalsFoundInPass = 0

            targetTickers.forEachIndexed { index, ticker ->
                if (!isActive) return@launch

                _uiState.update {
                    it.copy(
                        currentScanningSymbol = ticker.symbol,
                        scannedCount = index + 1,
                        currentProgress = (index + 1).toFloat() / targetTickers.size.toFloat()
                    )
                }

                try {
                    val found = repository.scanSymbol(
                        symbol = ticker.symbol,
                        timeframes = config.timeframes,
                        config = config,
                        dayChangePercent = ticker.priceChangePercent
                    )
                    if (found.isNotEmpty()) {
                        repository.addDiscoveredSignals(found)
                        newSignalsFoundInPass += found.size

                        // Automatically take fake/paper trades if enabled
                        if (paperTradingRepo.config.value.isAutoPaperTradeOnSignal) {
                            found.forEach { sig ->
                                paperTradingRepo.openTradeFromSignal(sig)
                            }
                        }

                        if (config.isSoundAlertEnabled) {
                            repository.playSoundAlert()
                        }
                    }
                } catch (e: Exception) {
                    // ignore symbol error and continue
                }
            }

            val timestampIst = DmiSignalSetup.getCurrentIstTimestamp()
            _uiState.update {
                it.copy(
                    isScanning = false,
                    currentProgress = 1f,
                    lastScanTimeIst = timestampIst,
                    statusMessage = "Scan complete ($modeDescription • $tfDescription). Found $newSignalsFoundInPass setup(s) at $timestampIst."
                )
            }
        }
    }

    fun openPaperTradeOnSignal(
        signal: DmiSignalSetup,
        customMargin: Double? = null,
        customLeverage: Int? = null,
        forceOpen: Boolean = false
    ) {
        viewModelScope.launch {
            paperTradingRepo.openTradeFromSignal(signal, customMargin, customLeverage, forceOpen)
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
        _uiState.update {
            it.copy(config = it.config.copy(scanTargetMode = mode))
        }
    }

    fun toggleMultiTimeframeConfluence(enabled: Boolean) {
        _uiState.update {
            it.copy(config = it.config.copy(requireMultiTimeframeConfluence = enabled))
        }
    }

    fun toggleExtraAdx(enabled: Boolean) {
        _uiState.update {
            it.copy(config = it.config.copy(extraAdxEnabled = enabled))
        }
    }

    fun setExtraAdxPreset(delta1: Double, delta2: Double, requireBoth: Boolean, strictFilter: Boolean) {
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    extraAdxEnabled = true,
                    extraAdxDelta1 = delta1,
                    extraAdxDelta2 = delta2,
                    extraAdxRequireBothCandles = requireBoth,
                    extraAdxAsStrictFilter = strictFilter
                )
            )
        }
    }

    fun updateScannerConfig(
        targetMode: ScanTargetMode,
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
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    scanTargetMode = targetMode,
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
            )
        }
    }

    fun toggleAutoScan(enabled: Boolean) {
        _uiState.update {
            it.copy(config = it.config.copy(isAutoScanEnabled = enabled))
        }

        autoScanLoopJob?.cancel()
        autoScanLoopJob = null

        if (enabled) {
            autoScanLoopJob = viewModelScope.launch {
                while (isActive) {
                    startScan()
                    scanJob?.join()
                    val interval = _uiState.value.config.scanIntervalSeconds.coerceIn(5, 300)
                    delay(interval * 1000L)
                }
            }
        }
    }

    fun toggleSoundAlert(enabled: Boolean) {
        _uiState.update {
            it.copy(config = it.config.copy(isSoundAlertEnabled = enabled))
        }
    }

    fun setTimeframeFilter(filter: String) {
        _uiState.update { it.copy(selectedTimeframeFilter = filter) }
    }

    fun setSignalFilter(filter: String) {
        _uiState.update { it.copy(selectedSignalFilter = filter) }
    }

    fun setTimeframes(timeframes: List<String>) {
        _uiState.update {
            it.copy(config = it.config.copy(timeframes = timeframes))
        }
    }

    fun toggleTimeframeSelection(timeframe: String) {
        val currentTfs = _uiState.value.config.timeframes.toMutableList()
        if (currentTfs.contains(timeframe)) {
            if (currentTfs.size > 1) currentTfs.remove(timeframe)
        } else {
            currentTfs.add(timeframe)
        }
        _uiState.update {
            it.copy(config = it.config.copy(timeframes = currentTfs))
        }
    }

    fun clearSignals() {
        repository.clearSignals()
    }

    override fun onCleared() {
        super.onCleared()
        scanJob?.cancel()
        autoScanLoopJob?.cancel()
    }
}
