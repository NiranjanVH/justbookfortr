package com.example.ui.btc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyBitcoin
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
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.scanner.BlackoutWindow
import com.example.data.scanner.BtcHistorySignal
import com.example.data.scanner.BtcScanConfig
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.BtcScannerStatus
import com.example.data.scanner.BtcTimeframeSnapshot
import com.example.data.scanner.DmiSignalSetup
import com.example.ui.scanner.PlaceOrderDialog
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
fun BtcScannerScreen(
    viewModel: BtcScannerViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsState()
    val status by viewModel.status.collectAsState()
    val isPlacingOrder by viewModel.isPlacingOrder.collectAsState()
    val orderFeedback by viewModel.orderFeedback.collectAsState()

    var pendingOrderSignal by remember { mutableStateOf<DmiSignalSetup?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(orderFeedback) {
        orderFeedback?.let { (ok, msg) ->
            Toast.makeText(context, msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            if (ok) pendingOrderSignal = null
            viewModel.clearOrderFeedback()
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
            BtcControlCard(
                config = config,
                status = status,
                onOpenSettings = { showSettingsDialog = true },
                onToggleAuto15m = viewModel::toggleAuto15m,
                onToggleAuto1d = viewModel::toggleAuto1d,
                onToggleAuto4h = viewModel::toggleAuto4h,
                onToggleSound = viewModel::toggleSound,
                onToggleTelegram = viewModel::toggleTelegram,
                onToggleAutoOrder = viewModel::toggleAutoOrder,
                onTestBeep = viewModel::testLoudBeep,
                onScanAll = { viewModel.scanNow(listOf("15m", "4h", "1d")) },
                onScan15m = { viewModel.scanNow(listOf("15m")) },
                onScan4h = { viewModel.scanNow(listOf("4h")) },
                onScan1d = { viewModel.scanNow(listOf("1d")) }
            )
        }

        item {
            BtcTimeframeCard(
                title = "BTC 15M",
                scheduleHint = "Every 15m + 2m (:02 / :17 / :32 / :47 IST)",
                nextRun = status.next15mIst,
                autoEnabled = config.auto15mEnabled,
                snapshot = status.latest15m,
                onCopy = { snap -> copyBtcSignal(context, snap) },
                onPlaceOrder = { snap -> pendingOrderSignal = snap.toSignalSetup() }
            )
        }

        item {
            BtcTimeframeCard(
                title = "BTC 4H",
                scheduleHint = "01:46 / 05:46 / 09:46 AM & PM IST",
                nextRun = status.next4hIst,
                autoEnabled = config.auto4hEnabled,
                snapshot = status.latest4h,
                onCopy = { snap -> copyBtcSignal(context, snap) },
                onPlaceOrder = { snap -> pendingOrderSignal = snap.toSignalSetup() }
            )
        }

        item {
            BtcTimeframeCard(
                title = "BTC 1D",
                scheduleHint = "Daily 05:46 AM IST",
                nextRun = status.next1dIst,
                autoEnabled = config.auto1dEnabled,
                snapshot = status.latest1d,
                onCopy = { snap -> copyBtcSignal(context, snap) },
                onPlaceOrder = { snap -> pendingOrderSignal = snap.toSignalSetup() }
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
                        text = "BTC SIGNAL HISTORY",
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
                            text = status.history.size.toString(),
                            color = AmberGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }

                if (status.history.isNotEmpty()) {
                    IconButton(
                        onClick = viewModel::clearHistory,
                        modifier = Modifier.testTag("btc_clear_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear BTC history",
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (status.history.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Text(
                        text = "No BTC 15m, 4H, or 1D signals logged yet. Tap Scan to check closed candles.",
                        color = TextTertiaryDark,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(status.history, key = { it.id }) { item ->
                BtcHistoryCard(
                    signal = item,
                    onPlaceOrder = { pendingOrderSignal = item.toSignalSetup() }
                )
            }
        }
    }

    if (showSettingsDialog) {
        BtcSettingsDialog(
            currentConfig = config,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                viewModel.saveBtcConfig(updated)
                showSettingsDialog = false
                Toast.makeText(context, "BTC rules saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    pendingOrderSignal?.let { sig ->
        PlaceOrderDialog(
            signal = sig,
            isPlacing = isPlacingOrder,
            onDismiss = { if (!isPlacingOrder) pendingOrderSignal = null },
            onSelectLimit = { viewModel.placeQuickInrOrder(sig, isLimit = true) },
            onSelectMarket = { viewModel.placeQuickInrOrder(sig, isLimit = false) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BtcControlCard(
    config: BtcScanConfig,
    status: BtcScannerStatus,
    onOpenSettings: () -> Unit,
    onToggleAuto15m: (Boolean) -> Unit,
    onToggleAuto1d: (Boolean) -> Unit,
    onToggleAuto4h: (Boolean) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onToggleTelegram: (Boolean) -> Unit,
    onToggleAutoOrder: (Boolean) -> Unit,
    onTestBeep: () -> Unit,
    onScanAll: () -> Unit,
    onScan15m: () -> Unit,
    onScan4h: () -> Unit,
    onScan1d: () -> Unit
) {
    val inBlackout = remember(config) { BtcScannerManager.isInBlackout(cfg = config) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.CurrencyBitcoin,
                        contentDescription = null,
                        tint = AmberGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "BTCUSDT • V2BKP (DI ${config.diLen} / ADX ${config.adxLen})",
                            color = TextPrimaryDark,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "ATR>${String.format(Locale.US, "%.0f", config.atrMin)} | Δ>${String.format(Locale.US, "%.0f", config.atrDiffMin)} | ADX≥${String.format(Locale.US, "%.1f", config.adxCrossMin)}/${String.format(Locale.US, "%.0f", config.adxKissMin)}",
                            color = TextTertiaryDark,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("btc_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "BTC rule settings",
                        tint = AmberGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Compact small toggle buttons
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SmallTogglePill(
                    label = if (config.auto15mEnabled) "15m ON" else "15m OFF",
                    active = config.auto15mEnabled,
                    activeColor = EmeraldNeon,
                    icon = Icons.Default.Schedule,
                    testTag = "btc_toggle_15m_button",
                    onClick = { onToggleAuto15m(!config.auto15mEnabled) }
                )
                SmallTogglePill(
                    label = if (config.auto4hEnabled) "4H ON" else "4H OFF",
                    active = config.auto4hEnabled,
                    activeColor = CyanAccent,
                    icon = Icons.Default.Schedule,
                    testTag = "btc_toggle_4h_button",
                    onClick = { onToggleAuto4h(!config.auto4hEnabled) }
                )
                SmallTogglePill(
                    label = if (config.auto1dEnabled) "1D ON" else "1D OFF",
                    active = config.auto1dEnabled,
                    activeColor = AmberGold,
                    icon = Icons.Default.Schedule,
                    testTag = "btc_toggle_1d_button",
                    onClick = { onToggleAuto1d(!config.auto1dEnabled) }
                )
                SmallTogglePill(
                    label = if (config.soundAlertEnabled) "Beep ON" else "Beep OFF",
                    active = config.soundAlertEnabled,
                    activeColor = EmeraldNeon,
                    icon = if (config.soundAlertEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                    testTag = "btc_toggle_beep_button",
                    onClick = { onToggleSound(!config.soundAlertEnabled) }
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onTestBeep)
                        .testTag("btc_test_beep_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = "Test BTC alert",
                            tint = AmberGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Test",
                            color = AmberGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                SmallTogglePill(
                    label = if (config.telegramEnabled) "TG ON" else "TG OFF",
                    active = config.telegramEnabled,
                    activeColor = CyanAccent,
                    icon = Icons.Default.Send,
                    testTag = "btc_toggle_tg_button",
                    onClick = { onToggleTelegram(!config.telegramEnabled) }
                )
                SmallTogglePill(
                    label = if (config.autoOrderEnabled) "Auto ON" else "Auto OFF",
                    active = config.autoOrderEnabled,
                    activeColor = if (config.autoOrderEnabled) EmeraldNeon else AmberGold,
                    icon = Icons.Default.ShoppingCart,
                    testTag = "btc_toggle_auto_order_button",
                    onClick = { onToggleAutoOrder(!config.autoOrderEnabled) }
                )
            }

            if (inBlackout || config.autoOrderEnabled) {
                Text(
                    text = buildString {
                        if (inBlackout) append("⏸ Blackout active — auto-scan paused")
                        if (inBlackout && config.autoOrderEnabled) append(" • ")
                        if (config.autoOrderEnabled) {
                            append("🤖 Auto Order ON: ${formatCleanNum(config.autoOrderWalletPct)}% wallet • ${config.autoOrderLeverage}x • SL ${formatCleanNum(config.autoOrderSlPct)}% ROE • ${if (config.autoOrderUseMarket) "Mkt" else "Lmt"}")
                        }
                    },
                    color = if (inBlackout) AmberGold else EmeraldNeon,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Compact action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onScanAll,
                    enabled = !status.isScanning,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AmberGold,
                        contentColor = ObsidianDark
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("btc_scan_all_button")
                ) {
                    if (status.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = ObsidianDark
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Scanning…", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Scan All", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onScan15m,
                    enabled = !status.isScanning,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, EmeraldNeon.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("btc_scan_15m_button")
                ) {
                    Text("15m", color = EmeraldNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onScan4h,
                    enabled = !status.isScanning,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("btc_scan_4h_button")
                ) {
                    Text("4H", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onScan1d,
                    enabled = !status.isScanning,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("btc_scan_1d_button")
                ) {
                    Text("1D", color = AmberGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Status footer
            Text(
                text = status.statusMessage,
                color = TextTertiaryDark,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SmallTogglePill(
    label: String,
    active: Boolean,
    activeColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) activeColor.copy(alpha = 0.16f) else SurfaceVariantDark,
        border = BorderStroke(1.dp, if (active) activeColor.copy(alpha = 0.65f) else CardBorderDark),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else TextTertiaryDark,
                modifier = Modifier.size(12.dp)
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
private fun BtcTimeframeCard(
    title: String,
    scheduleHint: String,
    nextRun: String,
    autoEnabled: Boolean,
    snapshot: BtcTimeframeSnapshot?,
    onCopy: (BtcTimeframeSnapshot) -> Unit,
    onPlaceOrder: (BtcTimeframeSnapshot) -> Unit
) {
    val hasSignal = snapshot?.hasSignal == true
    val isBullish = snapshot?.isBullish == true
    val accent = when {
        !hasSignal -> TextSecondaryDark
        isBullish -> EmeraldNeon
        else -> CoralRed
    }
    val borderColor = when {
        !hasSignal -> CardBorderDark
        isBullish -> EmeraldNeon.copy(alpha = 0.5f)
        else -> CoralRed.copy(alpha = 0.5f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("btc_card_${title.lowercase(Locale.US).replace(" ", "_")}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = title,
                            color = TextPrimaryDark,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (autoEnabled) "Next: $nextRun" else "Auto OFF",
                            color = if (autoEnabled) CyanAccent else TextTertiaryDark,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = scheduleHint,
                        color = TextTertiaryDark,
                        fontSize = 9.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (hasSignal) accent.copy(alpha = 0.18f) else SurfaceVariantDark,
                    border = BorderStroke(1.dp, if (hasSignal) accent.copy(alpha = 0.65f) else CardBorderDark)
                ) {
                    Text(
                        text = if (hasSignal) {
                            "${snapshot!!.directionLabel} ${snapshot.signalCode}"
                        } else {
                            "NO SIGNAL"
                        },
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            if (snapshot == null) {
                Text(
                    text = "Not scanned yet. Tap Scan above to inspect the latest closed candle.",
                    color = TextTertiaryDark,
                    fontSize = 11.sp
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ObsidianDark.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricCol(
                            label = if (snapshot.anchorLabel.isNotBlank()) "Entry (${snapshot.anchorLabel})" else "Close",
                            value = formatBtcPrice(if (snapshot.entryPrice > 0.0) snapshot.entryPrice else snapshot.closePrice),
                            color = CyanAccent,
                            modifier = Modifier.weight(1.1f)
                        )
                        MetricCol(
                            label = "Swing SL",
                            value = if (snapshot.swingSl > 0.0) formatBtcPrice(snapshot.swingSl) else "NA",
                            color = CoralRed,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCol(
                            label = "Target TP",
                            value = if (snapshot.tpPrice > 0.0) formatBtcPrice(snapshot.tpPrice) else "NA",
                            color = EmeraldNeon,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "Close ${formatBtcPrice(snapshot.closePrice)} | ADX ${String.format(Locale.US, "%.1f", snapshot.adx)} | +DI ${String.format(Locale.US, "%.1f", snapshot.plusDi)} / -DI ${String.format(Locale.US, "%.1f", snapshot.minusDi)}",
                    color = TextSecondaryDark,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "ATR ${String.format(Locale.US, "%.1f", snapshot.atr)} | ΔATR ${String.format(Locale.US, "%+.1f", snapshot.atrDiff)} (${String.format(Locale.US, "%.2f%%", snapshot.atrPct)})",
                    color = AmberGold.copy(alpha = 0.9f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "E20 ${formatBtcCompact(snapshot.ema20)} • E50 ${formatBtcCompact(snapshot.ema50)} • E100 ${formatBtcCompact(snapshot.ema100)} • VWAP ${formatBtcCompact(snapshot.vwap1w)}",
                    color = TextTertiaryDark,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                HorizontalDivider(color = CardBorderDark.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            if (snapshot.candleTimeIst.isNotBlank()) append("Candle: ${snapshot.candleTimeIst}")
                            if (snapshot.scannedAtIst.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(snapshot.scannedAtIst)
                            }
                        },
                        color = TextTertiaryDark,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onCopy(snapshot) },
                            modifier = Modifier.testTag("btc_copy_${snapshot.timeframe}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy BTC ${snapshot.displayTf}",
                                tint = TextSecondaryDark,
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        if (hasSignal) {
                            Button(
                                onClick = { onPlaceOrder(snapshot) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accent.copy(alpha = 0.2f),
                                    contentColor = accent
                                ),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .testTag("btc_order_button_${snapshot.timeframe}")
                            ) {
                                Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Order", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCol(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(text = label, color = color, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = value,
            color = TextPrimaryDark,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun BtcHistoryCard(
    signal: BtcHistorySignal,
    onPlaceOrder: () -> Unit
) {
    val accent = if (signal.isBullish) EmeraldNeon else CoralRed
    val bg = if (signal.isBullish) EmeraldDark.copy(alpha = 0.28f) else CoralRed.copy(alpha = 0.14f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (signal.isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = signal.timeframe.uppercase(Locale.US),
                            color = AmberGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = bg,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = signal.signalCode,
                                color = accent,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = "E ${formatBtcPrice(signal.entryPrice)}",
                            color = TextPrimaryDark,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "SL ${if (signal.swingSl > 0) formatBtcPrice(signal.swingSl) else "NA"} • TP ${if (signal.tpPrice > 0) formatBtcPrice(signal.tpPrice) else "NA"} • ${signal.candleTimeIst.ifBlank { signal.detectedAtIst }}",
                        color = TextTertiaryDark,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onPlaceOrder,
                modifier = Modifier.testTag("btc_history_order_${signal.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.ShoppingCart,
                    contentDescription = "Place BTC order",
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun copyBtcSignal(context: Context, snap: BtcTimeframeSnapshot) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val text = buildString {
        appendLine("⚡ BTCUSDT [${snap.displayTf}] — ${if (snap.hasSignal) "${snap.directionLabel} ${snap.signalCode}" else "NO SIGNAL"}")
        if (snap.candleTimeIst.isNotBlank()) appendLine("Candle: ${snap.candleTimeIst}")
        appendLine("Entry (${snap.anchorLabel.ifBlank { "Close" }}): ${formatBtcPrice(if (snap.entryPrice > 0) snap.entryPrice else snap.closePrice)}")
        appendLine("Swing SL: ${if (snap.swingSl > 0) formatBtcPrice(snap.swingSl) else "NA"}")
        appendLine("Target TP: ${if (snap.tpPrice > 0) formatBtcPrice(snap.tpPrice) else "NA"}")
        appendLine("ADX ${String.format(Locale.US, "%.1f", snap.adx)} | +DI ${String.format(Locale.US, "%.1f", snap.plusDi)} / -DI ${String.format(Locale.US, "%.1f", snap.minusDi)} | ATR ${String.format(Locale.US, "%.2f", snap.atr)} | ΔATR ${String.format(Locale.US, "%+.2f", snap.atrDiff)} (${String.format(Locale.US, "%.2f%%", snap.atrPct)})")
    }
    cb.setPrimaryClip(ClipData.newPlainText("BTC Signal", text))
    Toast.makeText(context, "Copied BTC ${snap.displayTf}", Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BtcSettingsDialog(
    currentConfig: BtcScanConfig,
    onDismiss: () -> Unit,
    onSave: (BtcScanConfig) -> Unit
) {
    var atrMinStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.atrMin)) }
    var atrDiffMinStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.atrDiffMin)) }
    var adxCrossMinStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.adxCrossMin)) }
    var adxKissMinStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.adxKissMin)) }
    var diLenStr by remember(currentConfig) { mutableStateOf(currentConfig.diLen.toString()) }
    var adxLenStr by remember(currentConfig) { mutableStateOf(currentConfig.adxLen.toString()) }
    var diApproxStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.diApprox)) }
    var diTolStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.diApproxTol)) }
    var kissMaxSpreadStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.kissMaxSpread)) }
    var tpPercentStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.tpPercent)) }
    var useAnchorFilter by remember(currentConfig) { mutableStateOf(currentConfig.useCrossoverAnchorFilter) }

    // Auto-order state (reuses CoinDCX credentials already saved in SL panel)
    var autoOrderEnabled by remember(currentConfig) { mutableStateOf(currentConfig.autoOrderEnabled) }
    var walletPctStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.autoOrderWalletPct)) }
    var leverageStr by remember(currentConfig) { mutableStateOf(currentConfig.autoOrderLeverage.toString()) }
    var slPctStr by remember(currentConfig) { mutableStateOf(formatCleanNum(currentConfig.autoOrderSlPct)) }
    var useMarketOrder by remember(currentConfig) { mutableStateOf(currentConfig.autoOrderUseMarket) }

    // Blackout slots state (AM/PM clock picker)
    var blackoutWindows by remember(currentConfig) { mutableStateOf(currentConfig.blackoutWindows) }
    var showBlackoutPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = AmberGold, modifier = Modifier.size(18.dp))
                Text("BTC Rule Settings", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // --- Auto-Place Orders section ---
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, if (autoOrderEnabled) EmeraldNeon.copy(alpha = 0.6f) else CardBorderDark)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Place BTC Orders",
                                    color = if (autoOrderEnabled) EmeraldNeon else TextPrimaryDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Uses saved CoinDCX SL API key • No TP sent",
                                    color = TextTertiaryDark,
                                    fontSize = 9.sp
                                )
                            }
                            Switch(
                                checked = autoOrderEnabled,
                                onCheckedChange = { autoOrderEnabled = it },
                                modifier = Modifier.testTag("btc_auto_order_switch")
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = walletPctStr,
                                onValueChange = { walletPctStr = it },
                                label = { Text("Wallet %") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("btc_wallet_pct_input")
                            )
                            OutlinedTextField(
                                value = leverageStr,
                                onValueChange = { leverageStr = it },
                                label = { Text("Lev (x)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("btc_leverage_input")
                            )
                            OutlinedTextField(
                                value = slPctStr,
                                onValueChange = { slPctStr = it },
                                label = { Text("SL % ROE") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("btc_sl_pct_input")
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Order:", color = TextSecondaryDark, fontSize = 10.sp)
                            FilterChip(
                                selected = !useMarketOrder,
                                onClick = { useMarketOrder = false },
                                label = { Text("Limit", fontSize = 10.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                                    selectedLabelColor = AmberGold
                                ),
                                modifier = Modifier.testTag("btc_order_limit_chip")
                            )
                            FilterChip(
                                selected = useMarketOrder,
                                onClick = { useMarketOrder = true },
                                label = { Text("Market", fontSize = 10.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanAccent.copy(alpha = 0.2f),
                                    selectedLabelColor = CyanAccent
                                ),
                                modifier = Modifier.testTag("btc_order_market_chip")
                            )
                        }
                    }
                }

                // --- Blackout Windows (No Scan) section ---
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "No-Scan Blackout Slots (IST)",
                                    color = TextPrimaryDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "No BTC scanning during enabled hours",
                                    color = TextTertiaryDark,
                                    fontSize = 9.sp
                                )
                            }
                            OutlinedButton(
                                onClick = { showBlackoutPicker = true },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("btc_add_blackout_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Add Slot", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (blackoutWindows.isEmpty()) {
                            Text(
                                text = "No blackout slots added (runs 24/7).",
                                color = TextTertiaryDark,
                                fontSize = 10.sp
                            )
                        } else {
                            blackoutWindows.forEach { slot ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = slot.formattedRange,
                                        color = if (slot.isEnabled) AmberGold else TextTertiaryDark,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = slot.isEnabled,
                                        onCheckedChange = { enabled ->
                                            blackoutWindows = blackoutWindows.map { w ->
                                                if (w.id == slot.id) w.copy(isEnabled = enabled) else w
                                            }
                                        }
                                    )
                                    IconButton(
                                        onClick = {
                                            blackoutWindows = blackoutWindows.filterNot { it.id == slot.id }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Delete blackout slot",
                                            tint = CoralRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = CardBorderDark.copy(alpha = 0.6f))

                Text(
                    text = "Cross: c2→c1 cross, ADX≥Cross Min, ATR>ATR Min OR |ΔATR|>Diff Min. Kiss: c2..c0 same side, ADX>Kiss Min, spread∈(0, Max], |maxDI−Approx|≤Tol.",
                    color = TextTertiaryDark,
                    fontSize = 10.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = atrMinStr,
                        onValueChange = { atrMinStr = it },
                        label = { Text("ATR Min") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("btc_atr_min_input")
                    )
                    OutlinedTextField(
                        value = atrDiffMinStr,
                        onValueChange = { atrDiffMinStr = it },
                        label = { Text("ATR Diff Min") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("btc_atr_diff_min_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = adxCrossMinStr,
                        onValueChange = { adxCrossMinStr = it },
                        label = { Text("ADX Cross Min") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("btc_adx_cross_min_input")
                    )
                    OutlinedTextField(
                        value = adxKissMinStr,
                        onValueChange = { adxKissMinStr = it },
                        label = { Text("ADX Kiss Min") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("btc_adx_kiss_min_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = diLenStr,
                        onValueChange = { diLenStr = it },
                        label = { Text("DI Len") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = adxLenStr,
                        onValueChange = { adxLenStr = it },
                        label = { Text("ADX Len") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = diApproxStr,
                        onValueChange = { diApproxStr = it },
                        label = { Text("DI Approx") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = diTolStr,
                        onValueChange = { diTolStr = it },
                        label = { Text("DI Tol") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kissMaxSpreadStr,
                        onValueChange = { kissMaxSpreadStr = it },
                        label = { Text("Kiss Max Sprd") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tpPercentStr,
                        onValueChange = { tpPercentStr = it },
                        label = { Text("TP Display %") },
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
                        Text("EMA/VWAP Cross Filter", color = TextPrimaryDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Default OFF to match v2bkp.py", color = TextTertiaryDark, fontSize = 10.sp)
                    }
                    Switch(checked = useAnchorFilter, onCheckedChange = { useAnchorFilter = it })
                }
                TextButton(
                    onClick = {
                        val def = BtcScanConfig(
                            auto15mEnabled = currentConfig.auto15mEnabled,
                            auto4hEnabled = currentConfig.auto4hEnabled,
                            auto1dEnabled = currentConfig.auto1dEnabled,
                            soundAlertEnabled = currentConfig.soundAlertEnabled,
                            telegramEnabled = currentConfig.telegramEnabled,
                            autoOrderEnabled = autoOrderEnabled,
                            blackoutWindows = blackoutWindows
                        )
                        atrMinStr = formatCleanNum(def.atrMin)
                        atrDiffMinStr = formatCleanNum(def.atrDiffMin)
                        adxCrossMinStr = formatCleanNum(def.adxCrossMin)
                        adxKissMinStr = formatCleanNum(def.adxKissMin)
                        diLenStr = def.diLen.toString()
                        adxLenStr = def.adxLen.toString()
                        diApproxStr = formatCleanNum(def.diApprox)
                        diTolStr = formatCleanNum(def.diApproxTol)
                        kissMaxSpreadStr = formatCleanNum(def.kissMaxSpread)
                        tpPercentStr = formatCleanNum(def.tpPercent)
                        useAnchorFilter = def.useCrossoverAnchorFilter
                        walletPctStr = formatCleanNum(def.autoOrderWalletPct)
                        leverageStr = def.autoOrderLeverage.toString()
                        slPctStr = formatCleanNum(def.autoOrderSlPct)
                        useMarketOrder = def.autoOrderUseMarket
                    },
                    modifier = Modifier.testTag("btc_reset_defaults_button")
                ) {
                    Text("Reset Defaults", color = CyanAccent, fontSize = 11.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondaryDark)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = currentConfig.copy(
                        atrMin = (atrMinStr.toDoubleOrNull() ?: currentConfig.atrMin).coerceAtLeast(0.0),
                        atrDiffMin = (atrDiffMinStr.toDoubleOrNull() ?: currentConfig.atrDiffMin).coerceAtLeast(0.0),
                        adxCrossMin = (adxCrossMinStr.toDoubleOrNull() ?: currentConfig.adxCrossMin).coerceIn(0.0, 100.0),
                        adxKissMin = (adxKissMinStr.toDoubleOrNull() ?: currentConfig.adxKissMin).coerceIn(0.0, 100.0),
                        diLen = (diLenStr.toIntOrNull() ?: currentConfig.diLen).coerceIn(2, 100),
                        adxLen = (adxLenStr.toIntOrNull() ?: currentConfig.adxLen).coerceIn(2, 100),
                        diApprox = (diApproxStr.toDoubleOrNull() ?: currentConfig.diApprox).coerceIn(0.0, 100.0),
                        diApproxTol = (diTolStr.toDoubleOrNull() ?: currentConfig.diApproxTol).coerceIn(0.0, 100.0),
                        kissMaxSpread = (kissMaxSpreadStr.toDoubleOrNull() ?: currentConfig.kissMaxSpread).coerceAtLeast(0.1),
                        tpPercent = (tpPercentStr.toDoubleOrNull() ?: currentConfig.tpPercent).coerceIn(0.05, 100.0),
                        useCrossoverAnchorFilter = useAnchorFilter,
                        autoOrderEnabled = autoOrderEnabled,
                        autoOrderWalletPct = (walletPctStr.toDoubleOrNull() ?: currentConfig.autoOrderWalletPct).coerceIn(1.0, 100.0),
                        autoOrderLeverage = (leverageStr.toIntOrNull() ?: currentConfig.autoOrderLeverage).coerceIn(1, 100),
                        autoOrderSlPct = (slPctStr.toDoubleOrNull() ?: currentConfig.autoOrderSlPct).coerceIn(0.5, 95.0),
                        autoOrderUseMarket = useMarketOrder,
                        blackoutWindows = blackoutWindows
                    )
                    onSave(updated)
                },
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = ObsidianDark),
                modifier = Modifier.testTag("btc_settings_save_button")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        }
    )

    if (showBlackoutPicker) {
        BtcBlackoutPickerDialog(
            onDismiss = { showBlackoutPicker = false },
            onAdd = { fh, fm, th, tm ->
                val newSlot = BlackoutWindow(
                    fromHourIst = fh,
                    fromMinuteIst = fm,
                    toHourIst = th,
                    toMinuteIst = tm,
                    isEnabled = true
                )
                blackoutWindows = blackoutWindows + newSlot
                showBlackoutPicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BtcBlackoutPickerDialog(
    onDismiss: () -> Unit,
    onAdd: (fromHour: Int, fromMinute: Int, toHour: Int, toMinute: Int) -> Unit
) {
    var step by remember { mutableIntStateOf(0) } // 0 = From, 1 = To
    val fromState = rememberTimePickerState(initialHour = 23, initialMinute = 0, is24Hour = false)
    val toState = rememberTimePickerState(initialHour = 6, initialMinute = 0, is24Hour = false)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = if (step == 0) "BTC No-Scan Start (IST)" else "BTC No-Scan End (IST)",
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (step == 0) {
                        "Pick start time (AM/PM) when BTC scanning pauses"
                    } else {
                        "From ${BlackoutWindow.formatShort12Hour(fromState.hour, fromState.minute)} until..."
                    },
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
                TimePicker(
                    state = if (step == 0) fromState else toState,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = SurfaceVariantDark,
                        selectorColor = AmberGold,
                        timeSelectorSelectedContainerColor = AmberGold.copy(alpha = 0.2f),
                        timeSelectorSelectedContentColor = AmberGold,
                        timeSelectorUnselectedContainerColor = ObsidianDark,
                        timeSelectorUnselectedContentColor = TextSecondaryDark,
                        periodSelectorSelectedContainerColor = AmberGold.copy(alpha = 0.2f),
                        periodSelectorSelectedContentColor = AmberGold
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (step == 0) {
                        step = 1
                    } else {
                        onAdd(fromState.hour, fromState.minute, toState.hour, toState.minute)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold),
                modifier = Modifier.testTag("btc_blackout_confirm_button")
            ) {
                Text(
                    text = if (step == 0) "Next" else "Add Slot",
                    color = ObsidianDark,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (step == 1) step = 0 else onDismiss()
            }) {
                Text(if (step == 1) "Back" else "Cancel", color = TextSecondaryDark)
            }
        }
    )
}

private fun formatCleanNum(value: Double): String =
    if (value % 1.0 == 0.0) String.format(Locale.US, "%.0f", value)
    else value.toString()

private fun formatBtcPrice(price: Double): String = String.format(Locale.US, "%.2f", price)

private fun formatBtcCompact(price: Double): String = if (price > 0.0) {
    String.format(Locale.US, "%.0f", price)
} else {
    "--"
}
