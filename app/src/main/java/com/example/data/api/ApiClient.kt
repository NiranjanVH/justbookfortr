package com.example.data.api

import android.util.Log
import com.example.data.model.CoinDcxPosition
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class ApiClient(
    private var apiKey: String,
    private var apiSecret: String,
    proxyUrl: String = DEFAULT_PROXY_URL
) {
    companion object {
        const val DEFAULT_PROXY_URL = "http://35.208.231.235:8000"
        const val DIRECT_COINDCX_BASE_URL = "https://api.coindcx.com"
        const val PROXY_USER_AGENT = "RichieRich-Python/1.0"
        const val PATH_POSITIONS = "/exchange/v1/derivatives/futures/positions"
        const val PATH_CREATE_TPSL = "/exchange/v1/derivatives/futures/positions/create_tpsl"
        const val PATH_ORDERS = "/exchange/v1/derivatives/futures/orders"
        const val PATH_CREATE_ORDER = "/exchange/v1/derivatives/futures/orders/create"
        const val PATH_CANCEL_ORDER = "/exchange/v1/derivatives/futures/orders/cancel"
        const val PATH_INSTRUMENT_DETAILS = "/exchange/v1/derivatives/futures/data/instrument"
        const val PATH_CONVERSIONS = "/api/v1/derivatives/futures/data/conversions"
        const val PATH_FUTURES_WALLETS = "/exchange/v1/derivatives/futures/wallets"
        const val PATH_FUTURES_WALLETS_TRANSFER = "/exchange/v1/derivatives/futures/wallets/transfer"
        const val PATH_USERS_BALANCES = "/exchange/v1/users/balances"
        const val FIXED_INR_MARGIN_RS = 100.0
        const val FIXED_INR_LEVERAGE = 25
        const val BTC_MIN_ORDER_QTY = 0.001

        /**
         * Calculates BTC quantity using a percentage of available INR futures wallet balance,
         * floored strictly to the exchange step size (default 0.001 BTC), matching reference logic.
         * Returns 0.0 when below step size or balance is insufficient.
         */
        internal fun calculateDynamicBtcQuantity(
            inrBalance: Double,
            conversionRate: Double,
            refPriceUsdt: Double,
            leverage: Int,
            allocationPct: Double,
            minStep: Double = BTC_MIN_ORDER_QTY,
            minQuantity: Double = minStep
        ): Double {
            if (!inrBalance.isFinite() || inrBalance <= 0.0) return 0.0
            if (!conversionRate.isFinite() || conversionRate <= 0.0) return 0.0
            if (!refPriceUsdt.isFinite() || refPriceUsdt <= 0.0) return 0.0
            if (leverage <= 0 || !allocationPct.isFinite() || allocationPct <= 0.0) return 0.0

            val clampedPct = allocationPct.coerceIn(0.1, 100.0)
            val allocatedInr = inrBalance * (clampedPct / 100.0)
            val marginUsdt = allocatedInr / conversionRate
            val positionValueUsdt = marginUsdt * leverage.toDouble()
            val rawQty = positionValueUsdt / refPriceUsdt

            val stepBd = BigDecimal.valueOf(if (minStep > 0.0) minStep else BTC_MIN_ORDER_QTY)
            val units = BigDecimal.valueOf(rawQty).divide(stepBd, 0, RoundingMode.FLOOR)
            val qtyBd = units.multiply(stepBd).stripTrailingZeros()
            val qty = qtyBd.toDouble()
            val requiredMinQty = if (minQuantity > 0.0) minQuantity else stepBd.toDouble()
            if (qty < requiredMinQty) return 0.0

            val requiredMarginInr = ((qty * refPriceUsdt) / leverage.toDouble()) * conversionRate
            if (requiredMarginInr > inrBalance + 1e-6) return 0.0
            return qty
        }

        /**
         * Returns the INR amount to transfer from Futures -> Spot when wallet balance reaches
         * at least 2× the user's configured base amount (e.g. base=100, wallet>=200 -> transfer 100).
         * Returns 0.0 otherwise.
         */
        internal fun resolveAutoTransferAmountInr(
            availableWalletInr: Double,
            baseAmountInr: Double
        ): Double {
            if (!availableWalletInr.isFinite() || !baseAmountInr.isFinite()) return 0.0
            if (availableWalletInr <= 0.0 || baseAmountInr <= 0.0) return 0.0
            if (availableWalletInr < baseAmountInr * 2.0) return 0.0
            return BigDecimal.valueOf(baseAmountInr).setScale(2, RoundingMode.HALF_UP).toDouble()
        }

        /**
         * Detects CoinDCX "Insufficient funds" rejections.
         */
        internal fun isInsufficientFundsError(message: String?): Boolean {
            return message?.contains("insufficient funds", ignoreCase = true) == true
        }

        /**
         * Computes a strictly smaller order quantity (floored to stepSize) for retrying
         * after an "Insufficient funds" rejection. Returns 0.0 if below min qty/notional.
         */
        internal fun computeReducedRetryQuantity(
            currentQty: Double,
            reductionPct: Double,
            stepSize: Double,
            minQuantity: Double,
            minNotional: Double,
            refPriceUsdt: Double
        ): Double {
            if (!currentQty.isFinite() || currentQty <= 0.0) return 0.0
            val safeStep = if (stepSize.isFinite() && stepSize > 0.0) stepSize else 0.001
            val stepBd = BigDecimal.valueOf(safeStep)
            val currentBd = BigDecimal.valueOf(currentQty)
            val rawTarget = currentQty * (1.0 - reductionPct.coerceIn(0.1, 50.0) / 100.0)
            var candidateBd = BigDecimal.valueOf(rawTarget)
                .divide(stepBd, 0, RoundingMode.FLOOR)
                .multiply(stepBd)
                .stripTrailingZeros()
            if (candidateBd.compareTo(currentBd) >= 0) {
                candidateBd = currentBd.subtract(stepBd).stripTrailingZeros()
            }
            val candidate = candidateBd.toDouble()
            if (!candidate.isFinite() || candidate <= 0.0) return 0.0
            if (minQuantity > 0.0 && candidate < minQuantity) return 0.0
            if (minNotional > 0.0 && refPriceUsdt > 0.0 && candidate * refPriceUsdt < minNotional) return 0.0
            return candidate
        }

        internal fun decodeChunkedHttpBody(bytes: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            var idx = 0
            while (idx < bytes.size) {
                var lineEnd = idx
                while (lineEnd + 1 < bytes.size && !(bytes[lineEnd] == '\r'.code.toByte() && bytes[lineEnd + 1] == '\n'.code.toByte())) {
                    lineEnd++
                }
                if (lineEnd + 1 >= bytes.size) break
                val sizeLine = String(bytes, idx, lineEnd - idx, Charsets.US_ASCII).substringBefore(';').trim()
                val chunkSize = sizeLine.toIntOrNull(16) ?: break
                idx = lineEnd + 2
                if (chunkSize == 0) break
                val copyLen = minOf(chunkSize, bytes.size - idx)
                if (copyLen <= 0) break
                out.write(bytes, idx, copyLen)
                idx += copyLen
                if (idx + 1 < bytes.size && bytes[idx] == '\r'.code.toByte() && bytes[idx + 1] == '\n'.code.toByte()) {
                    idx += 2
                }
            }
            return out.toByteArray()
        }

        /**
         * Calculates Stop Loss price equal to slRoePercent % of invested margin (ROE) at the given leverage.
         * Example: 10% SL at 25x leverage = 0.4% adverse price move from entry.
         */
        internal fun calculateInvestmentRoeSlPrice(
            isBullish: Boolean,
            entryPrice: Double,
            leverage: Int,
            slRoePercent: Double
        ): Double? {
            if (!entryPrice.isFinite() || entryPrice <= 0.0) return null
            if (leverage <= 0 || !slRoePercent.isFinite() || slRoePercent <= 0.0) return null

            val priceMoveFraction = (slRoePercent / 100.0) / leverage.toDouble()
            val rawSl = if (isBullish) {
                entryPrice * (1.0 - priceMoveFraction)
            } else {
                entryPrice * (1.0 + priceMoveFraction)
            }
            if (!rawSl.isFinite() || rawSl <= 0.0) return null
            return BigDecimal.valueOf(rawSl).setScale(2, RoundingMode.HALF_UP).toDouble()
        }

        internal fun normalizeBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) return DIRECT_COINDCX_BASE_URL
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }

        internal fun buildEndpointUrl(baseUrl: String, path: String): String {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val cleanPath = if (path.startsWith("/")) path else "/$path"
            return "$cleanBase$cleanPath"
        }

        internal fun generateHmacSha256Signature(secret: String, data: String): String {
            val secretKey = SecretKeySpec(secret.trim().toByteArray(Charsets.UTF_8), "HmacSHA256")
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(secretKey)
            val hash = mac.doFinal(data.toByteArray(Charsets.UTF_8))
            val hexString = StringBuilder(hash.size * 2)
            for (b in hash) {
                val hex = Integer.toHexString(0xff and b.toInt())
                if (hex.length == 1) hexString.append('0')
                hexString.append(hex)
            }
            return hexString.toString()
        }

        internal fun normalizeFuturesPair(symbolOrPair: String): String {
            val raw = symbolOrPair.trim().uppercase()
            if (raw.startsWith("B-") && raw.contains("_")) return raw
            val stripped = if (raw.contains("-")) raw.substringAfter("-") else raw
            val clean = stripped.replace("_", "")
            val base = when {
                clean.endsWith("USDT") -> clean.removeSuffix("USDT")
                clean.endsWith("INR") -> clean.removeSuffix("INR")
                else -> clean
            }
            return "B-${base}_USDT"
        }

        data class InstrumentRules(
            val quantityIncrement: Double = 0.0,
            val priceIncrement: Double = 0.0,
            val minQuantity: Double = 0.0,
            val minNotional: Double = 0.0,
            val maxLeverage: Int = 100,
            val dynamicLeverageTiers: Map<Int, Double> = emptyMap()
        ) {
            /**
             * Resolves the real maximum leverage allowed for a target notional size using CoinDCX's
             * dynamic_position_leverage_details (e.g. BTC allows 150x under 15000 even though
             * max_leverage_long reports 20.0, SOL allows 100x even though max_leverage_long is 5.0).
             */
            fun effectiveMaxLeverage(targetNotionalUsdt: Double): Int {
                if (dynamicLeverageTiers.isEmpty()) return maxLeverage.coerceIn(1, 100)
                val matching = dynamicLeverageTiers
                    .filter { (lev, maxNotional) -> lev > 0 && (maxNotional <= 0.0 || targetNotionalUsdt <= maxNotional) }
                    .keys
                    .maxOrNull()
                val highest = dynamicLeverageTiers.keys.maxOrNull() ?: maxLeverage
                return (matching ?: highest).coerceIn(1, 100)
            }
        }

        internal fun parseInstrumentRulesJson(raw: String): InstrumentRules? {
            return try {
                val root = JSONObject(raw)
                val inst = root.optJSONObject("instrument") ?: root
                val qtyInc = sequenceOf("quantity_increment", "step")
                    .map { inst.optDouble(it, 0.0) }
                    .firstOrNull { it.isFinite() && it > 0.0 } ?: 0.0
                val priceInc = inst.optDouble("price_increment", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                val minQty = sequenceOf("min_quantity", "min_trade_size")
                    .map { inst.optDouble(it, 0.0) }
                    .firstOrNull { it.isFinite() && it > 0.0 } ?: 0.0
                val minNotional = inst.optDouble("min_notional", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0

                val tiers = mutableMapOf<Int, Double>()
                val dynObj = inst.optJSONObject("dynamic_position_leverage_details")
                if (dynObj != null) {
                    val keys = dynObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val lev = key.toDoubleOrNull()?.toInt() ?: continue
                        val maxNotional = dynObj.optDouble(key, 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                        if (lev > 0) tiers[lev] = maxNotional
                    }
                }

                val dynMax = tiers.keys.maxOrNull() ?: 0
                val fallbackLev = listOf(
                    inst.optDouble("max_leverage_long", 0.0).takeIf { it.isFinite() && it > 0.0 }?.toInt() ?: 0,
                    inst.optDouble("max_leverage_short", 0.0).takeIf { it.isFinite() && it > 0.0 }?.toInt() ?: 0
                ).filter { it > 0 }.minOrNull() ?: 100

                val maxLev = if (dynMax > 0) dynMax.coerceIn(1, 100) else fallbackLev.coerceIn(1, 100)

                InstrumentRules(
                    quantityIncrement = qtyInc,
                    priceIncrement = priceInc,
                    minQuantity = minQty,
                    minNotional = minNotional,
                    maxLeverage = maxLev,
                    dynamicLeverageTiers = tiers
                )
            } catch (_: Exception) {
                null
            }
        }

        internal fun roundDownToStep(value: Double, step: Double): Double {
            if (!value.isFinite() || value <= 0.0) return 0.0
            if (!step.isFinite() || step <= 0.0) return value
            val bdVal = BigDecimal.valueOf(value)
            val bdStep = BigDecimal.valueOf(step).stripTrailingZeros()
            val steps = bdVal.divide(bdStep, 0, RoundingMode.FLOOR)
            return steps.multiply(bdStep).stripTrailingZeros().toDouble()
        }

        internal fun resolveQuickOrderMarginInr(
            targetMarginInr: Double,
            availableWalletInr: Double?
        ): Double {
            if (availableWalletInr == null || !availableWalletInr.isFinite()) return targetMarginInr
            if (availableWalletInr <= 0.0) return 0.0
            return if (availableWalletInr < targetMarginInr) availableWalletInr else targetMarginInr
        }

        internal fun roundNearestToStep(value: Double, step: Double): Double {
            if (!value.isFinite() || value <= 0.0) return 0.0
            if (!step.isFinite() || step <= 0.0) return value
            val bdVal = BigDecimal.valueOf(value)
            val bdStep = BigDecimal.valueOf(step).stripTrailingZeros()
            val steps = bdVal.divide(bdStep, 0, RoundingMode.HALF_UP)
            return steps.multiply(bdStep).stripTrailingZeros().toDouble()
        }

        internal fun computeInrOrderQuantity(
            marginInr: Double,
            leverage: Int,
            usdtInrRate: Double,
            refPriceUsdt: Double,
            rules: InstrumentRules? = null
        ): Double {
            if (marginInr <= 0.0 || leverage <= 0 || usdtInrRate <= 0.0 || refPriceUsdt <= 0.0) return 0.0
            val notionalInr = marginInr * leverage
            val notionalUsdt = notionalInr / usdtInrRate
            val rawQty = notionalUsdt / refPriceUsdt
            val step = rules?.quantityIncrement ?: 0.0
            val qty = if (step > 0.0) roundDownToStep(rawQty, step) else BigDecimal.valueOf(rawQty).setScale(6, RoundingMode.FLOOR).toDouble()
            val minQty = rules?.minQuantity ?: 0.0
            if (minQty > 0.0 && qty < minQty) return 0.0
            return qty
        }

        internal data class FuturesOrderSpec(
            val timestamp: Long,
            val side: String,
            val pair: String,
            val orderType: String,
            val totalQuantity: Double,
            val leverage: Int,
            val marginCurrency: String,
            val priceFormatted: String?,
            val timeInForce: String?,
            val stopLossPrice: Double?,
            val takeProfitPrice: Double?
        )

        internal fun buildFuturesOrderSpec(
            pair: String,
            side: String,
            orderType: String,
            totalQuantity: Double,
            leverage: Int,
            marginCurrency: String,
            price: Double? = null,
            stopLossPrice: Double? = null,
            takeProfitPrice: Double? = null,
            timestamp: Long = System.currentTimeMillis(),
            includeTakeProfit: Boolean = false
        ): FuturesOrderSpec {
            val cleanSide = if (side.equals("sell", ignoreCase = true) || side.equals("short", ignoreCase = true)) "sell" else "buy"
            val isLimit = orderType.equals("limit_order", ignoreCase = true) || orderType.equals("limit", ignoreCase = true)
            val cleanOrderType = if (isLimit) "limit_order" else "market_order"
            val cleanMargin = if (marginCurrency.equals("INR", ignoreCase = true)) "INR" else "USDT"
            val formattedPair = normalizeFuturesPair(pair)
            val formattedPrice = if (isLimit && price != null && price > 0.0) {
                BigDecimal.valueOf(price).stripTrailingZeros().toPlainString()
            } else {
                null
            }
            val cleanSl = if (stopLossPrice != null && stopLossPrice > 0.0) {
                BigDecimal.valueOf(stopLossPrice).stripTrailingZeros().toPlainString().toDouble()
            } else {
                null
            }
            val cleanTp = if (includeTakeProfit && takeProfitPrice != null && takeProfitPrice > 0.0) {
                BigDecimal.valueOf(takeProfitPrice).stripTrailingZeros().toPlainString().toDouble()
            } else {
                null
            }
            return FuturesOrderSpec(
                timestamp = timestamp,
                side = cleanSide,
                pair = formattedPair,
                orderType = cleanOrderType,
                totalQuantity = totalQuantity,
                leverage = leverage.coerceIn(1, 100),
                marginCurrency = cleanMargin,
                priceFormatted = formattedPrice,
                timeInForce = if (formattedPrice != null) "good_till_cancel" else null,
                stopLossPrice = cleanSl,
                takeProfitPrice = cleanTp
            )
        }

        internal fun buildFuturesOrderPayload(
            pair: String,
            side: String,
            orderType: String,
            totalQuantity: Double,
            leverage: Int,
            marginCurrency: String,
            price: Double? = null,
            stopLossPrice: Double? = null,
            takeProfitPrice: Double? = null,
            timestamp: Long = System.currentTimeMillis(),
            includeTakeProfit: Boolean = false
        ): JSONObject {
            val spec = buildFuturesOrderSpec(
                pair = pair,
                side = side,
                orderType = orderType,
                totalQuantity = totalQuantity,
                leverage = leverage,
                marginCurrency = marginCurrency,
                price = price,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = takeProfitPrice,
                timestamp = timestamp,
                includeTakeProfit = includeTakeProfit
            )

            val orderObj = JSONObject().apply {
                put("side", spec.side)
                put("pair", spec.pair)
                put("order_type", spec.orderType)
                if (spec.priceFormatted != null) {
                    put("price", spec.priceFormatted.toDouble())
                }
                put("total_quantity", spec.totalQuantity)
                put("leverage", spec.leverage)
                put("margin_currency_short_name", spec.marginCurrency)
                put("notification", "no_notification")
                if (spec.stopLossPrice != null) {
                    put("stop_loss_price", spec.stopLossPrice)
                }
                if (includeTakeProfit && spec.takeProfitPrice != null) {
                    put("take_profit_price", spec.takeProfitPrice)
                }
            }

            return JSONObject().apply {
                put("timestamp", spec.timestamp)
                put("order", orderObj)
            }
        }
    }

    @Volatile
    private var baseUrl: String = normalizeBaseUrl(proxyUrl)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    fun updateCredentials(key: String, secret: String, proxyUrl: String = this.baseUrl) {
        this.apiKey = key.trim()
        this.apiSecret = secret.trim()
        this.baseUrl = normalizeBaseUrl(proxyUrl)
    }

    fun updateProxyUrl(proxyUrl: String) {
        this.baseUrl = normalizeBaseUrl(proxyUrl)
    }

    fun getActiveBaseUrl(): String = baseUrl

    /**
     * Fetches active positions from CoinDCX for USDT and INR margin currencies.
     */
    suspend fun getOpenPositions(): Result<List<CoinDcxPosition>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured. Tap Settings to enter your API Key & Secret.")
            )
        }
        try {
            val ts = System.currentTimeMillis()
            val currencies = JSONArray().apply {
                put("INR")
                put("USDT")
            }
            val jsonObject = JSONObject().apply {
                put("timestamp", ts)
                put("page", "1")
                put("size", "50")
                put("margin_currency_short_name", currencies)
            }
            val (code, responseBody) = executeSignedPost(PATH_POSITIONS, jsonObject)

            if (code !in 200..299) {
                return@withContext Result.failure(
                    Exception("CoinDCX HTTP $code: $responseBody")
                )
            }

            val listType = Types.newParameterizedType(List::class.java, CoinDcxPosition::class.java)
            val adapter = moshi.adapter<List<CoinDcxPosition>>(listType)

            // Response can be a JSON array directly or {"data": [...]}
            val positionsList = try {
                if (responseBody.trim().startsWith("[")) {
                    adapter.fromJson(responseBody) ?: emptyList()
                } else {
                    val outerObj = JSONObject(responseBody)
                    val dataArray = outerObj.optJSONArray("data")
                    if (dataArray != null) {
                        adapter.fromJson(dataArray.toString()) ?: emptyList()
                    } else {
                        emptyList()
                    }
                }
            } catch (jsonEx: Exception) {
                Log.w("ApiClient", "Moshi parsing failed (${jsonEx.message}), falling back to manual parser", jsonEx)
                parsePositionsManually(responseBody)
            }

            // Filter only active positions where active_pos != 0
            val activePositions = positionsList.filter { it.quantity != 0.0 }
            Result.success(activePositions)
        } catch (e: Exception) {
            Log.e("ApiClient", "Error fetching CoinDCX positions", e)
            Result.failure(e)
        }
    }

    private fun parsePositionsManually(responseBody: String): List<CoinDcxPosition> {
        val result = mutableListOf<CoinDcxPosition>()
        try {
            val trimmed = responseBody.trim()
            val jsonArray = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("data") ?: JSONArray()
            }
            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.optJSONObject(i) ?: continue
                fun optStr(key: String): String? {
                    if (item.isNull(key)) return null
                    return item.opt(key)?.toString()
                }
                result.add(
                    CoinDcxPosition(
                        id = optStr("id"),
                        positionId = optStr("position_id") ?: optStr("pos_id"),
                        pair = optStr("pair"),
                        side = optStr("side"),
                        positionType = optStr("position_type"),
                        activePos = optStr("active_pos"),
                        avgPrice = optStr("avg_price"),
                        markPrice = optStr("mark_price"),
                        leverage = optStr("leverage"),
                        activePnl = optStr("active_pnl"),
                        lockedUserMargin = optStr("locked_user_margin"),
                        settlementCurrencyAvgPrice = optStr("settlement_currency_avg_price"),
                        marginCurrency = optStr("margin_currency_short_name"),
                        stopLossTrigger = optStr("stop_loss_trigger"),
                        takeProfitTrigger = optStr("take_profit_trigger")
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("ApiClient", "Manual position parse failed", e)
        }
        return result
    }

    /**
     * Executes an authenticated POST request with HMAC-SHA256 signature through the configured
     * CoinDCX proxy server (matching the sample Python signed_post helper).
     */
    private fun executeSignedPost(path: String, jsonObject: JSONObject): Pair<Int, String> {
        val bodyString = jsonObject.toString()
        val trimmedKey = apiKey.trim()
        val signature = generateHmacSha256Signature(apiSecret, bodyString)
        val url = buildEndpointUrl(baseUrl, path)

        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", PROXY_USER_AGENT)
            .header("X-AUTH-APIKEY", trimmedKey)
            .header("X-AUTH-SIGNATURE", signature)
            .post(bodyString.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string() ?: ""
            return Pair(response.code, responseBody)
        }
    }

    /**
     * Executes an authenticated HTTP/1.1 GET request WITH a JSON body, matching Python's
     * requests.get(url, data=body, headers=headers). Needed because CoinDCX's futures wallets
     * endpoint (/exchange/v1/derivatives/futures/wallets) strictly requires GET (POST returns 404),
     * while OkHttp forbids attaching a body to GET requests.
     */
    private fun executeSignedGetWithBody(path: String, jsonObject: JSONObject): Pair<Int, String> {
        val bodyString = jsonObject.toString()
        val bodyBytes = bodyString.toByteArray(Charsets.UTF_8)
        val trimmedKey = apiKey.trim()
        val signature = generateHmacSha256Signature(apiSecret, bodyString)
        val uri = URI(buildEndpointUrl(baseUrl, path))
        val isHttps = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host ?: throw IllegalArgumentException("Invalid host in URL: $uri")
        val port = if (uri.port > 0) uri.port else if (isHttps) 443 else 80
        val defaultPort = if (isHttps) 443 else 80
        val hostHeader = if (port == defaultPort) host else "$host:$port"
        val rawPath = buildString {
            append(uri.rawPath.ifBlank { "/" })
            if (!uri.rawQuery.isNullOrBlank()) {
                append('?')
                append(uri.rawQuery)
            }
        }

        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(host, port), 15_000)
        rawSocket.soTimeout = 15_000
        val socket: Socket = if (isHttps) {
            val sslSocket = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(rawSocket, host, port, true) as SSLSocket
            val params = sslSocket.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            sslSocket.sslParameters = params
            sslSocket.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, sslSocket.session)) {
                sslSocket.close()
                throw javax.net.ssl.SSLPeerUnverifiedException("Hostname verification failed for $host")
            }
            sslSocket
        } else {
            rawSocket
        }

        socket.use { sock ->
            val headerText = buildString {
                append("GET ").append(rawPath).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Content-Type: application/json\r\n")
                append("User-Agent: ").append(PROXY_USER_AGENT).append("\r\n")
                append("X-AUTH-APIKEY: ").append(trimmedKey).append("\r\n")
                append("X-AUTH-SIGNATURE: ").append(signature).append("\r\n")
                append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            val out = sock.getOutputStream()
            out.write(headerText.toByteArray(Charsets.US_ASCII))
            out.write(bodyBytes)
            out.flush()

            val input = sock.getInputStream()
            val headerBytes = readUntilHeaderEnd(input)
            val headerStr = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerStr.split("\r\n")
            val statusLine = lines.firstOrNull().orEmpty()
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val colon = lines[i].indexOf(':')
                if (colon > 0) {
                    headers[lines[i].substring(0, colon).trim().lowercase(java.util.Locale.US)] =
                        lines[i].substring(colon + 1).trim()
                }
            }

            val contentLen = headers["content-length"]?.toIntOrNull()
            val bodyBytesDecoded = when {
                headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> {
                    decodeChunkedHttpBody(input.readBytes())
                }
                contentLen != null && contentLen >= 0 -> {
                    readExactOrEof(input, contentLen)
                }
                else -> {
                    input.readBytes()
                }
            }
            return Pair(statusCode, String(bodyBytesDecoded, Charsets.UTF_8))
        }
    }

    private fun readExactOrEof(input: InputStream, expectedLength: Int): ByteArray {
        val buffer = ByteArray(expectedLength)
        var offset = 0
        while (offset < expectedLength) {
            val read = input.read(buffer, offset, expectedLength - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == expectedLength) buffer else buffer.copyOfRange(0, offset)
    }

    private fun readUntilHeaderEnd(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> break
                b == '\r'.code -> 1
                else -> 0
            }
            if (out.size() > 64 * 1024) break
        }
        return out.toByteArray()
    }

    /**
     * Updates/Creates Stop Loss for a specific position on CoinDCX via /create_tpsl endpoint.
     * CoinDCX Futures documentation specifies:
     * POST https://api.coindcx.com/exchange/v1/derivatives/futures/positions/create_tpsl
     * Headers: Content-Type: application/json, X-AUTH-APIKEY, X-AUTH-SIGNATURE
     * Body: {
     *   "timestamp": EPOCH in seconds (Integer),
     *   "id": positionId (String),
     *   "stop_loss": {
     *     "stop_price": "...",
     *     "order_type": "stop_market"
     *   },
     *   "take_profit": { ... } // optional
     * }
     */
    suspend fun updateStopLoss(
        positionId: String,
        stopPrice: Double,
        takeProfitPrice: Double? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured. Tap Settings to enter your API Key & Secret.")
            )
        }
        try {
            if (positionId.isBlank() || positionId.startsWith("pos_")) {
                return@withContext Result.failure(
                    Exception("Invalid position ID '$positionId'. CoinDCX requires a valid open position ID.")
                )
            }

            val formattedSlPrice = BigDecimal.valueOf(stopPrice).stripTrailingZeros().toPlainString()

            fun buildPayload(epochTs: Long): JSONObject {
                val slObj = JSONObject().apply {
                    put("stop_price", formattedSlPrice)
                    put("order_type", "stop_market")
                }
                return JSONObject().apply {
                    put("timestamp", epochTs)
                    put("id", positionId)
                    put("stop_loss", slObj)
                    if (takeProfitPrice != null && takeProfitPrice > 0) {
                        val formattedTpPrice = BigDecimal.valueOf(takeProfitPrice).stripTrailingZeros().toPlainString()
                        put("take_profit", JSONObject().apply {
                            put("stop_price", formattedTpPrice)
                            put("order_type", "take_profit_market")
                        })
                    }
                }
            }

            // CoinDCX create_tpsl specifies EPOCH timestamp in seconds
            val tsSeconds = System.currentTimeMillis() / 1000L
            var (code, body) = executeSignedPost(PATH_CREATE_TPSL, buildPayload(tsSeconds))

            // Fallback: If gateway complains about timestamp format, retry with milliseconds
            if (code == 400 && (body.contains("timestamp", ignoreCase = true) || body.contains("time", ignoreCase = true))) {
                val tsMillis = System.currentTimeMillis()
                val retryResult = executeSignedPost(PATH_CREATE_TPSL, buildPayload(tsMillis))
                code = retryResult.first
                body = retryResult.second
            }

            if (code !in 200..299) {
                return@withContext Result.failure(
                    Exception("CoinDCX create_tpsl failed ($code): $body")
                )
            }

            // Check if CoinDCX returned an application-level error inside a 200 OK
            if (body.contains("\"success\":false") || body.contains("\"status\":\"error\"") || body.contains("\"code\":4")) {
                return@withContext Result.failure(
                    Exception("CoinDCX create_tpsl error: $body")
                )
            }

            Result.success(body)
        } catch (e: Exception) {
            Log.e("ApiClient", "Error updating SL on CoinDCX create_tpsl", e)
            Result.failure(e)
        }
    }

    /**
     * Places a manual Futures order (USDT or INR margin) on CoinDCX through the configured proxy server.
     * Endpoint: POST /exchange/v1/derivatives/futures/orders/create
     */
    suspend fun placeFuturesOrder(
        pair: String,
        side: String,
        orderType: String,
        totalQuantity: Double,
        leverage: Int,
        marginCurrency: String = "USDT",
        price: Double? = null,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        includeTakeProfit: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured. Tap Settings to enter your API Key & Secret.")
            )
        }
        if (totalQuantity <= 0.0 || !totalQuantity.isFinite()) {
            return@withContext Result.failure(Exception("Quantity must be greater than 0."))
        }
        val isLimit = orderType.equals("limit_order", ignoreCase = true) || orderType.equals("limit", ignoreCase = true)
        if (isLimit && (price == null || price <= 0.0 || !price.isFinite())) {
            return@withContext Result.failure(Exception("Limit price must be greater than 0."))
        }

        try {
            val tsMillis = System.currentTimeMillis()
            val payload = buildFuturesOrderPayload(
                pair = pair,
                side = side,
                orderType = orderType,
                totalQuantity = totalQuantity,
                leverage = leverage,
                marginCurrency = marginCurrency,
                price = price,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = if (includeTakeProfit) takeProfitPrice else null,
                timestamp = tsMillis,
                includeTakeProfit = includeTakeProfit
            )
            var (code, body) = executeSignedPost(PATH_CREATE_ORDER, payload)

            if (code == 400 && (body.contains("timestamp", ignoreCase = true) || body.contains("time", ignoreCase = true))) {
                val retryPayload = buildFuturesOrderPayload(
                    pair = pair,
                    side = side,
                    orderType = orderType,
                    totalQuantity = totalQuantity,
                    leverage = leverage,
                    marginCurrency = marginCurrency,
                    price = price,
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = if (includeTakeProfit) takeProfitPrice else null,
                    timestamp = System.currentTimeMillis() / 1000L,
                    includeTakeProfit = includeTakeProfit
                )
                val retry = executeSignedPost(PATH_CREATE_ORDER, retryPayload)
                code = retry.first
                body = retry.second
            }

            if (code !in 200..299) {
                return@withContext Result.failure(
                    Exception("Order HTTP $code: $body")
                )
            }
            if (body.contains("\"success\":false") || body.contains("\"status\":\"error\"")) {
                return@withContext Result.failure(
                    Exception("Order rejected: $body")
                )
            }

            val orderId = try {
                val trimmed = body.trim()
                if (trimmed.startsWith("[")) {
                    JSONArray(trimmed).optJSONObject(0)?.optString("id").orEmpty()
                } else {
                    val obj = JSONObject(trimmed)
                    obj.optString("id").ifBlank { obj.optJSONObject("data")?.optString("id").orEmpty() }
                }
            } catch (_: Exception) {
                ""
            }
            val label = if (orderId.isNotBlank()) "Order placed (ID: ${orderId.take(10)})" else "Order placed on CoinDCX ($marginCurrency)"
            Result.success(label)
        } catch (e: Exception) {
            Log.e("ApiClient", "Error placing CoinDCX futures order", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches live INR->USDT conversion price used by CoinDCX INR-margined Futures.
     * Routes through the configured GCP proxy first (OkHttp-safe: GET without body, then signed POST),
     * then falls back to direct CoinDCX endpoints.
     */
    suspend fun fetchUsdtInrConversionRate(): Result<Double> = withContext(Dispatchers.IO) {
        try {
            val proxyUrl = buildEndpointUrl(baseUrl, PATH_CONVERSIONS)

            // 1. Proxy GET (no body — OkHttp forbids bodies on GET)
            try {
                val proxyGetReq = Request.Builder()
                    .url(proxyUrl)
                    .header("User-Agent", PROXY_USER_AGENT)
                    .get()
                    .build()
                client.newCall(proxyGetReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val rate = parseUsdtInrConversionJson(resp.body?.string().orEmpty())
                        if (rate != null && rate > 0.0) return@withContext Result.success(rate)
                    }
                }
            } catch (_: Exception) {
                // Fall through to signed POST / direct fallbacks
            }

            // 2. Proxy signed POST with {"timestamp": ...} (matches reference proxy auth path)
            if (apiKey.isNotBlank() && apiSecret.isNotBlank()) {
                try {
                    val (code, body) = executeSignedPost(
                        PATH_CONVERSIONS,
                        JSONObject().put("timestamp", System.currentTimeMillis())
                    )
                    if (code in 200..299) {
                        val rate = parseUsdtInrConversionJson(body)
                        if (rate != null && rate > 0.0) return@withContext Result.success(rate)
                    }
                } catch (_: Exception) {
                    // Fall through to direct CoinDCX fallbacks
                }
            }

            // 3. Direct CoinDCX GET on conversions endpoint
            try {
                val directGetReq = Request.Builder()
                    .url("$DIRECT_COINDCX_BASE_URL$PATH_CONVERSIONS")
                    .header("User-Agent", PROXY_USER_AGENT)
                    .get()
                    .build()
                client.newCall(directGetReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val rate = parseUsdtInrConversionJson(resp.body?.string().orEmpty())
                        if (rate != null && rate > 0.0) return@withContext Result.success(rate)
                    }
                }
            } catch (_: Exception) {
                // Fall through to public ticker
            }

            // 4. Fallback: CoinDCX public ticker USDTINR
            val prices = fetchCoinDcxPrices()
            val tickerRate = prices["USDTINR"] ?: prices["USDT_INR"]
            if (tickerRate != null && tickerRate > 0.0) {
                return@withContext Result.success(tickerRate)
            }

            Result.failure(Exception("Could not fetch live CoinDCX USDT/INR conversion rate."))
        } catch (e: Exception) {
            Log.w("ApiClient", "Failed to fetch USDT/INR conversion rate: ${e.message}")
            Result.failure(Exception("Failed to fetch USDT/INR rate: ${e.message}"))
        }
    }

    private fun parseUsdtInrConversionJson(raw: String): Double? {
        return try {
            val trimmed = raw.trim()
            val arr = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    obj.optJSONArray("data") ?: obj.optJSONArray("conversions") ?: return null
                }
                else -> return null
            }
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val marginCur = item.optString("margin_currency_short_name", "")
                val targetCur = item.optString("target_currency_short_name", "")
                val symbol = item.optString("symbol", "")
                val matches = (marginCur.equals("INR", ignoreCase = true) && targetCur.equals("USDT", ignoreCase = true)) ||
                    (symbol.contains("USDT", ignoreCase = true) && symbol.contains("INR", ignoreCase = true))
                if (matches) {
                    val price = item.optDouble("conversion_price", Double.NaN)
                    if (price.isFinite() && price > 0.0) return price
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Fetches CoinDCX Futures contract rules (step/quantity_increment, tick/price_increment, min qty, max leverage).
     */
    suspend fun fetchInstrumentRules(
        pair: String,
        marginCurrency: String = "INR"
    ): InstrumentRules? = withContext(Dispatchers.IO) {
        try {
            val formattedPair = normalizeFuturesPair(pair)
            val url = "$DIRECT_COINDCX_BASE_URL$PATH_INSTRUMENT_DETAILS?pair=$formattedPair&margin_currency_short_name=$marginCurrency"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", PROXY_USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                parseInstrumentRulesJson(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            Log.w("ApiClient", "Failed to fetch instrument rules for $pair: ${e.message}")
            null
        }
    }

    /**
     * Places a fixed-margin INR USDT-M Futures order (default ₹100 margin, 25x leverage) via the proxy.
     */
    suspend fun placeFixedInrFuturesOrder(
        pair: String,
        side: String,
        isLimit: Boolean,
        signalEntryPrice: Double,
        currentPrice: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        marginInr: Double = FIXED_INR_MARGIN_RS,
        leverage: Int = FIXED_INR_LEVERAGE
    ): Result<String> {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return Result.failure(
                Exception("CoinDCX API credentials not configured. Tap Settings to enter your API Key & Secret.")
            )
        }
        val formattedPair = normalizeFuturesPair(pair)
        val rawRefPrice = if (isLimit && signalEntryPrice > 0.0) signalEntryPrice else currentPrice
        if (!rawRefPrice.isFinite() || rawRefPrice <= 0.0) {
            return Result.failure(Exception("Invalid reference price for $formattedPair."))
        }

        val walletBalance = fetchFuturesInrBalance().getOrNull()
        val effectiveMarginInr = resolveQuickOrderMarginInr(marginInr, walletBalance)
        if (effectiveMarginInr <= 0.0) {
            return Result.failure(Exception("INR futures wallet balance is ₹0."))
        }
        val usedFullWallet = walletBalance != null && walletBalance < marginInr

        val usdtInrRes = fetchUsdtInrConversionRate()
        val usdtInrRate = usdtInrRes.getOrElse { return Result.failure(it) }
        val rules = fetchInstrumentRules(formattedPair, marginCurrency = "INR")
        val estNotionalUsdt = (effectiveMarginInr * leverage.coerceIn(1, 100)) / usdtInrRate
        val effectiveLeverage = if (rules != null) {
            minOf(leverage.coerceIn(1, 100), rules.effectiveMaxLeverage(estNotionalUsdt))
        } else {
            leverage.coerceIn(1, 100)
        }

        val alignedPrice = if (isLimit) {
            if (rules != null && rules.priceIncrement > 0.0) roundNearestToStep(signalEntryPrice, rules.priceIncrement) else signalEntryPrice
        } else {
            null
        }
        val sizingPrice = alignedPrice ?: rawRefPrice
        val qty = computeInrOrderQuantity(
            marginInr = effectiveMarginInr,
            leverage = effectiveLeverage,
            usdtInrRate = usdtInrRate,
            refPriceUsdt = sizingPrice,
            rules = rules
        )
        val marginDisplay = if (usedFullWallet) {
            "₹${String.format(java.util.Locale.US, "%.2f", effectiveMarginInr)} (100% wallet)"
        } else {
            "₹${effectiveMarginInr.toInt()}"
        }
        if (qty <= 0.0) {
            val notionalUsdt = (effectiveMarginInr * effectiveLeverage) / usdtInrRate
            val minQty = rules?.minQuantity ?: 0.0
            val minNotional = rules?.minNotional ?: 0.0
            val reqNotionalFromQty = if (minQty > 0.0) minQty * sizingPrice else 0.0
            val requiredUsdt = maxOf(minNotional, reqNotionalFromQty)
            val requiredMarginInr = if (requiredUsdt > 0.0) (requiredUsdt * usdtInrRate) / effectiveLeverage else 0.0
            val minInfo = if (requiredMarginInr > 0.0) {
                " (CoinDCX min qty $minQty ≈ ₹${String.format(java.util.Locale.US, "%.0f", requiredMarginInr)} margin at ${effectiveLeverage}x)"
            } else if (minQty > 0.0) {
                " (min qty $minQty)"
            } else ""
            return Result.failure(
                Exception(
                    "$marginDisplay × ${effectiveLeverage}x (≈$${String.format(java.util.Locale.US, "%.2f", notionalUsdt)}) is below $formattedPair min order$minInfo."
                )
            )
        }

        val isBuy = !side.equals("sell", ignoreCase = true) && !side.equals("short", ignoreCase = true)
        val alignedSl = stopLossPrice?.takeIf { it.isFinite() && it > 0.0 }?.let { raw ->
            val rounded = if (rules != null && rules.priceIncrement > 0.0) roundNearestToStep(raw, rules.priceIncrement) else raw
            val validSide = if (isBuy) rounded < sizingPrice else rounded > sizingPrice
            if (validSide) rounded else null
        }
        val orderResult = placeFuturesOrder(
            pair = formattedPair,
            side = if (isBuy) "buy" else "sell",
            orderType = if (isLimit) "limit_order" else "market_order",
            totalQuantity = qty,
            leverage = effectiveLeverage,
            marginCurrency = "INR",
            price = alignedPrice,
            stopLossPrice = alignedSl,
            takeProfitPrice = null
        )

        return orderResult.map { msg ->
            val mode = if (isLimit) "Limit @ $alignedPrice" else "Market"
            val qtyStr = BigDecimal.valueOf(qty).stripTrailingZeros().toPlainString()
            "$msg • $mode • Qty $qtyStr • $marginDisplay × ${effectiveLeverage}x INR"
        }
    }

    /**
     * Fetches available INR futures wallet balance via the configured GCP proxy.
     * Tries /exchange/v1/derivatives/futures/wallets first, falling back to /exchange/v1/users/balances.
     */
    suspend fun fetchFuturesInrBalance(): Result<Double> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured in CoinDCX SL Settings.")
            )
        }
        try {
            val payload = JSONObject().put("timestamp", System.currentTimeMillis())
            // Match working Python reference: GET /exchange/v1/derivatives/futures/wallets with JSON body
            // (CoinDCX returns HTTP 404 on POST for this endpoint).
            var (code, body) = try {
                executeSignedGetWithBody(PATH_FUTURES_WALLETS, payload)
            } catch (getEx: Exception) {
                Log.w("ApiClient", "GET futures/wallets failed (${getEx.message}), trying POST fallback")
                executeSignedPost(PATH_FUTURES_WALLETS, JSONObject().put("timestamp", System.currentTimeMillis()))
            }
            if (code == 404 || code == 405) {
                val fallback = executeSignedPost(
                    PATH_USERS_BALANCES,
                    JSONObject().put("timestamp", System.currentTimeMillis())
                )
                code = fallback.first
                body = fallback.second
            }
            if (code !in 200..299) {
                return@withContext Result.failure(Exception("Wallet fetch HTTP $code: $body"))
            }
            val arr = parseJsonArrayOrData(body)
                ?: return@withContext Result.failure(Exception("Unexpected wallet response format."))
            for (i in 0 until arr.length()) {
                val w = arr.optJSONObject(i) ?: continue
                val cur = w.optString("currency_short_name").ifBlank { w.optString("currency") }
                if (cur.equals("INR", ignoreCase = true)) {
                    val bal = when {
                        w.has("balance") && !w.isNull("balance") ->
                            w.optDouble("balance", Double.NaN).let {
                                if (it.isFinite()) it else w.optString("balance").toDoubleOrNull() ?: 0.0
                            }
                        w.has("available_balance") && !w.isNull("available_balance") ->
                            w.optDouble("available_balance", Double.NaN).let {
                                if (it.isFinite()) it else w.optString("available_balance").toDoubleOrNull() ?: 0.0
                            }
                        w.has("cross_wallet_balance") && !w.isNull("cross_wallet_balance") ->
                            w.optDouble("cross_wallet_balance", Double.NaN).let {
                                if (it.isFinite()) it else w.optString("cross_wallet_balance").toDoubleOrNull() ?: 0.0
                            }
                        w.has("amount") && !w.isNull("amount") ->
                            w.optDouble("amount", Double.NaN).let {
                                if (it.isFinite()) it else w.optString("amount").toDoubleOrNull() ?: 0.0
                            }
                        else -> 0.0
                    }
                    return@withContext Result.success(bal.coerceAtLeast(0.0))
                }
            }
            Result.failure(Exception("INR futures wallet balance entry not found."))
        } catch (e: Exception) {
            Log.e("ApiClient", "Error fetching INR wallet balance", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches open/partially_filled/untriggered INR-margined futures orders for a given pair.
     */
    suspend fun getOpenOrdersForPair(
        pair: String,
        status: String = "open,partially_filled,untriggered"
    ): Result<List<JSONObject>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured in CoinDCX SL Settings.")
            )
        }
        val formattedPair = normalizeFuturesPair(pair)
        val matched = mutableListOf<JSONObject>()
        try {
            for (side in listOf("buy", "sell")) {
                val payload = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("status", status)
                    put("side", side)
                    put("page", "1")
                    put("size", "50")
                    put("margin_currency_short_name", JSONArray().put("INR"))
                }
                val (code, body) = executeSignedPost(PATH_ORDERS, payload)
                if (code !in 200..299) {
                    return@withContext Result.failure(Exception("Orders check HTTP $code: $body"))
                }
                val arr = parseJsonArrayOrData(body) ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optString("pair").equals(formattedPair, ignoreCase = true)) {
                        matched.add(obj)
                    }
                }
            }
            Result.success(matched)
        } catch (e: Exception) {
            Log.e("ApiClient", "Error checking open orders for $formattedPair", e)
            Result.failure(e)
        }
    }

    /**
     * Cancels an open CoinDCX futures order by ID.
     * Endpoint: POST /exchange/v1/derivatives/futures/orders/cancel
     */
    suspend fun cancelOrder(orderId: String): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured in CoinDCX SL Settings.")
            )
        }
        val cleanId = orderId.trim()
        if (cleanId.isBlank()) {
            return@withContext Result.failure(Exception("Invalid order ID to cancel."))
        }
        try {
            val payload = JSONObject().apply {
                put("timestamp", System.currentTimeMillis())
                put("id", cleanId)
            }
            var (code, body) = executeSignedPost(PATH_CANCEL_ORDER, payload)
            if (code == 400 && (body.contains("timestamp", ignoreCase = true) || body.contains("time", ignoreCase = true))) {
                val retryPayload = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis() / 1000L)
                    put("id", cleanId)
                }
                val retry = executeSignedPost(PATH_CANCEL_ORDER, retryPayload)
                code = retry.first
                body = retry.second
            }
            if (code !in 200..299) {
                return@withContext Result.failure(Exception("Cancel HTTP $code: $body"))
            }
            if (body.contains("\"success\":false") || body.contains("\"status\":\"error\"")) {
                return@withContext Result.failure(Exception("Cancel rejected: $body"))
            }
            Result.success("Cancelled order ${cleanId.take(10)}")
        } catch (e: Exception) {
            Log.e("ApiClient", "Error cancelling order $cleanId", e)
            Result.failure(e)
        }
    }

    /**
     * Transfers funds from CoinDCX Futures wallet to Spot wallet.
     * Endpoint: POST /exchange/v1/derivatives/futures/wallets/transfer
     */
    suspend fun transferFuturesToSpot(
        amount: Double,
        currency: String = "INR"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return@withContext Result.failure(
                Exception("CoinDCX API credentials not configured in CoinDCX SL Settings.")
            )
        }
        val roundedAmount = if (amount.isFinite() && amount > 0.0) {
            BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).toDouble()
        } else {
            0.0
        }
        if (roundedAmount <= 0.0) {
            return@withContext Result.failure(Exception("Transfer amount must be greater than 0."))
        }
        try {
            val payload = JSONObject().apply {
                put("timestamp", System.currentTimeMillis())
                put("transfer_type", "withdraw")
                put("amount", roundedAmount)
                put("currency_short_name", currency.uppercase(java.util.Locale.US))
            }
            var (code, body) = executeSignedPost(PATH_FUTURES_WALLETS_TRANSFER, payload)
            if (code == 400 && (body.contains("timestamp", ignoreCase = true) || body.contains("time", ignoreCase = true))) {
                val retryPayload = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis() / 1000L)
                    put("transfer_type", "withdraw")
                    put("amount", roundedAmount)
                    put("currency_short_name", currency.uppercase(java.util.Locale.US))
                }
                val retry = executeSignedPost(PATH_FUTURES_WALLETS_TRANSFER, retryPayload)
                code = retry.first
                body = retry.second
            }
            if (code !in 200..299) {
                return@withContext Result.failure(Exception("Transfer HTTP $code: $body"))
            }
            if (body.contains("\"success\":false") || body.contains("\"status\":\"error\"")) {
                return@withContext Result.failure(Exception("Transfer rejected: $body"))
            }
            Result.success("Transferred ₹${String.format(java.util.Locale.US, "%.2f", roundedAmount)} to Spot")
        } catch (e: Exception) {
            Log.e("ApiClient", "Error transferring Futures -> Spot", e)
            Result.failure(e)
        }
    }

    /**
     * Places a ZECUSDT (B-ZEC_USDT) INR-margined LIMIT order at the EMA100 entry price WITH both
     * Stop Loss and Take Profit attached, using the same margin rule as quick orders:
     * target margin (default ₹100) when wallet >= target, else 100% of available INR futures wallet.
     */
    suspend fun placeZecEmaLimitOrder(
        pair: String = "B-ZEC_USDT",
        isBullish: Boolean,
        entryPrice: Double,
        slPrice: Double,
        tpPrice: Double,
        targetMarginInr: Double = FIXED_INR_MARGIN_RS,
        leverage: Int = FIXED_INR_LEVERAGE
    ): Result<String> {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return Result.failure(Exception("Missing API credentials in CoinDCX SL Settings"))
        }
        if (!entryPrice.isFinite() || entryPrice <= 0.0) {
            return Result.failure(Exception("Invalid ZEC EMA100 entry price"))
        }
        val formattedPair = normalizeFuturesPair(pair)
        val walletBalance = fetchFuturesInrBalance().getOrNull()
        val effectiveMarginInr = resolveQuickOrderMarginInr(targetMarginInr, walletBalance)
        if (effectiveMarginInr <= 0.0) {
            return Result.failure(Exception("INR futures wallet balance is ₹0."))
        }
        val usedFullWallet = walletBalance != null && walletBalance < targetMarginInr

        val usdtInrRate = fetchUsdtInrConversionRate().getOrElse { return Result.failure(it) }
        val rules = fetchInstrumentRules(formattedPair, marginCurrency = "INR")
        val estNotionalUsdt = (effectiveMarginInr * leverage.coerceIn(1, 100)) / usdtInrRate
        val effectiveLeverage = if (rules != null) {
            minOf(leverage.coerceIn(1, 100), rules.effectiveMaxLeverage(estNotionalUsdt))
        } else {
            leverage.coerceIn(1, 100)
        }

        val priceStep = rules?.priceIncrement?.takeIf { it > 0.0 } ?: 0.01
        val alignedEntry = roundNearestToStep(entryPrice, priceStep)
        val alignedSlRaw = roundNearestToStep(slPrice, priceStep)
        val alignedTpRaw = roundNearestToStep(tpPrice, priceStep)
        val validSl = alignedSlRaw.takeIf { it > 0.0 && if (isBullish) it < alignedEntry else it > alignedEntry }
        val validTp = alignedTpRaw.takeIf { it > 0.0 && if (isBullish) it > alignedEntry else it < alignedEntry }

        val qty = computeInrOrderQuantity(
            marginInr = effectiveMarginInr,
            leverage = effectiveLeverage,
            usdtInrRate = usdtInrRate,
            refPriceUsdt = alignedEntry,
            rules = rules
        )
        val marginDisplay = if (usedFullWallet) {
            "₹${String.format(java.util.Locale.US, "%.2f", effectiveMarginInr)} (100% wallet)"
        } else {
            "₹${effectiveMarginInr.toInt()}"
        }
        val notionalUsdt = qty * alignedEntry
        val minNotional = rules?.minNotional ?: 6.0
        val minQty = rules?.minQuantity ?: 0.001
        if (qty <= 0.0 || qty < minQty || notionalUsdt < minNotional) {
            val reqUsdt = maxOf(minNotional, minQty * alignedEntry)
            val reqMarginInr = (reqUsdt * usdtInrRate) / effectiveLeverage
            return Result.failure(
                Exception(
                    "$marginDisplay × ${effectiveLeverage}x (≈$${String.format(java.util.Locale.US, "%.2f", notionalUsdt)}) is below $formattedPair min (needs ~₹${String.format(java.util.Locale.US, "%.0f", reqMarginInr)} at ${effectiveLeverage}x)"
                )
            )
        }

        val qtyStep = rules?.quantityIncrement?.takeIf { it > 0.0 } ?: 0.001
        var attemptQty = qty
        var res = placeFuturesOrder(
            pair = formattedPair,
            side = if (isBullish) "buy" else "sell",
            orderType = "limit_order",
            totalQuantity = attemptQty,
            leverage = effectiveLeverage,
            marginCurrency = "INR",
            price = alignedEntry,
            stopLossPrice = validSl,
            takeProfitPrice = validTp,
            includeTakeProfit = true
        )
        var wasReduced = false
        val retryReductions = listOf(2.0, 4.0, 6.0)
        for (pct in retryReductions) {
            if (res.isSuccess || !isInsufficientFundsError(res.exceptionOrNull()?.message)) break
            val nextQty = computeReducedRetryQuantity(
                currentQty = attemptQty,
                reductionPct = pct,
                stepSize = qtyStep,
                minQuantity = minQty,
                minNotional = minNotional,
                refPriceUsdt = alignedEntry
            )
            if (nextQty <= 0.0) break
            attemptQty = nextQty
            wasReduced = true
            res = placeFuturesOrder(
                pair = formattedPair,
                side = if (isBullish) "buy" else "sell",
                orderType = "limit_order",
                totalQuantity = attemptQty,
                leverage = effectiveLeverage,
                marginCurrency = "INR",
                price = alignedEntry,
                stopLossPrice = validSl,
                takeProfitPrice = validTp,
                includeTakeProfit = true
            )
        }
        return res.map { msg ->
            val qtyStr = BigDecimal.valueOf(attemptQty).stripTrailingZeros().toPlainString()
            val reducedNote = if (wasReduced) " (reduced)" else ""
            val slStr = validSl?.let { " • SL $it" }.orEmpty()
            val tpStr = validTp?.let { " • TP $it" }.orEmpty()
            "$msg • Limit @ $alignedEntry • Qty $qtyStr$reducedNote$tpStr$slStr • $marginDisplay × ${effectiveLeverage}x"
        }
    }

    private fun parseJsonArrayOrData(raw: String): JSONArray? {
        val trimmed = raw.trim()
        return try {
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("data")
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Auto-places a BTCUSDT (B-BTC_USDT) futures order using a percentage of available INR wallet
     * balance, configured leverage, and ROE-based SL (NO TP ever sent).
     * Checks existing BTC positions and open orders first to avoid duplicate stacking.
     */
    suspend fun placeBtcAutoOrderFromWallet(
        pair: String = "B-BTC_USDT",
        isBullish: Boolean,
        isLimit: Boolean,
        entryPrice: Double,
        currentPrice: Double,
        walletAllocationPct: Double = 90.0,
        leverage: Int = 25,
        slRoePercent: Double = 10.0
    ): Result<String> {
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            return Result.failure(Exception("Missing API credentials in CoinDCX SL Settings"))
        }
        val formattedPair = normalizeFuturesPair(pair)

        // Exposure guard (matches reference evaluate_btc_exposure safety check)
        val posRes = getOpenPositions()
        if (posRes.isSuccess) {
            val activeBtc = posRes.getOrNull().orEmpty().firstOrNull {
                it.pair.orEmpty().equals(formattedPair, ignoreCase = true) && it.quantity != 0.0
            }
            if (activeBtc != null) {
                return Result.failure(Exception("Skipped: active BTC position (${activeBtc.quantity})"))
            }
        } else {
            return Result.failure(Exception("Position check failed: ${posRes.exceptionOrNull()?.message}"))
        }

        val ordRes = getOpenOrdersForPair(formattedPair)
        if (ordRes.isSuccess) {
            val existing = ordRes.getOrNull().orEmpty()
            if (existing.isNotEmpty()) {
                val oid = existing.first().optString("id").take(8)
                return Result.failure(Exception("Skipped: open BTC order ($oid)"))
            }
        } else {
            return Result.failure(Exception("Open order check failed: ${ordRes.exceptionOrNull()?.message}"))
        }

        val rawRefPrice = if (isLimit && entryPrice > 0.0) entryPrice else currentPrice
        if (!rawRefPrice.isFinite() || rawRefPrice <= 0.0) {
            return Result.failure(Exception("Invalid BTC reference price"))
        }

        val balanceRes = fetchFuturesInrBalance()
        val inrBalance = balanceRes.getOrElse { return Result.failure(it) }

        val rateRes = fetchUsdtInrConversionRate()
        val conversionRate = rateRes.getOrElse { return Result.failure(it) }

        val rules = fetchInstrumentRules(formattedPair, marginCurrency = "INR")
        val clampedAllocPct = walletAllocationPct.coerceIn(0.1, 100.0)
        val estNotionalUsdt = ((inrBalance * (clampedAllocPct / 100.0)) * leverage.coerceIn(1, 100)) / conversionRate
        val effectiveLeverage = if (rules != null) {
            minOf(leverage.coerceIn(1, 100), rules.effectiveMaxLeverage(estNotionalUsdt))
        } else {
            leverage.coerceIn(1, 100)
        }

        val alignedPrice = if (isLimit) {
            if (rules != null && rules.priceIncrement > 0.0) roundNearestToStep(rawRefPrice, rules.priceIncrement) else rawRefPrice
        } else {
            null
        }
        val sizingPrice = alignedPrice ?: rawRefPrice
        val stepSize = rules?.quantityIncrement?.takeIf { it > 0.0 } ?: BTC_MIN_ORDER_QTY
        val minOrderQty = rules?.minQuantity?.takeIf { it > 0.0 } ?: BTC_MIN_ORDER_QTY
        val qty = calculateDynamicBtcQuantity(
            inrBalance = inrBalance,
            conversionRate = conversionRate,
            refPriceUsdt = sizingPrice,
            leverage = effectiveLeverage,
            allocationPct = clampedAllocPct,
            minStep = stepSize,
            minQuantity = minOrderQty
        )
        if (qty <= 0.0) {
            val allocInr = inrBalance * (clampedAllocPct / 100.0)
            val reqMarginInr = ((minOrderQty * sizingPrice) / effectiveLeverage.toDouble()) * conversionRate
            return Result.failure(
                Exception(
                    "Wallet ₹${String.format(java.util.Locale.US, "%.0f", inrBalance)} (${String.format(java.util.Locale.US, "%.0f", clampedAllocPct)}%=₹${String.format(java.util.Locale.US, "%.0f", allocInr)}) < min $minOrderQty BTC (needs ~₹${String.format(java.util.Locale.US, "%.0f", reqMarginInr)} at ${effectiveLeverage}x)"
                )
            )
        }

        val rawSl = calculateInvestmentRoeSlPrice(
            isBullish = isBullish,
            entryPrice = sizingPrice,
            leverage = effectiveLeverage,
            slRoePercent = slRoePercent
        )
        val alignedSl = rawSl?.let { sl ->
            val rounded = if (rules != null && rules.priceIncrement > 0.0) roundNearestToStep(sl, rules.priceIncrement) else sl
            val validSide = if (isBullish) rounded < sizingPrice else rounded > sizingPrice
            if (validSide) rounded else null
        }

        val orderResult = placeFuturesOrder(
            pair = formattedPair,
            side = if (isBullish) "buy" else "sell",
            orderType = if (isLimit) "limit_order" else "market_order",
            totalQuantity = qty,
            leverage = effectiveLeverage,
            marginCurrency = "INR",
            price = alignedPrice,
            stopLossPrice = alignedSl,
            takeProfitPrice = null
        )

        return orderResult.map { msg ->
            val mode = if (isLimit) "Limit @ $alignedPrice" else "Market"
            val qtyStr = BigDecimal.valueOf(qty).stripTrailingZeros().toPlainString()
            val slStr = if (alignedSl != null) " • SL $alignedSl (${String.format(java.util.Locale.US, "%.1f", slRoePercent)}% ROE)" else ""
            "$msg • $mode • Qty $qtyStr BTC • ${String.format(java.util.Locale.US, "%.0f", walletAllocationPct)}% of ₹${String.format(java.util.Locale.US, "%.0f", inrBalance)} × ${effectiveLeverage}x$slStr"
        }
    }

    /**
     * Fetches live price for a symbol from Binance Futures Ticker.
     */
    suspend fun fetchBinancePrice(symbol: String): Double? = withContext(Dispatchers.IO) {
        try {
            val cleanSymbol = symbol.uppercase()
                .replace("B-", "")
                .replace("S-", "")
                .replace("_", "")

            val request = Request.Builder()
                .url("https://fapi.binance.com/fapi/v1/ticker/price?symbol=$cleanSymbol")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                val json = JSONObject(response.body?.string() ?: "")
                return@withContext json.optDouble("price", -1.0).takeIf { it > 0 }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Fetches recent 1m candlestick candles from CoinDCX Futures market data.
     * Endpoint: https://public.coindcx.com/market_data/candles?pair=<pair>&interval=1m&limit=<limit>
     * Returns Triple(highs, lows, closes) in chronological order (oldest to newest).
     */
    suspend fun fetchCoinDcxCandles(
        pair: String,
        limit: Int = 50
    ): Triple<List<Double>, List<Double>, List<Double>>? = withContext(Dispatchers.IO) {
        try {
            // Ensure pair has market prefix (e.g. B-BTC_USDT or I-BTC_INR)
            val formattedPair = when {
                pair.contains("-") && pair.contains("_") -> pair
                pair.startsWith("B-") || pair.startsWith("I-") -> pair
                pair.endsWith("USDT") -> "B-${pair.removeSuffix("USDT")}_USDT"
                pair.endsWith("INR") -> "I-${pair.removeSuffix("INR")}_INR"
                else -> "B-${pair}_USDT"
            }

            val request = Request.Builder()
                .url("https://public.coindcx.com/market_data/candles?pair=$formattedPair&interval=1m&limit=$limit")
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuTradingApp)")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.w("ApiClient", "CoinDCX candles returned ${response.code} for $formattedPair")
                return@withContext null
            }

            val jsonArray = JSONArray(response.body?.string() ?: "[]")
            if (jsonArray.length() == 0) return@withContext null

            val highs = mutableListOf<Double>()
            val lows = mutableListOf<Double>()
            val closes = mutableListOf<Double>()

            // CoinDCX returns candles in descending order (newest first).
            // Iterate in reverse to provide chronological order (oldest first).
            for (i in (jsonArray.length() - 1) downTo 0) {
                val candle = jsonArray.optJSONObject(i) ?: continue
                val high = candle.optDouble("high", -1.0)
                val low = candle.optDouble("low", -1.0)
                val close = candle.optDouble("close", -1.0)
                if (high > 0 && low > 0 && close > 0) {
                    highs.add(high)
                    lows.add(low)
                    closes.add(close)
                }
            }

            if (highs.size >= 14) {
                Triple(highs, lows, closes)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w("ApiClient", "CoinDCX candles fetch failed for $pair: ${e.message}")
            null
        }
    }

    /**
     * Fetches recent 1m candlestick klines from Binance Futures as fallback for ATR/ADX calculation.
     */
    suspend fun fetchBinanceKlines(
        symbol: String,
        limit: Int = 100
    ): Triple<List<Double>, List<Double>, List<Double>>? = withContext(Dispatchers.IO) {
        try {
            val cleanSymbol = symbol.uppercase()
                .replace("B-", "")
                .replace("S-", "")
                .replace("_", "")

            val request = Request.Builder()
                .url("https://fapi.binance.com/fapi/v1/klines?symbol=$cleanSymbol&interval=1m&limit=$limit")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return@withContext null

            val jsonArray = JSONArray(response.body?.string() ?: "[]")
            val highs = mutableListOf<Double>()
            val lows = mutableListOf<Double>()
            val closes = mutableListOf<Double>()

            for (i in 0 until jsonArray.length()) {
                val candle = jsonArray.getJSONArray(i)
                val high = candle.getString(2).toDoubleOrNull() ?: continue
                val low = candle.getString(3).toDoubleOrNull() ?: continue
                val close = candle.getString(4).toDoubleOrNull() ?: continue
                highs.add(high)
                lows.add(low)
                closes.add(close)
            }

            Triple(highs, lows, closes)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Quick fallback to fetch CoinDCX public tickers.
     */
    suspend fun fetchCoinDcxPrices(): Map<String, Double> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.coindcx.com/exchange/ticker")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return@withContext emptyMap()

            val jsonArray = JSONArray(response.body?.string() ?: "[]")
            val priceMap = mutableMapOf<String, Double>()
            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(i)
                val market = item.optString("market")
                val lastPrice = item.optDouble("last_price", -1.0)
                if (market.isNotEmpty() && lastPrice > 0) {
                    val clean = market.replace("B-", "").replace("_", "")
                    priceMap[clean] = lastPrice
                }
            }
            priceMap
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
