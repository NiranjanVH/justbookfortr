package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class CoinDcxPosition(
    @Json(name = "id") val id: String? = null,
    @Json(name = "position_id") val positionId: String? = null,
    @Json(name = "pair") val pair: String? = null,
    @Json(name = "side") val side: String? = null,
    @Json(name = "position_type") val positionType: String? = null,
    @Json(name = "active_pos") val activePos: String? = null,
    @Json(name = "avg_price") val avgPrice: String? = null,
    @Json(name = "mark_price") val markPrice: String? = null,
    @Json(name = "leverage") val leverage: String? = null,
    @Json(name = "active_pnl") val activePnl: String? = null,
    @Json(name = "locked_user_margin") val lockedUserMargin: String? = null,
    @Json(name = "settlement_currency_avg_price") val settlementCurrencyAvgPrice: String? = null,
    @Json(name = "margin_currency_short_name") val marginCurrency: String? = null,
    @Json(name = "stop_loss_trigger") val stopLossTrigger: String? = null,
    @Json(name = "take_profit_trigger") val takeProfitTrigger: String? = null
) {
    val actualPositionId: String?
        get() = id?.takeIf { it.isNotBlank() } ?: positionId?.takeIf { it.isNotBlank() }

    val safeId: String
        get() = actualPositionId ?: (pair ?: "pos_${System.identityHashCode(this)}")

    val quantity: Double
        get() = activePos?.toDoubleOrNull() ?: 0.0

    val entryPrice: Double
        get() = avgPrice?.toDoubleOrNull() ?: 0.0

    val currentMarkPrice: Double
        get() = markPrice?.toDoubleOrNull() ?: 0.0

    val leverageValue: Double
        get() = leverage?.toDoubleOrNull() ?: 1.0

    val pnl: Double
        get() = activePnl?.toDoubleOrNull() ?: 0.0

    val marginInvested: Double
        get() {
            val margin = lockedUserMargin?.toDoubleOrNull() ?: 0.0
            val settlement = settlementCurrencyAvgPrice?.toDoubleOrNull() ?: 1.0
            return margin * settlement
        }

    val normalizedSymbol: String
        get() {
            val p = pair ?: return ""
            val cleaned = if (p.contains("-")) p.substringAfter("-") else p
            return cleaned.replace("_", "")
        }

    val positionSide: String
        get() {
            val raw = (positionType ?: side ?: "").uppercase()
            return when {
                raw.contains("LONG") || raw.contains("BUY") -> "LONG"
                raw.contains("SHORT") || raw.contains("SELL") -> "SHORT"
                quantity > 0 -> "LONG"
                quantity < 0 -> "SHORT"
                else -> "LONG"
            }
        }

    val positionKey: String
        get() = pair?.takeIf { it.isNotBlank() } ?: actualPositionId ?: safeId

    val currentSl: Double?
        get() = stopLossTrigger?.toDoubleOrNull()?.takeIf { it > 0 }

    val currentTp: Double?
        get() = takeProfitTrigger?.toDoubleOrNull()?.takeIf { it > 0 }
}

data class TrailingSlPlan(
    val position: CoinDcxPosition,
    val livePrice: Double,
    val currentRoi: Double,
    val currentSl: Double?,
    val proposedSl: Double,
    val updateReason: String,
    val isSlChangeRecommended: Boolean,
    val status: TrailingStatus = TrailingStatus.NORMAL,
    val atr: Double? = null,
    val adx: Double? = null,
    val isAutoSlEnabled: Boolean = true,
    val isExcludedFromTrailing: Boolean = false
)

enum class TrailingStatus {
    BASE_SL_PROTECTION, // -5% base protection
    ROI_ACTIVATED,      // >= 1% activation
    TIERED_LOCKED,      // Locked at 2%, 10%, 15%, 25%, or 80%
    ATR_VOLATILITY,     // ATR-based dynamic trailing
    EXCLUDED,           // Excluded via settings symbol list
    NORMAL
}

data class TrailingConfig(
    val baseSlRoi: Double = -5.0,
    val activationRoi: Double = 1.0,
    val feeProtectionRoi: Double = 2.0,
    val autoTrailingEnabled: Boolean = true,
    val autoExecuteSl: Boolean = false, // When true, sets SL automatically without user interaction
    val pollIntervalSeconds: Int = 10,
    val useAtr: Boolean = true,
    val excludedSymbols: List<String> = emptyList()
)

data class ActivityLog(
    val id: Long = System.currentTimeMillis(),
    val timestamp: String,
    val message: String,
    val isSuccess: Boolean = true,
    val isAlert: Boolean = false
)
