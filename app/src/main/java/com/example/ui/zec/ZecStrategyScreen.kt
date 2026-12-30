package com.example.ui.zec

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.scanner.ZecActiveOrderInfo
import com.example.data.scanner.ZecEmaEvaluation
import com.example.data.scanner.ZecLogEntry
import com.example.data.scanner.ZecStrategyConfig
import com.example.data.scanner.ZecStrategyStatus
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CardBorderDark
import com.example.ui.theme.CoralRed
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.TextTertiaryDark
import java.util.Locale

@Composable
fun ZecStrategyScreen(
    viewModel: ZecStrategyViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsState()
    val status by viewModel.status.collectAsState()
    val feedback by viewModel.feedback.collectAsState()
    var showSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        feedback?.let { (ok, msg) ->
            Toast.makeText(context, msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            viewModel.clearFeedback()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ZecControlCard(
                config = config,
                status = status,
                onToggleAutoOrder = viewModel::toggleAutoOrder,
                onToggleMonitor = viewModel::toggleMonitor,
                onToggleSound = viewModel::toggleSound,
                onToggleTelegram = viewModel::toggleTelegram,
                onSaveConfig = { updated ->
                    viewModel.saveConfig(updated)
                    Toast.makeText(context, "Auto-transfer updated", Toast.LENGTH_SHORT).show()
                },
                onCheckNow = viewModel::checkNow,
                onOpenSettings = { showSettingsDialog = true },
                onCancelOrders = viewModel::cancelOpenOrders
            )
        }

        item {
            ZecSignalCard(
                eval = status.latestEval,
                config = config
            )
        }

        item {
            ZecExposureCard(
                hasOpenPosition = status.hasOpenPosition,
                openPositionSummary = status.openPositionSummary,
                activeOrder = status.activeOrder,
                onCancelOrders = viewModel::cancelOpenOrders
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "ZEC ACTIVITY LOG",
                        color = TextSecondaryDark,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceVariantDark,
                        border = BorderStroke(1.dp, CardBorderDark)
                    ) {
                        Text(
                            text = status.logs.size.toString(),
                            color = EmeraldNeon,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (status.logs.isNotEmpty()) {
                    IconButton(
                        onClick = viewModel::clearLogs,
                        modifier = Modifier.testTag("zec_clear_logs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear ZEC logs",
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (status.logs.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Text(
                        text = "No ZEC 1m EMA100 events logged yet. Tap Check Now or keep 1m Monitor ON.",
                        color = TextTertiaryDark,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(status.logs, key = { it.id }) { entry ->
                ZecLogRow(entry = entry)
            }
        }
    }

    if (showSettingsDialog) {
        ZecSettingsDialog(
            currentConfig = config,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                viewModel.saveConfig(updated)
                showSettingsDialog = false
                Toast.makeText(context, "ZEC 100EMA settings saved", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZecControlCard(
    config: ZecStrategyConfig,
    status: ZecStrategyStatus,
    onToggleAutoOrder: (Boolean) -> Unit,
    onToggleMonitor: (Boolean) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onToggleTelegram: (Boolean) -> Unit,
    onSaveConfig: (ZecStrategyConfig) -> Unit,
    onCheckNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onCancelOrders: () -> Unit
) {
    var transferBaseText by remember {
        mutableStateOf(
            if (config.autoTransferBaseInr % 1.0 == 0.0) config.autoTransferBaseInr.toInt().toString()
            else config.autoTransferBaseInr.toString()
        )
    }
    LaunchedEffect(config.autoTransferBaseInr) {
        val formatted = if (config.autoTransferBaseInr % 1.0 == 0.0) config.autoTransferBaseInr.toInt().toString()
        else config.autoTransferBaseInr.toString()
        if (transferBaseText != formatted) transferBaseText = formatted
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, EmeraldNeon.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoGraph,
                        contentDescription = null,
                        tint = EmeraldNeon,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "ZECUSDT • 1m EMA${config.targetEmaPeriod}",
                            color = TextPrimaryDark,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "₹${config.marginInr.toInt()} (or 100% wallet) • ${config.leverage}x • TP ${fmtPct(config.tpPercent)} • SL ${fmtPct(config.slPercent)}" +
                                if (config.useAdxFilter) " • ADX≥${String.format(Locale.US, "%.0f", config.minAdx)}" else "",
                            color = TextTertiaryDark,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("zec_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "ZEC strategy settings",
                        tint = EmeraldNeon,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ZecTogglePill(
                    label = if (config.autoOrderEnabled) "Auto ON" else "Auto OFF",
                    active = config.autoOrderEnabled,
                    activeColor = if (config.autoOrderEnabled) EmeraldNeon else AmberGold,
                    icon = Icons.Default.ShoppingCart,
                    testTag = "zec_auto_order_toggle",
                    onClick = { onToggleAutoOrder(!config.autoOrderEnabled) }
                )
                ZecTogglePill(
                    label = if (config.monitorEnabled) "1m Monitor ON" else "1m Monitor OFF",
                    active = config.monitorEnabled,
                    activeColor = CyanAccent,
                    icon = Icons.Default.Schedule,
                    testTag = "zec_monitor_toggle",
                    onClick = { onToggleMonitor(!config.monitorEnabled) }
                )
                ZecTogglePill(
                    label = if (config.soundAlertEnabled) "Sound ON" else "Sound OFF",
                    active = config.soundAlertEnabled,
                    activeColor = EmeraldNeon,
                    icon = if (config.soundAlertEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                    testTag = "zec_sound_toggle",
                    onClick = { onToggleSound(!config.soundAlertEnabled) }
                )
                ZecTogglePill(
                    label = if (config.telegramEnabled) "TG ON" else "TG OFF",
                    active = config.telegramEnabled,
                    activeColor = CyanAccent,
                    icon = Icons.Default.Send,
                    testTag = "zec_tg_toggle",
                    onClick = { onToggleTelegram(!config.telegramEnabled) }
                )
            }

            // Compact inline Futures -> Spot auto-transfer control
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ZecTogglePill(
                    label = if (config.autoTransferEnabled) "Transfer ON" else "Transfer OFF",
                    active = config.autoTransferEnabled,
                    activeColor = if (config.autoTransferEnabled) EmeraldNeon else AmberGold,
                    icon = Icons.Default.ShoppingCart,
                    testTag = "zec_auto_transfer_toggle",
                    onClick = {
                        val cleaned = transferBaseText.replace(",", "").trim().toDoubleOrNull()
                            ?.coerceIn(1.0, 10_000_000.0) ?: config.autoTransferBaseInr
                        onSaveConfig(
                            config.copy(
                                autoTransferEnabled = !config.autoTransferEnabled,
                                autoTransferBaseInr = cleaned
                            )
                        )
                    }
                )
                OutlinedTextField(
                    value = transferBaseText,
                    onValueChange = { transferBaseText = it },
                    label = { Text("Spot ₹ (2×)", fontSize = 10.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("zec_auto_transfer_input")
                )
                OutlinedButton(
                    onClick = {
                        val cleaned = transferBaseText.replace(",", "").trim().toDoubleOrNull()
                            ?.coerceIn(1.0, 10_000_000.0) ?: config.autoTransferBaseInr
                        onSaveConfig(config.copy(autoTransferBaseInr = cleaned))
                    },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, EmeraldNeon.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("zec_auto_transfer_save_button")
                ) {
                    Text("Set", color = EmeraldNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onCheckNow,
                    enabled = !status.isChecking,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldNeon,
                        contentColor = ObsidianDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("zec_check_now_button")
                ) {
                    if (status.isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = ObsidianDark,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Checking…", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Check ZEC now",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Check Now", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                if (status.activeOrder != null) {
                    OutlinedButton(
                        onClick = onCancelOrders,
                        enabled = !status.isChecking,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralRed),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("zec_cancel_order_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cancel,
                            contentDescription = "Cancel open ZEC order",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cancel Order", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (config.autoOrderEnabled) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = EmeraldDark.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, EmeraldNeon.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Auto-Order ACTIVE: Keeps one B-ZEC_USDT limit order at EMA${config.targetEmaPeriod} with TP (${fmtPct(config.tpPercent)}) & SL (${fmtPct(config.slPercent)}), updated every closed 1m candle.",
                        color = EmeraldNeon,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            Text(
                text = status.statusMessage,
                color = TextSecondaryDark,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ZecSignalCard(
    eval: ZecEmaEvaluation?,
    config: ZecStrategyConfig
) {
    val accent = when {
        eval == null || eval.direction == "NONE" -> CardBorderDark
        eval.hasSignal && eval.isBullish -> EmeraldNeon
        eval.hasSignal && !eval.isBullish -> CoralRed
        else -> AmberGold
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, accent.copy(alpha = if (eval?.hasSignal == true) 0.7f else 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (eval != null && eval.direction != "NONE") {
                        Icon(
                            imageVector = if (eval.isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                            contentDescription = null,
                            tint = if (eval.isBullish) EmeraldNeon else CoralRed,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = when {
                                eval == null -> "WAITING"
                                eval.hasSignal -> "${eval.direction} READY"
                                eval.direction != "NONE" -> "${eval.direction} HOLD"
                                else -> "NEUTRAL"
                            },
                            color = if (eval == null || eval.direction == "NONE") TextSecondaryDark else accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    text = eval?.candleTimeIst?.ifBlank { "--" } ?: "--",
                    color = TextTertiaryDark,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Text(
                text = eval?.reason ?: "Tap Check Now to fetch 1m ZECUSDT candles and compute EMA${config.targetEmaPeriod} entry.",
                color = if (eval?.hasSignal == true) TextPrimaryDark else TextSecondaryDark,
                fontSize = 11.sp,
                fontWeight = if (eval?.hasSignal == true) FontWeight.SemiBold else FontWeight.Normal,
                lineHeight = 15.sp
            )

            if (eval != null && (eval.targetEma > 0.0 || eval.ema100 > 0.0)) {
                val activeEmaPeriod = eval.targetEmaPeriod
                val activeEma = if (eval.targetEma > 0.0) eval.targetEma else eval.ema100
                val activeEmaPrev = if (eval.targetEma > 0.0) eval.targetEmaPrev else eval.ema100Prev
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ZecMetricTile(
                        label = "Entry (EMA$activeEmaPeriod)",
                        value = fmtPrice(eval.entryPrice),
                        valueColor = CyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                    ZecMetricTile(
                        label = "TP (${fmtPct(config.tpPercent)})",
                        value = if (eval.tpPrice > 0.0) fmtPrice(eval.tpPrice) else "--",
                        valueColor = EmeraldNeon,
                        modifier = Modifier.weight(1f)
                    )
                    ZecMetricTile(
                        label = "SL (${fmtPct(config.slPercent)})",
                        value = if (eval.slPrice > 0.0) fmtPrice(eval.slPrice) else "--",
                        valueColor = CoralRed,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ZecMetricTile(
                        label = "Close (1m)",
                        value = fmtPrice(eval.closePrice),
                        valueColor = TextPrimaryDark,
                        modifier = Modifier.weight(1f)
                    )
                    ZecMetricTile(
                        label = "Gap to EMA$activeEmaPeriod",
                        value = String.format(Locale.US, "%.2f%%", eval.distancePct),
                        valueColor = AmberGold,
                        modifier = Modifier.weight(1f)
                    )
                    ZecMetricTile(
                        label = "RSI (info)",
                        value = String.format(Locale.US, "%.1f", eval.rsi1m),
                        valueColor = TextSecondaryDark,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = CardBorderDark.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IndicatorChipText("E20", fmtPrice(eval.ema20))
                    IndicatorChipText("E50", fmtPrice(eval.ema50))
                    IndicatorChipText("E100", fmtPrice(eval.ema100))
                    IndicatorChipText("E200", fmtPrice(eval.ema200))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IndicatorChipText("ADX", String.format(Locale.US, "%.1f", eval.adx))
                    IndicatorChipText("+DI", String.format(Locale.US, "%.1f", eval.plusDi), EmeraldNeon)
                    IndicatorChipText("-DI", String.format(Locale.US, "%.1f", eval.minusDi), CoralRed)
                    val slopeUp = activeEma > activeEmaPrev
                    IndicatorChipText("E$activeEmaPeriod Slope", if (slopeUp) "RISING" else "FALLING", if (slopeUp) EmeraldNeon else CoralRed)
                }
            }
        }
    }
}

@Composable
private fun ZecExposureCard(
    hasOpenPosition: Boolean,
    openPositionSummary: String,
    activeOrder: ZecActiveOrderInfo?,
    onCancelOrders: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ACTIVE ZEC ORDER / POSITION",
                color = TextSecondaryDark,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            when {
                hasOpenPosition -> {
                    Text(
                        text = "Open Position: $openPositionSummary",
                        color = EmeraldNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Holding position — new EMA100 entry orders are paused until closed.",
                        color = TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }
                activeOrder != null -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${activeOrder.side} LIMIT @ ${fmtPrice(activeOrder.price)}",
                                color = CyanAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            val qtyPart = if (activeOrder.quantity > 0.0) "Qty ${activeOrder.quantity}" else "Qty pending"
                            val tpPart = if (activeOrder.tpPrice > 0.0) " • TP ${fmtPrice(activeOrder.tpPrice)}" else ""
                            val slPart = if (activeOrder.slPrice > 0.0) " • SL ${fmtPrice(activeOrder.slPrice)}" else ""
                            Text(
                                text = "$qtyPart$tpPart$slPart",
                                color = TextSecondaryDark,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        TextButton(
                            onClick = onCancelOrders,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Cancel", color = CoralRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                else -> {
                    Text(
                        text = "No resting B-ZEC_USDT order or open position.",
                        color = TextTertiaryDark,
                        fontSize = 11.sp
                    )
                }
            }
            Text(
                text = "Tip: Add ZEC to Skip SL blocklist in CoinDCX SL Settings if you want fixed TP/SL untouched by trailing SL.",
                color = TextTertiaryDark,
                fontSize = 9.sp,
                lineHeight = 12.sp
            )
        }
    }
}

@Composable
private fun ZecLogRow(entry: ZecLogEntry) {
    val badgeColor = when {
        entry.isError -> CoralRed
        entry.action == "ORDER" || entry.action == "REPLACE" -> EmeraldNeon
        entry.action == "SIGNAL" -> CyanAccent
        entry.action == "CANCEL" -> AmberGold
        else -> TextSecondaryDark
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, CardBorderDark),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = entry.action.ifBlank { "INFO" },
                    color = badgeColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.message,
                    color = if (entry.isError) CoralRed else TextPrimaryDark,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                Text(
                    text = entry.timestampIst,
                    color = TextTertiaryDark,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun ZecTogglePill(
    label: String,
    active: Boolean,
    activeColor: Color,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) activeColor.copy(alpha = 0.18f) else SurfaceVariantDark,
        border = BorderStroke(1.dp, if (active) activeColor.copy(alpha = 0.7f) else CardBorderDark),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else TextTertiaryDark,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                color = if (active) activeColor else TextSecondaryDark,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ZecMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = SurfaceVariantDark,
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, color = TextTertiaryDark, fontSize = 9.sp, maxLines = 1)
            Text(
                text = value,
                color = valueColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun IndicatorChipText(
    label: String,
    value: String,
    valueColor: Color = TextPrimaryDark
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = TextTertiaryDark, fontSize = 9.sp)
        Text(
            text = value,
            color = valueColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ZecSettingsDialog(
    currentConfig: ZecStrategyConfig,
    onDismiss: () -> Unit,
    onSave: (ZecStrategyConfig) -> Unit
) {
    var emaPeriodText by remember { mutableStateOf(currentConfig.targetEmaPeriod.toString()) }
    var marginText by remember { mutableStateOf(currentConfig.marginInr.toInt().toString()) }
    var leverageText by remember { mutableStateOf(currentConfig.leverage.toString()) }
    var tpText by remember { mutableStateOf(currentConfig.tpPercent.toString()) }
    var slText by remember { mutableStateOf(currentConfig.slPercent.toString()) }
    var slopeFilter by remember { mutableStateOf(currentConfig.useEmaSlopeFilter) }
    var adxFilter by remember { mutableStateOf(currentConfig.useAdxFilter) }
    var minAdxText by remember { mutableStateOf(currentConfig.minAdx.toString()) }
    var oppositeDiFilter by remember { mutableStateOf(currentConfig.useOppositeDiFilter) }
    var maxOppDiText by remember { mutableStateOf(currentConfig.maxOppositeDi.toString()) }
    var maxDistText by remember { mutableStateOf(currentConfig.maxDistancePct.toString()) }
    var autoTransferEnabled by remember { mutableStateOf(currentConfig.autoTransferEnabled) }
    var autoTransferBaseText by remember {
        mutableStateOf(
            if (currentConfig.autoTransferBaseInr % 1.0 == 0.0) currentConfig.autoTransferBaseInr.toInt().toString()
            else currentConfig.autoTransferBaseInr.toString()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = "ZEC 1m EMA Settings",
                color = TextPrimaryDark,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Reuses CoinDCX API Key, Secret & Proxy from CoinDCX SL Settings. If wallet balance is less than margin, 100% of available INR wallet is used.",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                OutlinedTextField(
                    value = emaPeriodText,
                    onValueChange = { emaPeriodText = it },
                    label = { Text("Entry EMA Period (e.g. 50, 100)", fontSize = 11.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(20, 50, 100, 200).forEach { preset ->
                        val selected = emaPeriodText.toIntOrNull() == preset
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) EmeraldNeon.copy(alpha = 0.2f) else SurfaceVariantDark,
                            border = BorderStroke(1.dp, if (selected) EmeraldNeon else CardBorderDark),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clickable { emaPeriodText = preset.toString() }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = "EMA $preset",
                                    color = if (selected) EmeraldNeon else TextSecondaryDark,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = marginText,
                        onValueChange = { marginText = it },
                        label = { Text("Margin ₹", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = leverageText,
                        onValueChange = { leverageText = it },
                        label = { Text("Leverage x", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tpText,
                        onValueChange = { tpText = it },
                        label = { Text("TP %", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = slText,
                        onValueChange = { slText = it },
                        label = { Text("SL %", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("EMA Slope Filter", color = TextPrimaryDark, fontSize = 12.sp)
                    Switch(
                        checked = slopeFilter,
                        onCheckedChange = { slopeFilter = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ADX Minimum Filter", color = TextPrimaryDark, fontSize = 12.sp)
                    Switch(
                        checked = adxFilter,
                        onCheckedChange = { adxFilter = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
                OutlinedTextField(
                    value = minAdxText,
                    onValueChange = { minAdxText = it },
                    label = { Text("Min ADX", fontSize = 11.sp) },
                    enabled = adxFilter,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Opposite DI Filter", color = TextPrimaryDark, fontSize = 12.sp)
                    Switch(
                        checked = oppositeDiFilter,
                        onCheckedChange = { oppositeDiFilter = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxOppDiText,
                        onValueChange = { maxOppDiText = it },
                        label = { Text("Max Opp DI", fontSize = 11.sp) },
                        enabled = oppositeDiFilter,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDistText,
                        onValueChange = { maxDistText = it },
                        label = { Text("Max Gap % (0=off)", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Transfer to Spot", color = TextPrimaryDark, fontSize = 12.sp)
                        Text(
                            text = "Transfers base ₹ when no position is open & wallet ≥ 2× base",
                            color = TextTertiaryDark,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                    Switch(
                        checked = autoTransferEnabled,
                        onCheckedChange = { autoTransferEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
                OutlinedTextField(
                    value = autoTransferBaseText,
                    onValueChange = { autoTransferBaseText = it },
                    label = { Text("Transfer Base ₹ (e.g. 100 → sends 100 at 200)", fontSize = 10.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val emaPeriod = emaPeriodText.toIntOrNull()?.coerceIn(2, 500) ?: currentConfig.targetEmaPeriod
                    val margin = marginText.toDoubleOrNull()?.coerceIn(10.0, 1_000_000.0) ?: currentConfig.marginInr
                    val lev = leverageText.toIntOrNull()?.coerceIn(1, 100) ?: currentConfig.leverage
                    val tp = tpText.toDoubleOrNull()?.coerceIn(0.05, 50.0) ?: currentConfig.tpPercent
                    val sl = slText.toDoubleOrNull()?.coerceIn(0.05, 50.0) ?: currentConfig.slPercent
                    val minAdx = minAdxText.toDoubleOrNull()?.coerceIn(1.0, 100.0) ?: currentConfig.minAdx
                    val maxDi = maxOppDiText.toDoubleOrNull()?.coerceIn(1.0, 100.0) ?: currentConfig.maxOppositeDi
                    val maxDist = maxDistText.toDoubleOrNull()?.coerceIn(0.0, 20.0) ?: currentConfig.maxDistancePct
                    val transferBase = autoTransferBaseText.replace(",", "").trim().toDoubleOrNull()
                        ?.coerceIn(1.0, 10_000_000.0) ?: currentConfig.autoTransferBaseInr
                    onSave(
                        currentConfig.copy(
                            targetEmaPeriod = emaPeriod,
                            marginInr = margin,
                            leverage = lev,
                            tpPercent = tp,
                            slPercent = sl,
                            useEmaSlopeFilter = slopeFilter,
                            useAdxFilter = adxFilter,
                            minAdx = minAdx,
                            useOppositeDiFilter = oppositeDiFilter,
                            maxOppositeDi = maxDi,
                            maxDistancePct = maxDist,
                            autoTransferEnabled = autoTransferEnabled,
                            autoTransferBaseInr = transferBase
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldNeon,
                    contentColor = ObsidianDark
                )
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondaryDark)
            }
        }
    )
}

private fun fmtPrice(price: Double): String {
    return if (price > 0.0) String.format(Locale.US, "%.2f", price) else "--"
}

private fun fmtPct(pct: Double): String {
    return if (pct % 1.0 == 0.0) "${pct.toInt()}%" else String.format(Locale.US, "%.2f%%", pct)
}
