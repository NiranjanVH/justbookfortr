package com.example.data.scanner

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class TickerVolumeGain(
    val symbol: String,
    val coinDcxPair: String,
    val quoteVolume: Double,
    val priceChangePercent: Double,
    val lastPrice: Double
)

data class TickerSelectionStats(
    val tickers: List<TickerVolumeGain>,
    val requestedSum: Int,
    val overlapCount: Int,
    val blockedSkippedCount: Int
)

data class CoinDcxFuturesTargetResult(
    val tickers: List<TickerVolumeGain>,
    val totalCoinDcxPairs: Int,
    val errorMessage: String? = null,
    val requestedSum: Int = tickers.size,
    val overlapCount: Int = 0,
    val blockedSkippedCount: Int = 0
)

class DmiScannerRepository(
    private val context: Context
) {
    private val TAG = "DmiScannerRepo"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    // Prefer Binance Futures 24hr ticker first, with Spot endpoints only as fallback
    // (always strictly filtered against active CoinDCX Futures symbols).
    private val ticker24hrEndpoints = listOf(
        "https://fapi.binance.com/fapi/v1/ticker/24hr",
        "https://data-api.binance.vision/api/v3/ticker/24hr",
        "https://api.binance.com/api/v3/ticker/24hr",
        "https://api1.binance.com/api/v3/ticker/24hr",
        "https://api2.binance.com/api/v3/ticker/24hr",
        "https://api3.binance.com/api/v3/ticker/24hr"
    )

    companion object {
        private val sharedSignals = MutableStateFlow<List<DmiSignalSetup>>(emptyList())
        @Volatile
        private var signalsLoaded = false

        internal fun selectTickersWithStats(
            allTickers: List<TickerVolumeGain>,
            config: ScannerConfig
        ): TickerSelectionStats {
            if (allTickers.isEmpty()) {
                return TickerSelectionStats(emptyList(), requestedSum = 0, overlapCount = 0, blockedSkippedCount = 0)
            }
            val blocked = config.blockedSymbols
            val eligibleTickers = if (blocked.isEmpty()) {
                allTickers
            } else {
                allTickers.filterNot {
                    com.example.data.engine.TrailingSlEngine.isSymbolExcluded(
                        positionSymbol = it.symbol,
                        positionPair = it.coinDcxPair,
                        excludedSymbols = blocked
                    )
                }
            }
            val blockedSkipped = (allTickers.size - eligibleTickers.size).coerceAtLeast(0)
            if (eligibleTickers.isEmpty()) {
                return TickerSelectionStats(emptyList(), requestedSum = 0, overlapCount = 0, blockedSkippedCount = blockedSkipped)
            }

            val modes = config.effectiveTargetModes
            if (modes.contains(ScanTargetMode.ALL_FUTURES)) {
                val sorted = eligibleTickers.sortedByDescending { it.quoteVolume }
                return TickerSelectionStats(
                    tickers = sorted,
                    requestedSum = sorted.size,
                    overlapCount = 0,
                    blockedSkippedCount = blockedSkipped
                )
            }

            val combined = mutableListOf<TickerVolumeGain>()
            for (mode in modes) {
                when (mode) {
                    ScanTargetMode.GAINERS_AND_LOSERS -> {
                        combined.addAll(
                            eligibleTickers.sortedByDescending { it.priceChangePercent }
                                .take(config.topGainersCount)
                        )
                        combined.addAll(
                            eligibleTickers.sortedBy { it.priceChangePercent }
                                .take(config.topLosersCount)
                        )
                    }
                    ScanTargetMode.TOP_GAINERS -> {
                        combined.addAll(
                            eligibleTickers.sortedByDescending { it.priceChangePercent }
                                .take(config.topGainersCount)
                        )
                    }
                    ScanTargetMode.TOP_LOSERS -> {
                        combined.addAll(
                            eligibleTickers.sortedBy { it.priceChangePercent }
                                .take(config.topLosersCount)
                        )
                    }
                    ScanTargetMode.TOP_VOLUME -> {
                        combined.addAll(
                            eligibleTickers.sortedByDescending { it.quoteVolume }
                                .take(config.topSymbolsCount)
                        )
                    }
                    ScanTargetMode.LOW_VOLUME -> {
                        combined.addAll(
                            eligibleTickers.filter { it.quoteVolume > 0.0 }
                                .sortedBy { it.quoteVolume }
                                .ifEmpty { eligibleTickers }
                                .take(config.topSymbolsCount)
                        )
                    }
                    ScanTargetMode.ALL_FUTURES -> {
                        combined.addAll(eligibleTickers.sortedByDescending { it.quoteVolume })
                    }
                }
            }
            val unique = combined.distinctBy { it.symbol }
            val overlap = (combined.size - unique.size).coerceAtLeast(0)
            return TickerSelectionStats(
                tickers = unique,
                requestedSum = combined.size,
                overlapCount = overlap,
                blockedSkippedCount = blockedSkipped
            )
        }

        internal fun selectTickersForConfig(
            allTickers: List<TickerVolumeGain>,
            config: ScannerConfig
        ): List<TickerVolumeGain> = selectTickersWithStats(allTickers, config).tickers

        internal fun selectSignalsForSymbol(
            symbol: String,
            coinDcxPair: String,
            lastPrice: Double,
            dayChangePercent: Double,
            timeframes: List<String>,
            tfDetails: List<TimeframeSignalDetail>,
            requireMultiTimeframeConfluence: Boolean,
            includePrimaryTimeframe: String?
        ): List<DmiSignalSetup> {
            if (tfDetails.isEmpty()) return emptyList()

            if (requireMultiTimeframeConfluence && timeframes.size >= 2) {
                // 1. Check Dual-TF Confluence first (strongest signal).
                // If this symbol confirms Dual-TF Confluence, emit ONLY the Confluence signal (no duplicate Primary TF).
                if (tfDetails.size >= 2) {
                    val allBullish = tfDetails.all { it.dmiStatus.startsWith("BULL") }
                    val allBearish = tfDetails.all { it.dmiStatus.startsWith("BEAR") }

                    if (allBullish || allBearish) {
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

                        return listOf(
                            DmiSignalSetup(
                                symbol = symbol,
                                coinDcxPair = coinDcxPair,
                                currentPrice = lastPrice,
                                timeframe = matchedTfs.joinToString(" + "),
                                dmiStatus = combinedStatus,
                                rsi = primaryDetail.rsi,
                                sl = primaryDetail.sl,
                                entryEma = primaryDetail.emaEntry,
                                emaPeriod = primaryDetail.emaPeriod,
                                tpPrice = primaryDetail.tpPrice,
                                calculatedSlPrice = primaryDetail.slPrice,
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
                        )
                    }
                }

                // 2. Only when Dual-TF Confluence did NOT confirm for this symbol, emit Primary single-TF if configured.
                if (!includePrimaryTimeframe.isNullOrBlank()) {
                    val primarySingle = tfDetails.firstOrNull {
                        it.timeframe.equals(includePrimaryTimeframe, ignoreCase = true)
                    }
                    if (primarySingle != null) {
                        return listOf(
                            DmiSignalSetup(
                                symbol = symbol,
                                coinDcxPair = coinDcxPair,
                                currentPrice = lastPrice,
                                timeframe = primarySingle.timeframe.uppercase(),
                                dmiStatus = primarySingle.dmiStatus,
                                rsi = primarySingle.rsi,
                                sl = primarySingle.sl,
                                entryEma = primarySingle.emaEntry,
                                emaPeriod = primarySingle.emaPeriod,
                                tpPrice = primarySingle.tpPrice,
                                calculatedSlPrice = primarySingle.slPrice,
                                adx = primarySingle.adx,
                                plusDi = primarySingle.plusDi,
                                minusDi = primarySingle.minusDi,
                                dayChangePercent = dayChangePercent,
                                extraAdxMatched = primarySingle.extraAdxMatched,
                                adxDelta1 = primarySingle.delta1,
                                adxDelta2 = primarySingle.delta2,
                                matchedTimeframes = listOf(primarySingle.timeframe.uppercase()),
                                timeframeDetails = listOf(primarySingle),
                                isConfluence = false
                            )
                        )
                    }
                }

                return emptyList()
            }

            // Single timeframe or confluence filter disabled:
            return tfDetails.map { detail ->
                DmiSignalSetup(
                    symbol = symbol,
                    coinDcxPair = coinDcxPair,
                    currentPrice = lastPrice,
                    timeframe = detail.timeframe.uppercase(),
                    dmiStatus = detail.dmiStatus,
                    rsi = detail.rsi,
                    sl = detail.sl,
                    entryEma = detail.emaEntry,
                    emaPeriod = detail.emaPeriod,
                    tpPrice = detail.tpPrice,
                    calculatedSlPrice = detail.slPrice,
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
        }
    }

    val signals: StateFlow<List<DmiSignalSetup>> = sharedSignals.asStateFlow()

    init {
        if (!signalsLoaded) {
            synchronized(DmiScannerRepository::class.java) {
                if (!signalsLoaded) {
                    val saved = try {
                        com.example.data.preferences.AppPreferences(context.applicationContext).getDiscoveredSignals()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (saved.isNotEmpty()) {
                        sharedSignals.value = saved
                    }
                    signalsLoaded = true
                }
            }
        }
    }

    /**
     * Plays a soft low-volume beep in normal mode, or vibrates gently in silent/vibrate mode.
     */
    suspend fun playSoundAlert() {
        SignalSoundAlertHelper.playDmiBeep(context)
    }

    /**
     * Normalizes a CoinDCX Futures contract identifier (e.g. "B-BTC_USDT", "B-1000PEPE_USDT", "I-BTC_INR")
     * into a standard USDT symbol (e.g. "BTCUSDT", "1000PEPEUSDT") for market matching.
     */
    internal fun normalizeCoinDcxPairToUsdtSymbol(pair: String): String {
        val trimmed = pair.trim().uppercase()
        if (trimmed.isEmpty()) return ""
        val withoutPrefix = if (trimmed.contains("-")) trimmed.substringAfter("-") else trimmed
        val clean = withoutPrefix.replace("_", "")
        return when {
            clean.endsWith("USDT") -> clean
            clean.endsWith("INR") -> clean.removeSuffix("INR") + "USDT"
            else -> clean + "USDT"
        }
    }

    /**
     * Fetches the active Futures contracts directly from CoinDCX Futures API.
     * Queries both USDT and INR margin modes and merges into normalizedSymbol -> coinDcxPair.
     * Prefers USDT-margined pairs when a symbol exists in both.
     */
    suspend fun fetchCoinDcxFuturesInstruments(): Map<String, String> = withContext(Dispatchers.IO) {
        val instrumentMap = linkedMapOf<String, String>()
        val urls = listOf(
            "https://api.coindcx.com/exchange/v1/derivatives/futures/data/active_instruments?margin_currency_short_name[]=USDT",
            "https://api.coindcx.com/exchange/v1/derivatives/futures/data/active_instruments?margin_currency_short_name[]=INR"
        )

        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache, no-store")
                    .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuCrypto/1.0)")
                    .get()
                    .build()

                val response = client.newCall(request).execute()
                if (!response.isSuccessful) {
                    Log.w(TAG, "CoinDCX active_instruments HTTP ${response.code} for $url")
                    continue
                }

                val body = response.body?.string()?.trim() ?: continue
                if (!body.startsWith("[")) continue

                val jsonArray = JSONArray(body)
                for (i in 0 until jsonArray.length()) {
                    val elem = jsonArray.opt(i)
                    var pairName = ""
                    var isActive = true

                    when (elem) {
                        is String -> {
                            pairName = elem.trim()
                        }
                        is JSONObject -> {
                            pairName = elem.optString("pair")
                                .ifBlank { elem.optString("coindcx_name") }
                                .ifBlank { elem.optString("symbol") }
                                .trim()
                            val status = elem.optString("status", "active")
                            val activeFlag = if (elem.has("active")) elem.optBoolean("active", true) else true
                            isActive = activeFlag && !status.equals("inactive", ignoreCase = true)
                        }
                    }

                    if (!isActive || pairName.isBlank()) continue

                    val normalized = normalizeCoinDcxPairToUsdtSymbol(pairName)
                    if (normalized.endsWith("USDT")) {
                        val existing = instrumentMap[normalized]
                        // Keep USDT pair as primary if already mapped, otherwise store
                        if (existing == null || (!existing.endsWith("_USDT") && pairName.endsWith("_USDT"))) {
                            instrumentMap[normalized] = pairName
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching CoinDCX active instruments from $url: ${e.message}")
            }
        }

        // Fallback to CoinDCX Futures real-time prices endpoint if active_instruments failed
        if (instrumentMap.isEmpty()) {
            val rtTickers = fetchCoinDcxFuturesRtTickers()
            for (ticker in rtTickers) {
                instrumentMap[ticker.symbol] = ticker.coinDcxPair
            }
        }

        instrumentMap
    }

    /**
     * Fetches live 24h Futures market stats directly from CoinDCX public Futures endpoint.
     * Fresh on every call (no constant/stale list).
     */
    private fun fetchCoinDcxFuturesRtTickers(): List<TickerVolumeGain> {
        val result = mutableListOf<TickerVolumeGain>()
        try {
            val request = Request.Builder()
                .url("https://public.coindcx.com/market_data/v3/current_prices/futures/rt")
                .header("Cache-Control", "no-cache, no-store")
                .header("Pragma", "no-cache")
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuCrypto/1.0)")
                .get()
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return emptyList()

            val body = response.body?.string()?.trim() ?: return emptyList()
            val root = JSONObject(body)
            val pricesObj = root.optJSONObject("prices") ?: root

            val keys = pricesObj.keys()
            while (keys.hasNext()) {
                val pairKey = keys.next()
                val info = pricesObj.optJSONObject(pairKey) ?: continue
                val normalized = normalizeCoinDcxPairToUsdtSymbol(pairKey)
                if (!normalized.endsWith("USDT")) continue

                val lastPrice = info.optDouble("ls", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                    ?: info.optDouble("mp", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                    ?: 0.0
                val rawVol = info.optDouble("v", 0.0).takeIf { !it.isNaN() && it > 0.0 } ?: 0.0
                val quoteVol = info.optDouble("qv", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                    ?: if (lastPrice > 0.0) rawVol * lastPrice else rawVol
                val changePct = info.optDouble("pc", Double.NaN).takeIf { !it.isNaN() }
                    ?: info.optDouble("p", Double.NaN).takeIf { !it.isNaN() }
                    ?: 0.0

                if (lastPrice > 0.0) {
                    result.add(
                        TickerVolumeGain(
                            symbol = normalized,
                            coinDcxPair = pairKey,
                            quoteVolume = quoteVol,
                            priceChangePercent = changePct,
                            lastPrice = lastPrice
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error fetching CoinDCX futures RT prices: ${e.message}")
        }
        return result
    }

    /**
     * Fetches Binance 24hr tickers and strictly filters them to the provided CoinDCX Futures symbol map.
     */
    private fun fetchBinance24hrTickersFiltered(
        coinDcxFuturesMap: Map<String, String>
    ): List<TickerVolumeGain> {
        for (url in ticker24hrEndpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache, no-store")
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
                    val coinDcxPair = coinDcxFuturesMap[symbol] ?: continue

                    val quoteVolume = (obj.optString("quoteVolume").toDoubleOrNull()
                        ?: obj.optDouble("quoteVolume", 0.0)).takeIf { !it.isNaN() } ?: 0.0
                    val priceChangePercent = (obj.optString("priceChangePercent").toDoubleOrNull()
                        ?: obj.optDouble("priceChangePercent", 0.0)).takeIf { !it.isNaN() } ?: 0.0
                    val lastPrice = (obj.optString("lastPrice").toDoubleOrNull()
                        ?: obj.optDouble("lastPrice", 0.0)).takeIf { !it.isNaN() } ?: 0.0

                    if (quoteVolume > 0) {
                        items.add(
                            TickerVolumeGain(
                                symbol = symbol,
                                coinDcxPair = coinDcxPair,
                                quoteVolume = quoteVolume,
                                priceChangePercent = priceChangePercent,
                                lastPrice = lastPrice
                            )
                        )
                    }
                }

                if (items.isNotEmpty()) {
                    return items
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching 24hr tickers from $url: ${e.message}, trying next endpoint")
            }
        }
        return emptyList()
    }

    /**
     * Resolves target symbols from live active CoinDCX Futures 24h market data (fresh each scan).
     * Uses CoinDCX Futures RT 24h change & volume as primary, supplemented by Binance Futures only when missing.
     */
    suspend fun getTargetTickers(config: ScannerConfig): CoinDcxFuturesTargetResult = coroutineScope {
        val instrumentsDeferred = async(Dispatchers.IO) { fetchCoinDcxFuturesInstruments() }
        val coinDcxRtDeferred = async(Dispatchers.IO) { fetchCoinDcxFuturesRtTickers() }

        val coinDcxMap = instrumentsDeferred.await()
        val coinDcxRtList = coinDcxRtDeferred.await()

        if (coinDcxMap.isEmpty()) {
            return@coroutineScope CoinDcxFuturesTargetResult(
                tickers = emptyList(),
                totalCoinDcxPairs = 0,
                errorMessage = "Failed to fetch CoinDCX Futures active instruments. Check internet connection."
            )
        }

        val mergedBySymbol = linkedMapOf<String, TickerVolumeGain>()

        // Primary: Live CoinDCX Futures 24h change & price feed filtered to active instruments
        for (rt in coinDcxRtList) {
            val officialPair = coinDcxMap[rt.symbol] ?: continue
            val existing = mergedBySymbol[rt.symbol]
            // Prefer USDT-margined entry if both USDT and INR exist
            if (existing == null || (!existing.coinDcxPair.endsWith("_USDT") && officialPair.endsWith("_USDT"))) {
                mergedBySymbol[rt.symbol] = rt.copy(coinDcxPair = officialPair)
            }
        }

        // Secondary enrichment: fill missing quoteVolume or missing CoinDCX active contracts from Binance Futures
        val needsEnrichment = mergedBySymbol.isEmpty() ||
            mergedBySymbol.values.any { it.quoteVolume <= 0.0 } ||
            mergedBySymbol.size < coinDcxMap.size
        if (needsEnrichment) {
            val binanceFiltered = withContext(Dispatchers.IO) {
                fetchBinance24hrTickersFiltered(coinDcxMap)
            }
            for (bTicker in binanceFiltered) {
                val existing = mergedBySymbol[bTicker.symbol]
                if (existing == null) {
                    mergedBySymbol[bTicker.symbol] = bTicker
                } else if (existing.quoteVolume <= 0.0 && bTicker.quoteVolume > 0.0) {
                    mergedBySymbol[bTicker.symbol] = existing.copy(quoteVolume = bTicker.quoteVolume)
                }
            }
        }

        val coinDcxTickers = mergedBySymbol.values.toList()
        if (coinDcxTickers.isEmpty()) {
            return@coroutineScope CoinDcxFuturesTargetResult(
                tickers = emptyList(),
                totalCoinDcxPairs = coinDcxMap.size,
                errorMessage = "Failed to fetch 24h market data for CoinDCX Futures symbols."
            )
        }

        val stats = selectTickersWithStats(coinDcxTickers, config)

        CoinDcxFuturesTargetResult(
            tickers = stats.tickers,
            totalCoinDcxPairs = coinDcxMap.size,
            requestedSum = stats.requestedSum,
            overlapCount = stats.overlapCount,
            blockedSkippedCount = stats.blockedSkippedCount
        )
    }

    /**
     * Fetches recent kline candles for a CoinDCX Futures symbol and interval.
     * Tries Binance Futures first, then Spot mirrors, and falls back to CoinDCX public candles
     * if the contract is CoinDCX-specific.
     */
    suspend fun getKlines(
        symbol: String,
        coinDcxPair: String,
        interval: String,
        limit: Int = 200
    ): List<KlineCandle> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://fapi.binance.com/fapi/v1/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://data-api.binance.vision/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api1.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api2.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
            "https://api3.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit"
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

        // Fallback to CoinDCX public market_data candles for this pair
        if (coinDcxPair.isNotBlank()) {
            val coinDcxCandles = fetchCoinDcxCandles(coinDcxPair, interval, limit)
            if (coinDcxCandles.isNotEmpty()) {
                return@withContext coinDcxCandles
            }
        }

        emptyList()
    }

    private fun fetchCoinDcxCandles(
        pair: String,
        interval: String,
        limit: Int
    ): List<KlineCandle> {
        return try {
            val request = Request.Builder()
                .url("https://public.coindcx.com/market_data/candles?pair=$pair&interval=$interval&limit=$limit")
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile; AnuCrypto/1.0)")
                .get()
                .build()
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return emptyList()

            val body = response.body?.string()?.trim() ?: return emptyList()
            if (!body.startsWith("[")) return emptyList()

            val jsonArray = JSONArray(body)
            val candles = mutableListOf<KlineCandle>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                val time = obj.optLong("time", 0L)
                val open = obj.optDouble("open", -1.0)
                val high = obj.optDouble("high", -1.0)
                val low = obj.optDouble("low", -1.0)
                val close = obj.optDouble("close", -1.0)
                val volume = obj.optDouble("volume", 0.0).takeIf { !it.isNaN() } ?: 0.0
                if (time > 0L && open > 0 && high > 0 && low > 0 && close > 0) {
                    val computedCloseTime = time + DmiScannerEngine.intervalToMs(interval) - 1L
                    candles.add(
                        KlineCandle(
                            openTime = time,
                            open = open,
                            high = high,
                            low = low,
                            close = close,
                            volume = volume,
                            closeTime = computedCloseTime
                        )
                    )
                }
            }
            // Ensure chronological order (oldest first)
            candles.sortedBy { it.openTime }
        } catch (e: Exception) {
            Log.w(TAG, "CoinDCX candles fallback failed for $pair: ${e.message}")
            emptyList()
        }
    }

    /**
     * Scans a single CoinDCX Futures symbol using v2.py 15m signaling formulas ONLY
     * (backtest, TSL swings, and LTF trail excluded).
     * Fetches up to 1000 15m candles (~10.4 days) so 7-day rolling VWAP (672 bars) is fully populated.
     *
     * Previous multi-TF DMI/RSI/ADX scan logic is preserved below as a TEMPORARY COMMENT.
     */
    suspend fun scanSymbol(
        symbol: String,
        coinDcxPair: String,
        timeframes: List<String> = listOf(DmiScannerEngine.V2_INTERVAL),
        config: ScannerConfig,
        dayChangePercent: Double = 0.0,
        scheduledConfig: ScheduledScanConfig = ScheduledScanConfig(),
        ruleOverride: ScheduleRule? = null,
        includePrimaryTimeframe: String? = null
    ): List<DmiSignalSetup> = withContext(Dispatchers.IO) {
        if (config.blockedSymbols.isNotEmpty() &&
            com.example.data.engine.TrailingSlEngine.isSymbolExcluded(
                positionSymbol = symbol,
                positionPair = coinDcxPair,
                excludedSymbols = config.blockedSymbols
            )
        ) {
            return@withContext emptyList()
        }
        val tf = DmiScannerEngine.V2_INTERVAL
        val fetchLimit = config.klineLimit.coerceIn(700, 1000)
        val candles = getKlines(symbol, coinDcxPair, tf, fetchLimit)
        if (candles.size < 35) return@withContext emptyList()

        val eval = DmiScannerEngine.evaluateV2Signal(
            candles = candles,
            usePercentAtr = config.v2UsePercentAtr,
            atrPctMin = config.v2AtrPctMin,
            atrDiffPctMin = config.v2AtrDiffPctMin,
            tpPercent = config.v2TpPercent,
            diLen = config.dmiPeriod,
            adxLen = config.adxPeriod,
            dropFormingCandle = true,
            adxCrossMin = config.v2AdxCrossMin,
            crossDiDiffMin = config.v2CrossDiDiffMin,
            crossDiMinC0 = config.v2CrossDiMinC0,
            kissAdxMin = config.v2KissAdxMin,
            kissDiMinC0 = config.v2KissDiMinC0
        )

        if (!eval.hasSignal) return@withContext emptyList()

        val liveClose = candles.last().close.takeIf { it > 0.0 } ?: eval.closePrice
        val anchorPrice = if (eval.entryPrice > 0.0) eval.entryPrice else eval.closePrice
        val swingSlPrice = eval.swingSl
        val tpPrice = eval.tpPrice

        val detail = TimeframeSignalDetail(
            timeframe = tf,
            dmiStatus = eval.signalNames,
            rsi = 0.0,
            sl = swingSlPrice,
            adx = eval.adx,
            plusDi = eval.plusDi,
            minusDi = eval.minusDi,
            emaEntry = anchorPrice,
            emaPeriod = 20,
            tpPrice = tpPrice,
            slPrice = swingSlPrice,
            signalCode = eval.signalCode,
            anchorLabel = eval.anchor.label,
            anchorDiffPct = eval.anchor.diffPct,
            atr = eval.atr,
            atrDiff = eval.atrDiff,
            atrPct = eval.atrPct,
            swingSl = swingSlPrice,
            ema20 = eval.ema20,
            ema50 = eval.ema50,
            ema100 = eval.ema100,
            vwap1w = eval.vwap1w,
            candleTimeIst = eval.candleTimeIst
        )

        listOf(
            DmiSignalSetup(
                symbol = symbol,
                coinDcxPair = coinDcxPair,
                currentPrice = liveClose,
                timeframe = tf.uppercase(),
                dmiStatus = eval.signalNames,
                rsi = 0.0,
                sl = swingSlPrice,
                entryEma = anchorPrice,
                emaPeriod = 20,
                tpPrice = tpPrice,
                calculatedSlPrice = swingSlPrice,
                adx = eval.adx,
                plusDi = eval.plusDi,
                minusDi = eval.minusDi,
                dayChangePercent = dayChangePercent,
                matchedTimeframes = listOf(tf.uppercase()),
                timeframeDetails = listOf(detail),
                isConfluence = false,
                signalCode = eval.signalCode,
                anchorLabel = eval.anchor.label,
                anchorDiffPct = eval.anchor.diffPct,
                atr = eval.atr,
                atrDiff = eval.atrDiff,
                atrPct = eval.atrPct,
                swingSl = swingSlPrice,
                ema20 = eval.ema20,
                ema50 = eval.ema50,
                ema100 = eval.ema100,
                vwap1w = eval.vwap1w,
                candleTimeIst = eval.candleTimeIst,
                isV2Signal = true
            )
        )

        /*
        // =========================================================================
        // TEMPORARY COMMENT: Previous multi-timeframe DMI/RSI/ADX scanSymbol logic
        // replaced by v2.py 15m formulas above.
        // =========================================================================
        val tfDetails = mutableListOf<TimeframeSignalDetail>()
        var lastPrice = 0.0

        for (tf in timeframes) {
            val emaPeriod = (ruleOverride?.emaPeriod ?: scheduledConfig.getEmaPeriodForTimeframe(tf)).coerceIn(2, 500)
            val tpPct = ruleOverride?.tpPercent ?: scheduledConfig.tpPercent
            val slPct = ruleOverride?.slPercent ?: scheduledConfig.slPercent
            val slMode = ruleOverride?.slReferenceMode ?: scheduledConfig.slReferenceMode
            val fetchLimit = maxOf(config.klineLimit, emaPeriod + 50).coerceAtMost(500)

            val candles = getKlines(symbol, coinDcxPair, tf, fetchLimit)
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
                val emaEntry = DmiScannerEngine.calcEma(candles.map { it.close }, emaPeriod)
                val isBull = eval.status.startsWith("BULL")
                val tpPrice = if (isBull) {
                    emaEntry * (1.0 + tpPct / 100.0)
                } else {
                    emaEntry * (1.0 - tpPct / 100.0)
                }
                val slPrice = when (slMode) {
                    SlReferenceMode.FROM_EMA_ENTRY -> if (isBull) {
                        emaEntry * (1.0 - slPct / 100.0)
                    } else {
                        emaEntry * (1.0 + slPct / 100.0)
                    }
                    SlReferenceMode.FROM_DMI_SL -> if (isBull) {
                        eval.sl * (1.0 - slPct / 100.0)
                    } else {
                        eval.sl * (1.0 + slPct / 100.0)
                    }
                }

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
                        delta2 = eval.delta2,
                        emaEntry = emaEntry,
                        emaPeriod = emaPeriod,
                        tpPrice = tpPrice,
                        slPrice = slPrice
                    )
                )
            }
        }

        selectSignalsForSymbol(
            symbol = symbol,
            coinDcxPair = coinDcxPair,
            lastPrice = lastPrice,
            dayChangePercent = dayChangePercent,
            timeframes = timeframes,
            tfDetails = tfDetails,
            requireMultiTimeframeConfluence = config.requireMultiTimeframeConfluence,
            includePrimaryTimeframe = includePrimaryTimeframe
        )
        */
    }

    fun addDiscoveredSignals(newSignals: List<DmiSignalSetup>) {
        if (newSignals.isEmpty()) return
        val updated = synchronized(DmiScannerRepository::class.java) {
            val current = sharedSignals.value.toMutableList()
            for (signal in newSignals) {
                val sigDate = signal.timestampIst.take(10)
                val sigConfluence = signal.isConfluence || signal.matchedTimeframes.size >= 2 || signal.timeframe.contains("+")
                val hasStrongerConfluenceSameDay = !sigConfluence && current.any {
                    it.symbol.equals(signal.symbol, ignoreCase = true) &&
                        it.timestampIst.take(10) == sigDate &&
                        (it.isConfluence || it.matchedTimeframes.size >= 2 || it.timeframe.contains("+"))
                }
                if (hasStrongerConfluenceSameDay) continue

                if (sigConfluence) {
                    current.removeAll {
                        it.symbol.equals(signal.symbol, ignoreCase = true) &&
                            it.timestampIst.take(10) == sigDate
                    }
                } else {
                    current.removeAll {
                        it.symbol.equals(signal.symbol, ignoreCase = true) &&
                            it.timeframe.equals(signal.timeframe, ignoreCase = true)
                    }
                }
                current.add(0, signal)
            }
            val trimmed = current.take(100)
            sharedSignals.value = trimmed
            trimmed
        }
        try {
            com.example.data.preferences.AppPreferences(context.applicationContext).saveDiscoveredSignals(updated)
        } catch (_: Exception) {
            // ignore
        }
    }

    fun clearSignals() {
        sharedSignals.value = emptyList()
        try {
            com.example.data.preferences.AppPreferences(context.applicationContext).saveDiscoveredSignals(emptyList())
        } catch (_: Exception) {
            // ignore
        }
    }
}
