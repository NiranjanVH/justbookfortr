package com.example.ui.scanner

import android.app.AlarmManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.scanner.BlackoutWindow
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerUiState
import com.example.data.scanner.ScheduledScanConfig
import com.example.data.scanner.ScheduledScanStatus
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
private fun calmScannerSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = CyanAccent,
    checkedTrackColor = CyanAccent.copy(alpha = 0.28f),
    checkedBorderColor = CyanAccent.copy(alpha = 0.5f),
    uncheckedThumbColor = TextTertiaryDark,
    uncheckedTrackColor = ObsidianDark,
    uncheckedBorderColor = CardBorderDark
)

@Composable
private fun calmScannerChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = CyanAccent.copy(alpha = 0.16f),
    selectedLabelColor = CyanAccent,
    selectedLeadingIconColor = CyanAccent,
    containerColor = SurfaceVariantDark,
    labelColor = TextSecondaryDark
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DmiScannerScreen(
    viewModel: DmiScannerViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val scheduledConfig by viewModel.scheduledConfig.collectAsState()
    val scheduledStatus by viewModel.scheduledStatus.collectAsState()
    val isBackgroundEnabled by viewModel.isBackgroundEnabled.collectAsState()
    val showScheduleSettings by viewModel.showScheduleSettings.collectAsState()
    val isTestingTelegram by viewModel.isTestingTelegram.collectAsState()
    val telegramTestMessage by viewModel.telegramTestMessage.collectAsState()
    val isPlacingOrder by viewModel.isPlacingOrder.collectAsState()
    val orderFeedback by viewModel.orderFeedback.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    var showBlackoutPicker by remember { mutableStateOf(false) }
    var orderDialogSignal by remember { mutableStateOf<DmiSignalSetup?>(null) }

    LaunchedEffect(orderFeedback) {
        val fb = orderFeedback ?: return@LaunchedEffect
        Toast.makeText(context, fb.second, Toast.LENGTH_LONG).show()
        if (fb.first) {
            orderDialogSignal = null
        }
        viewModel.clearOrderFeedback()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsExactAlarm = remember(resumeTick, isBackgroundEnabled, scheduledConfig.autoScan15mEnabled) {
        if (!isBackgroundEnabled || !scheduledConfig.autoScan15mEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            false
        } else {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am != null && !am.canScheduleExactAlarms()
        }
    }

    val needsBatteryUnrestricted = remember(resumeTick, isBackgroundEnabled, scheduledConfig.autoScan15mEnabled) {
        if (!isBackgroundEnabled || !scheduledConfig.autoScan15mEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            false
        } else {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && !pm.isIgnoringBatteryOptimizations(context.packageName)
        }
    }

    val filteredSignals = remember(uiState.signals, uiState.selectedSignalFilter, uiState.config.blockedSymbols) {
        val blocked = uiState.config.blockedSymbols
        uiState.signals.filter { signal ->
            val isBlocked = blocked.isNotEmpty() && com.example.data.engine.TrailingSlEngine.isSymbolExcluded(
                positionSymbol = signal.symbol,
                positionPair = signal.coinDcxPair,
                excludedSymbols = blocked
            )
            if (isBlocked) return@filter false
            when (uiState.selectedSignalFilter) {
                "LONG" -> signal.isBullish
                "SHORT" -> !signal.isBullish
                "TC" -> signal.signalCode.contains("TC") || signal.dmiStatus.contains("CROSS")
                "KS" -> signal.signalCode.contains("KS") || signal.dmiStatus.contains("KISS")
                else -> true
            }
        }
    }

    if (showBlackoutPicker) {
        BlackoutWindowPickerDialog(
            onDismiss = { showBlackoutPicker = false },
            onAdd = { fh, fm, th, tm ->
                viewModel.addBlackoutWindow(fh, fm, th, tm)
                showBlackoutPicker = false
                Toast.makeText(
                    context,
                    "No-scan slot added: ${BlackoutWindow.formatShort12Hour(fh, fm)} – ${BlackoutWindow.formatShort12Hour(th, tm)}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    orderDialogSignal?.let { signal ->
        PlaceOrderDialog(
            signal = signal,
            isPlacing = isPlacingOrder,
            onDismiss = { if (!isPlacingOrder) orderDialogSignal = null },
            onSelectLimit = { viewModel.placeQuickInrOrder(signal, isLimit = true) },
            onSelectMarket = { viewModel.placeQuickInrOrder(signal, isLimit = false) }
        )
    }

    if (showScheduleSettings) {
        TelegramScheduleSettingsDialog(
            currentConfig = scheduledConfig,
            scannerConfig = uiState.config,
            isTestingTelegram = isTestingTelegram,
            telegramTestMessage = telegramTestMessage,
            onTestTelegram = { token, chatId, draft ->
                viewModel.testTelegramConnection(token, chatId, draft)
            },
            onClearTestMessage = { viewModel.clearTelegramTestMessage() },
            onExportBackupJson = { draft -> viewModel.exportSettingsBackupJson(draft) },
            onRestoreBackupJson = { rawJson -> viewModel.restoreSettingsBackupJson(rawJson) },
            onDismiss = { viewModel.setShowScheduleSettings(false) },
            onSave = { newSched, newScan ->
                viewModel.saveScheduledConfig(newSched)
                viewModel.updateScannerConfig(
                    targetMode = newScan.scanTargetMode,
                    targetModes = newScan.effectiveTargetModes,
                    topSymbolsCount = newScan.topSymbolsCount,
                    topGainersCount = newScan.topGainersCount,
                    topLosersCount = newScan.topLosersCount,
                    requireConfluence = false,
                    adxMin = newScan.adxMin,
                    scanIntervalSeconds = newScan.scanIntervalSeconds,
                    extraAdxEnabled = newScan.extraAdxEnabled,
                    extraAdxDelta1 = newScan.extraAdxDelta1,
                    extraAdxDelta2 = newScan.extraAdxDelta2,
                    extraAdxRequireBothCandles = newScan.extraAdxRequireBothCandles,
                    extraAdxAsStrictFilter = newScan.extraAdxAsStrictFilter,
                    v2UsePercentAtr = newScan.v2UsePercentAtr,
                    v2AtrPctMin = newScan.v2AtrPctMin,
                    v2AtrDiffPctMin = newScan.v2AtrDiffPctMin,
                    v2TpPercent = newScan.v2TpPercent,
                    blockedSymbols = newScan.blockedSymbols
                )
                viewModel.setShowScheduleSettings(false)
                Toast.makeText(context, "Scanner settings saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ScannerControlCard(
                uiState = uiState,
                scheduledConfig = scheduledConfig,
                scheduledStatus = scheduledStatus,
                isBackgroundEnabled = isBackgroundEnabled,
                needsExactAlarm = needsExactAlarm,
                needsBatteryUnrestricted = needsBatteryUnrestricted,
                onOpenExactAlarmSettings = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        } catch (_: Exception) {
                            Toast.makeText(context, "Open Settings > Apps > Anu > Alarms & reminders", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onOpenBatterySettings = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Set Anu Battery usage to Unrestricted in Settings", Toast.LENGTH_LONG).show()
                    }
                },
                onStartScan = { viewModel.startScan() },
                onStopScan = { viewModel.stopScan() },
                onToggleTargetMode = { viewModel.toggleScanTargetMode(it) },
                onUpdateCounts = { gain, lose, vol, tp ->
                    viewModel.updateFilterCountsAndParams(
                        topGainersCount = gain,
                        topLosersCount = lose,
                        topVolumeCount = vol,
                        tpPercent = tp
                    )
                },
                onToggleAuto15m = { viewModel.toggleAutoScan15m(it) },
                onAddBlackoutClick = { showBlackoutPicker = true },
                onToggleBlackout = { id, en -> viewModel.toggleBlackoutWindow(id, en) },
                onRemoveBlackout = { id -> viewModel.removeBlackoutWindow(id) },
                onToggleSoundAlert = { viewModel.toggleSoundAlert(it) },
                onTestSoundAlert = { viewModel.testSoundAlert() },
                onSendPendingTelegram = { viewModel.sendPendingTelegramNow() },
                onClearPendingTelegram = { viewModel.clearPendingTelegram() }
            )
        }

        item {
            ScannerFilterBar(
                selectedSignal = uiState.selectedSignalFilter,
                onSelectSignal = { viewModel.setSignalFilter(it) },
                totalCount = uiState.signals.size,
                filteredCount = filteredSignals.size,
                onClearSignals = { viewModel.clearSignals() },
                onExportCsv = { exportSignalsToCsv(context, uiState.signals) }
            )
        }

        if (filteredSignals.isEmpty()) {
            item {
                EmptyScannerState(
                    uiState = uiState,
                    onStartScan = { viewModel.startScan() }
                )
            }
        } else {
            items(filteredSignals, key = { "${it.symbol}_${it.timeframe}_${it.id}" }) { signal ->
                DmiSignalCard(
                    signal = signal,
                    onCopySignal = { copySignalToClipboard(context, signal) },
                    onPlaceOrder = { orderDialogSignal = signal }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerControlCard(
    uiState: ScannerUiState,
    scheduledConfig: ScheduledScanConfig,
    scheduledStatus: ScheduledScanStatus,
    isBackgroundEnabled: Boolean,
    needsExactAlarm: Boolean,
    needsBatteryUnrestricted: Boolean,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onToggleTargetMode: (ScanTargetMode) -> Unit,
    onUpdateCounts: (gain: Int, lose: Int, vol: Int, tp: Double) -> Unit,
    onToggleAuto15m: (Boolean) -> Unit,
    onAddBlackoutClick: () -> Unit,
    onToggleBlackout: (String, Boolean) -> Unit,
    onRemoveBlackout: (String) -> Unit,
    onToggleSoundAlert: (Boolean) -> Unit,
    onTestSoundAlert: () -> Unit,
    onSendPendingTelegram: () -> Unit,
    onClearPendingTelegram: () -> Unit
) {
    var showParamsEditor by remember { mutableStateOf(false) }
    var gainInput by remember(uiState.config.topGainersCount) { mutableStateOf(uiState.config.topGainersCount.toString()) }
    var loseInput by remember(uiState.config.topLosersCount) { mutableStateOf(uiState.config.topLosersCount.toString()) }
    var volInput by remember(uiState.config.topSymbolsCount) { mutableStateOf(uiState.config.topSymbolsCount.toString()) }
    var tpInput by remember(uiState.config.v2TpPercent) { mutableStateOf(uiState.config.v2TpPercent.toString()) }

    val isScanning = uiState.isScanning || scheduledStatus.isRunning
    val inBlackout = scheduledStatus.isInBlackoutNow && scheduledConfig.autoScan15mEnabled
    val badgeText = when {
        isScanning -> "Scanning"
        inBlackout -> "Blackout"
        scheduledConfig.autoScan15mEnabled -> "Auto"
        else -> "Manual"
    }
    val badgeColor = when {
        isScanning -> CyanAccent
        inBlackout -> AmberGold
        scheduledConfig.autoScan15mEnabled -> EmeraldNeon
        else -> TextTertiaryDark
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_control_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Row 1: Title + Auto toggle (:02/:17/:32/:47 IST)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = CyanAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "15m V2 Auto",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = badgeColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = badgeText,
                                    color = badgeColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = ":02/:17/:32/:47 IST • Next: ${scheduledStatus.nextScheduledTimeIst}",
                            color = TextSecondaryDark,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Switch(
                    checked = scheduledConfig.autoScan15mEnabled,
                    onCheckedChange = onToggleAuto15m,
                    colors = calmScannerSwitchColors(),
                    modifier = Modifier.testTag("auto_15m_switch")
                )
            }

            // Row 2: Constant Multi-Select Coin Filters (Gain, Lose, Vol) + Tune button
            val activeModes = uiState.config.effectiveTargetModes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val isGain = activeModes.contains(ScanTargetMode.TOP_GAINERS)
                    FilterChip(
                        selected = isGain,
                        onClick = { onToggleTargetMode(ScanTargetMode.TOP_GAINERS) },
                        label = { Text("Gain ${uiState.config.topGainersCount}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = if (isGain) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                        } else null,
                        colors = calmScannerChipColors(),
                        border = BorderStroke(1.dp, if (isGain) CyanAccent else CardBorderDark),
                        modifier = Modifier.testTag("chip_gain")
                    )

                    val isLose = activeModes.contains(ScanTargetMode.TOP_LOSERS)
                    FilterChip(
                        selected = isLose,
                        onClick = { onToggleTargetMode(ScanTargetMode.TOP_LOSERS) },
                        label = { Text("Lose ${uiState.config.topLosersCount}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = if (isLose) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                        } else null,
                        colors = calmScannerChipColors(),
                        border = BorderStroke(1.dp, if (isLose) CyanAccent else CardBorderDark),
                        modifier = Modifier.testTag("chip_lose")
                    )

                    val isVol = activeModes.contains(ScanTargetMode.TOP_VOLUME)
                    FilterChip(
                        selected = isVol,
                        onClick = { onToggleTargetMode(ScanTargetMode.TOP_VOLUME) },
                        label = { Text("Vol ${uiState.config.topSymbolsCount}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = if (isVol) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                        } else null,
                        colors = calmScannerChipColors(),
                        border = BorderStroke(1.dp, if (isVol) CyanAccent else CardBorderDark),
                        modifier = Modifier.testTag("chip_vol")
                    )
                }

                IconButton(
                    onClick = { showParamsEditor = !showParamsEditor },
                    modifier = Modifier.testTag("toggle_params_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Edit Gain/Lose/Vol/TP",
                        tint = if (showParamsEditor) CyanAccent else TextSecondaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Expandable compact parameter editor (Gain/Lose/Vol counts + TP%)
            AnimatedVisibility(visible = showParamsEditor) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, CardBorderDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactNumField("G", gainInput, { gainInput = it }, Modifier.weight(1f))
                        CompactNumField("L", loseInput, { loseInput = it }, Modifier.weight(1f))
                        CompactNumField("Vol", volInput, { volInput = it }, Modifier.weight(1f))
                        CompactNumField("TP%", tpInput, { tpInput = it }, Modifier.weight(1f), isDecimal = true)
                        TextButton(
                            onClick = {
                                onUpdateCounts(
                                    gainInput.toIntOrNull() ?: uiState.config.topGainersCount,
                                    loseInput.toIntOrNull() ?: uiState.config.topLosersCount,
                                    volInput.toIntOrNull() ?: uiState.config.topSymbolsCount,
                                    tpInput.toDoubleOrNull() ?: uiState.config.v2TpPercent
                                )
                                showParamsEditor = false
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 40.dp).testTag("apply_params_button")
                        ) {
                            Text("Set", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }

            HorizontalDivider(color = CardBorderDark.copy(alpha = 0.6f), thickness = 1.dp)

            // Row 3: Compact No-Scan Blackout Windows with clock picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = if (scheduledConfig.blackoutWindows.any { it.isEnabled }) AmberGold else TextTertiaryDark,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (scheduledConfig.blackoutWindows.isEmpty()) "No-Scan Slots: None" else "No-Scan (IST):",
                        color = TextSecondaryDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                TextButton(
                    onClick = onAddBlackoutClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag("add_blackout_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Slot", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (scheduledConfig.blackoutWindows.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    scheduledConfig.blackoutWindows.forEach { win ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (win.isEnabled) AmberGold.copy(alpha = 0.14f) else ObsidianDark,
                            border = BorderStroke(
                                1.dp,
                                if (win.isEnabled) AmberGold.copy(alpha = 0.55f) else CardBorderDark
                            ),
                            modifier = Modifier.clickable { onToggleBlackout(win.id, !win.isEnabled) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 7.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = win.formattedRange,
                                    color = if (win.isEnabled) AmberGold else TextTertiaryDark,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickable { onRemoveBlackout(win.id) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove slot",
                                        tint = TextTertiaryDark,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Progress bar when scanning
            AnimatedVisibility(visible = uiState.isScanning) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LinearProgressIndicator(
                        progress = { uiState.currentProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = CyanAccent,
                        trackColor = SurfaceVariantDark
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.currentScanningSymbol,
                            color = CyanAccent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp
                        )
                        Text(
                            text = "${uiState.scannedCount}/${uiState.totalSymbolsToScan}",
                            color = TextSecondaryDark,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            // Compact BG permission prompt if needed
            if (isBackgroundEnabled && scheduledConfig.autoScan15mEnabled && (needsExactAlarm || needsBatteryUnrestricted)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(AmberGold.copy(alpha = 0.1f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("BG Permission:", color = AmberGold, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (needsExactAlarm) {
                            Text(
                                text = "Alarms",
                                color = CyanAccent,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { onOpenExactAlarmSettings() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                        if (needsBatteryUnrestricted) {
                            Text(
                                text = "Battery",
                                color = CyanAccent,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { onOpenBatterySettings() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Compact action row: Scan Now (manual trigger) + Beep toggle + TG queue pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isScanning) {
                    Button(
                        onClick = onStopScan,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .testTag("stop_scan_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRed),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Stop", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                    }
                } else {
                    Button(
                        onClick = onStartScan,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .testTag("start_scan_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Scan Now", tint = ObsidianDark, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Scan Now", fontWeight = FontWeight.Bold, color = ObsidianDark, fontSize = 12.sp)
                    }
                }

                if (scheduledStatus.pendingSignals.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onSendPendingTelegram,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("send_telegram_now_button")
                    ) {
                        Text("TG (${scheduledStatus.pendingSignals.size})", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = onClearPendingTelegram,
                        modifier = Modifier.testTag("clear_telegram_queue_button")
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Clear TG queue", tint = TextTertiaryDark, modifier = Modifier.size(18.dp))
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (uiState.config.isSoundAlertEnabled) CyanAccent.copy(alpha = 0.16f) else SurfaceVariantDark,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.config.isSoundAlertEnabled) CyanAccent.copy(alpha = 0.65f) else CardBorderDark
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { onToggleSoundAlert(!uiState.config.isSoundAlertEnabled) }
                        .testTag("toggle_beep_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.config.isSoundAlertEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                            contentDescription = if (uiState.config.isSoundAlertEnabled) "Beep ON" else "Beep OFF",
                            tint = if (uiState.config.isSoundAlertEnabled) CyanAccent else TextTertiaryDark,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (uiState.config.isSoundAlertEnabled) "Beep ON" else "Beep OFF",
                            color = if (uiState.config.isSoundAlertEnabled) CyanAccent else TextSecondaryDark,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onTestSoundAlert)
                        .testTag("dmi_test_beep_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = "Test 3-beep sound",
                            tint = CyanAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Test",
                            color = CyanAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Compact 1-line status footer
            val statusText = if (scheduledStatus.isRunning) scheduledStatus.statusMessage else uiState.statusMessage
            Text(
                text = statusText,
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
private fun CompactNumField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDecimal: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 9.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        textStyle = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.Monospace,
            color = TextPrimaryDark,
            fontSize = 11.sp
        ),
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlackoutWindowPickerDialog(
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
                text = if (step == 0) "No-Scan Start (IST)" else "No-Scan End (IST)",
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
                        "Pick start time when auto-scan pauses"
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
                        selectorColor = CyanAccent,
                        timeSelectorSelectedContainerColor = CyanAccent.copy(alpha = 0.2f),
                        timeSelectorSelectedContentColor = CyanAccent,
                        timeSelectorUnselectedContainerColor = ObsidianDark,
                        timeSelectorUnselectedContentColor = TextSecondaryDark,
                        periodSelectorSelectedContainerColor = CyanAccent.copy(alpha = 0.2f),
                        periodSelectorSelectedContentColor = CyanAccent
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
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerFilterBar(
    selectedSignal: String,
    onSelectSignal: (String) -> Unit,
    totalCount: Int,
    filteredCount: Int,
    onClearSignals: () -> Unit,
    onExportCsv: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Signals",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Text(
                        text = "$filteredCount/$totalCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                    )
                }
            }

            if (totalCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onExportCsv) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Export CSV",
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onClearSignals) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear Signals",
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf("ALL", "LONG", "SHORT", "TC", "KS").forEach { filter ->
                val isSelected = selectedSignal.equals(filter, ignoreCase = true)
                val label = when (filter) {
                    "TC" -> "Cross"
                    "KS" -> "Kiss"
                    else -> filter
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectSignal(filter) },
                    label = { Text(label, fontSize = 10.sp) },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                )
            }
        }
    }
}

@Composable
fun DmiSignalCard(
    signal: DmiSignalSetup,
    onCopySignal: () -> Unit,
    onPlaceOrder: () -> Unit
) {
    val isBullish = signal.isBullish
    val directionColor = if (isBullish) EmeraldNeon else CoralRed
    val statusBg = if (isBullish) EmeraldDark.copy(alpha = 0.35f) else CoralRed.copy(alpha = 0.14f)

    val entryPrice = signal.effectiveEntryPrice
    val slPrice = signal.effectiveSlPrice
    val tpPrice = signal.tpPrice
    val anchorTitle = if (signal.anchorLabel.isNotBlank()) {
        "${signal.anchorLabel} (${String.format(Locale.US, "%+.2f%%", signal.anchorDiffPct)})"
    } else {
        "Entry"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signal_card_${signal.symbol}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                        contentDescription = signal.signalType,
                        tint = directionColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = signal.symbol,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "15M",
                                color = CyanAccent,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (signal.dayChangePercent != 0.0) {
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = String.format(Locale.US, "%+.1f%%", signal.dayChangePercent),
                                    color = if (signal.dayChangePercent > 0) EmeraldNeon else CoralRed,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Text(
                            text = buildString {
                                if (signal.candleTimeIst.isNotBlank()) {
                                    append(signal.candleTimeIst)
                                } else {
                                    append("${signal.timestampIst} IST")
                                }
                                if (signal.sourceLabel.isNotBlank()) {
                                    append(" • ${signal.sourceLabel}")
                                }
                            },
                            color = TextTertiaryDark,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusBg,
                    border = BorderStroke(1.dp, directionColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = signal.displayBadge,
                        color = directionColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            // Entry / Swing SL / Target strip
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ObsidianDark.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, CardBorderDark)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1.1f)) {
                        Text(text = anchorTitle, color = CyanAccent, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = formatPrice(entryPrice),
                            color = TextPrimaryDark,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Swing SL", color = CoralRed, fontSize = 9.sp)
                        Text(
                            text = if (slPrice > 0.0) formatPrice(slPrice) else "NA",
                            color = CoralRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Target (TP)", color = EmeraldNeon, fontSize = 9.sp)
                        Text(
                            text = if (tpPrice > 0.0) formatPrice(tpPrice) else "NA",
                            color = EmeraldNeon,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            // Compact metrics + Copy + Manual Place Order button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live ${formatPrice(signal.currentPrice)} | ADX ${String.format(Locale.US, "%.1f", signal.adx)} | +DI ${String.format(Locale.US, "%.0f", signal.plusDi)}/-DI ${String.format(Locale.US, "%.0f", signal.minusDi)} | ATR ${String.format(Locale.US, "%.2f%%", signal.atrPct)}",
                    color = TextSecondaryDark,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onCopySignal,
                        modifier = Modifier.testTag("copy_signal_${signal.symbol}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy Signal",
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    Button(
                        onClick = onPlaceOrder,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = directionColor.copy(alpha = 0.2f),
                            contentColor = directionColor
                        ),
                        border = BorderStroke(1.dp, directionColor.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .testTag("place_order_button_${signal.symbol}")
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

@Composable
fun PlaceOrderDialog(
    signal: DmiSignalSetup,
    isPlacing: Boolean,
    onDismiss: () -> Unit,
    onSelectLimit: () -> Unit,
    onSelectMarket: () -> Unit
) {
    val sideColor = if (signal.isBullish) EmeraldNeon else CoralRed
    val sideLabel = if (signal.isBullish) "LONG" else "SHORT"
    val entryLabel = if (signal.effectiveEntryPrice > 0.0) formatPrice(signal.effectiveEntryPrice) else "—"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (signal.isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                    contentDescription = null,
                    tint = sideColor,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "${signal.symbol} • $sideLabel",
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "₹100 (or 100% wallet) • 25x • INR • Limit: $entryLabel",
                        color = TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }
            }
        },
        text = {
            if (isPlacing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = CyanAccent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Placing order…", color = TextSecondaryDark, fontSize = 12.sp)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSelectLimit,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanAccent.copy(alpha = 0.2f),
                            contentColor = CyanAccent
                        ),
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("quick_order_limit_button")
                    ) {
                        Text("Limit Order", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onSelectMarket,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sideColor,
                            contentColor = ObsidianDark
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("quick_order_market_button")
                    ) {
                        Text("Market Order", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {}
    )
}

@Composable
fun EmptyScannerState(
    uiState: ScannerUiState,
    onStartScan: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = if (uiState.isScanning) "Scanning 15m V2..." else "No 15m V2 Signals",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Auto runs at :02, :17, :32, :47 IST (+TC / -TC / +KS / -KS).",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryDark,
                textAlign = TextAlign.Center
            )
            if (!uiState.isScanning) {
                Button(
                    onClick = onStartScan,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                    modifier = Modifier.heightIn(min = 42.dp)
                ) {
                    Text("Scan Now", color = ObsidianDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

private fun copySignalToClipboard(context: Context, signal: DmiSignalSetup) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val text = buildString {
        appendLine("⚡ 15m V2 SIGNAL [${signal.displayBadge}]")
        appendLine("Symbol: ${signal.symbol}${if (signal.coinDcxPair.isNotBlank()) " (${signal.coinDcxPair})" else ""}")
        appendLine("Side: ${signal.signalType} (${signal.dmiStatus})")
        if (signal.candleTimeIst.isNotBlank()) appendLine("Candle: ${signal.candleTimeIst}")
        appendLine("Entry (${signal.anchorLabel.ifBlank { "Anchor" }}): ${formatPrice(signal.effectiveEntryPrice)}")
        appendLine("Swing SL: ${if (signal.effectiveSlPrice > 0.0) formatPrice(signal.effectiveSlPrice) else "NA"}")
        appendLine("Target (TP): ${if (signal.tpPrice > 0.0) formatPrice(signal.tpPrice) else "NA"}")
        appendLine("Live: ${formatPrice(signal.currentPrice)} | ADX: ${String.format(Locale.US, "%.1f", signal.adx)} | +DI: ${String.format(Locale.US, "%.1f", signal.plusDi)} -DI: ${String.format(Locale.US, "%.1f", signal.minusDi)} | ATR: ${String.format(Locale.US, "%.2f%%", signal.atrPct)}")
    }
    clipboard.setPrimaryClip(ClipData.newPlainText("V2 Signal", text))
    Toast.makeText(context, "Copied ${signal.symbol}", Toast.LENGTH_SHORT).show()
}

private fun exportSignalsToCsv(context: Context, signals: List<DmiSignalSetup>) {
    if (signals.isEmpty()) return
    val csv = buildString {
        appendLine("Symbol,Pair,Code,Status,Side,Anchor,Entry,SwingSL,TP,Live,ADX,PlusDI,MinusDI,ATRPct,DayChangePct,CandleTimeIST")
        signals.forEach { s ->
            appendLine("${s.symbol},${s.coinDcxPair},${s.signalCode},${s.dmiStatus},${s.signalType},${s.anchorLabel},${s.effectiveEntryPrice},${s.effectiveSlPrice},${s.tpPrice},${s.currentPrice},${s.adx},${s.plusDi},${s.minusDi},${s.atrPct},${s.dayChangePercent},${s.candleTimeIst}")
        }
    }
    val sendIntent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, csv)
        type = "text/plain"
    }
    context.startActivity(Intent.createChooser(sendIntent, "Export 15m V2 Signals CSV"))
}

private fun formatPrice(price: Double): String {
    return when {
        price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
        price >= 1.0 -> String.format(Locale.US, "%.4f", price)
        price >= 0.001 -> String.format(Locale.US, "%.6f", price)
        else -> String.format(Locale.US, "%.8f", price)
    }
}
