package com.example.data.scanner

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BtcScanConfig(
    val auto15mEnabled: Boolean = true,
    val auto1dEnabled: Boolean = true,
    val auto4hEnabled: Boolean = true,
    val soundAlertEnabled: Boolean = true,
    val telegramEnabled: Boolean = true,
    val tpPercent: Double = 1.0,
    // Configurable v2bkp_cc8be9d0.py rule parameters
    val diLen: Int = DmiScannerEngine.V2_DI_LEN,
    val adxLen: Int = DmiScannerEngine.V2_ADX_LEN,
    val adxKissMin: Double = DmiScannerEngine.V2_ADX_MIN,
    val adxCrossMin: Double = DmiScannerEngine.V2_ADX_CROSS_MIN,
    val atrMin: Double = DmiScannerEngine.V2_ATR_MIN,
    val atrDiffMin: Double = DmiScannerEngine.V2_ATR_DIFF_MIN,
    val diApprox: Double = DmiScannerEngine.V2_DI_APPROX,
    val diApproxTol: Double = DmiScannerEngine.V2_DI_APPROX_TOL,
    val kissMinSpread: Double = DmiScannerEngine.V2_KISS_MIN_SPREAD,
    val kissMaxSpread: Double = DmiScannerEngine.V2_KISS_MAX_SPREAD,
    val useCrossoverAnchorFilter: Boolean = false,
    // BTC auto-order controls (reuses CoinDCX credentials saved in SL panel; no TP sent)
    val autoOrderEnabled: Boolean = false,
    val autoOrderWalletPct: Double = 90.0,
    val autoOrderLeverage: Int = 25,
    val autoOrderSlPct: Double = 10.0,
    val autoOrderUseMarket: Boolean = false,
    // BTC no-scan blackout windows (IST)
    val blackoutWindows: List<BlackoutWindow> = emptyList()
) {
    fun toJson(): String = JSONObject().apply {
        put("auto15mEnabled", auto15mEnabled)
        put("auto1dEnabled", auto1dEnabled)
        put("auto4hEnabled", auto4hEnabled)
        put("soundAlertEnabled", soundAlertEnabled)
        put("telegramEnabled", telegramEnabled)
        put("tpPercent", tpPercent)
        put("diLen", diLen)
        put("adxLen", adxLen)
        put("adxKissMin", adxKissMin)
        put("adxCrossMin", adxCrossMin)
        put("atrMin", atrMin)
        put("atrDiffMin", atrDiffMin)
        put("diApprox", diApprox)
        put("diApproxTol", diApproxTol)
        put("kissMinSpread", kissMinSpread)
        put("kissMaxSpread", kissMaxSpread)
        put("useCrossoverAnchorFilter", useCrossoverAnchorFilter)
        put("autoOrderEnabled", autoOrderEnabled)
        put("autoOrderWalletPct", autoOrderWalletPct)
        put("autoOrderLeverage", autoOrderLeverage)
        put("autoOrderSlPct", autoOrderSlPct)
        put("autoOrderUseMarket", autoOrderUseMarket)
        val bwArr = JSONArray()
        blackoutWindows.forEach { w ->
            bwArr.put(JSONObject().apply {
                put("id", w.id)
                put("fromHourIst", w.fromHourIst.coerceIn(0, 23))
                put("fromMinuteIst", w.fromMinuteIst.coerceIn(0, 59))
                put("toHourIst", w.toHourIst.coerceIn(0, 23))
                put("toMinuteIst", w.toMinuteIst.coerceIn(0, 59))
                put("isEnabled", w.isEnabled)
            })
        }
        put("blackoutWindows", bwArr)
    }.toString()

    companion object {
        fun fromJson(raw: String): BtcScanConfig {
            if (raw.isBlank()) return BtcScanConfig()
            return try {
                val obj = JSONObject(raw)
                val bwArr = obj.optJSONArray("blackoutWindows")
                val parsedBlackouts = if (bwArr != null) {
                    buildList {
                        for (i in 0 until bwArr.length()) {
                            val o = bwArr.optJSONObject(i) ?: continue
                            add(
                                BlackoutWindow(
                                    id = o.optString("id").ifBlank { "btc_bw_$i" },
                                    fromHourIst = o.optInt("fromHourIst", 23).coerceIn(0, 23),
                                    fromMinuteIst = o.optInt("fromMinuteIst", 0).coerceIn(0, 59),
                                    toHourIst = o.optInt("toHourIst", 6).coerceIn(0, 23),
                                    toMinuteIst = o.optInt("toMinuteIst", 0).coerceIn(0, 59),
                                    isEnabled = o.optBoolean("isEnabled", true)
                                )
                            )
                        }
                    }
                } else {
                    emptyList()
                }
                BtcScanConfig(
                    auto15mEnabled = obj.optBoolean("auto15mEnabled", true),
                    auto1dEnabled = obj.optBoolean("auto1dEnabled", true),
                    auto4hEnabled = obj.optBoolean("auto4hEnabled", true),
                    soundAlertEnabled = obj.optBoolean("soundAlertEnabled", true),
                    telegramEnabled = obj.optBoolean("telegramEnabled", true),
                    tpPercent = obj.optDouble("tpPercent", 1.0).coerceIn(0.05, 100.0),
                    diLen = obj.optInt("diLen", DmiScannerEngine.V2_DI_LEN).coerceIn(2, 100),
                    adxLen = obj.optInt("adxLen", DmiScannerEngine.V2_ADX_LEN).coerceIn(2, 100),
                    adxKissMin = obj.optDouble("adxKissMin", DmiScannerEngine.V2_ADX_MIN).coerceIn(0.0, 100.0),
                    adxCrossMin = obj.optDouble("adxCrossMin", DmiScannerEngine.V2_ADX_CROSS_MIN).coerceIn(0.0, 100.0),
                    atrMin = obj.optDouble("atrMin", DmiScannerEngine.V2_ATR_MIN).coerceAtLeast(0.0),
                    atrDiffMin = obj.optDouble("atrDiffMin", DmiScannerEngine.V2_ATR_DIFF_MIN).coerceAtLeast(0.0),
                    diApprox = obj.optDouble("diApprox", DmiScannerEngine.V2_DI_APPROX).coerceIn(0.0, 100.0),
                    diApproxTol = obj.optDouble("diApproxTol", DmiScannerEngine.V2_DI_APPROX_TOL).coerceIn(0.0, 100.0),
                    kissMinSpread = obj.optDouble("kissMinSpread", DmiScannerEngine.V2_KISS_MIN_SPREAD).coerceAtLeast(0.0),
                    kissMaxSpread = obj.optDouble("kissMaxSpread", DmiScannerEngine.V2_KISS_MAX_SPREAD).coerceAtLeast(0.1),
                    useCrossoverAnchorFilter = obj.optBoolean("useCrossoverAnchorFilter", false),
                    autoOrderEnabled = obj.optBoolean("autoOrderEnabled", false),
                    autoOrderWalletPct = obj.optDouble("autoOrderWalletPct", 90.0).coerceIn(1.0, 100.0),
                    autoOrderLeverage = obj.optInt("autoOrderLeverage", 25).coerceIn(1, 100),
                    autoOrderSlPct = obj.optDouble("autoOrderSlPct", 10.0).coerceIn(0.5, 95.0),
                    autoOrderUseMarket = obj.optBoolean("autoOrderUseMarket", false),
                    blackoutWindows = parsedBlackouts
                )
            } catch (_: Exception) {
                BtcScanConfig()
            }
        }
    }
}

data class BtcTimeframeSnapshot(
    val timeframe: String, // "15m", "4h", or "1d"
    val hasSignal: Boolean,
    val signalCode: String = "",
    val signalNames: String = "NONE",
    val isBullish: Boolean = true,
    val closePrice: Double = 0.0,
    val entryPrice: Double = 0.0,
    val anchorLabel: String = "",
    val anchorDiffPct: Double = 0.0,
    val swingSl: Double = 0.0,
    val tpPrice: Double = 0.0,
    val adx: Double = 0.0,
    val plusDi: Double = 0.0,
    val minusDi: Double = 0.0,
    val atr: Double = 0.0,
    val atrDiff: Double = 0.0,
    val atrPct: Double = 0.0,
    val ema20: Double = 0.0,
    val ema50: Double = 0.0,
    val ema100: Double = 0.0,
    val vwap1w: Double = 0.0,
    val candleTimeIst: String = "",
    val scannedAtIst: String = ""
) {
    val displayTf: String
        get() = timeframe.uppercase()

    val directionLabel: String
        get() = if (isBullish) "LONG" else "SHORT"

    fun toSignalSetup(): DmiSignalSetup = DmiSignalSetup(
        symbol = "BTCUSDT",
        coinDcxPair = "B-BTC_USDT",
        currentPrice = closePrice,
        timeframe = displayTf,
        dmiStatus = if (hasSignal) signalNames else "NONE",
        rsi = 0.0,
        sl = swingSl,
        entryEma = entryPrice,
        tpPrice = tpPrice,
        calculatedSlPrice = swingSl,
        adx = adx,
        plusDi = plusDi,
        minusDi = minusDi,
        matchedTimeframes = listOf(displayTf),
        isConfluence = false,
        sourceLabel = "BTC $displayTf",
        signalCode = signalCode,
        anchorLabel = anchorLabel,
        anchorDiffPct = anchorDiffPct,
        atr = atr,
        atrDiff = atrDiff,
        atrPct = atrPct,
        swingSl = swingSl,
        ema20 = ema20,
        ema50 = ema50,
        ema100 = ema100,
        vwap1w = vwap1w,
        candleTimeIst = candleTimeIst,
        isV2Signal = true
    )

    fun toJson(): String = JSONObject().apply {
        put("timeframe", timeframe)
        put("hasSignal", hasSignal)
        put("signalCode", signalCode)
        put("signalNames", signalNames)
        put("isBullish", isBullish)
        put("closePrice", closePrice)
        put("entryPrice", entryPrice)
        put("anchorLabel", anchorLabel)
        put("anchorDiffPct", anchorDiffPct)
        put("swingSl", swingSl)
        put("tpPrice", tpPrice)
        put("adx", adx)
        put("plusDi", plusDi)
        put("minusDi", minusDi)
        put("atr", atr)
        put("atrDiff", atrDiff)
        put("atrPct", atrPct)
        put("ema20", ema20)
        put("ema50", ema50)
        put("ema100", ema100)
        put("vwap1w", vwap1w)
        put("candleTimeIst", candleTimeIst)
        put("scannedAtIst", scannedAtIst)
    }.toString()

    companion object {
        fun fromJson(raw: String): BtcTimeframeSnapshot? {
            if (raw.isBlank()) return null
            return try {
                val o = JSONObject(raw)
                BtcTimeframeSnapshot(
                    timeframe = o.optString("timeframe", "1d"),
                    hasSignal = o.optBoolean("hasSignal", false),
                    signalCode = o.optString("signalCode", ""),
                    signalNames = o.optString("signalNames", "NONE"),
                    isBullish = o.optBoolean("isBullish", true),
                    closePrice = o.optDouble("closePrice", 0.0),
                    entryPrice = o.optDouble("entryPrice", 0.0),
                    anchorLabel = o.optString("anchorLabel", ""),
                    anchorDiffPct = o.optDouble("anchorDiffPct", 0.0),
                    swingSl = o.optDouble("swingSl", 0.0),
                    tpPrice = o.optDouble("tpPrice", 0.0),
                    adx = o.optDouble("adx", 0.0),
                    plusDi = o.optDouble("plusDi", 0.0),
                    minusDi = o.optDouble("minusDi", 0.0),
                    atr = o.optDouble("atr", 0.0),
                    atrDiff = o.optDouble("atrDiff", 0.0),
                    atrPct = o.optDouble("atrPct", 0.0),
                    ema20 = o.optDouble("ema20", 0.0),
                    ema50 = o.optDouble("ema50", 0.0),
                    ema100 = o.optDouble("ema100", 0.0),
                    vwap1w = o.optDouble("vwap1w", 0.0),
                    candleTimeIst = o.optString("candleTimeIst", ""),
                    scannedAtIst = o.optString("scannedAtIst", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class BtcHistorySignal(
    val id: String = UUID.randomUUID().toString(),
    val timeframe: String,
    val signalCode: String,
    val signalNames: String,
    val isBullish: Boolean,
    val closePrice: Double,
    val entryPrice: Double,
    val anchorLabel: String,
    val swingSl: Double,
    val tpPrice: Double,
    val adx: Double,
    val plusDi: Double,
    val minusDi: Double,
    val atrPct: Double,
    val candleTimeIst: String,
    val detectedAtIst: String,
    val atr: Double = 0.0,
    val atrDiff: Double = 0.0
) {
    val dedupeKey: String
        get() = "${timeframe.lowercase()}_${candleTimeIst}_${signalCode}"

    fun toSignalSetup(): DmiSignalSetup = DmiSignalSetup(
        symbol = "BTCUSDT",
        coinDcxPair = "B-BTC_USDT",
        currentPrice = closePrice,
        timeframe = timeframe.uppercase(),
        dmiStatus = signalNames,
        rsi = 0.0,
        sl = swingSl,
        entryEma = entryPrice,
        tpPrice = tpPrice,
        calculatedSlPrice = swingSl,
        adx = adx,
        plusDi = plusDi,
        minusDi = minusDi,
        matchedTimeframes = listOf(timeframe.uppercase()),
        isConfluence = false,
        sourceLabel = "BTC ${timeframe.uppercase()}",
        signalCode = signalCode,
        anchorLabel = anchorLabel,
        atr = atr,
        atrDiff = atrDiff,
        atrPct = atrPct,
        swingSl = swingSl,
        candleTimeIst = candleTimeIst,
        isV2Signal = true
    )

    companion object {
        fun serializeList(list: List<BtcHistorySignal>): String {
            val arr = JSONArray()
            list.forEach { h ->
                arr.put(JSONObject().apply {
                    put("id", h.id)
                    put("timeframe", h.timeframe)
                    put("signalCode", h.signalCode)
                    put("signalNames", h.signalNames)
                    put("isBullish", h.isBullish)
                    put("closePrice", h.closePrice)
                    put("entryPrice", h.entryPrice)
                    put("anchorLabel", h.anchorLabel)
                    put("swingSl", h.swingSl)
                    put("tpPrice", h.tpPrice)
                    put("adx", h.adx)
                    put("plusDi", h.plusDi)
                    put("minusDi", h.minusDi)
                    put("atr", h.atr)
                    put("atrDiff", h.atrDiff)
                    put("atrPct", h.atrPct)
                    put("candleTimeIst", h.candleTimeIst)
                    put("detectedAtIst", h.detectedAtIst)
                })
            }
            return arr.toString()
        }

        fun parseList(raw: String): List<BtcHistorySignal> {
            if (raw.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            BtcHistorySignal(
                                id = o.optString("id", UUID.randomUUID().toString()),
                                timeframe = o.optString("timeframe", "1d"),
                                signalCode = o.optString("signalCode", ""),
                                signalNames = o.optString("signalNames", ""),
                                isBullish = o.optBoolean("isBullish", true),
                                closePrice = o.optDouble("closePrice", 0.0),
                                entryPrice = o.optDouble("entryPrice", 0.0),
                                anchorLabel = o.optString("anchorLabel", ""),
                                swingSl = o.optDouble("swingSl", 0.0),
                                tpPrice = o.optDouble("tpPrice", 0.0),
                                adx = o.optDouble("adx", 0.0),
                                plusDi = o.optDouble("plusDi", 0.0),
                                minusDi = o.optDouble("minusDi", 0.0),
                                atrPct = o.optDouble("atrPct", 0.0),
                                candleTimeIst = o.optString("candleTimeIst", ""),
                                detectedAtIst = o.optString("detectedAtIst", ""),
                                atr = o.optDouble("atr", 0.0),
                                atrDiff = o.optDouble("atrDiff", 0.0)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class BtcScannerStatus(
    val isScanning: Boolean = false,
    val statusMessage: String = "Ready",
    val next15mIst: String = "--",
    val next1dIst: String = "--",
    val next4hIst: String = "--",
    val latest15m: BtcTimeframeSnapshot? = null,
    val latest1d: BtcTimeframeSnapshot? = null,
    val latest4h: BtcTimeframeSnapshot? = null,
    val history: List<BtcHistorySignal> = emptyList()
)
