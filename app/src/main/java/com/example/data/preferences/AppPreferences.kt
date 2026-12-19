package com.example.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.data.model.TrailingConfig
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.QueuedTelegramSignal
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScheduleRule
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.SlReferenceMode
import com.example.data.scanner.TimeframeSignalDetail
import org.json.JSONArray
import org.json.JSONObject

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

        // Scheduled Scanner & Telegram settings
        private const val KEY_SCHED_ENABLED = "sched_scan_enabled"
        private const val KEY_SCHED_HOUR_IST = "sched_scan_hour_ist"
        private const val KEY_SCHED_MINUTE_IST = "sched_scan_minute_ist"
        private const val KEY_SCHED_TIMEFRAME = "sched_scan_timeframe"
        private const val KEY_SCHED_MIN_SIGNALS = "sched_scan_min_signals"
        private const val KEY_SCHED_TP_PCT = "sched_scan_tp_pct"
        private const val KEY_SCHED_SL_PCT = "sched_scan_sl_pct"
        private const val KEY_SCHED_SL_REF_MODE = "sched_scan_sl_ref_mode"
        private const val KEY_SCHED_EMA_15M = "sched_ema_15m"
        private const val KEY_SCHED_EMA_1H = "sched_ema_1h"
        private const val KEY_SCHED_EMA_4H = "sched_ema_4h"
        private const val KEY_SCHED_EMA_1D = "sched_ema_1d"
        private const val KEY_SCHED_RULES_JSON = "sched_rules_json"
        private const val KEY_SCHED_RULE_LAST_RUN_JSON = "sched_rule_last_run_json"
        private const val KEY_SCHED_RULE_LAST_RUN_EPOCH_JSON = "sched_rule_last_run_epoch_json"
        private const val KEY_TELEGRAM_BOT_TOKEN = "telegram_bot_token"
        private const val KEY_TELEGRAM_CHAT_ID = "telegram_chat_id"
        private const val KEY_AUTO_SEND_LIVE_TELEGRAM = "auto_send_live_telegram"
        private const val KEY_LIVE_SENT_SIGNALS_JSON = "live_sent_signals_json"
        private const val KEY_BG_SERVICE_ENABLED = "bg_service_enabled"
        private const val KEY_SCANNER_CONFIG_JSON = "live_scanner_config_json"
        private const val KEY_DISCOVERED_SIGNALS_JSON = "discovered_signals_json"
        private const val KEY_PENDING_TELEGRAM_SIGNALS = "pending_telegram_signals_json"
        private const val KEY_LAST_SCHED_RUN_DATE_IST = "last_sched_run_date_ist"
        private const val KEY_LAST_SCHED_RUN_TIME_IST = "last_sched_run_time_ist"
        private const val KEY_LAST_TELEGRAM_SENT_TIME_IST = "last_telegram_sent_time_ist"
        private const val KEY_LAST_SCHED_STATUS = "last_sched_status"

        // Credentials are configured by the user in Settings
        const val DEFAULT_API_KEY = ""
        const val DEFAULT_API_SECRET = ""
    }

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, DEFAULT_API_KEY) ?: DEFAULT_API_KEY
        set(value) = prefs.edit(commit = true) { putString(KEY_API_KEY, value.trim()) }

    var apiSecret: String
        get() = prefs.getString(KEY_API_SECRET, DEFAULT_API_SECRET) ?: DEFAULT_API_SECRET
        set(value) = prefs.edit(commit = true) { putString(KEY_API_SECRET, value.trim()) }

    var baseSlRoi: Float
        get() = prefs.getFloat(KEY_BASE_SL_ROI, -5.0f)
        set(value) = prefs.edit { putFloat(KEY_BASE_SL_ROI, value) }

    var activationRoi: Float
        get() = prefs.getFloat(KEY_ACTIVATION_ROI, 1.0f)
        set(value) = prefs.edit { putFloat(KEY_ACTIVATION_ROI, value) }

    var feeProtectionRoi: Float
        get() = prefs.getFloat(KEY_FEE_PROTECT_ROI, 2.0f)
        set(value) = prefs.edit { putFloat(KEY_FEE_PROTECT_ROI, value) }

    var isAutoTrailingEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_TRAILING, true)
        set(value) = prefs.edit(commit = true) { putBoolean(KEY_AUTO_TRAILING, value) }

    var isBackgroundServiceEnabled: Boolean
        get() = prefs.getBoolean(KEY_BG_SERVICE_ENABLED, true)
        set(value) = prefs.edit(commit = true) { putBoolean(KEY_BG_SERVICE_ENABLED, value) }

    var isAutoExecuteSlEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_EXECUTE_SL, false)
        set(value) = prefs.edit(commit = true) { putBoolean(KEY_AUTO_EXECUTE_SL, value) }

    var pollIntervalSeconds: Int
        get() = prefs.getInt(KEY_POLL_INTERVAL, 10)
        set(value) = prefs.edit { putInt(KEY_POLL_INTERVAL, value) }

    var useAtr: Boolean
        get() = prefs.getBoolean(KEY_USE_ATR, true)
        set(value) = prefs.edit { putBoolean(KEY_USE_ATR, value) }

    fun isPositionAutoSlEnabled(positionKey: String, defaultIfUnset: Boolean = false): Boolean {
        val prefKey = "auto_sl_$positionKey"
        return if (prefs.contains(prefKey)) {
            prefs.getBoolean(prefKey, defaultIfUnset)
        } else {
            defaultIfUnset
        }
    }

    fun setPositionAutoSlEnabled(positionKey: String, enabled: Boolean) {
        prefs.edit { putBoolean("auto_sl_$positionKey", enabled) }
    }

    fun setAllPositionsAutoSl(positionKeys: List<String>, enabled: Boolean) {
        prefs.edit {
            for (key in positionKeys) {
                putBoolean("auto_sl_$key", enabled)
            }
        }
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

    fun saveScheduledScanConfig(config: ScheduledScanConfig) {
        val rulesJson = serializeScheduleRules(config.rules)
        val firstActive = config.activeRules.firstOrNull() ?: config.rules.firstOrNull()
        prefs.edit(commit = true) {
            putBoolean(KEY_SCHED_ENABLED, config.isEnabled)
            putInt(KEY_SCHED_HOUR_IST, (firstActive?.hourIst ?: config.scheduleHourIst).coerceIn(0, 23))
            putInt(KEY_SCHED_MINUTE_IST, (firstActive?.minuteIst ?: config.scheduleMinuteIst).coerceIn(0, 59))
            putString(KEY_SCHED_TIMEFRAME, firstActive?.timeframe ?: config.scheduledTimeframe)
            putInt(KEY_SCHED_MIN_SIGNALS, config.minSignalsToSend.coerceIn(1, 50))
            putFloat(KEY_SCHED_TP_PCT, (firstActive?.tpPercent ?: config.tpPercent).toFloat())
            putFloat(KEY_SCHED_SL_PCT, (firstActive?.slPercent ?: config.slPercent).toFloat())
            putString(KEY_SCHED_SL_REF_MODE, (firstActive?.slReferenceMode ?: config.slReferenceMode).name)
            putInt(KEY_SCHED_EMA_15M, config.emaPeriod15m.coerceIn(2, 500))
            putInt(KEY_SCHED_EMA_1H, config.emaPeriod1h.coerceIn(2, 500))
            putInt(KEY_SCHED_EMA_4H, config.emaPeriod4h.coerceIn(2, 500))
            putInt(KEY_SCHED_EMA_1D, config.emaPeriod1d.coerceIn(2, 500))
            putString(KEY_SCHED_RULES_JSON, rulesJson)
            putString(KEY_TELEGRAM_BOT_TOKEN, config.telegramBotToken.trim())
            putString(KEY_TELEGRAM_CHAT_ID, config.telegramChatId.trim())
            putBoolean(KEY_AUTO_SEND_LIVE_TELEGRAM, config.autoSendLiveScanToTelegram)
        }
    }

    fun getScheduledScanConfig(): ScheduledScanConfig {
        val slRefName = prefs.getString(KEY_SCHED_SL_REF_MODE, SlReferenceMode.FROM_EMA_ENTRY.name)
        val slRefMode = SlReferenceMode.entries.find { it.name == slRefName }
            ?: SlReferenceMode.FROM_EMA_ENTRY

        val legacyHour = prefs.getInt(KEY_SCHED_HOUR_IST, 6).coerceIn(0, 23)
        val legacyMinute = prefs.getInt(KEY_SCHED_MINUTE_IST, 0).coerceIn(0, 59)
        val legacyTf = prefs.getString(KEY_SCHED_TIMEFRAME, "1d") ?: "1d"
        val legacyTp = prefs.getFloat(KEY_SCHED_TP_PCT, 0.5f).toDouble()
        val legacySl = prefs.getFloat(KEY_SCHED_SL_PCT, 0.5f).toDouble()
        val ema15m = prefs.getInt(KEY_SCHED_EMA_15M, 20).coerceIn(2, 500)
        val ema1h = prefs.getInt(KEY_SCHED_EMA_1H, 20).coerceIn(2, 500)
        val ema4h = prefs.getInt(KEY_SCHED_EMA_4H, 20).coerceIn(2, 500)
        val ema1d = prefs.getInt(KEY_SCHED_EMA_1D, 20).coerceIn(2, 500)

        val rulesRaw = prefs.getString(KEY_SCHED_RULES_JSON, null)
        val parsedRules = if (!rulesRaw.isNullOrBlank()) {
            parseScheduleRules(rulesRaw)
        } else {
            emptyList()
        }

        val finalRules = if (parsedRules.isNotEmpty()) {
            parsedRules
        } else {
            val fallbackEma = when (legacyTf.lowercase()) {
                "15m" -> ema15m
                "1h" -> ema1h
                "4h" -> ema4h
                else -> ema1d
            }
            listOf(
                ScheduledScanConfig.defaultMorningRule().copy(
                    isEnabled = prefs.getBoolean(KEY_SCHED_ENABLED, true),
                    hourIst = legacyHour,
                    minuteIst = legacyMinute,
                    timeframe = legacyTf,
                    emaPeriod = fallbackEma,
                    tpPercent = legacyTp,
                    slPercent = legacySl,
                    slReferenceMode = slRefMode
                )
            )
        }

        return ScheduledScanConfig(
            isEnabled = prefs.getBoolean(KEY_SCHED_ENABLED, true),
            scheduleHourIst = legacyHour,
            scheduleMinuteIst = legacyMinute,
            scheduledTimeframe = legacyTf,
            minSignalsToSend = prefs.getInt(KEY_SCHED_MIN_SIGNALS, 3).coerceIn(1, 50),
            tpPercent = legacyTp,
            slPercent = legacySl,
            slReferenceMode = slRefMode,
            emaPeriod15m = ema15m,
            emaPeriod1h = ema1h,
            emaPeriod4h = ema4h,
            emaPeriod1d = ema1d,
            telegramBotToken = prefs.getString(KEY_TELEGRAM_BOT_TOKEN, "") ?: "",
            telegramChatId = prefs.getString(KEY_TELEGRAM_CHAT_ID, "") ?: "",
            autoSendLiveScanToTelegram = prefs.getBoolean(KEY_AUTO_SEND_LIVE_TELEGRAM, true),
            rules = finalRules
        )
    }

    private fun serializeScheduleRules(rules: List<ScheduleRule>): String {
        val arr = JSONArray()
        for (rule in rules) {
            val modesArr = JSONArray().apply {
                rule.effectiveTargetModes.forEach { put(it.name) }
            }
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("label", rule.label)
                    put("isEnabled", rule.isEnabled)
                    put("hourIst", rule.hourIst.coerceIn(0, 23))
                    put("minuteIst", rule.minuteIst.coerceIn(0, 59))
                    put("repeatHours", rule.effectiveRepeatHours.coerceIn(0, 24))
                    put("repeatMinutes", rule.effectiveRepeatMinutes.coerceIn(0, 59))
                    put("repeatIntervalMinutes", (rule.effectiveRepeatHours * 60 + rule.effectiveRepeatMinutes).coerceIn(0, 1499))
                    put("timeframe", rule.timeframe)
                    put("requireConfluence", rule.requireConfluence)
                    put("timeframes", JSONArray(rule.effectiveTimeframes))
                    put("emaPeriod", rule.emaPeriod.coerceIn(2, 500))
                    put("targetMode", (rule.effectiveTargetModes.firstOrNull() ?: rule.targetMode).name)
                    put("targetModes", modesArr)
                    put("topGainersCount", rule.topGainersCount.coerceIn(1, 100))
                    put("topLosersCount", rule.topLosersCount.coerceIn(1, 100))
                    put("topVolumeCount", rule.topVolumeCount.coerceIn(5, 300))
                    put("tpPercent", rule.tpPercent)
                    put("slPercent", rule.slPercent)
                    put("slReferenceMode", rule.slReferenceMode.name)
                }
            )
        }
        return arr.toString()
    }

    private fun parseScheduleRules(raw: String): List<ScheduleRule> {
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<ScheduleRule>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val modeName = obj.optString("targetMode", ScanTargetMode.GAINERS_AND_LOSERS.name)
                val targetMode = ScanTargetMode.entries.find { it.name == modeName }
                    ?: ScanTargetMode.GAINERS_AND_LOSERS
                val modesArr = obj.optJSONArray("targetModes")
                val parsedModes = if (modesArr != null && modesArr.length() > 0) {
                    (0 until modesArr.length()).mapNotNull { idx ->
                        val name = modesArr.optString(idx)
                        ScanTargetMode.entries.find { it.name == name }
                    }
                } else {
                    emptyList()
                }
                val effectiveModes = ScanTargetMode.normalizeModes(parsedModes, targetMode)

                val slRefName = obj.optString("slReferenceMode", SlReferenceMode.FROM_EMA_ENTRY.name)
                val slRef = SlReferenceMode.entries.find { it.name == slRefName }
                    ?: SlReferenceMode.FROM_EMA_ENTRY
                val primaryTf = obj.optString("timeframe", "1d").ifBlank { "1d" }
                val reqConfluence = obj.optBoolean("requireConfluence", false)
                val tfArr = obj.optJSONArray("timeframes")
                val parsedTfs = if (tfArr != null && tfArr.length() > 0) {
                    (0 until tfArr.length()).mapNotNull { idx ->
                        tfArr.optString(idx)?.takeIf { it.isNotBlank() }
                    }.ifEmpty { listOf(primaryTf) }
                } else {
                    listOf(primaryTf)
                }

                list.add(
                    ScheduleRule(
                        id = obj.optString("id").ifBlank { "rule_$i" },
                        label = obj.optString("label", "Rule ${i + 1}"),
                        isEnabled = obj.optBoolean("isEnabled", true),
                        hourIst = obj.optInt("hourIst", 6).coerceIn(0, 23),
                        minuteIst = obj.optInt("minuteIst", 0).coerceIn(0, 59),
                        repeatIntervalMinutes = obj.optInt("repeatIntervalMinutes", 0).coerceIn(0, 1499),
                        repeatHours = if (obj.has("repeatHours")) {
                            obj.optInt("repeatHours", 0).coerceIn(0, 24)
                        } else {
                            val legacy = obj.optInt("repeatIntervalMinutes", 0).coerceIn(0, 1499)
                            if (legacy >= 60) legacy / 60 else 0
                        },
                        repeatMinutes = if (obj.has("repeatMinutes")) {
                            obj.optInt("repeatMinutes", 0).coerceIn(0, 59)
                        } else {
                            val legacy = obj.optInt("repeatIntervalMinutes", 0).coerceIn(0, 1499)
                            if (legacy >= 60) legacy % 60 else legacy
                        },
                        timeframe = primaryTf,
                        requireConfluence = reqConfluence,
                        timeframes = parsedTfs,
                        emaPeriod = obj.optInt("emaPeriod", 20).coerceIn(2, 500),
                        targetMode = targetMode,
                        targetModes = effectiveModes,
                        topGainersCount = obj.optInt("topGainersCount", 10).coerceIn(1, 100),
                        topLosersCount = obj.optInt("topLosersCount", 10).coerceIn(1, 100),
                        topVolumeCount = obj.optInt("topVolumeCount", 20).coerceIn(5, 300),
                        tpPercent = obj.optDouble("tpPercent", 0.5).coerceIn(0.05, 100.0),
                        slPercent = obj.optDouble("slPercent", 0.5).coerceIn(0.05, 100.0),
                        slReferenceMode = slRef
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getRuleLastRunDateIst(ruleId: String): String {
        val raw = prefs.getString(KEY_SCHED_RULE_LAST_RUN_JSON, null) ?: return ""
        return try {
            JSONObject(raw).optString(ruleId, "")
        } catch (_: Exception) {
            ""
        }
    }

    fun setRuleLastRunDateIst(ruleId: String, dateIst: String) {
        val obj = try {
            val raw = prefs.getString(KEY_SCHED_RULE_LAST_RUN_JSON, null)
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        obj.put(ruleId, dateIst)
        prefs.edit(commit = true) { putString(KEY_SCHED_RULE_LAST_RUN_JSON, obj.toString()) }
    }

    fun getRuleLastRunEpochMs(ruleId: String): Long {
        val raw = prefs.getString(KEY_SCHED_RULE_LAST_RUN_EPOCH_JSON, null) ?: return 0L
        return try {
            JSONObject(raw).optLong(ruleId, 0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun setRuleLastRunEpochMs(ruleId: String, epochMs: Long) {
        val obj = try {
            val raw = prefs.getString(KEY_SCHED_RULE_LAST_RUN_EPOCH_JSON, null)
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        obj.put(ruleId, epochMs)
        prefs.edit(commit = true) { putString(KEY_SCHED_RULE_LAST_RUN_EPOCH_JSON, obj.toString()) }
    }

    var lastScheduledRunDateIst: String
        get() = prefs.getString(KEY_LAST_SCHED_RUN_DATE_IST, "") ?: ""
        set(value) = prefs.edit { putString(KEY_LAST_SCHED_RUN_DATE_IST, value) }

    var lastScheduledRunTimeIst: String
        get() = prefs.getString(KEY_LAST_SCHED_RUN_TIME_IST, "--:--:--") ?: "--:--:--"
        set(value) = prefs.edit { putString(KEY_LAST_SCHED_RUN_TIME_IST, value) }

    var lastTelegramSentTimeIst: String
        get() = prefs.getString(KEY_LAST_TELEGRAM_SENT_TIME_IST, "--:--:--") ?: "--:--:--"
        set(value) = prefs.edit { putString(KEY_LAST_TELEGRAM_SENT_TIME_IST, value) }

    var lastScheduledStatusMessage: String
        get() = prefs.getString(KEY_LAST_SCHED_STATUS, "06:00 AM IST • 1D • Top 10 Gainers & Losers ready")
            ?: "06:00 AM IST • 1D • Top 10 Gainers & Losers ready"
        set(value) = prefs.edit { putString(KEY_LAST_SCHED_STATUS, value) }

    fun getPendingTelegramSignals(): List<QueuedTelegramSignal> {
        val raw = prefs.getString(KEY_PENDING_TELEGRAM_SIGNALS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<QueuedTelegramSignal>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    QueuedTelegramSignal(
                        symbol = obj.optString("symbol"),
                        coinDcxPair = obj.optString("coinDcxPair"),
                        timeframe = obj.optString("timeframe"),
                        dmiStatus = obj.optString("dmiStatus"),
                        signalType = obj.optString("signalType"),
                        currentPrice = obj.optDouble("currentPrice", 0.0),
                        entryEma = obj.optDouble("entryEma", 0.0),
                        emaPeriod = obj.optInt("emaPeriod", 20),
                        tpPrice = obj.optDouble("tpPrice", 0.0),
                        slPrice = obj.optDouble("slPrice", 0.0),
                        dmiCandleSl = obj.optDouble("dmiCandleSl", 0.0),
                        adx = obj.optDouble("adx", 0.0),
                        rsi = obj.optDouble("rsi", 0.0),
                        dayChangePercent = obj.optDouble("dayChangePercent", 0.0),
                        dateIst = obj.optString("dateIst"),
                        timestampIst = obj.optString("timestampIst"),
                        tpPercent = obj.optDouble("tpPercent", 0.5),
                        slPercent = obj.optDouble("slPercent", 0.5),
                        ruleLabel = obj.optString("ruleLabel", ""),
                        ruleId = obj.optString("ruleId", ""),
                        ruleSlotNumber = obj.optInt("ruleSlotNumber", 0),
                        ruleFrequency = obj.optString("ruleFrequency", ""),
                        ruleTargetSummary = obj.optString("ruleTargetSummary", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun savePendingTelegramSignals(signals: List<QueuedTelegramSignal>) {
        val arr = JSONArray()
        for (sig in signals) {
            arr.put(
                JSONObject().apply {
                    put("symbol", sig.symbol)
                    put("coinDcxPair", sig.coinDcxPair)
                    put("timeframe", sig.timeframe)
                    put("dmiStatus", sig.dmiStatus)
                    put("signalType", sig.signalType)
                    put("currentPrice", sig.currentPrice)
                    put("entryEma", sig.entryEma)
                    put("emaPeriod", sig.emaPeriod)
                    put("tpPrice", sig.tpPrice)
                    put("slPrice", sig.slPrice)
                    put("dmiCandleSl", sig.dmiCandleSl)
                    put("adx", sig.adx)
                    put("rsi", sig.rsi)
                    put("dayChangePercent", sig.dayChangePercent)
                    put("dateIst", sig.dateIst)
                    put("timestampIst", sig.timestampIst)
                    put("tpPercent", sig.tpPercent)
                    put("slPercent", sig.slPercent)
                    put("ruleLabel", sig.ruleLabel)
                    put("ruleId", sig.ruleId)
                    put("ruleSlotNumber", sig.ruleSlotNumber)
                    put("ruleFrequency", sig.ruleFrequency)
                    put("ruleTargetSummary", sig.ruleTargetSummary)
                }
            )
        }
        prefs.edit(commit = true) { putString(KEY_PENDING_TELEGRAM_SIGNALS, arr.toString()) }
    }

    fun filterUnsentLiveSignalsToday(keys: List<String>, dateIst: String): Set<String> {
        val obj = try {
            val raw = prefs.getString(KEY_LIVE_SENT_SIGNALS_JSON, null)
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        val sentArr = obj.optJSONArray(dateIst)
        val sentSet = mutableSetOf<String>()
        if (sentArr != null) {
            for (i in 0 until sentArr.length()) {
                sentArr.optString(i)?.takeIf { it.isNotBlank() }?.let { sentSet.add(it) }
            }
        }
        return keys.filterNot { it in sentSet }.toSet()
    }

    fun markLiveSignalsSentToday(keys: List<String>, dateIst: String) {
        if (keys.isEmpty()) return
        val obj = try {
            val raw = prefs.getString(KEY_LIVE_SENT_SIGNALS_JSON, null)
            if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        val existingSet = linkedSetOf<String>()
        val existingArr = obj.optJSONArray(dateIst)
        if (existingArr != null) {
            for (i in 0 until existingArr.length()) {
                existingArr.optString(i)?.takeIf { it.isNotBlank() }?.let { existingSet.add(it) }
            }
        }
        existingSet.addAll(keys)
        // Keep only today's date to prevent unbounded growth
        val cleanObj = JSONObject()
        cleanObj.put(dateIst, JSONArray(existingSet.toList()))
        prefs.edit { putString(KEY_LIVE_SENT_SIGNALS_JSON, cleanObj.toString()) }
    }

    fun saveScannerConfig(config: ScannerConfig) {
        val obj = serializeScannerConfig(config)
        prefs.edit(commit = true) { putString(KEY_SCANNER_CONFIG_JSON, obj.toString()) }
    }

    fun getScannerConfig(): ScannerConfig {
        val raw = prefs.getString(KEY_SCANNER_CONFIG_JSON, null) ?: return ScannerConfig()
        return parseScannerConfig(raw)
    }

    private fun serializeScannerConfig(config: ScannerConfig): JSONObject {
        val modesArr = JSONArray().apply {
            config.effectiveTargetModes.forEach { put(it.name) }
        }
        return JSONObject().apply {
            put("scanTargetMode", (config.effectiveTargetModes.firstOrNull() ?: config.scanTargetMode).name)
            put("scanTargetModes", modesArr)
            put("topSymbolsCount", config.topSymbolsCount)
            put("topGainersCount", config.topGainersCount)
            put("topLosersCount", config.topLosersCount)
            put("timeframes", JSONArray(config.timeframes))
            put("requireMultiTimeframeConfluence", config.requireMultiTimeframeConfluence)
            put("dmiPeriod", config.dmiPeriod)
            put("adxPeriod", config.adxPeriod)
            put("adxMin", config.adxMin)
            put("extraAdxEnabled", config.extraAdxEnabled)
            put("extraAdxDelta1", config.extraAdxDelta1)
            put("extraAdxDelta2", config.extraAdxDelta2)
            put("extraAdxRequireBothCandles", config.extraAdxRequireBothCandles)
            put("extraAdxAsStrictFilter", config.extraAdxAsStrictFilter)
            put("klineLimit", config.klineLimit)
            put("scanIntervalSeconds", config.scanIntervalSeconds)
            put("isAutoScanEnabled", config.isAutoScanEnabled)
            put("isSoundAlertEnabled", config.isSoundAlertEnabled)
        }
    }

    private fun parseScannerConfig(raw: String): ScannerConfig {
        return try {
            val obj = JSONObject(raw)
            val modeName = obj.optString("scanTargetMode", ScanTargetMode.GAINERS_AND_LOSERS.name)
            val mode = ScanTargetMode.entries.find { it.name == modeName }
                ?: ScanTargetMode.GAINERS_AND_LOSERS
            val modesArr = obj.optJSONArray("scanTargetModes")
            val parsedModes = if (modesArr != null && modesArr.length() > 0) {
                (0 until modesArr.length()).mapNotNull { idx ->
                    val name = modesArr.optString(idx)
                    ScanTargetMode.entries.find { it.name == name }
                }
            } else {
                emptyList()
            }
            val effectiveModes = ScanTargetMode.normalizeModes(parsedModes, mode)
            val tfArr = obj.optJSONArray("timeframes")
            val parsedTfs = if (tfArr != null && tfArr.length() > 0) {
                (0 until tfArr.length()).mapNotNull { idx ->
                    tfArr.optString(idx)?.takeIf { it.isNotBlank() }
                }.ifEmpty { listOf("4h", "1d") }
            } else {
                listOf("4h", "1d")
            }
            ScannerConfig(
                scanTargetMode = mode,
                scanTargetModes = effectiveModes,
                topSymbolsCount = obj.optInt("topSymbolsCount", 20).coerceIn(5, 300),
                topGainersCount = obj.optInt("topGainersCount", 10).coerceIn(1, 100),
                topLosersCount = obj.optInt("topLosersCount", 10).coerceIn(1, 100),
                timeframes = parsedTfs,
                requireMultiTimeframeConfluence = obj.optBoolean("requireMultiTimeframeConfluence", true),
                dmiPeriod = obj.optInt("dmiPeriod", 14).coerceIn(5, 50),
                adxPeriod = obj.optInt("adxPeriod", 14).coerceIn(5, 50),
                adxMin = obj.optDouble("adxMin", 20.0).coerceIn(5.0, 50.0),
                extraAdxEnabled = obj.optBoolean("extraAdxEnabled", true),
                extraAdxDelta1 = obj.optDouble("extraAdxDelta1", 1.5).coerceIn(0.0, 20.0),
                extraAdxDelta2 = obj.optDouble("extraAdxDelta2", 1.5).coerceIn(0.0, 20.0),
                extraAdxRequireBothCandles = obj.optBoolean("extraAdxRequireBothCandles", true),
                extraAdxAsStrictFilter = obj.optBoolean("extraAdxAsStrictFilter", false),
                klineLimit = obj.optInt("klineLimit", 200).coerceIn(60, 500),
                scanIntervalSeconds = obj.optInt("scanIntervalSeconds", 15).coerceIn(5, 300),
                isAutoScanEnabled = obj.optBoolean("isAutoScanEnabled", false),
                isSoundAlertEnabled = obj.optBoolean("isSoundAlertEnabled", true)
            )
        } catch (_: Exception) {
            ScannerConfig()
        }
    }

    fun saveDiscoveredSignals(signals: List<DmiSignalSetup>) {
        val arr = JSONArray()
        for (s in signals.take(100)) {
            val detailsArr = JSONArray()
            for (d in s.timeframeDetails) {
                detailsArr.put(
                    JSONObject().apply {
                        put("timeframe", d.timeframe)
                        put("dmiStatus", d.dmiStatus)
                        put("rsi", d.rsi)
                        put("sl", d.sl)
                        put("adx", d.adx)
                        put("plusDi", d.plusDi)
                        put("minusDi", d.minusDi)
                        put("extraAdxMatched", d.extraAdxMatched)
                        put("delta1", d.delta1)
                        put("delta2", d.delta2)
                        put("emaEntry", d.emaEntry)
                        put("emaPeriod", d.emaPeriod)
                        put("tpPrice", d.tpPrice)
                        put("slPrice", d.slPrice)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("symbol", s.symbol)
                    put("coinDcxPair", s.coinDcxPair)
                    put("currentPrice", s.currentPrice)
                    put("timeframe", s.timeframe)
                    put("dmiStatus", s.dmiStatus)
                    put("rsi", s.rsi)
                    put("sl", s.sl)
                    put("entryEma", s.entryEma)
                    put("emaPeriod", s.emaPeriod)
                    put("tpPrice", s.tpPrice)
                    put("calculatedSlPrice", s.calculatedSlPrice)
                    put("adx", s.adx)
                    put("plusDi", s.plusDi)
                    put("minusDi", s.minusDi)
                    put("dayChangePercent", s.dayChangePercent)
                    put("extraAdxMatched", s.extraAdxMatched)
                    put("adxDelta1", s.adxDelta1)
                    put("adxDelta2", s.adxDelta2)
                    put("matchedTimeframes", JSONArray(s.matchedTimeframes))
                    put("timeframeDetails", detailsArr)
                    put("isConfluence", s.isConfluence)
                    put("timestampIst", s.timestampIst)
                    put("timestampEpoch", s.timestampEpoch)
                    put("sourceLabel", s.sourceLabel)
                }
            )
        }
        prefs.edit { putString(KEY_DISCOVERED_SIGNALS_JSON, arr.toString()) }
    }

    fun getDiscoveredSignals(): List<DmiSignalSetup> {
        val raw = prefs.getString(KEY_DISCOVERED_SIGNALS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<DmiSignalSetup>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val matchedArr = obj.optJSONArray("matchedTimeframes")
                val matched = if (matchedArr != null) {
                    (0 until matchedArr.length()).mapNotNull { idx ->
                        matchedArr.optString(idx)?.takeIf { it.isNotBlank() }
                    }
                } else {
                    emptyList()
                }
                val detailsArr = obj.optJSONArray("timeframeDetails")
                val details = if (detailsArr != null) {
                    (0 until detailsArr.length()).mapNotNull { idx ->
                        val d = detailsArr.optJSONObject(idx) ?: return@mapNotNull null
                        TimeframeSignalDetail(
                            timeframe = d.optString("timeframe"),
                            dmiStatus = d.optString("dmiStatus"),
                            rsi = d.optDouble("rsi", 0.0),
                            sl = d.optDouble("sl", 0.0),
                            adx = d.optDouble("adx", 0.0),
                            plusDi = d.optDouble("plusDi", 0.0),
                            minusDi = d.optDouble("minusDi", 0.0),
                            extraAdxMatched = d.optBoolean("extraAdxMatched", false),
                            delta1 = d.optDouble("delta1", 0.0),
                            delta2 = d.optDouble("delta2", 0.0),
                            emaEntry = d.optDouble("emaEntry", 0.0),
                            emaPeriod = d.optInt("emaPeriod", 20),
                            tpPrice = d.optDouble("tpPrice", 0.0),
                            slPrice = d.optDouble("slPrice", 0.0)
                        )
                    }
                } else {
                    emptyList()
                }
                list.add(
                    DmiSignalSetup(
                        id = obj.optString("id"),
                        symbol = obj.optString("symbol"),
                        coinDcxPair = obj.optString("coinDcxPair"),
                        currentPrice = obj.optDouble("currentPrice", 0.0),
                        timeframe = obj.optString("timeframe"),
                        dmiStatus = obj.optString("dmiStatus"),
                        rsi = obj.optDouble("rsi", 0.0),
                        sl = obj.optDouble("sl", 0.0),
                        entryEma = obj.optDouble("entryEma", 0.0),
                        emaPeriod = obj.optInt("emaPeriod", 20),
                        tpPrice = obj.optDouble("tpPrice", 0.0),
                        calculatedSlPrice = obj.optDouble("calculatedSlPrice", 0.0),
                        adx = obj.optDouble("adx", 0.0),
                        plusDi = obj.optDouble("plusDi", 0.0),
                        minusDi = obj.optDouble("minusDi", 0.0),
                        dayChangePercent = obj.optDouble("dayChangePercent", 0.0),
                        extraAdxMatched = obj.optBoolean("extraAdxMatched", false),
                        adxDelta1 = obj.optDouble("adxDelta1", 0.0),
                        adxDelta2 = obj.optDouble("adxDelta2", 0.0),
                        matchedTimeframes = matched,
                        timeframeDetails = details,
                        isConfluence = obj.optBoolean("isConfluence", matched.size >= 2),
                        timestampIst = obj.optString("timestampIst"),
                        timestampEpoch = obj.optLong("timestampEpoch", 0L),
                        sourceLabel = obj.optString("sourceLabel", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun exportAllSettingsJson(): String {
        val sched = getScheduledScanConfig()
        val scanner = getScannerConfig()
        return JSONObject().apply {
            put("version", 2)
            put("apiKey", apiKey)
            put("apiSecret", apiSecret)
            put("baseSlRoi", baseSlRoi.toDouble())
            put("activationRoi", activationRoi.toDouble())
            put("feeProtectionRoi", feeProtectionRoi.toDouble())
            put("isAutoTrailingEnabled", isAutoTrailingEnabled)
            put("isBackgroundServiceEnabled", isBackgroundServiceEnabled)
            put("isAutoExecuteSlEnabled", isAutoExecuteSlEnabled)
            put("pollIntervalSeconds", pollIntervalSeconds)
            put("useAtr", useAtr)
            put("schedEnabled", sched.isEnabled)
            put("minSignalsToSend", sched.minSignalsToSend)
            put("telegramBotToken", sched.telegramBotToken)
            put("telegramChatId", sched.telegramChatId)
            put("autoSendLiveScanToTelegram", sched.autoSendLiveScanToTelegram)
            put("rules", JSONArray(serializeScheduleRules(sched.rules)))
            put("scannerConfig", serializeScannerConfig(scanner))
        }.toString(2)
    }

    fun importAllSettingsJson(rawJson: String): Result<ScheduledScanConfig> {
        return try {
            val obj = JSONObject(rawJson.trim())
            if (obj.has("apiKey")) apiKey = obj.optString("apiKey", "")
            if (obj.has("apiSecret")) apiSecret = obj.optString("apiSecret", "")
            if (obj.has("baseSlRoi")) baseSlRoi = obj.optDouble("baseSlRoi", -5.0).toFloat()
            if (obj.has("activationRoi")) activationRoi = obj.optDouble("activationRoi", 1.0).toFloat()
            if (obj.has("feeProtectionRoi")) feeProtectionRoi = obj.optDouble("feeProtectionRoi", 2.0).toFloat()
            if (obj.has("isAutoTrailingEnabled")) isAutoTrailingEnabled = obj.optBoolean("isAutoTrailingEnabled", true)
            if (obj.has("isBackgroundServiceEnabled")) isBackgroundServiceEnabled = obj.optBoolean("isBackgroundServiceEnabled", true)
            if (obj.has("isAutoExecuteSlEnabled")) isAutoExecuteSlEnabled = obj.optBoolean("isAutoExecuteSlEnabled", false)
            if (obj.has("pollIntervalSeconds")) pollIntervalSeconds = obj.optInt("pollIntervalSeconds", 10)
            if (obj.has("useAtr")) useAtr = obj.optBoolean("useAtr", true)
            obj.optJSONObject("scannerConfig")?.let { sc ->
                saveScannerConfig(parseScannerConfig(sc.toString()))
            }

            val rulesArr = obj.optJSONArray("rules")
            val parsedRules = if (rulesArr != null) parseScheduleRules(rulesArr.toString()) else emptyList()
            val current = getScheduledScanConfig()
            val restored = current.copy(
                isEnabled = obj.optBoolean("schedEnabled", current.isEnabled),
                minSignalsToSend = obj.optInt("minSignalsToSend", current.minSignalsToSend).coerceIn(1, 50),
                telegramBotToken = obj.optString("telegramBotToken", current.telegramBotToken).trim(),
                telegramChatId = obj.optString("telegramChatId", current.telegramChatId).trim(),
                autoSendLiveScanToTelegram = obj.optBoolean("autoSendLiveScanToTelegram", current.autoSendLiveScanToTelegram),
                rules = parsedRules.ifEmpty { current.rules }
            )
            saveScheduledScanConfig(restored)
            Result.success(restored)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
