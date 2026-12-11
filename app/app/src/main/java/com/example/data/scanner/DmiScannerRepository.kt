package com.example.data.scanner

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

data class TickerVolumeGain(
    val symbol: String,
    val quoteVolume: Double,
    val priceChangePercent: Double,
    val lastPrice: Double
)

class DmiScannerRepository(
    private val context: Context
) {
    private val TAG = "DmiScannerRepo"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val ticker24hrEndpoints = listOf(
        "https://data-api.binance.vision/api/v3/ticker/24hr",
        "https://api.binance.com/api/v3/ticker/24hr",
        "https://api1.binance.com/api/v3/ticker/24hr",
        "https://api2.binance.com/api/v3/ticker/24hr",
        "https://api3.binance.com/api/v3/ticker/24hr",
        "https://fapi.binance.com/fapi/v1/ticker/24hr"
    )

    private val _signals = MutableStateFlow<List<DmiSignalSetup>>(emptyList())
    val signals: StateFlow<List<DmiSignalSetup>> = _signals.asStateFlow()

    private var toneGenerator: ToneGenerator? = null

    init {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
        } catch (e: Exception) {
            Log.w(TAG, "ToneGenerator init failed: ${e.message}")
        }
    }

    /**
     * Plays audio beep alert 3 times (frequency tone @ 1000Hz, 300ms) matching python winsound / print('\a').
     */
    suspend fun playSoundAlert() = withContext(Dispatchers.Default) {
        try {
            for (i in 0 until 3) {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 300)
                delay(350)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing sound alert", e)
        }
    }

    /**
     * Fetches all 24hr tickers with resilient multi-endpoint fallback.
     */
    suspend fun getAll24hrTickers(): List<TickerVolumeGain> = withContext(Dispatchers.IO) {
        for (url in ticker24hrEndpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) AnuCrypto/1.0")
                    .get()
                    .build()
                val response = client.newCall(request).execute()

                if (!response.isSuccessful) {
                    Log.w(TAG, "Failed fetching 24hr tickers from $url: HTTP ${response.code}, trying next endpoint")
                    continue
                }

                val body = response.body?.string() ?: continue
                val jsonArray = JSONArray(body)

                val items = mutableListOf<TickerVolumeGain>()
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val symbol = obj.optString("symbol", "")
                    val quoteVolume = obj.optString("quoteVolume").toDoubleOrNull() ?: obj.optDouble("quoteVolume", 0.0)
                    val priceChangePercent = obj.optString("priceChangePercent").toDoubleOrNull() ?: obj.optDouble("priceChangePercent", 0.0)
                    val lastPrice = obj.optString("lastPrice").toDoubleOrNull() ?: obj.optDouble("lastPrice", 0.0)

                    if (symbol.endsWith("USDT") && quoteVolume > 0) {
                        items.add(
                            TickerVolumeGain(
                                symbol = symbol,
                                quoteVolume = quoteVolume,
                                priceChangePercent = priceChangePercent,
                                lastPrice = lastPrice
                            )
                        )
                    }
                }

                if (items.isNotEmpty()) {
                    return@withContext items
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching 24hr tickers from $url: ${e.message}, trying next endpoint")
            }
        }
        emptyList()
    }

    /**
     * Resolves target symbols based on ScannerConfig (Top Volume, Top Gainers, Top Losers, Gainers & Losers).
     */
    suspend fun getTargetTickers(config: ScannerConfig): List<TickerVolumeGain> = withContext(Dispatchers.IO) {
        val allTickers = getAll24hrTickers()
        if (allTickers.isEmpty()) return@withContext emptyList()

        when (config.scanTargetMode) {
            ScanTargetMode.TOP_VOLUME -> {
                allTickers.sortedByDescending { it.quoteVolume }
                    .take(config.topSymbolsCount)
            }
            ScanTargetMode.TOP_GAINERS -> {
                allTickers.sortedByDescending { it.priceChangePercent }
                    .take(config.topGainersCount)
            }
            ScanTargetMode.TOP_LOSERS -> {
                allTickers.sortedBy { it.priceChangePercent }
                    .take(config.topLosersCount)
            }
            ScanTargetMode.GAINERS_AND_LOSERS -> {
                val gainers = allTickers.sortedByDescending { it.priceChangePercent }
                    .take(config.topGainersCount)
                val losers = allTickers.sortedBy { it.priceChangePercent }
                    .take(config.topLosersCount)
                (gainers + losers).distinctBy { it.symbol }
            }
        }
    }

    /**
     * Fetches recent kline candles for symbol and interval with resilient multi-endpoint fallback.
     */
    suspend fun getKlines(
        symbol: String,
        interval: String,
        limit: Int = 200
    ): List<KlineCandle> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api1.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api2.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api3.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://fapi.binance.com/fapi/v1/klines?symbol=$symbol&interval=$interval&limit=$limit"
        )

        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) AnuCrypto/1.0")
                    .get()
                    .build()
                val response = client.newCall(request).execute()

                if (!response.isSuccessful) {
                    continue
                }

                val body = response.body?.string() ?: continue
                val jsonArray = JSONArray(body)
                val candles = mutableListOf<KlineCandle>()

                for (i in 0 until jsonArray.length()) {
                    val candleArray = jsonArray.getJSONArray(i)
                    val openTime = candleArray.getLong(0)
                    val open = candleArray.getString(1).toDoubleOrNull() ?: continue
                    val high = candleArray.getString(2).toDoubleOrNull() ?: continue
                    val low = candleArray.getString(3).toDoubleOrNull() ?: continue
                    val close = candleArray.getString(4).toDoubleOrNull() ?: continue
                    val volume = candleArray.getString(5).toDoubleOrNull() ?: 0.0
                    val closeTime = candleArray.getLong(6)

                    candles.add(
                        KlineCandle(
                            openTime = openTime,
                            open = open,
                            high = high,
                            low = low,
                            close = close,
                            volume = volume,
                            closeTime = closeTime
                        )
                    )
                }

                if (candles.isNotEmpty()) {
                    return@withContext candles
                }
            } catch (e: Exception) {
                // Try next endpoint
            }
        }
        emptyList()
    }

    /**
     * Scans a single symbol across the provided timeframes.
     * Evaluates configurable extra_adx acceleration conditions and multi-timeframe confluence.
     */
    suspend fun scanSymbol(
        symbol: String,
        timeframes: List<String>,
        config: ScannerConfig,
        dayChangePercent: Double = 0.0
    ): List<DmiSignalSetup> = withContext(Dispatchers.IO) {
        val tfDetails = mutableListOf<TimeframeSignalDetail>()
        var lastPrice = 0.0

        for (tf in timeframes) {
            val candles = getKlines(symbol, tf, config.klineLimit)
            if (candles.size < 50) continue

            lastPrice = candles.last().close
            val eval = DmiScannerEngine.evaluateDmiSignal(
                candles = candles,
                period = config.dmiPeriod,
                adxPeriod = config.adxPeriod,
                adxMin = config.adxMin,
                extraAdxEnabled = config.extraAdxEnabled,
                extraAdxDelta1 = config.extraAdxDelta1,
                extraAdxDelta2 = config.extraAdxDelta2,
                extraAdxRequireBothCandles = config.extraAdxRequireBothCandles,
                extraAdxAsStrictFilter = config.extraAdxAsStrictFilter
            )

            if (eval.status != "NONE") {
                tfDetails.add(
                    TimeframeSignalDetail(
                        timeframe = tf,
                        dmiStatus = eval.status,
                        rsi = eval.rsi,
                        sl = eval.sl,
                        adx = eval.adx,
                        plusDi = eval.plusDi,
                        minusDi = eval.minusDi,
                        extraAdxMatched = eval.extraAdxMatched,
                        delta1 = eval.delta1,
                        delta2 = eval.delta2
                    )
                )
            }
        }

        if (tfDetails.isEmpty()) return@withContext emptyList()

        // Multi-timeframe confluence check:
        if (config.requireMultiTimeframeConfluence && timeframes.size >= 2) {
            val minRequired = if (timeframes.size == 2) 2 else 2
            if (tfDetails.size < minRequired) {
                return@withContext emptyList()
            }

            // Check if all detected signals share the same direction (all Bullish or all Bearish)
            val allBullish = tfDetails.all { it.dmiStatus.startsWith("BULL") }
            val allBearish = tfDetails.all { it.dmiStatus.startsWith("BEAR") }

            if (!allBullish && !allBearish) {
                return@withContext emptyList()
            }

            // Combined confluence setup
            val hasSuper = tfDetails.any { it.dmiStatus.endsWith("$") }
            val combinedStatus = if (allBullish) {
                if (hasSuper) "BULL$" else "BULLISH"
            } else {
                if (hasSuper) "BEAR$" else "BEARISH"
            }

            val matchedTfs = tfDetails.map { it.timeframe.uppercase() }
            val primaryDetail = tfDetails.maxByOrNull { detail ->
                when (detail.timeframe.lowercase()) {
                    "1d" -> 4
                    "4h" -> 3
                    "1h" -> 2
                    "15m" -> 1
                    else -> 0
                }
            } ?: tfDetails.first()

            val combinedSetup = DmiSignalSetup(
                symbol = symbol,
                currentPrice = lastPrice,
                timeframe = matchedTfs.joinToString(" + "),
                dmiStatus = combinedStatus,
                rsi = primaryDetail.rsi,
                sl = primaryDetail.sl,
                adx = primaryDetail.adx,
                plusDi = primaryDetail.plusDi,
                minusDi = primaryDetail.minusDi,
                dayChangePercent = dayChangePercent,
                extraAdxMatched = primaryDetail.extraAdxMatched,
                adxDelta1 = primaryDetail.delta1,
                adxDelta2 = primaryDetail.delta2,
                matchedTimeframes = matchedTfs,
                timeframeDetails = tfDetails,
                isConfluence = true
            )

            return@withContext listOf(combinedSetup)
        }

        // Single timeframe or confluence filter disabled:
        val individualSetups = tfDetails.map { detail ->
            DmiSignalSetup(
                symbol = symbol,
                currentPrice = lastPrice,
                timeframe = detail.timeframe.uppercase(),
                dmiStatus = detail.dmiStatus,
                rsi = detail.rsi,
                sl = detail.sl,
                adx = detail.adx,
                plusDi = detail.plusDi,
                minusDi = detail.minusDi,
                dayChangePercent = dayChangePercent,
                extraAdxMatched = detail.extraAdxMatched,
                adxDelta1 = detail.delta1,
                adxDelta2 = detail.delta2,
                matchedTimeframes = listOf(detail.timeframe.uppercase()),
                timeframeDetails = listOf(detail),
                isConfluence = false
            )
        }

        individualSetups
    }

    fun addDiscoveredSignals(newSignals: List<DmiSignalSetup>) {
        if (newSignals.isEmpty()) return
        val current = _signals.value.toMutableList()

        for (signal in newSignals) {
            current.removeAll { it.symbol == signal.symbol }
            current.add(0, signal)
        }

        _signals.value = current.take(200)
    }

    fun clearSignals() {
        _signals.value = emptyList()
    }
}
