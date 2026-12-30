package com.example.ui.zec

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.engine.TrailingExecutionManager
import com.example.data.scanner.ZecStrategyConfig
import com.example.data.scanner.ZecStrategyManager
import com.example.data.scanner.ZecStrategyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ZecStrategyViewModel(application: Application) : AndroidViewModel(application) {

    val config: StateFlow<ZecStrategyConfig> = ZecStrategyManager.config
    val status: StateFlow<ZecStrategyStatus> = ZecStrategyManager.status
    val isBackgroundEnabled: StateFlow<Boolean> = TrailingExecutionManager.isBackgroundEnabled

    private val _feedback = MutableStateFlow<Pair<Boolean, String>?>(null)
    val feedback: StateFlow<Pair<Boolean, String>?> = _feedback.asStateFlow()

    init {
        TrailingExecutionManager.init(application)
        ZecStrategyManager.init(application)
    }

    fun checkNow() {
        viewModelScope.launch {
            ZecStrategyManager.evaluateNow(getApplication(), isManual = true)
        }
    }

    fun cancelOpenOrders() {
        viewModelScope.launch {
            val res = ZecStrategyManager.cancelOpenOrdersNow(getApplication())
            _feedback.value = if (res.isSuccess) {
                true to (res.getOrNull() ?: "Orders cancelled")
            } else {
                false to (res.exceptionOrNull()?.message ?: "Cancel failed")
            }
        }
    }

    fun toggleAutoOrder(enabled: Boolean) {
        updateConfig { it.copy(autoOrderEnabled = enabled) }
    }

    fun toggleMonitor(enabled: Boolean) {
        updateConfig { it.copy(monitorEnabled = enabled) }
    }

    fun toggleSound(enabled: Boolean) {
        updateConfig { it.copy(soundAlertEnabled = enabled) }
    }

    fun toggleTelegram(enabled: Boolean) {
        updateConfig { it.copy(telegramEnabled = enabled) }
    }

    fun saveConfig(newConfig: ZecStrategyConfig) {
        ZecStrategyManager.updateConfig(getApplication(), newConfig)
    }

    fun clearLogs() {
        ZecStrategyManager.clearLogs(getApplication())
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        TrailingExecutionManager.setBackgroundServiceEnabled(getApplication(), enabled)
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    private fun updateConfig(transform: (ZecStrategyConfig) -> ZecStrategyConfig) {
        ZecStrategyManager.updateConfig(getApplication(), transform(config.value))
    }
}
