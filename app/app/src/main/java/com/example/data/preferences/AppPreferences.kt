package com.example.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.TrailingConfig

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("anu_trading_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_API_KEY = "coindcx_api_key"
        private const val KEY_API_SECRET = "coindcx_api_secret"
        private const val KEY_BASE_SL_ROI = "base_sl_roi"
        private const val KEY_ACTIVATION_ROI = "activation_roi"
        private const val KEY_FEE_PROTECT_ROI = "fee_protect_roi"
        private const val KEY_AUTO_TRAILING = "auto_trailing"
        private const val KEY_AUTO_EXECUTE_SL = "auto_execute_sl"
        private const val KEY_POLL_INTERVAL = "poll_interval"
        private const val KEY_USE_ATR = "use_atr"

        // Default credentials from user script for immediate out-of-the-box readiness
        const val DEFAULT_API_KEY = "ff46ff3601658d3acfd82013f06943c3e25bd63fd4b60139"
        const val DEFAULT_API_SECRET = "10b9482ad62074808c35cba9cfa58ef95e4fe84c3595870771714650df934041"
    }

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, DEFAULT_API_KEY) ?: DEFAULT_API_KEY
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var apiSecret: String
        get() = prefs.getString(KEY_API_SECRET, DEFAULT_API_SECRET) ?: DEFAULT_API_SECRET
        set(value) = prefs.edit().putString(KEY_API_SECRET, value.trim()).apply()

    var baseSlRoi: Float
        get() = prefs.getFloat(KEY_BASE_SL_ROI, -5.0f)
        set(value) = prefs.edit().putFloat(KEY_BASE_SL_ROI, value).apply()

    var activationRoi: Float
        get() = prefs.getFloat(KEY_ACTIVATION_ROI, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_ACTIVATION_ROI, value).apply()

    var feeProtectionRoi: Float
        get() = prefs.getFloat(KEY_FEE_PROTECT_ROI, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_FEE_PROTECT_ROI, value).apply()

    var isAutoTrailingEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_TRAILING, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_TRAILING, value).apply()

    var isAutoExecuteSlEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_EXECUTE_SL, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_EXECUTE_SL, value).apply()

    var pollIntervalSeconds: Int
        get() = prefs.getInt(KEY_POLL_INTERVAL, 10)
        set(value) = prefs.edit().putInt(KEY_POLL_INTERVAL, value).apply()

    var useAtr: Boolean
        get() = prefs.getBoolean(KEY_USE_ATR, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_ATR, value).apply()

    fun isPositionAutoSlEnabled(positionKey: String, defaultIfUnset: Boolean = false): Boolean {
        val prefKey = "auto_sl_$positionKey"
        return if (prefs.contains(prefKey)) {
            prefs.getBoolean(prefKey, defaultIfUnset)
        } else {
            defaultIfUnset
        }
    }

    fun setPositionAutoSlEnabled(positionKey: String, enabled: Boolean) {
        prefs.edit().putBoolean("auto_sl_$positionKey", enabled).apply()
    }

    fun setAllPositionsAutoSl(positionKeys: List<String>, enabled: Boolean) {
        val editor = prefs.edit()
        for (key in positionKeys) {
            editor.putBoolean("auto_sl_$key", enabled)
        }
        editor.apply()
    }

    fun saveTrailingConfig(config: TrailingConfig) {
        baseSlRoi = config.baseSlRoi.toFloat()
        activationRoi = config.activationRoi.toFloat()
        feeProtectionRoi = config.feeProtectionRoi.toFloat()
        isAutoTrailingEnabled = config.autoTrailingEnabled
        isAutoExecuteSlEnabled = config.autoExecuteSl
        pollIntervalSeconds = config.pollIntervalSeconds
        useAtr = config.useAtr
    }

    fun getTrailingConfig(): TrailingConfig {
        return TrailingConfig(
            baseSlRoi = baseSlRoi.toDouble(),
            activationRoi = activationRoi.toDouble(),
            feeProtectionRoi = feeProtectionRoi.toDouble(),
            autoTrailingEnabled = isAutoTrailingEnabled,
            autoExecuteSl = isAutoExecuteSlEnabled,
            pollIntervalSeconds = pollIntervalSeconds,
            useAtr = useAtr
        )
    }
}
