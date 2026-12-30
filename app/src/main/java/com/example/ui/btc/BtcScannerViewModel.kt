package com.example.ui.btc

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.api.ApiClient
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.BtcScanConfig
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.BtcScannerStatus
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.SignalSoundAlertHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BtcScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)

    val config: StateFlow<BtcScanConfig> = BtcScannerManager.config
    val status: StateFlow<BtcScannerStatus> = BtcScannerManager.status
    val isBackgroundEnabled: StateFlow<Boolean> = TrailingExecutionManager.isBackgroundEnabled

    private val _isPlacingOrder = MutableStateFlow(false)
    val isPlacingOrder: StateFlow<Boolean> = _isPlacingOrder.asStateFlow()

    private val _orderFeedback = MutableStateFlow<Pair<Boolean, String>?>(null)
    val orderFeedback: StateFlow<Pair<Boolean, String>?> = _orderFeedback.asStateFlow()

    init {
        TrailingExecutionManager.init(application)
        BtcScannerManager.init(application)
    }

    fun scanNow(timeframes: List<String> = listOf("15m", "4h", "1d")) {
        viewModelScope.launch {
            BtcScannerManager.scanBtc(
                context = getApplication(),
                timeframes = timeframes,
                isManual = true
            )
        }
    }

    fun toggleAuto15m(enabled: Boolean) {
        updateConfig { it.copy(auto15mEnabled = enabled) }
    }

    fun toggleAuto1d(enabled: Boolean) {
        updateConfig { it.copy(auto1dEnabled = enabled) }
    }

    fun toggleAuto4h(enabled: Boolean) {
        updateConfig { it.copy(auto4hEnabled = enabled) }
    }

    fun toggleSound(enabled: Boolean) {
        updateConfig { it.copy(soundAlertEnabled = enabled) }
    }

    fun toggleTelegram(enabled: Boolean) {
        updateConfig { it.copy(telegramEnabled = enabled) }
    }

    fun toggleAutoOrder(enabled: Boolean) {
        updateConfig { it.copy(autoOrderEnabled = enabled) }
    }

    fun addBlackoutWindow(fromHour: Int, fromMinute: Int, toHour: Int, toMinute: Int) {
        val newSlot = com.example.data.scanner.BlackoutWindow(
            fromHourIst = fromHour.coerceIn(0, 23),
            fromMinuteIst = fromMinute.coerceIn(0, 59),
            toHourIst = toHour.coerceIn(0, 23),
            toMinuteIst = toMinute.coerceIn(0, 59),
            isEnabled = true
        )
        updateConfig { it.copy(blackoutWindows = it.blackoutWindows + newSlot) }
    }

    fun toggleBlackoutWindow(id: String, enabled: Boolean) {
        updateConfig { cfg ->
            cfg.copy(
                blackoutWindows = cfg.blackoutWindows.map { w ->
                    if (w.id == id) w.copy(isEnabled = enabled) else w
                }
            )
        }
    }

    fun removeBlackoutWindow(id: String) {
        updateConfig { cfg ->
            cfg.copy(blackoutWindows = cfg.blackoutWindows.filterNot { it.id == id })
        }
    }

    fun updateTpPercent(tpPercent: Double) {
        updateConfig { it.copy(tpPercent = tpPercent.coerceIn(0.05, 100.0)) }
    }

    fun saveBtcConfig(newConfig: BtcScanConfig) {
        BtcScannerManager.updateConfig(getApplication(), newConfig)
    }

    fun testLoudBeep() {
        viewModelScope.launch {
            SignalSoundAlertHelper.playBtcLoudBeep(getApplication())
        }
    }

    fun clearHistory() {
        BtcScannerManager.clearHistory(getApplication())
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        TrailingExecutionManager.setBackgroundServiceEnabled(getApplication(), enabled)
    }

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
                val pair = signal.coinDcxPair.ifBlank { BtcScannerManager.BTC_PAIR }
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

    private fun updateConfig(transform: (BtcScanConfig) -> BtcScanConfig) {
        val updated = transform(config.value)
        BtcScannerManager.updateConfig(getApplication(), updated)
    }
}
