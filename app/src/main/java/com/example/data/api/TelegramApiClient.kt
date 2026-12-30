package com.example.data.api

import android.util.Log
import com.example.data.scanner.QueuedTelegramSignal
import com.example.data.scanner.ScheduledScanConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

object TelegramApiClient {

    private const val TAG = "TelegramApiClient"
    private const val MAX_MESSAGE_CHARS = 3800

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun sendMessage(
        botToken: String,
        chatId: String,
        text: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanToken = botToken.trim()
        val cleanChatId = chatId.trim()

        if (cleanToken.isBlank() || cleanChatId.isBlank()) {
            return@withContext Result.failure(
                Exception("Telegram Bot Token and Chat ID are required.")
            )
        }

        try {
            val url = "https://api.telegram.org/bot$cleanToken/sendMessage"
            val payload = JSONObject().apply {
                put("chat_id", cleanChatId)
                put("text", text)
                put("parse_mode", "HTML")
                put("disable_web_page_preview", true)
            }

            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            val body = response.body?.string().orEmpty()

            if (!response.isSuccessful) {
                val description = try {
                    JSONObject(body).optString("description", body)
                } catch (_: Exception) {
                    body
                }
                return@withContext Result.failure(
                    Exception("Telegram HTTP ${response.code}: $description")
                )
            }

            val ok = try {
                JSONObject(body).optBoolean("ok", true)
            } catch (_: Exception) {
                true
            }
            if (!ok) {
                return@withContext Result.failure(Exception("Telegram API error: $body"))
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send Telegram message", e)
            Result.failure(e)
        }
    }

    suspend fun sendSignalsBatch(
        botToken: String,
        chatId: String,
        signals: List<QueuedTelegramSignal>,
        config: ScheduledScanConfig
    ): Result<Int> {
        if (signals.isEmpty()) return Result.success(0)

        val chunks = buildSignalMessageChunks(signals, config)
        for (chunk in chunks) {
            val res = sendMessage(botToken, chatId, chunk)
            if (res.isFailure) {
                return Result.failure(res.exceptionOrNull() ?: Exception("Telegram send failed"))
            }
        }
        return Result.success(signals.size)
    }

    internal fun buildSignalMessageChunks(
        signals: List<QueuedTelegramSignal>,
        config: ScheduledScanConfig
    ): List<String> {
        if (signals.isEmpty()) return emptyList()

        // Group signals by originating Schedule Slot (or Live Scanner) so each slot gets its own clear Telegram message
        val groupedBySource = signals.groupBy { sig ->
            when {
                sig.ruleId.isNotBlank() -> "rule:${sig.ruleId}"
                sig.ruleSlotNumber > 0 -> "slot:${sig.ruleSlotNumber}:${sig.ruleLabel}"
                sig.ruleLabel.isNotBlank() -> "label:${sig.ruleLabel}"
                else -> "default"
            }
        }

        val chunks = mutableListOf<String>()
        for ((_, groupSignals) in groupedBySource) {
            chunks.addAll(buildGroupChunks(groupSignals, config))
        }
        return chunks
    }

    private fun buildGroupChunks(
        groupSignals: List<QueuedTelegramSignal>,
        config: ScheduledScanConfig
    ): List<String> {
        val sample = groupSignals.first()
        val uniqueTfs = groupSignals.map { it.timeframe.uppercase(Locale.US) }.distinct()
            .joinToString(", ")
            .ifBlank { config.scheduledTimeframe.uppercase(Locale.US) }

        val sourceTitle = formatSlotTitle(sample)
        val scheduleInfo = sample.ruleFrequency.ifBlank {
            if (sample.ruleLabel.equals("Live Scanner", ignoreCase = true)) "Manual / Auto-Loop" else config.formattedTimeIst
        }
        val listSummary = sample.ruleTargetSummary
        val sentAt = sample.timestampIst.substringAfter(" ", sample.timestampIst).ifBlank { "" }

        val header = buildString {
            appendLine("⚡ <b>CoinDCX DMI Signals — ${escapeHtml(sourceTitle)}</b>")
            appendLine("🕒 <b>Schedule:</b> ${escapeHtml(scheduleInfo)} | <b>TF:</b> ${escapeHtml(uniqueTfs)} | <b>EMA:</b> ${sample.emaPeriod}")
            if (listSummary.isNotBlank()) {
                appendLine("🎯 <b>List:</b> ${escapeHtml(listSummary)}")
            }
            val timeSuffix = if (sentAt.isNotBlank()) " | $sentAt IST" else ""
            appendLine("📦 <b>Signals:</b> ${groupSignals.size}$timeSuffix")
            appendLine()
        }

        val chunks = mutableListOf<String>()
        val currentBuilder = StringBuilder(header)

        groupSignals.forEachIndexed { index, sig ->
            val block = buildString {
                val dirEmoji = if (sig.signalType == "LONG") "🟢" else "🔴"
                val itemSource = formatSlotBadge(sig)
                val badge = sig.signalCode.ifBlank { sig.dmiStatus }
                val anchorText = if (sig.anchorLabel.isNotBlank()) {
                    "${sig.anchorLabel} (${String.format(Locale.US, "%+.2f%%", sig.anchorDiffPct)})"
                } else {
                    "EMA ${sig.emaPeriod}"
                }
                appendLine("$dirEmoji <b>${index + 1}. ${escapeHtml(sig.symbol)}</b> (${escapeHtml(sig.coinDcxPair.ifBlank { sig.symbol })})")
                appendLine("   • Signal: <b>${escapeHtml(sig.signalType)} [$badge]</b> (${escapeHtml(sig.dmiStatus)}) • TF: <b>${escapeHtml(sig.timeframe.uppercase(Locale.US))}</b>")
                appendLine("   • Source: <b>${escapeHtml(itemSource)}</b>")
                if (sig.candleTimeIst.isNotBlank()) {
                    appendLine("   • Candle: ${escapeHtml(sig.candleTimeIst)}")
                }
                appendLine("   • Limit Entry ($anchorText): <code>${formatPrice(sig.entryEma)}</code>")
                if (sig.tpPrice > 0.0) {
                    appendLine("   • Target (TP ${formatPct(sig.tpPercent)}%): <code>${formatPrice(sig.tpPrice)}</code>")
                }
                val slDisplay = if (sig.slPrice > 0.0) formatPrice(sig.slPrice) else "NA"
                val slLabel = if (sig.signalCode.isNotBlank()) "Swing SL" else "Stop Loss (SL ${formatPct(sig.slPercent)}%)"
                appendLine("   • $slLabel: <code>$slDisplay</code>")
                val metricsLine = if (sig.signalCode.isNotBlank()) {
                    "Live: ${formatPrice(sig.currentPrice)} | 24h: ${String.format(Locale.US, "%+.1f%%", sig.dayChangePercent)} | ADX: ${String.format(Locale.US, "%.1f", sig.adx)} | +DI: ${String.format(Locale.US, "%.1f", sig.plusDi)} -DI: ${String.format(Locale.US, "%.1f", sig.minusDi)} | ATR: ${String.format(Locale.US, "%.2f%%", sig.atrPct)}"
                } else {
                    "Live: ${formatPrice(sig.currentPrice)} | 24h: ${String.format(Locale.US, "%+.1f%%", sig.dayChangePercent)} | ADX: ${String.format(Locale.US, "%.1f", sig.adx)} | RSI: ${String.format(Locale.US, "%.1f", sig.rsi)}"
                }
                appendLine("   • $metricsLine")
                appendLine()
            }

            if (currentBuilder.length + block.length > MAX_MESSAGE_CHARS && currentBuilder.length > header.length) {
                chunks.add(currentBuilder.toString().trimEnd())
                currentBuilder.clear()
                currentBuilder.append(header)
            }
            currentBuilder.append(block)
        }

        if (currentBuilder.isNotEmpty()) {
            chunks.add(currentBuilder.toString().trimEnd())
        }
        return chunks
    }

    private fun formatSlotTitle(sig: QueuedTelegramSignal): String {
        val label = sig.ruleLabel.trim()
        return when {
            sig.ruleSlotNumber > 0 && label.isNotBlank() -> "Slot #${sig.ruleSlotNumber}: $label"
            sig.ruleSlotNumber > 0 -> "Slot #${sig.ruleSlotNumber}"
            label.isNotBlank() -> label
            else -> "Scheduled Scan"
        }
    }

    private fun formatSlotBadge(sig: QueuedTelegramSignal): String {
        val base = formatSlotTitle(sig)
        val freq = sig.ruleFrequency.trim()
        return if (freq.isNotBlank()) "$base ($freq)" else base
    }

    private fun escapeHtml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun formatPct(value: Double): String {
        return if (value % 1.0 == 0.0) {
            String.format(Locale.US, "%.1f", value)
        } else {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    private fun formatPrice(price: Double): String {
        return when {
            price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
            price >= 1.0 -> String.format(Locale.US, "%.4f", price)
            price >= 0.001 -> String.format(Locale.US, "%.6f", price)
            else -> String.format(Locale.US, "%.8f", price)
        }
    }
}
