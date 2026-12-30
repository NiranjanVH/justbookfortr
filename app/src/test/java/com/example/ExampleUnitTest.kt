package com.example

import android.os.Build
import com.example.data.api.ApiClient
import com.example.data.api.TelegramApiClient
import com.example.data.engine.TrailingSlEngine
import com.example.data.scanner.BlackoutWindow
import com.example.data.scanner.BtcScanConfig
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.DmiScannerEngine
import com.example.data.scanner.DmiScannerRepository
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.KlineCandle
import com.example.data.scanner.QueuedTelegramSignal
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScheduleRule
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.ScheduledScannerManager
import com.example.data.scanner.TickerVolumeGain
import com.example.data.scanner.TimeframeSignalDetail
import com.example.data.scanner.ZecEmaEngine
import com.example.data.scanner.ZecEmaEvaluation
import com.example.data.scanner.ZecExistingOrderRef
import com.example.data.scanner.ZecOrderAction
import com.example.data.scanner.ZecStrategyConfig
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
            emaPeriod1d = 20,
            rules = emptyList()
        )
        assertEquals(9, cfg.getEmaPeriodForTimeframe("15m"))
        assertEquals(14, cfg.getEmaPeriodForTimeframe("1h"))
        assertEquals(50, cfg.getEmaPeriodForTimeframe("4h"))
        assertEquals(20, cfg.getEmaPeriodForTimeframe("1d"))
    }

    @Test
    fun scheduledScanConfig_defaultMorningRuleUsesTop10GainersAndLosers() {
        val defaultRule = ScheduledScanConfig.defaultMorningRule()
        assertEquals(0, defaultRule.hourIst)
        assertEquals(2, defaultRule.minuteIst)
        assertEquals("15m", defaultRule.timeframe)
        assertEquals(20, defaultRule.emaPeriod)
        assertEquals(
            listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS, ScanTargetMode.TOP_VOLUME),
            defaultRule.targetModes
        )
        assertEquals(10, defaultRule.topGainersCount)
        assertEquals(10, defaultRule.topLosersCount)
        assertEquals(20, defaultRule.topVolumeCount)
        assertEquals(1.0, defaultRule.tpPercent, 0.0001)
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

    @Test
    fun apiClient_routesThroughProxyAndSignsCompactJsonCorrectly() {
        assertEquals(
            "http://35.208.231.235:8000",
            ApiClient.normalizeBaseUrl("http://35.208.231.235:8000/")
        )
        assertEquals(
            "https://api.coindcx.com",
            ApiClient.normalizeBaseUrl("   ")
        )
        assertEquals(
            "http://example-proxy.local:8000",
            ApiClient.normalizeBaseUrl("example-proxy.local:8000/")
        )
        assertEquals(
            "https://proxy.example.com",
            ApiClient.normalizeBaseUrl("https://proxy.example.com/")
        )

        assertEquals(
            "http://35.208.231.235:8000/exchange/v1/derivatives/futures/positions",
            ApiClient.buildEndpointUrl(ApiClient.DEFAULT_PROXY_URL, ApiClient.PATH_POSITIONS)
        )
        assertEquals(
            "http://35.208.231.235:8000/exchange/v1/derivatives/futures/positions/create_tpsl",
            ApiClient.buildEndpointUrl("http://35.208.231.235:8000/", ApiClient.PATH_CREATE_TPSL)
        )
        assertEquals(
            "https://api.coindcx.com/exchange/v1/derivatives/futures/positions/create_tpsl",
            ApiClient.buildEndpointUrl("", ApiClient.PATH_CREATE_TPSL)
        )

        // RFC 4231 Test Case 2 HMAC-SHA256 vector check (also verifies trimming spaces around secret)
        val expectedHmac = "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"
        assertEquals(
            expectedHmac,
            ApiClient.generateHmacSha256Signature("  Jefe  ", "what do ya want for nothing?")
        )
    }

    /*
     * TEMPORARY COMMENT: Legacy crossover test disabled after replacing DMI formulas with v2.py.
    @Test
    fun evaluateCrossoverStatus_appliesNewOrConditionAndRemovesMomentumFallback() {
        // Bullish via rising +DI(c0) > +DI(c1)
        assertEquals(
            "BULLISH",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 18.0, prevPrevMinus = 20.0,
                prevPlus = 25.0, prevMinus = 20.0,
                currPlus = 28.0, currMinus = 19.0
            )
        )

        // Bullish via (+DI(c2) - +DI(c0)) <= 10.0 even though +DI(c0) <= +DI(c1)
        assertEquals(
            "BULLISH",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 20.0, prevPrevMinus = 22.0,
                prevPlus = 26.0, prevMinus = 21.0,
                currPlus = 12.0, currMinus = 20.0 // 20 - 12 = 8 <= 10
            )
        )

        // Bullish rejected when +DI(c0) <= +DI(c1) AND (+DI(c2) - +DI(c0)) > 10.0
        assertEquals(
            "NONE",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 25.0, prevPrevMinus = 26.0,
                prevPlus = 28.0, prevMinus = 24.0,
                currPlus = 14.0, currMinus = 24.0 // 25 - 14 = 11 > 10
            )
        )

        // Bearish via rising -DI(c0) > -DI(c1)
        assertEquals(
            "BEARISH",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 22.0, prevPrevMinus = 18.0,
                prevPlus = 19.0, prevMinus = 24.0,
                currPlus = 18.0, currMinus = 27.0
            )
        )

        // Bearish via (-DI(c2) - -DI(c0)) <= 10.0 even though -DI(c0) <= -DI(c1)
        assertEquals(
            "BEARISH",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 22.0, prevPrevMinus = 20.0,
                prevPlus = 19.0, prevMinus = 25.0,
                currPlus = 18.0, currMinus = 10.0 // 20 - 10 = 10 <= 10
            )
        )

        // Bearish rejected when -DI(c0) <= -DI(c1) AND (-DI(c2) - -DI(c0)) > 10.0
        assertEquals(
            "NONE",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 26.0, prevPrevMinus = 25.0,
                prevPlus = 22.0, prevMinus = 27.0,
                currPlus = 21.0, currMinus = 14.0 // 25 - 14 = 11 > 10
            )
        )

        // Old momentum-only fallback (no crossover on c2 -> c1) must now return NONE
        assertEquals(
            "NONE",
            DmiScannerEngine.evaluateCrossoverStatus(
                prevPrevPlus = 22.0, prevPrevMinus = 15.0,
                prevPlus = 26.0, prevMinus = 14.0,
                currPlus = 30.0, currMinus = 12.0
            )
        )
    }
     */

    @Test
    fun v2EvaluateRuleMatch_detectsNewCrossAndKissRules() {
        // +TC passes: c1->c0 cross, c0+DI>c1+DI, (c0+DI-c2+DI)=8>=7, ADX=18.5>=18, +DI(c0)=26>=25, |spread(c0)|=6 > |spread(c1)|=3
        val bullCrossOk = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 18.0, c2MinusDi = 22.0,
            c1PlusDi = 19.0, c1MinusDi = 22.0, // |spread|=3
            c0PlusDi = 26.0, c0MinusDi = 20.0, // |spread|=6 > 3, diff=26-18=8>=7, dom=26>=25
            c0Adx = 18.5,
            c1Atr = 0.10, c0Atr = 0.11, c0Close = 100.0
        )
        assertTrue(bullCrossOk.hits.any { it.code == "+TC" && it.isBullish })

        // Old base branch (ADX>=19.5 & ATR%>0.50) must be REMOVED when diff<7 or DI0<25
        val oldBaseRemoved = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 16.0, c2MinusDi = 22.0,
            c1PlusDi = 18.0, c1MinusDi = 21.0,
            c0PlusDi = 24.0, c0MinusDi = 19.0, // dom=24 < 25
            c0Adx = 22.0,
            c1Atr = 0.80, c0Atr = 0.90, c0Close = 100.0
        )
        assertTrue(oldBaseRemoved.hits.none { it.code == "+TC" })

        // Cross rejected when |spread(c0)| <= |spread(c1)|
        val spreadNotExpanding = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 15.0, c2MinusDi = 24.0,
            c1PlusDi = 19.0, c1MinusDi = 23.0, // |spread|=4
            c0PlusDi = 26.0, c0MinusDi = 23.0, // |spread|=3 <= 4
            c0Adx = 20.0,
            c1Atr = 0.50, c0Atr = 0.60, c0Close = 100.0
        )
        assertTrue(spreadNotExpanding.hits.none { it.code == "+TC" })

        // -TC passes: diff=25-17=8>=7, ADX=18>=18, -DI(c0)=25>=25, |spread(c0)|=6 > |spread(c1)|=4
        val bearCrossOk = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 24.0, c2MinusDi = 17.0,
            c1PlusDi = 22.0, c1MinusDi = 18.0, // |spread|=4
            c0PlusDi = 19.0, c0MinusDi = 25.0, // |spread|=6 > 4
            c0Adx = 18.0,
            c1Atr = 0.20, c0Atr = 0.21, c0Close = 100.0
        )
        assertTrue(bearCrossOk.hits.any { it.code == "-TC" && !it.isBullish })

        // +KS rejected when dominant DI(c0) < 33
        val bullKissLowDi = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 24.0, c2MinusDi = 18.0,
            c1PlusDi = 24.0, c1MinusDi = 21.0,
            c0PlusDi = 31.0, c0MinusDi = 19.0, // 31 < 33
            c0Adx = 22.0,
            c1Atr = 0.30, c0Atr = 0.31, c0Close = 100.0
        )
        assertTrue(bullKissLowDi.hits.none { it.code == "+KS" })

        // +KS passes when dominant DI(c0) >= 33
        val bullKissOk = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 24.0, c2MinusDi = 18.0,
            c1PlusDi = 24.0, c1MinusDi = 21.0,
            c0PlusDi = 33.0, c0MinusDi = 19.0,
            c0Adx = 22.0,
            c1Atr = 0.30, c0Atr = 0.31, c0Close = 100.0
        )
        assertTrue(bullKissOk.hits.any { it.code == "+KS" && it.isBullish })

        // -KS passes when dominant -DI(c0) >= 33
        val bearKissOk = DmiScannerEngine.evaluateV2RuleMatch(
            c2PlusDi = 18.0, c2MinusDi = 23.0,
            c1PlusDi = 22.0, c1MinusDi = 26.0,
            c0PlusDi = 18.0, c0MinusDi = 34.0,
            c0Adx = 23.0,
            c1Atr = 0.30, c0Atr = 0.31, c0Close = 100.0
        )
        assertTrue(bearKissOk.hits.any { it.code == "-KS" && !it.isBullish })
    }

    @Test
    fun btcV2BkpRuleMatch_usesC2ToC1CrossAndConfigurableAtr() {
        // +TC on c2->c1 cross, c0+DI>c1+DI, ADX>=19.5, ATR(c0)=320 > 300
        val defaultPass = DmiScannerEngine.evaluateBtcV2BkpRuleMatch(
            c2PlusDi = 18.0, c2MinusDi = 22.0,
            c1PlusDi = 23.0, c1MinusDi = 20.0,
            c0PlusDi = 26.0, c0MinusDi = 18.0,
            c0Adx = 19.5,
            c1Atr = 310.0, c0Atr = 320.0, c0Close = 95000.0
        )
        assertTrue(defaultPass.hits.any { it.code == "+TC" && it.isBullish })

        // Same candle rejected when user raises ATR min to 350 and |ΔATR|=10 <= 50
        val customAtrRejected = DmiScannerEngine.evaluateBtcV2BkpRuleMatch(
            c2PlusDi = 18.0, c2MinusDi = 22.0,
            c1PlusDi = 23.0, c1MinusDi = 20.0,
            c0PlusDi = 26.0, c0MinusDi = 18.0,
            c0Adx = 19.5,
            c1Atr = 310.0, c0Atr = 320.0, c0Close = 95000.0,
            atrMin = 350.0, atrDiffMin = 50.0
        )
        assertTrue(customAtrRejected.hits.none { it.code == "+TC" })

        // Passes with ATR=200 when |ΔATR|=60 > 50
        val deltaAtrPass = DmiScannerEngine.evaluateBtcV2BkpRuleMatch(
            c2PlusDi = 24.0, c2MinusDi = 18.0,
            c1PlusDi = 19.0, c1MinusDi = 22.0,
            c0PlusDi = 17.0, c0MinusDi = 25.0,
            c0Adx = 20.0,
            c1Atr = 140.0, c0Atr = 200.0, c0Close = 95000.0
        )
        assertTrue(deltaAtrPass.hits.any { it.code == "-TC" && !it.isBullish })

        // +KS matches v2bkp without DI0 >= 33 restriction
        val btcKiss = DmiScannerEngine.evaluateBtcV2BkpRuleMatch(
            c2PlusDi = 24.0, c2MinusDi = 18.0,
            c1PlusDi = 24.0, c1MinusDi = 21.0,
            c0PlusDi = 29.0, c0MinusDi = 19.0,
            c0Adx = 21.0,
            c1Atr = 200.0, c0Atr = 210.0, c0Close = 95000.0
        )
        assertTrue(btcKiss.hits.any { it.code == "+KS" && it.isBullish })
    }

    @Test
    fun v2Helpers_ewmSwingsVwapAndNearestAnchor() {
        // ewmAlpha / ewmSpan parity
        val ewm = DmiScannerEngine.ewmAlpha(listOf(10.0, 20.0, 30.0), alpha = 0.5)
        assertEquals(10.0, ewm[0], 0.0001)
        assertEquals(15.0, ewm[1], 0.0001)
        assertEquals(22.5, ewm[2], 0.0001)

        val ewmSpan3 = DmiScannerEngine.ewmSpan(listOf(10.0, 20.0), span = 3)
        assertEquals(10.0, ewmSpan3[0], 0.0001)
        assertEquals(15.0, ewmSpan3[1], 0.0001) // alpha = 2/(3+1) = 0.5

        // Confirmed swings with leftRight = 2
        val highs = listOf(10.0, 11.0, 15.0, 12.0, 11.0, 10.0, 12.0)
        val lows = listOf(9.0, 8.0, 7.0, 5.0, 8.0, 9.0, 10.0)
        val swingCandles = highs.indices.map { i ->
            KlineCandle(
                openTime = i * 900_000L,
                open = 10.0,
                high = highs[i],
                low = lows[i],
                close = 10.0,
                volume = 100.0,
                closeTime = (i + 1) * 900_000L - 1
            )
        }
        val (swingHighs, swingLows) = DmiScannerEngine.computeConfirmedSwings(swingCandles, leftRight = 2)
        assertEquals(listOf(2 to 15.0), swingHighs)
        assertEquals(listOf(3 to 5.0), swingLows)

        // Rolling VWAP drops candles older than windowMs
        val vwapCandles = listOf(
            KlineCandle(0L, 10.0, 12.0, 8.0, 10.0, 100.0, 899_999L), // tp=10
            KlineCandle(10_000L, 20.0, 22.0, 18.0, 20.0, 100.0, 909_999L), // tp=20
            KlineCandle(25_000L, 30.0, 32.0, 28.0, 30.0, 100.0, 924_999L) // tp=30, drops t=0 if window=20s
        )
        val vwaps = DmiScannerEngine.computeRollingVwap(vwapCandles, windowMs = 20_000L)
        assertEquals(10.0, vwaps[0], 0.0001)
        assertEquals(15.0, vwaps[1], 0.0001)
        assertEquals(25.0, vwaps[2], 0.0001)

        // Nearest anchor picks closest positive finite reference
        val anchor = DmiScannerEngine.nearestAnchor(
            close = 101.0,
            ema20 = 95.0,
            ema50 = 100.2,
            ema100 = 88.0,
            vwap1w = 110.0
        )
        assertEquals("EMA50", anchor.label)
        assertEquals(100.2, anchor.price, 0.0001)
    }

    @Test
    fun scheduledScannerManager_15mPlus2SlotsAndBlackoutWindows() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        fun istEpoch(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long {
            return Calendar.getInstance(ist).apply {
                set(year, month, day, hour, min, sec)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        // Exact sequence requested by user: 01:15 -> 01:17, 01:17 -> 01:32, 01:47 -> 02:02
        val t0115 = istEpoch(2026, Calendar.DECEMBER, 20, 1, 15, 0)
        val t0117 = istEpoch(2026, Calendar.DECEMBER, 20, 1, 17, 0)
        val t0132 = istEpoch(2026, Calendar.DECEMBER, 20, 1, 32, 0)
        val t0147 = istEpoch(2026, Calendar.DECEMBER, 20, 1, 47, 0)
        val t0202 = istEpoch(2026, Calendar.DECEMBER, 20, 2, 2, 0)

        assertEquals(t0117, ScheduledScannerManager.computeNext15mPlus2TriggerEpoch(t0115))
        assertEquals(t0132, ScheduledScannerManager.computeNext15mPlus2TriggerEpoch(t0117))
        assertEquals(t0202, ScheduledScannerManager.computeNext15mPlus2TriggerEpoch(t0147))

        // Blackout windows: daytime + overnight wraparound
        val daytime = BlackoutWindow(fromHourIst = 1, fromMinuteIst = 20, toHourIst = 2, toMinuteIst = 0, isEnabled = true)
        assertFalse(daytime.containsTime(1, 17))
        assertTrue(daytime.containsTime(1, 32))
        assertTrue(daytime.containsTime(1, 47))
        assertFalse(daytime.containsTime(2, 2))

        // Next trigger after 01:17 skips 01:32 & 01:47 blackout slots and jumps to 02:02
        assertEquals(t0202, ScheduledScannerManager.computeNext15mPlus2TriggerEpoch(t0117, listOf(daytime)))

        val overnight = BlackoutWindow(fromHourIst = 23, fromMinuteIst = 0, toHourIst = 6, toMinuteIst = 0, isEnabled = true)
        assertTrue(overnight.containsTime(23, 30))
        assertTrue(overnight.containsTime(0, 17))
        assertTrue(overnight.containsTime(5, 59))
        assertFalse(overnight.containsTime(6, 0))
        assertFalse(overnight.containsTime(22, 59))

        // Slot due logic fires once per slot and blocks during blackout
        assertTrue(ScheduledScannerManager.is15mPlus2SlotDue(t0117 + 10_000L, lastSlotEpochMs = 0L, blackoutWindows = emptyList()))
        assertFalse(ScheduledScannerManager.is15mPlus2SlotDue(t0117 + 15_000L, lastSlotEpochMs = t0117, blackoutWindows = emptyList()))
        assertFalse(ScheduledScannerManager.is15mPlus2SlotDue(t0132 + 5_000L, lastSlotEpochMs = t0117, blackoutWindows = listOf(daytime)))
    }

    @Test
    fun apiClient_normalizesPairAndBuildsFuturesOrderPayload() {
        assertEquals("B-BTC_USDT", ApiClient.normalizeFuturesPair("BTCUSDT"))
        assertEquals("B-SOL_USDT", ApiClient.normalizeFuturesPair("B-SOL_USDT"))
        assertEquals("B-ETH_USDT", ApiClient.normalizeFuturesPair("ETH_INR"))

        val limitSpec = ApiClient.buildFuturesOrderSpec(
            pair = "BTCUSDT",
            side = "buy",
            orderType = "limit_order",
            totalQuantity = 0.005,
            leverage = 10,
            marginCurrency = "INR",
            price = 95000.0,
            stopLossPrice = 94000.0,
            takeProfitPrice = 96000.0,
            timestamp = 1700000000000L
        )
        assertEquals(1700000000000L, limitSpec.timestamp)
        assertEquals("buy", limitSpec.side)
        assertEquals("B-BTC_USDT", limitSpec.pair)
        assertEquals("limit_order", limitSpec.orderType)
        assertEquals("INR", limitSpec.marginCurrency)
        assertEquals("95000", limitSpec.priceFormatted)
        assertEquals("good_till_cancel", limitSpec.timeInForce)
        assertEquals(0.005, limitSpec.totalQuantity, 0.000001)
        assertEquals(10, limitSpec.leverage)
        assertEquals(94000.0, limitSpec.stopLossPrice ?: 0.0, 0.0001)
        assertNull(limitSpec.takeProfitPrice)

        val marketSpec = ApiClient.buildFuturesOrderSpec(
            pair = "ETHUSDT",
            side = "SHORT",
            orderType = "market",
            totalQuantity = 0.1,
            leverage = 5,
            marginCurrency = "USDT",
            price = 3400.0,
            stopLossPrice = null,
            takeProfitPrice = null,
            timestamp = 1700000000L
        )
        assertEquals("sell", marketSpec.side)
        assertEquals("market_order", marketSpec.orderType)
        assertEquals("USDT", marketSpec.marginCurrency)
        assertNull(marketSpec.priceFormatted)
        assertNull(marketSpec.timeInForce)
        assertNull(marketSpec.stopLossPrice)
        assertNull(marketSpec.takeProfitPrice)
    }

    @Test
    fun apiClient_computesFixedInrOrderQuantityAndStepRounding() {
        // Constants match user spec: ₹100 margin, 25x leverage
        assertEquals(100.0, ApiClient.FIXED_INR_MARGIN_RS, 0.0001)
        assertEquals(25, ApiClient.FIXED_INR_LEVERAGE)

        // Step rounding helpers
        assertEquals(0.002, ApiClient.roundDownToStep(0.0029, 0.001), 0.0000001)
        assertEquals(12.3, ApiClient.roundNearestToStep(12.34, 0.1), 0.000001)
        assertEquals(12.4, ApiClient.roundNearestToStep(12.36, 0.1), 0.000001)

        // ₹100 * 25x = ₹2500 notional; at ₹85/USDT = 29.41176 USDT; at $100/coin = 0.2941 -> floor to 0.01 step = 0.29
        val rules = ApiClient.Companion.InstrumentRules(
            quantityIncrement = 0.01,
            priceIncrement = 0.1,
            minQuantity = 0.05,
            maxLeverage = 50
        )
        val qty = ApiClient.computeInrOrderQuantity(
            marginInr = 100.0,
            leverage = 25,
            usdtInrRate = 85.0,
            refPriceUsdt = 100.0,
            rules = rules
        )
        assertEquals(0.29, qty, 0.000001)

        // Below min quantity returns 0.0 so order fails gracefully instead of over-spending
        val btcRules = ApiClient.Companion.InstrumentRules(
            quantityIncrement = 0.001,
            priceIncrement = 0.1,
            minQuantity = 0.001,
            maxLeverage = 100
        )
        val tooSmallBtcQty = ApiClient.computeInrOrderQuantity(
            marginInr = 100.0,
            leverage = 25,
            usdtInrRate = 85.0,
            refPriceUsdt = 95000.0, // ~0.0003 BTC < 0.001 min
            rules = btcRules
        )
        assertEquals(0.0, tooSmallBtcQty, 0.000001)
    }

    @Test
    fun v2CrossoverAnchorFilter_blocksOnlyWhenAllFourLinesOpposeDirection() {
        // Bearish crossover: all 4 below price (100) -> BLOCKED
        assertFalse(
            DmiScannerEngine.passesCrossoverAnchorFilter(
                isBullish = false,
                close = 100.0,
                ema20 = 98.0,
                ema50 = 96.0,
                ema100 = 94.0,
                vwap1w = 95.0
            )
        )
        // Bearish crossover: EMA20 above price (101), other 3 below -> ALLOWED
        assertTrue(
            DmiScannerEngine.passesCrossoverAnchorFilter(
                isBullish = false,
                close = 100.0,
                ema20 = 101.0,
                ema50 = 96.0,
                ema100 = 94.0,
                vwap1w = 95.0
            )
        )
        // Bullish crossover: all 4 above price (100) -> BLOCKED
        assertFalse(
            DmiScannerEngine.passesCrossoverAnchorFilter(
                isBullish = true,
                close = 100.0,
                ema20 = 101.0,
                ema50 = 102.0,
                ema100 = 105.0,
                vwap1w = 103.0
            )
        )
        // Bullish crossover: only VWAP_1W below price (99), all EMAs above -> ALLOWED
        assertTrue(
            DmiScannerEngine.passesCrossoverAnchorFilter(
                isBullish = true,
                close = 100.0,
                ema20 = 101.0,
                ema50 = 102.0,
                ema100 = 105.0,
                vwap1w = 99.0
            )
        )
    }

    @Test
    fun trailingSlEngine_parsesAndMatchesExcludedSymbols() {
        assertEquals("BTC", TrailingSlEngine.normalizeBaseSymbol("BTC"))
        assertEquals("BTC", TrailingSlEngine.normalizeBaseSymbol("btcusdt"))
        assertEquals("BTC", TrailingSlEngine.normalizeBaseSymbol("B-BTC_USDT"))
        assertEquals("ETH", TrailingSlEngine.normalizeBaseSymbol("B-ETH_INR"))
        assertEquals("SOL", TrailingSlEngine.normalizeBaseSymbol("SOL_USDT"))

        val parsed = TrailingSlEngine.parseExcludedSymbols("btc, ETHUSDT,  B-SOL_USDT ; btc , ")
        assertEquals(listOf("BTC", "ETH", "SOL"), parsed)

        assertTrue(TrailingSlEngine.isSymbolExcluded("BTCUSDT", "B-BTC_USDT", parsed))
        assertTrue(TrailingSlEngine.isSymbolExcluded("ETH", "B-ETH_INR", parsed))
        assertTrue(TrailingSlEngine.isSymbolExcluded("", "B-SOL_USDT", parsed))
        assertFalse(TrailingSlEngine.isSymbolExcluded("XRPUSDT", "B-XRP_USDT", parsed))
        assertFalse(TrailingSlEngine.isSymbolExcluded("BTCUSDT", "B-BTC_USDT", emptyList()))
    }

    @Test
    fun btcScannerManager_computesExact1dAnd4hIstSlotsAndWraparound() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        fun istEpoch(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long {
            return Calendar.getInstance(ist).apply {
                set(year, month, day, hour, min, sec)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        // 1D: every day at 05:46 AM IST
        val d20_0545 = istEpoch(2026, Calendar.DECEMBER, 20, 5, 45)
        val d20_0546 = istEpoch(2026, Calendar.DECEMBER, 20, 5, 46)
        val d21_0546 = istEpoch(2026, Calendar.DECEMBER, 21, 5, 46)
        assertEquals(d20_0546, BtcScannerManager.computeNext1dTriggerEpoch(d20_0545))
        assertEquals(d21_0546, BtcScannerManager.computeNext1dTriggerEpoch(d20_0546))

        // 4H: all 6 daily slots (01:46, 05:46, 09:46, 13:46, 17:46, 21:46 IST) + day wraparound
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 1, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 0, 10))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 5, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 1, 46))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 9, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 5, 46))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 13, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 9, 46))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 17, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 13, 46))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 20, 21, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 17, 46))
        )
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 21, 1, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(istEpoch(2026, Calendar.DECEMBER, 20, 21, 46))
        )

        // Due checks fire strictly once per slot
        assertTrue(BtcScannerManager.is1dSlotDue(d20_0546 + 10_000L, lastSlotEpochMs = 0L))
        assertFalse(BtcScannerManager.is1dSlotDue(d20_0546 + 15_000L, lastSlotEpochMs = d20_0546))

        val d20_0946 = istEpoch(2026, Calendar.DECEMBER, 20, 9, 46)
        assertTrue(BtcScannerManager.is4hSlotDue(d20_0946 + 10_000L, lastSlotEpochMs = d20_0546))
        assertFalse(BtcScannerManager.is4hSlotDue(d20_0946 + 15_000L, lastSlotEpochMs = d20_0946))

        // Earliest trigger returns null when all disabled, picks 4H when 15m disabled, and picks :02/:17/:32/:47 when 15m enabled
        assertNull(
            BtcScannerManager.computeEarliestNextTriggerEpoch(
                d20_0546,
                BtcScanConfig(auto15mEnabled = false, auto1dEnabled = false, auto4hEnabled = false)
            )
        )
        assertEquals(
            d20_0946,
            BtcScannerManager.computeEarliestNextTriggerEpoch(
                d20_0546,
                BtcScanConfig(auto15mEnabled = false, auto1dEnabled = true, auto4hEnabled = true)
            )
        )
        val d20_0547 = istEpoch(2026, Calendar.DECEMBER, 20, 5, 47)
        assertEquals(
            d20_0547,
            BtcScannerManager.computeEarliestNextTriggerEpoch(
                d20_0546,
                BtcScanConfig(auto15mEnabled = true, auto1dEnabled = true, auto4hEnabled = true)
            )
        )
        assertTrue(BtcScannerManager.is15mSlotDue(istEpoch(2026, Calendar.DECEMBER, 20, 1, 17, 5), lastSlotEpochMs = 0L))
        assertFalse(BtcScannerManager.is15mSlotDue(istEpoch(2026, Calendar.DECEMBER, 20, 1, 17, 10), lastSlotEpochMs = istEpoch(2026, Calendar.DECEMBER, 20, 1, 17)))
    }

    @Test
    fun dmiScannerRepository_excludesBlockedSymbolsFromSelection() {
        val tickers = listOf(
            TickerVolumeGain("BTCUSDT", "B-BTC_USDT", quoteVolume = 1000.0, priceChangePercent = 12.0, lastPrice = 95000.0),
            TickerVolumeGain("ETHUSDT", "B-ETH_USDT", quoteVolume = 900.0, priceChangePercent = 10.0, lastPrice = 3400.0),
            TickerVolumeGain("SOLUSDT", "B-SOL_USDT", quoteVolume = 800.0, priceChangePercent = -8.0, lastPrice = 200.0),
            TickerVolumeGain("XRPUSDT", "B-XRP_USDT", quoteVolume = 700.0, priceChangePercent = 5.0, lastPrice = 2.5)
        )
        val cfg = ScannerConfig(
            scanTargetModes = listOf(ScanTargetMode.TOP_GAINERS),
            topGainersCount = 2,
            blockedSymbols = TrailingSlEngine.parseExcludedSymbols("BTC, b-eth_usdt")
        )
        val selected = DmiScannerRepository.selectTickersForConfig(tickers, cfg)
        assertEquals(listOf("XRPUSDT", "SOLUSDT"), selected.map { it.symbol })

        val allFuturesCfg = cfg.copy(scanTargetModes = listOf(ScanTargetMode.ALL_FUTURES))
        val selectedAll = DmiScannerRepository.selectTickersForConfig(tickers, allFuturesCfg)
        assertEquals(listOf("SOLUSDT", "XRPUSDT"), selectedAll.map { it.symbol })
    }

    @Test
    fun selectTickersWithStats_reportsExactOverlapAndBlockedCounts() {
        val sample = listOf(
            TickerVolumeGain("BTCUSDT", "B-BTC_USDT", quoteVolume = 900.0, priceChangePercent = 25.0, lastPrice = 95000.0),
            TickerVolumeGain("ETHUSDT", "B-ETH_USDT", quoteVolume = 500.0, priceChangePercent = 12.0, lastPrice = 3400.0),
            TickerVolumeGain("MEMEUSDT", "B-MEME_USDT", quoteVolume = 40.0, priceChangePercent = -22.0, lastPrice = 0.01),
            TickerVolumeGain("SOLUSDT", "B-SOL_USDT", quoteVolume = 200.0, priceChangePercent = 3.0, lastPrice = 180.0),
            TickerVolumeGain("XRPUSDT", "B-XRP_USDT", quoteVolume = 150.0, priceChangePercent = -2.0, lastPrice = 2.0)
        )
        val cfg = ScannerConfig(
            scanTargetModes = listOf(ScanTargetMode.TOP_GAINERS, ScanTargetMode.TOP_LOSERS, ScanTargetMode.TOP_VOLUME),
            topGainersCount = 1,
            topLosersCount = 1,
            topSymbolsCount = 3,
            blockedSymbols = listOf("XRP")
        )
        val stats = DmiScannerRepository.selectTickersWithStats(sample, cfg)
        // Raw picks: G=[BTC], L=[MEME], V=[BTC, ETH, SOL] -> requestedSum=5, unique=4, overlap=1, blocked=1
        assertEquals(5, stats.requestedSum)
        assertEquals(4, stats.tickers.size)
        assertEquals(1, stats.overlapCount)
        assertEquals(1, stats.blockedSkippedCount)
    }

    @Test
    fun liveTelegramDedupeKey_distinguishesNewCandlesAndSignalCodes() {
        val sig1 = DmiSignalSetup(
            symbol = "SOLUSDT",
            currentPrice = 180.0,
            timeframe = "15M",
            dmiStatus = "BULL_CROSS",
            rsi = 0.0,
            sl = 175.0,
            signalCode = "+TC",
            candleTimeIst = "2026-12-20 10:15 IST"
        )
        val sig1SameCandle = sig1.copy(currentPrice = 181.0)
        val sig1NewCandle = sig1.copy(candleTimeIst = "2026-12-20 10:30 IST")
        val sig1KissSameCandle = sig1.copy(signalCode = "+KS")

        val k1 = ScheduledScannerManager.buildLiveSignalDedupeKey(sig1)
        assertEquals(k1, ScheduledScannerManager.buildLiveSignalDedupeKey(sig1SameCandle))
        assertTrue(k1 != ScheduledScannerManager.buildLiveSignalDedupeKey(sig1NewCandle))
        assertTrue(k1 != ScheduledScannerManager.buildLiveSignalDedupeKey(sig1KissSameCandle))
    }

    @Test
    fun signalSoundAlertHelper_vibratesOnlyInSilentOrVibrateMode() {
        assertTrue(com.example.data.scanner.SignalSoundAlertHelper.shouldVibrateInsteadOfBeep(android.media.AudioManager.RINGER_MODE_SILENT))
        assertTrue(com.example.data.scanner.SignalSoundAlertHelper.shouldVibrateInsteadOfBeep(android.media.AudioManager.RINGER_MODE_VIBRATE))
        assertFalse(com.example.data.scanner.SignalSoundAlertHelper.shouldVibrateInsteadOfBeep(android.media.AudioManager.RINGER_MODE_NORMAL))
    }

    @Test
    fun dmiScannerEngine_selectsExactClosedC0AndFormatsOpenCloseIstRange() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        fun istEpoch(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0, ms: Int = 0): Long {
            return Calendar.getInstance(ist).apply {
                set(year, month, day, hour, min, sec)
                set(Calendar.MILLISECOND, ms)
            }.timeInMillis
        }

        val c1045 = KlineCandle(
            openTime = istEpoch(2026, Calendar.DECEMBER, 20, 10, 45),
            open = 100.0, high = 101.0, low = 99.0, close = 100.5, volume = 10.0,
            closeTime = istEpoch(2026, Calendar.DECEMBER, 20, 10, 59, 59, 999)
        )
        val c1100 = KlineCandle(
            openTime = istEpoch(2026, Calendar.DECEMBER, 20, 11, 0),
            open = 100.5, high = 102.0, low = 100.0, close = 101.5, volume = 12.0,
            closeTime = istEpoch(2026, Calendar.DECEMBER, 20, 11, 14, 59, 999)
        )
        val c1115Forming = KlineCandle(
            openTime = istEpoch(2026, Calendar.DECEMBER, 20, 11, 15),
            open = 101.5, high = 102.5, low = 101.0, close = 102.0, volume = 4.0,
            closeTime = istEpoch(2026, Calendar.DECEMBER, 20, 11, 29, 59, 999)
        )
        val now1117 = istEpoch(2026, Calendar.DECEMBER, 20, 11, 17, 5)

        // When forming 11:15-11:30 candle is included -> drops forming, picks 11:00-11:15 as c0
        val withForming = DmiScannerEngine.selectClosedCandles(
            listOf(c1045, c1100, c1115Forming),
            dropFormingCandle = true,
            nowEpochMs = now1117
        )
        assertEquals(c1100.openTime, withForming.last().openTime)

        // When exchange returns ONLY closed candles -> MUST NOT double-drop to 10:45!
        val closedOnly = DmiScannerEngine.selectClosedCandles(
            listOf(c1045, c1100),
            dropFormingCandle = true,
            nowEpochMs = now1117
        )
        assertEquals(c1100.openTime, closedOnly.last().openTime)

        // Label explicitly shows both open and close time in IST
        assertEquals(
            "20 Dec, 11:00–11:15 AM IST",
            DmiScannerEngine.formatCandleTimeIst(c1100.openTime, c1100.closeTime)
        )
        assertEquals(
            "20 Dec, 01:30–01:45 AM IST",
            DmiScannerEngine.formatCandleTimeIst(
                istEpoch(2026, Calendar.DECEMBER, 20, 1, 30),
                istEpoch(2026, Calendar.DECEMBER, 20, 1, 44, 59, 999)
            )
        )
        assertEquals(
            "19 Dec 05:30 AM – 20 Dec 05:30 AM IST",
            DmiScannerEngine.formatCandleTimeIst(
                istEpoch(2026, Calendar.DECEMBER, 19, 5, 30),
                istEpoch(2026, Calendar.DECEMBER, 20, 5, 29, 59, 999)
            )
        )
    }

    @Test
    fun btcAutoOrder_dynamicWalletSizingAndRoeSlCalculations() {
        // 90% of ₹10,000 = ₹9,000 margin -> /90 INR/USDT = $100 -> ×25x = $2,500 notional -> /90,000 = 0.02777... -> floored to 0.027 BTC
        val qty = ApiClient.calculateDynamicBtcQuantity(
            inrBalance = 10_000.0,
            conversionRate = 90.0,
            refPriceUsdt = 90_000.0,
            leverage = 25,
            allocationPct = 90.0,
            minStep = 0.001
        )
        assertEquals(0.027, qty, 0.00001)

        // Insufficient balance below 0.001 BTC minimum step returns 0.0
        val tooLow = ApiClient.calculateDynamicBtcQuantity(
            inrBalance = 100.0,
            conversionRate = 90.0,
            refPriceUsdt = 90_000.0,
            leverage = 25,
            allocationPct = 90.0,
            minStep = 0.001
        )
        assertEquals(0.0, tooLow, 0.00001)

        // 10% SL (ROE) at 25x leverage = 0.4% adverse price move
        val longSl = ApiClient.calculateInvestmentRoeSlPrice(
            isBullish = true,
            entryPrice = 90_000.0,
            leverage = 25,
            slRoePercent = 10.0
        )
        val shortSl = ApiClient.calculateInvestmentRoeSlPrice(
            isBullish = false,
            entryPrice = 90_000.0,
            leverage = 25,
            slRoePercent = 10.0
        )
        assertEquals(89_640.0, longSl!!, 0.01)
        assertEquals(90_360.0, shortSl!!, 0.01)
    }

    @Test
    fun btcBlackoutWindows_pauseSlotsAndRoundTripJson() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        fun istEpoch(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long {
            return Calendar.getInstance(ist).apply {
                set(year, month, day, hour, min, sec)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        val overnightSlot = BlackoutWindow(
            id = "bw_test",
            fromHourIst = 23,
            fromMinuteIst = 0,
            toHourIst = 6,
            toMinuteIst = 0,
            isEnabled = true
        )
        val cfg = BtcScanConfig(
            autoOrderEnabled = true,
            autoOrderWalletPct = 90.0,
            autoOrderLeverage = 25,
            autoOrderSlPct = 10.0,
            autoOrderUseMarket = false,
            blackoutWindows = listOf(overnightSlot)
        )

        // Verify defaults match requested 90% wallet / 25x leverage / 10% ROE SL / auto-order OFF
        val defaultCfg = BtcScanConfig()
        assertFalse(defaultCfg.autoOrderEnabled)
        assertEquals(90.0, defaultCfg.autoOrderWalletPct, 0.001)
        assertEquals(25, defaultCfg.autoOrderLeverage)
        assertEquals(10.0, defaultCfg.autoOrderSlPct, 0.001)
        assertFalse(defaultCfg.autoOrderUseMarket)

        // Inside blackout (01:46 AM IST): isInBlackout == true, slot due == false
        val inside0146 = istEpoch(2026, Calendar.DECEMBER, 21, 1, 46, 5)
        assertTrue(BtcScannerManager.isInBlackout(inside0146, cfg))
        assertFalse(BtcScannerManager.is4hSlotDue(inside0146, lastSlotEpochMs = 0L, blackoutWindows = cfg.blackoutWindows))
        assertFalse(BtcScannerManager.is15mSlotDue(istEpoch(2026, Calendar.DECEMBER, 21, 2, 17, 5), lastSlotEpochMs = 0L, blackoutWindows = cfg.blackoutWindows))

        // Outside blackout (09:46 AM IST): runs normally
        val outside0946 = istEpoch(2026, Calendar.DECEMBER, 21, 9, 46, 5)
        assertFalse(BtcScannerManager.isInBlackout(outside0946, cfg))
        assertTrue(BtcScannerManager.is4hSlotDue(outside0946, lastSlotEpochMs = 0L, blackoutWindows = cfg.blackoutWindows))

        // Next 4H trigger from 11:00 PM skips 01:46 AM & 05:46 AM and lands on 09:46 AM
        assertEquals(
            istEpoch(2026, Calendar.DECEMBER, 21, 9, 46),
            BtcScannerManager.computeNext4hTriggerEpoch(
                istEpoch(2026, Calendar.DECEMBER, 20, 23, 0),
                blackoutWindows = cfg.blackoutWindows
            )
        )
    }

    @Test
    fun dynamicLeverageTiers_keep25xOnSolBtcAndJelly() {
        // Matches live CoinDCX instrument JSON where max_leverage_long is 5x (SOL) / 20x (BTC)
        // while dynamic_position_leverage_details allows 100x / 150x for small orders.
        val solRules = ApiClient.Companion.InstrumentRules(
            quantityIncrement = 0.01,
            priceIncrement = 0.01,
            minQuantity = 0.01,
            minNotional = 6.0,
            maxLeverage = 100,
            dynamicLeverageTiers = mapOf(5 to 100_000.0, 25 to 25_000.0, 100 to 5_000.0)
        )
        val effSolLev = minOf(25, solRules.effectiveMaxLeverage(targetNotionalUsdt = 23.58))
        assertEquals(25, effSolLev)

        // ₹100 × 25x / 106.0 = $23.5849 -> / $150 = 0.1572 -> floored to 0.01 step = 0.15 SOL ($22.50 >> $6 min_notional)
        val solQty = ApiClient.computeInrOrderQuantity(
            marginInr = 100.0,
            leverage = effSolLev,
            usdtInrRate = 106.0,
            refPriceUsdt = 150.0,
            rules = solRules
        )
        assertEquals(0.15, solQty, 0.0001)

        // BTC auto-order: ₹1,000 × 90% = ₹900 -> / 106.0 = $8.4906 -> × 25x = $212.26 -> / $88,000 = 0.00241 -> 0.002 BTC
        val btcQty = ApiClient.calculateDynamicBtcQuantity(
            inrBalance = 1_000.0,
            conversionRate = 106.0,
            refPriceUsdt = 88_000.0,
            leverage = 25,
            allocationPct = 90.0,
            minStep = 0.001,
            minQuantity = 0.001
        )
        assertEquals(0.002, btcQty, 0.00001)
    }

    @Test
    fun chunkedHttpBodyDecoder_parsesWalletJsonCleanly() {
        val chunk1 = "[{\"currency_short_name\":\"INR\","
        val chunk2 = "\"balance\":\"1250.50\"}]"
        val encoded = (
            chunk1.length.toString(16) + "\r\n" + chunk1 + "\r\n" +
                chunk2.length.toString(16) + "\r\n" + chunk2 + "\r\n" +
                "0\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        val decoded = String(ApiClient.decodeChunkedHttpBody(encoded), Charsets.UTF_8)
        assertEquals(chunk1 + chunk2, decoded)
    }

    @Test
    fun trailingSlEngine_blocksWrongSideTriggerForShort() {
        // SHORT position entered at 0.06000 with livePrice jumped to 0.06500 (> base SL ~0.06012):
        // CoinDCX rejects stop_market SHORT SL <= livePrice with HTTP 400 "Trigger price should be greater than the current price".
        val shortPos = com.example.data.model.CoinDcxPosition(
            id = "pos-1",
            positionId = "pos-1",
            pair = "B-JELLYJELLY_USDT",
            side = "short",
            activePos = "-100",
            avgPrice = "0.06000",
            markPrice = "0.06500",
            leverage = "25",
            stopLossTrigger = null
        )
        val plan = com.example.data.engine.TrailingSlEngine.evaluateTrailingPlan(
            position = shortPos,
            livePrice = 0.06500
        )
        assertFalse(plan.isSlChangeRecommended)
    }

    @Test
    fun quickOrderMargin_usesFullWalletWhenUnder100Rupees() {
        // Wallet >= ₹100 -> sticks to ₹100
        assertEquals(100.0, ApiClient.resolveQuickOrderMarginInr(100.0, 500.0), 0.0001)
        assertEquals(100.0, ApiClient.resolveQuickOrderMarginInr(100.0, 100.0), 0.0001)
        // Wallet < ₹100 -> uses 100% of wallet amount
        assertEquals(62.45, ApiClient.resolveQuickOrderMarginInr(100.0, 62.45), 0.0001)
        assertEquals(30.0, ApiClient.resolveQuickOrderMarginInr(100.0, 30.0), 0.0001)
        // Zero wallet -> 0.0; unavailable wallet response -> fallback to target ₹100
        assertEquals(0.0, ApiClient.resolveQuickOrderMarginInr(100.0, 0.0), 0.0001)
        assertEquals(100.0, ApiClient.resolveQuickOrderMarginInr(100.0, null), 0.0001)
    }

    @Test
    fun zecEmaEngine_evaluatesLongShortWrongSideAndOrderTransitions() {
        val baseTime = 1_760_000_000_000L
        fun makeCandles(closes: List<Double>, spread: Double = 0.5): List<KlineCandle> {
            return closes.mapIndexed { idx, c ->
                KlineCandle(
                    openTime = baseTime + idx * 60_000L,
                    open = c,
                    high = c + spread,
                    low = c - spread,
                    close = c,
                    volume = 100.0,
                    closeTime = baseTime + (idx + 1) * 60_000L - 1L
                )
            }
        }

        val cfg = ZecStrategyConfig(
            slPercent = 1.0,
            tpPercent = 0.5,
            useEmaSlopeFilter = true,
            useAdxFilter = true,
            minAdx = 20.0,
            useOppositeDiFilter = true,
            maxOppositeDi = 30.0,
            maxDistancePct = 0.0
        )
        assertTrue(ZecStrategyConfig().useAdxFilter)
        assertEquals(20.0, ZecStrategyConfig().minAdx, 0.0001)

        // Strict uptrend with pullback still above EMA100 -> LONG limit ready at EMA100
        val upCloses = (0 until 260).map { 700.0 + it * 0.5 }
        val upEval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(upCloses, spread = 0.3),
            config = cfg,
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertTrue("Expected LONG signal, got: ${upEval.reason}", upEval.hasSignal)
        assertTrue(upEval.isBullish)
        assertEquals("LONG", upEval.direction)
        assertTrue(upEval.closePrice > upEval.entryPrice)
        assertEquals(ApiClient.roundNearestToStep(upEval.entryPrice * 1.005, 0.01), upEval.tpPrice, 0.01)
        assertEquals(ApiClient.roundNearestToStep(upEval.entryPrice * 0.99, 0.01), upEval.slPrice, 0.01)

        // ADX below threshold blocks signal and triggers CancelStale for any resting order
        val highAdxEval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(upCloses, spread = 0.3),
            config = cfg.copy(minAdx = upEval.adx + 5.0),
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertFalse(highAdxEval.hasSignal)
        assertTrue(highAdxEval.reason.contains("ADX", ignoreCase = true))
        val cancelOnLowAdx = ZecEmaEngine.decideOrderAction(
            highAdxEval,
            hasOpenPosition = false,
            existingOrders = listOf(ZecExistingOrderRef("o_adx", "buy", highAdxEval.entryPrice, "open"))
        )
        assertTrue(cancelOnLowAdx is ZecOrderAction.CancelStale)
        assertEquals(listOf("o_adx"), (cancelOnLowAdx as ZecOrderAction.CancelStale).cancelOrderIds)

        // Configurable targetEmaPeriod = 50 uses EMA50 as entry, slope, and TP/SL anchor
        val ema50Eval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(upCloses, spread = 0.3),
            config = cfg.copy(targetEmaPeriod = 50),
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertTrue("Expected LONG EMA50 signal, got: ${ema50Eval.reason}", ema50Eval.hasSignal)
        assertEquals(50, ema50Eval.targetEmaPeriod)
        assertEquals(ApiClient.roundNearestToStep(ema50Eval.ema50, 0.01), ema50Eval.entryPrice, 0.01)
        assertTrue(ema50Eval.entryPrice > upEval.entryPrice)
        assertTrue(ema50Eval.reason.contains("EMA50"))

        // Strict downtrend with price below EMA100 -> SHORT limit ready at EMA100
        val downCloses = (0 until 260).map { 900.0 - it * 0.5 }
        val downEval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(downCloses, spread = 0.3),
            config = cfg,
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertTrue("Expected SHORT signal, got: ${downEval.reason}", downEval.hasSignal)
        assertFalse(downEval.isBullish)
        assertEquals("SHORT", downEval.direction)
        assertTrue(downEval.closePrice < downEval.entryPrice)
        assertEquals(ApiClient.roundNearestToStep(downEval.entryPrice * 0.995, 0.01), downEval.tpPrice, 0.01)
        assertEquals(ApiClient.roundNearestToStep(downEval.entryPrice * 1.01, 0.01), downEval.slPrice, 0.01)

        // Opposite DI filter blocks SHORT when a sharp green spike pushes +DI > 30
        val spikedDownCloses = downCloses.dropLast(3) + listOf(downCloses.last() + 8.0, downCloses.last() + 14.0, downCloses.last() + 16.0)
        val blockedEval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(spikedDownCloses, spread = 0.3),
            config = cfg,
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertFalse(blockedEval.hasSignal)

        // Max distance filter blocks entry when price is too far from EMA100
        val tightDistEval = ZecEmaEngine.evaluateLatestClosedCandle(
            candles = makeCandles(downCloses, spread = 0.3),
            config = cfg.copy(maxDistancePct = 0.1),
            priceIncrement = 0.01,
            dropFormingCandle = false
        )
        assertFalse(tightDistEval.hasSignal)
        assertTrue(tightDistEval.reason.contains("gap", ignoreCase = true))

        // Order decision transitions
        val shortEval = ZecEmaEvaluation(hasSignal = true, isBullish = false, direction = "SHORT", entryPrice = 780.50)
        assertTrue(ZecEmaEngine.decideOrderAction(shortEval, hasOpenPosition = true, existingOrders = emptyList()) is ZecOrderAction.Skip)
        assertTrue(ZecEmaEngine.decideOrderAction(shortEval, hasOpenPosition = false, existingOrders = emptyList()) is ZecOrderAction.PlaceNew)
        assertTrue(
            ZecEmaEngine.decideOrderAction(
                shortEval,
                hasOpenPosition = false,
                existingOrders = listOf(ZecExistingOrderRef("o1", "sell", 780.50, "open"))
            ) is ZecOrderAction.KeepExisting
        )
        val replace = ZecEmaEngine.decideOrderAction(
            shortEval,
            hasOpenPosition = false,
            existingOrders = listOf(ZecExistingOrderRef("o1", "sell", 780.20, "open"))
        )
        assertTrue(replace is ZecOrderAction.ReplaceExisting)
        assertEquals(listOf("o1"), (replace as ZecOrderAction.ReplaceExisting).cancelOrderIds)

        val cancel = ZecEmaEngine.decideOrderAction(
            ZecEmaEvaluation(hasSignal = false, reason = "Mixed stack"),
            hasOpenPosition = false,
            existingOrders = listOf(ZecExistingOrderRef("o2", "sell", 780.20, "open"))
        )
        assertTrue(cancel is ZecOrderAction.CancelStale)
        assertEquals(listOf("o2"), (cancel as ZecOrderAction.CancelStale).cancelOrderIds)
    }

    @Test
    fun apiClient_includeTakeProfitFlagSendsTpOnlyForZec() {
        val noTpSpec = ApiClient.buildFuturesOrderSpec(
            pair = "BTCUSDT",
            side = "buy",
            orderType = "limit_order",
            totalQuantity = 0.001,
            leverage = 25,
            marginCurrency = "INR",
            price = 90000.0,
            stopLossPrice = 89000.0,
            takeProfitPrice = 91000.0,
            timestamp = 1700000000000L
        )
        assertNull(noTpSpec.takeProfitPrice)

        val zecWithTpSpec = ApiClient.buildFuturesOrderSpec(
            pair = "B-ZEC_USDT",
            side = "sell",
            orderType = "limit_order",
            totalQuantity = 0.03,
            leverage = 25,
            marginCurrency = "INR",
            price = 780.0,
            stopLossPrice = 787.8,
            takeProfitPrice = 776.1,
            timestamp = 1700000000000L,
            includeTakeProfit = true
        )
        assertEquals(776.1, zecWithTpSpec.takeProfitPrice ?: 0.0, 0.0001)
        assertEquals(787.8, zecWithTpSpec.stopLossPrice ?: 0.0, 0.0001)
    }

    @Test
    fun apiClient_autoTransferThresholdAndInsufficientFundsRetrySizing() {
        // Auto-transfer: base ₹100 -> sends ₹100 only when wallet >= ₹200
        assertEquals(0.0, ApiClient.resolveAutoTransferAmountInr(availableWalletInr = 199.99, baseAmountInr = 100.0), 0.0001)
        assertEquals(100.0, ApiClient.resolveAutoTransferAmountInr(availableWalletInr = 200.0, baseAmountInr = 100.0), 0.0001)
        assertEquals(100.0, ApiClient.resolveAutoTransferAmountInr(availableWalletInr = 350.5, baseAmountInr = 100.0), 0.0001)
        assertEquals(125.56, ApiClient.resolveAutoTransferAmountInr(availableWalletInr = 260.0, baseAmountInr = 125.555), 0.0001)
        assertEquals(0.0, ApiClient.resolveAutoTransferAmountInr(availableWalletInr = 200.0, baseAmountInr = 0.0), 0.0001)

        // Insufficient funds detection
        assertTrue(ApiClient.isInsufficientFundsError("""Order rejected: {"code":400,"message":"Insufficient funds","status":"error"}"""))
        assertFalse(ApiClient.isInsufficientFundsError("Order rejected: timeout"))

        // Reduced retry quantity: 0.027 ZEC with step 0.001 strictly reduces
        val r1 = ApiClient.computeReducedRetryQuantity(
            currentQty = 0.027,
            reductionPct = 2.0,
            stepSize = 0.001,
            minQuantity = 0.001,
            minNotional = 6.0,
            refPriceUsdt = 792.0
        )
        assertEquals(0.026, r1, 0.00001)

        val r2 = ApiClient.computeReducedRetryQuantity(
            currentQty = 0.026,
            reductionPct = 4.0,
            stepSize = 0.001,
            minQuantity = 0.001,
            minNotional = 6.0,
            refPriceUsdt = 792.0
        )
        assertEquals(0.024, r2, 0.00001)

        // Stops cleanly (returns 0.0) when reduction drops below minNotional ($6)
        val tooSmall = ApiClient.computeReducedRetryQuantity(
            currentQty = 0.008, // $6.34
            reductionPct = 10.0, // -> 0.007 ($5.54 < $6.0)
            stepSize = 0.001,
            minQuantity = 0.001,
            minNotional = 6.0,
            refPriceUsdt = 792.0
        )
        assertEquals(0.0, tooSmall, 0.00001)
    }
}
