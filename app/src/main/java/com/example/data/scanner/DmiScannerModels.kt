package com.example.data.scanner

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class KlineCandle(
    val openTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val closeTime: Long
)

data class DmiResult(
    val plusDi: List<Double>,
    val minusDi: List<Double>,
    val dx: List<Double>,
    val adx: List<Double>,
    val atr: List<Double>
)

data class TimeframeSignalDetail(
    val timeframe: String,
    val dmiStatus: String,
    val rsi: Double,
    val sl: Double,
    val adx: Double,
    val plusDi: Double,
    val minusDi: Double,
    val extraAdxMatched: Boolean = false,
    val delta1: Double = 0.0,
    val delta2: Double = 0.0,
    val emaEntry: Double = 0.0,
    val emaPeriod: Int = 20,
    val tpPrice: Double = 0.0,
    val slPrice: Double = 0.0
)

data class DmiSignalSetup(
    val id: String = UUID.randomUUID().toString(),
    val symbol: String,
    val coinDcxPair: String = "",
    val currentPrice: Double,
    val timeframe: String,
    val dmiStatus: String, // "BULL$", "BULLISH", "BEAR$", "BEARISH"
    val rsi: Double,
    val sl: Double,
    val entryEma: Double = 0.0,
    val emaPeriod: Int = 20,
    val tpPrice: Double = 0.0,
    val calculatedSlPrice: Double = 0.0,
    val adx: Double = 0.0,
    val plusDi: Double = 0.0,
    val minusDi: Double = 0.0,
    val dayChangePercent: Double = 0.0, // 24h % change from CoinDCX Futures
    val extraAdxMatched: Boolean = false,
    val adxDelta1: Double = 0.0,
    val adxDelta2: Double = 0.0,
    val matchedTimeframes: List<String> = emptyList(),
    val timeframeDetails: List<TimeframeSignalDetail> = emptyList(),
    val isConfluence: Boolean = matchedTimeframes.size >= 2,
    val timestampIst: String = getCurrentIstTimestamp(),
    val timestampEpoch: Long = System.currentTimeMillis(),
    val sourceLabel: String = ""
) {
    val isBullish: Boolean
        get() = dmiStatus.contains("BULL", ignoreCase = true)

    val isSuperTrend: Boolean
        get() = dmiStatus.endsWith("$")

    val signalType: String
        get() = if (isBullish) "LONG" else "SHORT"

    val slDistancePercent: Double
        get() {
            if (currentPrice <= 0.0) return 0.0
            return ((sl - currentPrice) / currentPrice) * 100.0
        }

    companion object {
        fun getCurrentIstTimestamp(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            return sdf.format(Date())
        }

        fun getCurrentIstDate(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            return sdf.format(Date())
        }
    }
}

enum class ScanTargetMode(val label: String, val shortLabel: String) {
    GAINERS_AND_LOSERS("Top Gainers & Losers (24h)", "Gain+Lose"),
    TOP_GAINERS("Top Gainers (24h)", "Gainers"),
    TOP_LOSERS("Top Losers (24h)", "Losers"),
    TOP_VOLUME("Top Volume (24h)", "Top Vol"),
    LOW_VOLUME("Low Volume (24h)", "Low Vol"),
    ALL_FUTURES("All CoinDCX Futures", "All");

    companion object {
        val selectableChips: List<ScanTargetMode> = listOf(
            TOP_GAINERS,
            TOP_LOSERS,
            TOP_VOLUME,
            LOW_VOLUME,
            ALL_FUTURES
        )

        fun normalizeModes(
            modes: List<ScanTargetMode>,
            legacyMode: ScanTargetMode = GAINERS_AND_LOSERS
        ): List<ScanTargetMode> {
            val raw = modes.ifEmpty { listOf(legacyMode) }
            if (raw.contains(ALL_FUTURES)) return listOf(ALL_FUTURES)
            val expanded = buildList {
                for (m in raw) {
                    if (m == GAINERS_AND_LOSERS) {
                        add(TOP_GAINERS)
                        add(TOP_LOSERS)
                    } else {
                        add(m)
                    }
                }
            }.distinct()
            return expanded.ifEmpty { listOf(TOP_GAINERS, TOP_LOSERS) }
        }

        fun toggleMode(
            currentModes: List<ScanTargetMode>,
            toggled: ScanTargetMode
        ): List<ScanTargetMode> {
            val normalized = normalizeModes(currentModes)
            if (toggled == ALL_FUTURES) {
                return listOf(ALL_FUTURES)
            }
            if (toggled == GAINERS_AND_LOSERS) {
                return listOf(TOP_GAINERS, TOP_LOSERS)
            }
            val withoutAll = normalized.filterNot { it == ALL_FUTURES }.toMutableList()
            if (withoutAll.contains(toggled)) {
                if (withoutAll.size > 1) {
                    withoutAll.remove(toggled)
                }
            } else {
                withoutAll.add(toggled)
            }
            return withoutAll.ifEmpty { listOf(toggled) }
        }

        fun summarize(
            modes: List<ScanTargetMode>,
            topGainersCount: Int,
            topLosersCount: Int,
            topVolumeCount: Int
        ): String {
            val effective = normalizeModes(modes)
            if (effective.contains(ALL_FUTURES)) return "All Futures"
            return effective.joinToString(" + ") { mode ->
                when (mode) {
                    TOP_GAINERS -> "Top $topGainersCount Gain"
                    TOP_LOSERS -> "Top $topLosersCount Lose"
                    TOP_VOLUME -> "Top $topVolumeCount Vol"
                    LOW_VOLUME -> "Low $topVolumeCount Vol"
                    GAINERS_AND_LOSERS -> "Top $topGainersCount G + $topLosersCount L"
                    ALL_FUTURES -> "All Futures"
                }
            }
        }
    }
}

enum class SlReferenceMode(val label: String) {
    FROM_EMA_ENTRY("Entry ± SL %"),
    FROM_DMI_SL("DMI SL ± Buffer %")
}

data class ScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Morning 1D",
    val isEnabled: Boolean = true,
    val hourIst: Int = 6,
    val minuteIst: Int = 0,
    val repeatIntervalMinutes: Int = 0, // Legacy total-minute field; >0 with repeatHours==0 means every N min
    val repeatHours: Int = 0, // >0 means repeat every N hours at exact minute :repeatMinutes
    val repeatMinutes: Int = 0, // When repeatHours>0: exact minute in each hour (0-59); when repeatHours==0: interval in minutes (1-59)
    val timeframe: String = "1d",
    val requireConfluence: Boolean = false,
    val timeframes: List<String> = listOf(timeframe),
    val emaPeriod: Int = 20,
    val targetMode: ScanTargetMode = ScanTargetMode.GAINERS_AND_LOSERS,
    val targetModes: List<ScanTargetMode> = ScanTargetMode.normalizeModes(emptyList(), targetMode),
    val topGainersCount: Int = 10,
    val topLosersCount: Int = 10,
    val topVolumeCount: Int = 20,
    val tpPercent: Double = 0.5,
    val slPercent: Double = 0.5,
    val slReferenceMode: SlReferenceMode = SlReferenceMode.FROM_EMA_ENTRY
) {
    val effectiveRepeatHours: Int
        get() = when {
            repeatHours > 0 -> repeatHours.coerceIn(1, 24)
            repeatIntervalMinutes >= 60 -> (repeatIntervalMinutes / 60).coerceIn(1, 24)
            else -> 0
        }

    val effectiveRepeatMinutes: Int
        get() = when {
            repeatHours > 0 -> repeatMinutes.coerceIn(0, 59)
            repeatIntervalMinutes >= 60 -> (repeatIntervalMinutes % 60).coerceIn(0, 59)
            repeatIntervalMinutes > 0 -> repeatIntervalMinutes.coerceIn(1, 59)
            else -> repeatMinutes.coerceIn(0, 59)
        }

    val isIntervalMode: Boolean
        get() = effectiveRepeatHours > 0 || effectiveRepeatMinutes > 0 || repeatIntervalMinutes > 0

    val effectiveTargetModes: List<ScanTargetMode>
        get() = ScanTargetMode.normalizeModes(targetModes, targetMode)

    val effectiveTimeframes: List<String>
        get() {
            val primary = timeframe.trim().lowercase(Locale.US).ifBlank { "1d" }
            val cleaned = timeframes
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotBlank() }
                .distinct()
            return if (requireConfluence) {
                val combined = (listOf(primary) + cleaned).distinct()
                if (combined.size >= 2) {
                    combined
                } else {
                    val secondary = if (primary == "1d") "4h" else "1d"
                    listOf(primary, secondary)
                }
            } else {
                listOf(primary)
            }
        }

    val timeframeDisplay: String
        get() = if (requireConfluence && effectiveTimeframes.size >= 2) {
            effectiveTimeframes.joinToString("+") { it.uppercase(Locale.US) }
        } else {
            timeframe.trim().ifBlank { "1d" }.uppercase(Locale.US)
        }

    val formattedTimeIst: String
        get() = format12HourIst(hourIst, minuteIst)

    val frequencyDisplay: String
        get() = formatFrequency(
            repeatHours = effectiveRepeatHours,
            repeatMinutes = effectiveRepeatMinutes,
            hourIst = hourIst,
            minuteIst = minuteIst
        )

    companion object {
        fun format12HourIst(hour24: Int, minute: Int): String {
            val h = hour24.coerceIn(0, 23)
            val m = minute.coerceIn(0, 59)
            val isPm = h >= 12
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            val amPm = if (isPm) "PM" else "AM"
            return String.format(Locale.US, "%02d:%02d %s IST", h12, m, amPm)
        }

        fun formatFrequency(
            repeatIntervalMinutes: Int,
            hourIst: Int,
            minuteIst: Int
        ): String {
            val mins = repeatIntervalMinutes.coerceAtLeast(0)
            val h = if (mins >= 60) mins / 60 else 0
            val m = if (mins >= 60) mins % 60 else mins
            return formatFrequency(h, m, hourIst, minuteIst)
        }

        fun formatFrequency(
            repeatHours: Int,
            repeatMinutes: Int,
            hourIst: Int,
            minuteIst: Int
        ): String {
            val h = repeatHours.coerceIn(0, 24)
            val m = repeatMinutes.coerceIn(0, 59)
            return when {
                h <= 0 && m <= 0 -> "Daily • ${format12HourIst(hourIst, minuteIst)}"
                h <= 0 -> "Every $m Min"
                m == 0 -> "Every $h Hr"
                else -> String.format(Locale.US, "Every %d Hr at :%02d", h, m)
            }
        }
    }

    val targetSummary: String
        get() = ScanTargetMode.summarize(effectiveTargetModes, topGainersCount, topLosersCount, topVolumeCount)
}

data class ScheduledScanConfig(
    val isEnabled: Boolean = true,
    val scheduleHourIst: Int = 6,
    val scheduleMinuteIst: Int = 0,
    val scheduledTimeframe: String = "1d",
    val minSignalsToSend: Int = 3,
    val tpPercent: Double = 0.5,
    val slPercent: Double = 0.5,
    val slReferenceMode: SlReferenceMode = SlReferenceMode.FROM_EMA_ENTRY,
    val emaPeriod15m: Int = 20,
    val emaPeriod1h: Int = 20,
    val emaPeriod4h: Int = 20,
    val emaPeriod1d: Int = 20,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val autoSendLiveScanToTelegram: Boolean = true,
    val rules: List<ScheduleRule> = listOf(defaultMorningRule())
) {
    fun getEmaPeriodForTimeframe(timeframe: String): Int {
        val matchingRule = rules.firstOrNull { rule ->
            rule.isEnabled && rule.effectiveTimeframes.any { it.equals(timeframe, ignoreCase = true) }
        } ?: rules.firstOrNull { rule ->
            rule.effectiveTimeframes.any { it.equals(timeframe, ignoreCase = true) }
        }
        if (matchingRule != null) {
            return matchingRule.emaPeriod.coerceIn(2, 500)
        }
        return when (timeframe.lowercase(Locale.US)) {
            "15m" -> emaPeriod15m
            "1h" -> emaPeriod1h
            "4h" -> emaPeriod4h
            "1d" -> emaPeriod1d
            else -> emaPeriod1d
        }.coerceIn(2, 500)
    }

    val activeRules: List<ScheduleRule>
        get() = rules.filter { it.isEnabled }

    val formattedTimeIst: String
        get() {
            val first = activeRules.firstOrNull()
            return first?.frequencyDisplay
                ?: ScheduleRule.format12HourIst(scheduleHourIst, scheduleMinuteIst)
        }

    companion object {
        fun defaultMorningRule(): ScheduleRule = ScheduleRule(
            id = "rule_default_6am_1d",
            label = "Daily 1D",
            isEnabled = true,
            hourIst = 6,
            minuteIst = 0,
            repeatIntervalMinutes = 0,
            timeframe = "1d",
            requireConfluence = false,
            timeframes = listOf("1d"),
            emaPeriod = 20,
            targetMode = ScanTargetMode.GAINERS_AND_LOSERS,
            targetModes = listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS),
            topGainersCount = 10,
            topLosersCount = 10,
            topVolumeCount = 20,
            tpPercent = 0.5,
            slPercent = 0.5,
            slReferenceMode = SlReferenceMode.FROM_EMA_ENTRY
        )
    }
}

data class QueuedTelegramSignal(
    val symbol: String,
    val coinDcxPair: String,
    val timeframe: String,
    val dmiStatus: String,
    val signalType: String,
    val currentPrice: Double,
    val entryEma: Double,
    val emaPeriod: Int,
    val tpPrice: Double,
    val slPrice: Double,
    val dmiCandleSl: Double,
    val adx: Double,
    val rsi: Double,
    val dayChangePercent: Double,
    val dateIst: String,
    val timestampIst: String,
    val tpPercent: Double = 0.5,
    val slPercent: Double = 0.5,
    val ruleLabel: String = "",
    val ruleId: String = "",
    val ruleSlotNumber: Int = 0,
    val ruleFrequency: String = "",
    val ruleTargetSummary: String = ""
)

data class ScheduledScanStatus(
    val isRunning: Boolean = false,
    val pendingSignals: List<QueuedTelegramSignal> = emptyList(),
    val lastRunTimeIst: String = "--:--:--",
    val lastRunDateIst: String = "",
    val lastTelegramSentTimeIst: String = "--:--:--",
    val nextScheduledTimeIst: String = "06:00 AM IST",
    val statusMessage: String = "06:00 AM IST • 1D • Top 10 Gain + Top 10 Lose ready"
)

data class ScannerConfig(
    val scanTargetMode: ScanTargetMode = ScanTargetMode.GAINERS_AND_LOSERS,
    val scanTargetModes: List<ScanTargetMode> = ScanTargetMode.normalizeModes(emptyList(), scanTargetMode),
    val topSymbolsCount: Int = 20,
    val topGainersCount: Int = 10,
    val topLosersCount: Int = 10,
    val timeframes: List<String> = listOf("4h", "1d"),
    val requireMultiTimeframeConfluence: Boolean = true,
    val dmiPeriod: Int = 14,
    val adxPeriod: Int = 14,
    val adxMin: Double = 20.0,
    val extraAdxEnabled: Boolean = true,
    val extraAdxDelta1: Double = 1.5,
    val extraAdxDelta2: Double = 1.5,
    val extraAdxRequireBothCandles: Boolean = true,
    val extraAdxAsStrictFilter: Boolean = false,
    val klineLimit: Int = 200,
    val scanIntervalSeconds: Int = 15,
    val isAutoScanEnabled: Boolean = false,
    val isSoundAlertEnabled: Boolean = true
) {
    val effectiveTargetModes: List<ScanTargetMode>
        get() = ScanTargetMode.normalizeModes(scanTargetModes, scanTargetMode)
}

data class ScannerUiState(
    val isScanning: Boolean = false,
    val currentProgress: Float = 0f,
    val currentScanningSymbol: String = "",
    val totalSymbolsToScan: Int = 0,
    val scannedCount: Int = 0,
    val signals: List<DmiSignalSetup> = emptyList(),
    val config: ScannerConfig = ScannerConfig(),
    val selectedTimeframeFilter: String = "ALL",
    val selectedSignalFilter: String = "ALL",
    val lastScanTimeIst: String = "--:--:--",
    val activeCoinDcxCount: Int = 0,
    val statusMessage: String = "Ready to scan live CoinDCX Futures 24h list"
)
