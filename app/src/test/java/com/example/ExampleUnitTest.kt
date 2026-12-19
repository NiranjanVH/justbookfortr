package com.example

import android.os.Build
import com.example.data.api.TelegramApiClient
import com.example.data.scanner.DmiScannerEngine
import com.example.data.scanner.DmiScannerRepository
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.QueuedTelegramSignal
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScheduleRule
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.ScheduledScannerManager
import com.example.data.scanner.TickerVolumeGain
import com.example.data.scanner.TimeframeSignalDetail
import com.example.service.TrailingForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun calcEma_computesStandardExponentialMovingAverage() {
        val constantCloses = List(30) { 100.0 }
        assertEquals(100.0, DmiScannerEngine.calcEma(constantCloses, period = 20), 0.0001)

        val risingCloses = (1..25).map { it.toDouble() }
        val ema20 = DmiScannerEngine.calcEma(risingCloses, period = 20)
        // Expected EMA(20) on 1..25 is strictly > SMA(1..20)=10.5 and < latest close 25.0
        assert(ema20 > 10.5 && ema20 < 25.0)
    }

    @Test
    fun scheduledScanConfig_resolvesEditableEmaPerTimeframe() {
        val cfg = ScheduledScanConfig(
            emaPeriod15m = 9,
            emaPeriod1h = 14,
            emaPeriod4h = 50,
            emaPeriod1d = 20
        )
        assertEquals(9, cfg.getEmaPeriodForTimeframe("15m"))
        assertEquals(14, cfg.getEmaPeriodForTimeframe("1h"))
        assertEquals(50, cfg.getEmaPeriodForTimeframe("4h"))
        assertEquals(20, cfg.getEmaPeriodForTimeframe("1d"))
    }

    @Test
    fun scheduledScanConfig_defaultMorningRuleUsesTop10GainersAndLosers() {
        val defaultRule = ScheduledScanConfig.defaultMorningRule()
        assertEquals(6, defaultRule.hourIst)
        assertEquals(0, defaultRule.minuteIst)
        assertEquals("1d", defaultRule.timeframe)
        assertEquals(20, defaultRule.emaPeriod)
        assertEquals(ScanTargetMode.GAINERS_AND_LOSERS, defaultRule.targetMode)
        assertEquals(10, defaultRule.topGainersCount)
        assertEquals(10, defaultRule.topLosersCount)
        assertEquals(0.5, defaultRule.tpPercent, 0.0001)
        assertEquals(0.5, defaultRule.slPercent, 0.0001)
    }

    @Test
    fun scheduleRule_supportsCustomEmaAndTargetModes() {
        val customRule = ScheduleRule(
            label = "Evening 4H",
            hourIst = 18,
            minuteIst = 30,
            timeframe = "4h",
            emaPeriod = 25,
            targetMode = ScanTargetMode.LOW_VOLUME,
            topVolumeCount = 15,
            tpPercent = 1.0,
            slPercent = 0.5
        )
        assertEquals(25, customRule.emaPeriod)
        assertEquals("4h", customRule.timeframe)
        assertEquals(ScanTargetMode.LOW_VOLUME, customRule.targetMode)
    }

    @Test
    fun scheduleRule_supportsDualTimeframeConfluence() {
        val confluenceRule = ScheduleRule(
            label = "Daily 1D + Confluence",
            hourIst = 6,
            minuteIst = 0,
            timeframe = "1d",
            requireConfluence = true,
            timeframes = listOf("4h"),
            emaPeriod = 20
        )
        assertEquals(listOf("1d", "4h"), confluenceRule.effectiveTimeframes)
        assertEquals("1D+4H", confluenceRule.timeframeDisplay)

        val singleRule = confluenceRule.copy(requireConfluence = false, timeframes = listOf("1d"))
        assertEquals(listOf("1d"), singleRule.effectiveTimeframes)
        assertEquals("1D", singleRule.timeframeDisplay)
    }

    @Test
    fun scheduleRule_formats12HourAmPmIst() {
        assertEquals("12:00 AM IST", ScheduleRule.format12HourIst(0, 0))
        assertEquals("06:00 AM IST", ScheduleRule.format12HourIst(6, 0))
        assertEquals("12:05 PM IST", ScheduleRule.format12HourIst(12, 5))
        assertEquals("01:30 PM IST", ScheduleRule.format12HourIst(13, 30))
        assertEquals("09:45 PM IST", ScheduleRule.format12HourIst(21, 45))
    }

    @Test
    fun scheduledScannerManager_resolvesDueRulesIncludingMidnightWraparound() {
        val lateNightRule = ScheduleRule(hourIst = 23, minuteIst = 55)
        // Normal same-day run after target
        assertEquals(
            "2026-12-13",
            ScheduledScannerManager.resolveDueCycleDateIst(
                rule = lateNightRule,
                currentMinutesIst = 23 * 60 + 57,
                todayIst = "2026-12-13",
                yesterdayIst = "2026-12-12",
                lastRunDateIst = "",
                isFromAlarm = true
            )
        )
        // Crossed midnight (00:05) after 23:55 schedule should still fire for yesterday's cycle
        assertEquals(
            "2026-12-13",
            ScheduledScannerManager.resolveDueCycleDateIst(
                rule = lateNightRule,
                currentMinutesIst = 5,
                todayIst = "2026-12-14",
                yesterdayIst = "2026-12-13",
                lastRunDateIst = "",
                isFromAlarm = true
            )
        )
        // Already ran for that cycle -> must not duplicate
        assertNull(
            ScheduledScannerManager.resolveDueCycleDateIst(
                rule = lateNightRule,
                currentMinutesIst = 5,
                todayIst = "2026-12-14",
                yesterdayIst = "2026-12-13",
                lastRunDateIst = "2026-12-13",
                isFromAlarm = true
            )
        )
    }

    @Test
    fun selectSignalsForSymbol_emitsOnlyConfluenceWhenSameSymbolMatchesBothPrimaryAndDualTf() {
        val tf4h = TimeframeSignalDetail(
            timeframe = "4h",
            dmiStatus = "BULLISH",
            rsi = 64.7,
            sl = 0.10,
            adx = 36.3,
            plusDi = 32.0,
            minusDi = 14.0
        )
        val tf1h = TimeframeSignalDetail(
            timeframe = "1h",
            dmiStatus = "BULL$",
            rsi = 66.0,
            sl = 0.11,
            adx = 38.0,
            plusDi = 34.0,
            minusDi = 12.0
        )

        // Same symbol matching both 4h (primary) and 1h (partner) -> must emit ONLY 4H + 1H confluence!
        val sameSymbolResults = DmiScannerRepository.selectSignalsForSymbol(
            symbol = "EDENUSDT",
            coinDcxPair = "B-EDEN_USDT",
            lastPrice = 0.142,
            dayChangePercent = 70.2,
            timeframes = listOf("4h", "1h"),
            tfDetails = listOf(tf4h, tf1h),
            requireMultiTimeframeConfluence = true,
            includePrimaryTimeframe = "4h"
        )
        assertEquals(1, sameSymbolResults.size)
        assertTrue(sameSymbolResults.first().isConfluence)
        assertEquals("4H + 1H", sameSymbolResults.first().timeframe)
        assertEquals("BULL$", sameSymbolResults.first().dmiStatus)

        // Different symbol matching ONLY primary 4h -> must emit 4H single-TF!
        val primaryOnlyResults = DmiScannerRepository.selectSignalsForSymbol(
            symbol = "SOLUSDT",
            coinDcxPair = "B-SOL_USDT",
            lastPrice = 180.0,
            dayChangePercent = 5.5,
            timeframes = listOf("4h", "1h"),
            tfDetails = listOf(tf4h),
            requireMultiTimeframeConfluence = true,
            includePrimaryTimeframe = "4h"
        )
        assertEquals(1, primaryOnlyResults.size)
        assertFalse(primaryOnlyResults.first().isConfluence)
        assertEquals("4H", primaryOnlyResults.first().timeframe)
    }

    @Test
    fun mergeSignalsPreferringConfluence_collectsDistinctSymbolsUpToLimitWithoutStoppingAtOneSymbol() {
        val map = linkedMapOf<String, DmiSignalSetup>()

        val edenSingle = DmiSignalSetup(
            symbol = "EDENUSDT",
            currentPrice = 0.14,
            timeframe = "4H",
            dmiStatus = "BULLISH",
            rsi = 64.0,
            sl = 0.11,
            isConfluence = false
        )
        val edenConfluence = DmiSignalSetup(
            symbol = "EDENUSDT",
            currentPrice = 0.14,
            timeframe = "4H + 1H",
            dmiStatus = "BULL$",
            rsi = 64.0,
            sl = 0.11,
            matchedTimeframes = listOf("4H", "1H"),
            isConfluence = true
        )
        val btcSingle = DmiSignalSetup(
            symbol = "BTCUSDT",
            currentPrice = 95000.0,
            timeframe = "4H",
            dmiStatus = "BULLISH",
            rsi = 60.0,
            sl = 93000.0,
            isConfluence = false
        )
        val ethConfluence = DmiSignalSetup(
            symbol = "ETHUSDT",
            currentPrice = 3400.0,
            timeframe = "4H + 1H",
            dmiStatus = "BULL$",
            rsi = 61.0,
            sl = 3300.0,
            matchedTimeframes = listOf("4H", "1H"),
            isConfluence = true
        )
        val xrpSingle = DmiSignalSetup(
            symbol = "XRPUSDT",
            currentPrice = 2.5,
            timeframe = "4H",
            dmiStatus = "BULLISH",
            rsi = 59.0,
            sl = 2.3,
            isConfluence = false
        )

        // Chunk 1 returns 2 signals for EDENUSDT -> must count as 1 unique symbol and keep Confluence!
        ScheduledScannerManager.mergeSignalsPreferringConfluence(
            targetBySymbol = map,
            candidates = listOf(edenSingle, edenConfluence),
            maxUniqueSymbols = 3
        )
        assertEquals(1, map.size)
        assertEquals("4H + 1H", map["EDENUSDT"]?.timeframe)

        // Even if primary single arrives after confluence, confluence stays!
        ScheduledScannerManager.mergeSignalsPreferringConfluence(
            targetBySymbol = map,
            candidates = listOf(edenSingle),
            maxUniqueSymbols = 3
        )
        assertEquals(1, map.size)
        assertEquals("4H + 1H", map["EDENUSDT"]?.timeframe)

        // Chunks 2 & 3 add BTCUSDT, ETHUSDT -> hits limit 3 unique symbols, ignores 4th (XRPUSDT)
        ScheduledScannerManager.mergeSignalsPreferringConfluence(
            targetBySymbol = map,
            candidates = listOf(btcSingle, ethConfluence, xrpSingle),
            maxUniqueSymbols = 3
        )
        assertEquals(3, map.size)
        assertEquals(listOf("EDENUSDT", "BTCUSDT", "ETHUSDT"), map.keys.toList())
    }

    @Test
    fun scanTargetMode_normalizeAndMultiSelectToggleWorkProperly() {
        val normalizedLegacy = ScanTargetMode.normalizeModes(listOf(ScanTargetMode.GAINERS_AND_LOSERS))
        assertEquals(listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS), normalizedLegacy)

        // Add Top Volume while keeping Top Gainers + Top Losers
        val multi = ScanTargetMode.toggleMode(normalizedLegacy, ScanTargetMode.TOP_VOLUME)
        assertEquals(
            listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS, ScanTargetMode.TOP_VOLUME),
            multi
        )

        // Deselecting Top Losers leaves Top Gainers + Top Volume
        val gainAndVol = ScanTargetMode.toggleMode(multi, ScanTargetMode.TOP_LOSERS)
        assertEquals(listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_VOLUME), gainAndVol)

        // Non-empty guard: toggling off the last remaining mode keeps it active
        val onlyVol = ScanTargetMode.toggleMode(gainAndVol, ScanTargetMode.TOP_GAINERS)
        assertEquals(listOf(ScanTargetMode.TOP_VOLUME), onlyVol)
        assertEquals(listOf(ScanTargetMode.TOP_VOLUME), ScanTargetMode.toggleMode(onlyVol, ScanTargetMode.TOP_VOLUME))

        // ALL_FUTURES is exclusive; selecting a specific chip replaces ALL_FUTURES
        val all = ScanTargetMode.toggleMode(multi, ScanTargetMode.ALL_FUTURES)
        assertEquals(listOf(ScanTargetMode.ALL_FUTURES), all)
        val backToGainers = ScanTargetMode.toggleMode(all, ScanTargetMode.TOP_GAINERS)
        assertEquals(listOf(ScanTargetMode.TOP_GAINERS), backToGainers)
    }

    @Test
    fun selectTickersForConfig_combinesMultiSelectAndDeduplicates() {
        val sample = listOf(
            TickerVolumeGain("BTCUSDT", "B-BTC_USDT", quoteVolume = 900_000_000.0, priceChangePercent = 2.0, lastPrice = 95000.0),
            TickerVolumeGain("ETHUSDT", "B-ETH_USDT", quoteVolume = 600_000_000.0, priceChangePercent = -1.0, lastPrice = 3400.0),
            TickerVolumeGain("EDENUSDT", "B-EDEN_USDT", quoteVolume = 50_000_000.0, priceChangePercent = 45.0, lastPrice = 0.14),
            TickerVolumeGain("PEPEUSDT", "B-PEPE_USDT", quoteVolume = 80_000_000.0, priceChangePercent = 30.0, lastPrice = 0.00001),
            TickerVolumeGain("MEMEUSDT", "B-MEME_USDT", quoteVolume = 40_000_000.0, priceChangePercent = -22.0, lastPrice = 0.01),
            TickerVolumeGain("WIFUSDT", "B-WIF_USDT", quoteVolume = 35_000_000.0, priceChangePercent = -15.0, lastPrice = 1.5)
        )
        val cfg = ScannerConfig(
            scanTargetModes = listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS, ScanTargetMode.TOP_VOLUME),
            topGainersCount = 2,
            topLosersCount = 2,
            topSymbolsCount = 2
        )

        val selected = DmiScannerRepository.selectTickersForConfig(sample, cfg)
        val symbols = selected.map { it.symbol }
        assertEquals(6, symbols.size)
        assertEquals(symbols.distinct().size, symbols.size)
        assertTrue(symbols.containsAll(listOf("EDENUSDT", "PEPEUSDT", "MEMEUSDT", "WIFUSDT", "BTCUSDT", "ETHUSDT")))

        // Overlapping case: BTCUSDT is both top gainer and top volume -> deduplicated
        val overlapSample = listOf(
            TickerVolumeGain("BTCUSDT", "B-BTC_USDT", quoteVolume = 900_000_000.0, priceChangePercent = 25.0, lastPrice = 95000.0),
            TickerVolumeGain("MEMEUSDT", "B-MEME_USDT", quoteVolume = 40_000_000.0, priceChangePercent = -22.0, lastPrice = 0.01),
            TickerVolumeGain("SOLUSDT", "B-SOL_USDT", quoteVolume = 200_000_000.0, priceChangePercent = 3.0, lastPrice = 180.0)
        )
        val overlapCfg = ScannerConfig(
            scanTargetModes = listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS, ScanTargetMode.TOP_VOLUME),
            topGainersCount = 1,
            topLosersCount = 1,
            topSymbolsCount = 2
        )
        val overlapSelected = DmiScannerRepository.selectTickersForConfig(overlapSample, overlapCfg).map { it.symbol }
        assertEquals(listOf("BTCUSDT", "MEMEUSDT", "SOLUSDT"), overlapSelected)
    }

    @Test
    fun scheduleRule_formatsFrequencyDisplay() {
        assertEquals("Daily • 06:00 AM IST", ScheduleRule.formatFrequency(0, 6, 0))
        assertEquals("Every 5 Min", ScheduleRule.formatFrequency(5, 6, 0))
        assertEquals("Every 1 Hr", ScheduleRule.formatFrequency(60, 6, 0))
        assertEquals("Every 4 Hr", ScheduleRule.formatFrequency(240, 6, 0))
        assertEquals("Every 1 Hr at :05", ScheduleRule.formatFrequency(1, 5, 6, 0))
        assertEquals("Every 4 Hr at :35", ScheduleRule.formatFrequency(4, 35, 6, 0))
    }

    @Test
    fun scheduledScannerManager_evaluatesClockAlignedHourAndMinuteRules() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        fun istEpoch(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long {
            return Calendar.getInstance(ist).apply {
                set(year, month, day, hour, min, sec)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        val hourlyAt05 = ScheduleRule(id = "r_1h_05", label = "Hourly :05", repeatHours = 1, repeatMinutes = 5)
        val fiveMinRule = ScheduleRule(id = "r_5m", label = "Scalp 5m", repeatHours = 0, repeatMinutes = 5)

        val t1157 = istEpoch(2026, Calendar.DECEMBER, 13, 11, 57, 0)
        val t1105 = istEpoch(2026, Calendar.DECEMBER, 13, 11, 5, 0)
        val t1202 = istEpoch(2026, Calendar.DECEMBER, 13, 12, 2, 0)
        val t120458 = istEpoch(2026, Calendar.DECEMBER, 13, 12, 4, 58)
        val t1205 = istEpoch(2026, Calendar.DECEMBER, 13, 12, 5, 0)
        val t120505 = istEpoch(2026, Calendar.DECEMBER, 13, 12, 5, 5)
        val t1206 = istEpoch(2026, Calendar.DECEMBER, 13, 12, 6, 0)
        val t1305 = istEpoch(2026, Calendar.DECEMBER, 13, 13, 5, 0)

        // At 11:57 AM IST with 11:05 baseline -> NOT due yet; next trigger is 12:05 PM IST
        assertFalse(ScheduledScannerManager.isIntervalRuleDue(hourlyAt05, t1157, lastRunEpochMs = t1105, isFromAlarm = false))
        val nextAt1157 = ScheduledScannerManager.computeNextTriggerRuleAndTime(
            rules = listOf(hourlyAt05),
            nowEpochMs = t1157,
            lastRunEpochLookup = { t1105 }
        )
        assertEquals(t1205, nextAt1157?.second)

        // At 12:02 PM IST -> NOT due yet; next trigger is still 12:05 PM IST
        assertFalse(ScheduledScannerManager.isIntervalRuleDue(hourlyAt05, t1202, lastRunEpochMs = t1105, isFromAlarm = false))
        assertEquals(t1205, ScheduledScannerManager.computeNextAlignedSlotEpoch(hourlyAt05, t1202))

        // Alarm fires 2s early at 12:04:58 -> DUE!
        assertTrue(ScheduledScannerManager.isIntervalRuleDue(hourlyAt05, t120458, lastRunEpochMs = t1105, isFromAlarm = true))

        // After 12:05 is recorded, check at 12:05:05 -> NOT duplicate-due; next trigger is 01:05 PM IST
        assertFalse(ScheduledScannerManager.isIntervalRuleDue(hourlyAt05, t120505, lastRunEpochMs = t1205, isFromAlarm = false))
        val nextAfterRun = ScheduledScannerManager.computeNextTriggerRuleAndTime(
            rules = listOf(hourlyAt05),
            nowEpochMs = t120505,
            lastRunEpochLookup = { t1205 }
        )
        assertEquals(t1305, nextAfterRun?.second)

        // Catch-up at 12:06 if 12:05 hasn't run yet -> DUE!
        assertTrue(ScheduledScannerManager.isIntervalRuleDue(hourlyAt05, t1206, lastRunEpochMs = t1105, isFromAlarm = false))

        // Every 5 Min at 12:02 PM IST -> next aligned trigger is 12:05 PM IST
        val nextBest = ScheduledScannerManager.computeNextTriggerRuleAndTime(
            rules = listOf(hourlyAt05, fiveMinRule),
            nowEpochMs = t1202,
            lastRunEpochLookup = { t1105 }
        )
        assertEquals(t1205, nextBest?.second)
        assertEquals(t1205, ScheduledScannerManager.computeNextAlignedSlotEpoch(fiveMinRule, t1202))
    }

    @Test
    fun telegramApiClient_separatesAndLabelsSignalsPerScheduleSlot() {
        val slot1Signal = QueuedTelegramSignal(
            symbol = "BTCUSDT",
            coinDcxPair = "B-BTC_USDT",
            timeframe = "1D",
            dmiStatus = "BULL$",
            signalType = "LONG",
            currentPrice = 95000.0,
            entryEma = 94200.0,
            emaPeriod = 20,
            tpPrice = 95142.0,
            slPrice = 93729.0,
            dmiCandleSl = 93500.0,
            adx = 31.2,
            rsi = 62.5,
            dayChangePercent = 4.2,
            dateIst = "2026-12-14",
            timestampIst = "2026-12-14 06:00:10",
            tpPercent = 1.0,
            slPercent = 0.5,
            ruleLabel = "Morning 1D",
            ruleId = "rule_1",
            ruleSlotNumber = 1,
            ruleFrequency = "Daily • 06:00 AM IST",
            ruleTargetSummary = "Top 10 Gain"
        )
        val slot2Signal = QueuedTelegramSignal(
            symbol = "NAORISUSDT",
            coinDcxPair = "B-NAORIS_USDT",
            timeframe = "4H",
            dmiStatus = "BEAR$",
            signalType = "SHORT",
            currentPrice = 0.0188,
            entryEma = 0.022026,
            emaPeriod = 20,
            tpPrice = 0.021916,
            slPrice = 0.022136,
            dmiCandleSl = 0.0225,
            adx = 38.7,
            rsi = 21.8,
            dayChangePercent = -15.7,
            dateIst = "2026-12-14",
            timestampIst = "2026-12-14 19:05:12",
            tpPercent = 0.5,
            slPercent = 0.5,
            ruleLabel = "4hr",
            ruleId = "rule_2",
            ruleSlotNumber = 2,
            ruleFrequency = "Every 1 Hr at :05",
            ruleTargetSummary = "Top 10 Lose + Top 20 Vol"
        )

        val chunks = TelegramApiClient.buildSignalMessageChunks(
            signals = listOf(slot1Signal, slot2Signal),
            config = ScheduledScanConfig()
        )
        assertEquals(2, chunks.size)

        val msg1 = chunks[0]
        assertTrue(msg1.contains("Slot #1: Morning 1D"))
        assertTrue(msg1.contains("Daily • 06:00 AM IST"))
        assertTrue(msg1.contains("Top 10 Gain"))
        assertTrue(msg1.contains("BTCUSDT"))
        assertFalse(msg1.contains("NAORISUSDT"))

        val msg2 = chunks[1]
        assertTrue(msg2.contains("Slot #2: 4hr"))
        assertTrue(msg2.contains("Every 1 Hr at :05"))
        assertTrue(msg2.contains("Top 10 Lose + Top 20 Vol"))
        assertTrue(msg2.contains("NAORISUSDT"))
        assertFalse(msg2.contains("BTCUSDT"))
    }

    @Test
    fun trailingForegroundService_gatesBackgroundStartsSafely() {
        // Disabled by user -> never allowed
        assertFalse(
            TrailingForegroundService.shouldAllowForegroundStart(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                isBackgroundEnabled = false,
                isAlreadyRunning = false,
                fromUi = true,
                isProcessForeground = true,
                isIgnoringBatteryOptimizations = true,
                isBootCompleted = false,
                allowExactAlarmTry = true
            )
        )

        // Android 12+ background wakeup without exemption -> blocked so FGS exception won't occur
        assertFalse(
            TrailingForegroundService.shouldAllowForegroundStart(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                isBackgroundEnabled = true,
                isAlreadyRunning = false,
                fromUi = false,
                isProcessForeground = false,
                isIgnoringBatteryOptimizations = false,
                isBootCompleted = false,
                allowExactAlarmTry = false
            )
        )

        // Android 15+ BOOT_COMPLETED for specialUse FGS -> blocked even if battery optimized ignored
        assertFalse(
            TrailingForegroundService.shouldAllowForegroundStart(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                isBackgroundEnabled = true,
                isAlreadyRunning = false,
                fromUi = false,
                isProcessForeground = false,
                isIgnoringBatteryOptimizations = true,
                isBootCompleted = true,
                allowExactAlarmTry = false
            )
        )

        // Battery optimization ignored in non-boot background -> allowed
        assertTrue(
            TrailingForegroundService.shouldAllowForegroundStart(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                isBackgroundEnabled = true,
                isAlreadyRunning = false,
                fromUi = false,
                isProcessForeground = false,
                isIgnoringBatteryOptimizations = true,
                isBootCompleted = false,
                allowExactAlarmTry = false
            )
        )

        // Foreground UI launch -> allowed
        assertTrue(
            TrailingForegroundService.shouldAllowForegroundStart(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                isBackgroundEnabled = true,
                isAlreadyRunning = false,
                fromUi = true,
                isProcessForeground = false,
                isIgnoringBatteryOptimizations = false,
                isBootCompleted = false,
                allowExactAlarmTry = false
            )
        )
    }
}
