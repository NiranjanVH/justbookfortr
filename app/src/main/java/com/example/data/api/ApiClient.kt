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
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ApiClient(
    private var apiKey: String,
    private var apiSecret: String
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    fun updateCredentials(key: String, secret: String) {
        this.apiKey = key.trim()
        this.apiSecret = secret.trim()
    }

    private fun generateHmacSha256Signature(secret: String, data: String): String {
        val secretKey = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(secretKey)
        val hash = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        val hexString = StringBuilder()
        for (b in hash) {
            val hex = Integer.toHexString(0xff and b.toInt())
            if (hex.length == 1) hexString.append('0')
            hexString.append(hex)
        }
        return hexString.toString()
    }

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
                put("USDT")
                put("INR")
            }
            val jsonObject = JSONObject().apply {
                put("timestamp", ts)
                put("margin_currency_short_name", currencies)
            }
            val bodyString = jsonObject.toString()
            val signature = generateHmacSha256Signature(apiSecret, bodyString)

            val request = Request.Builder()
                .url("https://api.coindcx.com/exchange/v1/derivatives/futures/positions")
                .addHeader("Content-Type", "application/json")
                .addHeader("X-AUTH-APIKEY", apiKey)
                .addHeader("X-AUTH-SIGNATURE", signature)
                .post(bodyString.toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful) {
                return@withContext Result.failure(
                    Exception("CoinDCX HTTP ${response.code}: $responseBody")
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
     * Executes an authenticated POST request with HMAC-SHA256 signature to CoinDCX.
     */
    private fun executeSignedPost(url: String, jsonObject: JSONObject): Pair<Int, String> {
        val bodyString = jsonObject.toString()
        val signature = generateHmacSha256Signature(apiSecret, bodyString)

        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .addHeader("X-AUTH-APIKEY", apiKey)
            .addHeader("X-AUTH-SIGNATURE", signature)
            .post(bodyString.toRequestBody("application/json".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: ""
        return Pair(response.code, responseBody)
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

            val url = "https://api.coindcx.com/exchange/v1/derivatives/futures/positions/create_tpsl"

            // CoinDCX create_tpsl specifies EPOCH timestamp in seconds
            val tsSeconds = System.currentTimeMillis() / 1000L
            var (code, body) = executeSignedPost(url, buildPayload(tsSeconds))

            // Fallback: If gateway complains about timestamp format, retry with milliseconds
            if (code == 400 && (body.contains("timestamp", ignoreCase = true) || body.contains("time", ignoreCase = true))) {
                val tsMillis = System.currentTimeMillis()
                val retryResult = executeSignedPost(url, buildPayload(tsMillis))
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
