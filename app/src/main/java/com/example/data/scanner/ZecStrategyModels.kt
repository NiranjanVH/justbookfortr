package com.example.data.scanner

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ZecStrategyConfig(
    val autoOrderEnabled: Boolean = false,
    val monitorEnabled: Boolean = true,
    val targetEmaPeriod: Int = 100,
    val marginInr: Double = 100.0,
    val leverage: Int = 25,
    val slPercent: Double = 1.0,
    val tpPercent: Double = 0.5,
    val useEmaSlopeFilter: Boolean = true,
    val useAdxFilter: Boolean = true,
    val minAdx: Double = 20.0,
    val useOppositeDiFilter: Boolean = true,
    val maxOppositeDi: Double = 30.0,
    /**
     * 0.0 = place resting limit order whenever candle is on the limit side of EMA100.
     * > 0.0 = only place when |close - ema100| / ema100 * 100 <= maxDistancePct.
     */
    val maxDistancePct: Double = 0.0,
    val soundAlertEnabled: Boolean = true,
    val telegramEnabled: Boolean = false,
    val autoTransferEnabled: Boolean = false,
    val autoTransferBaseInr: Double = 100.0
) {
    fun toJson(): String = JSONObject().apply {
        put("autoOrderEnabled", autoOrderEnabled)
        put("monitorEnabled", monitorEnabled)
        put("targetEmaPeriod", targetEmaPeriod)
        put("marginInr", marginInr)
        put("leverage", leverage)
        put("slPercent", slPercent)
        put("tpPercent", tpPercent)
        put("useEmaSlopeFilter", useEmaSlopeFilter)
        put("useAdxFilter", useAdxFilter)
        put("minAdx", minAdx)
        put("useOppositeDiFilter", useOppositeDiFilter)
        put("maxOppositeDi", maxOppositeDi)
        put("maxDistancePct", maxDistancePct)
        put("soundAlertEnabled", soundAlertEnabled)
        put("telegramEnabled", telegramEnabled)
        put("autoTransferEnabled", autoTransferEnabled)
        put("autoTransferBaseInr", autoTransferBaseInr)
    }.toString()

    companion object {
        fun fromJson(raw: String?): ZecStrategyConfig {
            if (raw.isNullOrBlank()) return ZecStrategyConfig()
            return try {
                val obj = JSONObject(raw)
                ZecStrategyConfig(
                    autoOrderEnabled = obj.optBoolean("autoOrderEnabled", false),
                    monitorEnabled = obj.optBoolean("monitorEnabled", true),
                    targetEmaPeriod = obj.optInt("targetEmaPeriod", 100).coerceIn(2, 500),
                    marginInr = obj.optDouble("marginInr", 100.0).takeIf { it.isFinite() && it >= 10.0 } ?: 100.0,
                    leverage = obj.optInt("leverage", 25).coerceIn(1, 100),
                    slPercent = obj.optDouble("slPercent", 1.0).takeIf { it.isFinite() && it > 0.0 }?.coerceIn(0.05, 50.0) ?: 1.0,
                    tpPercent = obj.optDouble("tpPercent", 0.5).takeIf { it.isFinite() && it > 0.0 }?.coerceIn(0.05, 50.0) ?: 0.5,
                    useEmaSlopeFilter = obj.optBoolean("useEmaSlopeFilter", true),
                    useAdxFilter = obj.optBoolean("useAdxFilter", true),
                    minAdx = obj.optDouble("minAdx", 20.0).takeIf { it.isFinite() && it > 0.0 }?.coerceIn(1.0, 100.0) ?: 20.0,
                    useOppositeDiFilter = obj.optBoolean("useOppositeDiFilter", true),
                    maxOppositeDi = obj.optDouble("maxOppositeDi", 30.0).takeIf { it.isFinite() && it > 0.0 }?.coerceIn(1.0, 100.0) ?: 30.0,
                    maxDistancePct = obj.optDouble("maxDistancePct", 0.0).takeIf { it.isFinite() && it >= 0.0 }?.coerceIn(0.0, 20.0) ?: 0.0,
                    soundAlertEnabled = obj.optBoolean("soundAlertEnabled", true),
                    telegramEnabled = obj.optBoolean("telegramEnabled", false),
                    autoTransferEnabled = obj.optBoolean("autoTransferEnabled", false),
                    autoTransferBaseInr = obj.optDouble("autoTransferBaseInr", 100.0)
                        .takeIf { it.isFinite() && it >= 1.0 }
                        ?.coerceIn(1.0, 10_000_000.0) ?: 100.0
                )
            } catch (_: Exception) {
                ZecStrategyConfig()
            }
        }
    }
}

data class ZecEmaEvaluation(
    val hasSignal: Boolean = false,
    val isBullish: Boolean = false,
    val direction: String = "NONE",
    val reason: String = "Waiting for 1m candle",
    val closePrice: Double = 0.0,
    val ema20: Double = 0.0,
    val ema50: Double = 0.0,
    val ema100: Double = 0.0,
    val ema100Prev: Double = 0.0,
    val ema200: Double = 0.0,
    val targetEmaPeriod: Int = 100,
    val targetEma: Double = 0.0,
    val targetEmaPrev: Double = 0.0,
    val adx: Double = 0.0,
    val plusDi: Double = 0.0,
    val minusDi: Double = 0.0,
    val rsi1m: Double = 0.0,
    val distancePct: Double = 0.0,
    val entryPrice: Double = 0.0,
    val slPrice: Double = 0.0,
    val tpPrice: Double = 0.0,
    val candleOpenTime: Long = 0L,
    val candleTimeIst: String = "",
    val evaluatedAtIst: String = ""
) {
    fun toJson(): String = JSONObject().apply {
        put("hasSignal", hasSignal)
        put("isBullish", isBullish)
        put("direction", direction)
        put("reason", reason)
        put("closePrice", closePrice)
        put("ema20", ema20)
        put("ema50", ema50)
        put("ema100", ema100)
        put("ema100Prev", ema100Prev)
        put("ema200", ema200)
        put("targetEmaPeriod", targetEmaPeriod)
        put("targetEma", targetEma)
        put("targetEmaPrev", targetEmaPrev)
        put("adx", adx)
        put("plusDi", plusDi)
        put("minusDi", minusDi)
        put("rsi1m", rsi1m)
        put("distancePct", distancePct)
        put("entryPrice", entryPrice)
        put("slPrice", slPrice)
        put("tpPrice", tpPrice)
        put("candleOpenTime", candleOpenTime)
        put("candleTimeIst", candleTimeIst)
        put("evaluatedAtIst", evaluatedAtIst)
    }.toString()

    companion object {
        fun fromJson(raw: String?): ZecEmaEvaluation? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                ZecEmaEvaluation(
                    hasSignal = o.optBoolean("hasSignal", false),
                    isBullish = o.optBoolean("isBullish", false),
                    direction = o.optString("direction", "NONE"),
                    reason = o.optString("reason", ""),
                    closePrice = o.optDouble("closePrice", 0.0),
                    ema20 = o.optDouble("ema20", 0.0),
                    ema50 = o.optDouble("ema50", 0.0),
                    ema100 = o.optDouble("ema100", 0.0),
                    ema100Prev = o.optDouble("ema100Prev", 0.0),
                    ema200 = o.optDouble("ema200", 0.0),
                    targetEmaPeriod = o.optInt("targetEmaPeriod", 100).coerceIn(2, 500),
                    targetEma = o.optDouble("targetEma", o.optDouble("ema100", 0.0)),
                    targetEmaPrev = o.optDouble("targetEmaPrev", o.optDouble("ema100Prev", 0.0)),
                    adx = o.optDouble("adx", 0.0),
                    plusDi = o.optDouble("plusDi", 0.0),
                    minusDi = o.optDouble("minusDi", 0.0),
                    rsi1m = o.optDouble("rsi1m", 0.0),
                    distancePct = o.optDouble("distancePct", 0.0),
                    entryPrice = o.optDouble("entryPrice", 0.0),
                    slPrice = o.optDouble("slPrice", 0.0),
                    tpPrice = o.optDouble("tpPrice", 0.0),
                    candleOpenTime = o.optLong("candleOpenTime", 0L),
                    candleTimeIst = o.optString("candleTimeIst", ""),
                    evaluatedAtIst = o.optString("evaluatedAtIst", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class ZecActiveOrderInfo(
    val orderId: String = "",
    val side: String = "",
    val price: Double = 0.0,
    val quantity: Double = 0.0,
    val slPrice: Double = 0.0,
    val tpPrice: Double = 0.0,
    val updatedAtIst: String = ""
)

data class ZecLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampIst: String = "",
    val action: String = "",
    val message: String = "",
    val isSuccess: Boolean = true,
    val isError: Boolean = false
) {
    fun toJsonObj(): JSONObject = JSONObject().apply {
        put("id", id)
        put("timestampIst", timestampIst)
        put("action", action)
        put("message", message)
        put("isSuccess", isSuccess)
        put("isError", isError)
    }

    companion object {
        fun serializeList(items: List<ZecLogEntry>): String {
            val arr = JSONArray()
            items.take(40).forEach { arr.put(it.toJsonObj()) }
            return arr.toString()
        }

        fun parseList(raw: String?): List<ZecLogEntry> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            ZecLogEntry(
                                id = o.optString("id").ifBlank { "zec_$i" },
                                timestampIst = o.optString("timestampIst", ""),
                                action = o.optString("action", ""),
                                message = o.optString("message", ""),
                                isSuccess = o.optBoolean("isSuccess", true),
                                isError = o.optBoolean("isError", false)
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

data class ZecStrategyStatus(
    val isChecking: Boolean = false,
    val statusMessage: String = "Ready • Tap Check Now or enable 1m Monitor",
    val latestEval: ZecEmaEvaluation? = null,
    val activeOrder: ZecActiveOrderInfo? = null,
    val hasOpenPosition: Boolean = false,
    val openPositionSummary: String = "",
    val lastCandleOpenTime: Long = 0L,
    val logs: List<ZecLogEntry> = emptyList()
)
