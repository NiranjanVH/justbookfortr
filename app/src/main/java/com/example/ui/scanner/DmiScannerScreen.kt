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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsExactAlarm = remember(resumeTick, isBackgroundEnabled) {
        if (!isBackgroundEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            false
        } else {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am != null && !am.canScheduleExactAlarms()
        }
    }

    val needsBatteryUnrestricted = remember(resumeTick, isBackgroundEnabled) {
        if (!isBackgroundEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            false
        } else {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && !pm.isIgnoringBatteryOptimizations(context.packageName)
        }
    }

    val filteredSignals = remember(uiState.signals, uiState.selectedTimeframeFilter, uiState.selectedSignalFilter) {
        uiState.signals.filter { signal ->
            val matchesTf = when (uiState.selectedTimeframeFilter) {
                "4h" -> signal.timeframe.contains("4h", ignoreCase = true)
                "1d" -> signal.timeframe.contains("1d", ignoreCase = true)
                "1h" -> signal.timeframe.contains("1h", ignoreCase = true)
                "CONFLUENCE" -> signal.isConfluence
                else -> true
            }
            val matchesSignal = when (uiState.selectedSignalFilter) {
                "LONG" -> signal.isBullish
                "SHORT" -> !signal.isBullish
                "SUPER$" -> signal.isSuperTrend
                else -> true
            }
            matchesTf && matchesSignal
        }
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
                    requireConfluence = newScan.requireMultiTimeframeConfluence,
                    adxMin = newScan.adxMin,
                    scanIntervalSeconds = newScan.scanIntervalSeconds,
                    extraAdxEnabled = newScan.extraAdxEnabled,
                    extraAdxDelta1 = newScan.extraAdxDelta1,
                    extraAdxDelta2 = newScan.extraAdxDelta2,
                    extraAdxRequireBothCandles = newScan.extraAdxRequireBothCandles,
                    extraAdxAsStrictFilter = newScan.extraAdxAsStrictFilter
                )
                viewModel.setShowScheduleSettings(false)
                Toast.makeText(context, "Scanner settings saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Single Unified Live DMI Scanner Card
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
                onSelectTargetMode = { viewModel.setScanTargetMode(it) },
                onToggleAutoScan = { viewModel.toggleAutoScan(it) },
                onToggleSoundAlert = { viewModel.toggleSoundAlert(it) },
                onToggleConfluence = { viewModel.toggleMultiTimeframeConfluence(it) },
                onSetTimeframePair = { viewModel.setTimeframes(it) },
                onToggleTimeframe = { viewModel.toggleTimeframeSelection(it) },
                onToggleExtraAdx = { viewModel.toggleExtraAdx(it) },
                onSendPendingTelegram = { viewModel.sendPendingTelegramNow() },
                onClearPendingTelegram = { viewModel.clearPendingTelegram() }
            )
        }

        // Filter and Action Bar
        item {
            ScannerFilterBar(
                selectedTf = uiState.selectedTimeframeFilter,
                onSelectTf = { viewModel.setTimeframeFilter(it) },
                selectedSignal = uiState.selectedSignalFilter,
                onSelectSignal = { viewModel.setSignalFilter(it) },
                totalCount = uiState.signals.size,
                filteredCount = filteredSignals.size,
                onClearSignals = { viewModel.clearSignals() },
                onExportCsv = { exportSignalsToCsv(context, uiState.signals) }
            )
        }

        // Signals List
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
                    onCopySignal = { copySignalToClipboard(context, signal) }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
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
    onSelectTargetMode: (ScanTargetMode) -> Unit,
    onToggleAutoScan: (Boolean) -> Unit,
    onToggleSoundAlert: (Boolean) -> Unit,
    onToggleConfluence: (Boolean) -> Unit,
    onSetTimeframePair: (List<String>) -> Unit,
    onToggleTimeframe: (String) -> Unit,
    onToggleExtraAdx: (Boolean) -> Unit,
    onSendPendingTelegram: () -> Unit,
    onClearPendingTelegram: () -> Unit
) {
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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header & Live Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "DMI Scanner",
                        tint = CyanAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = "Live DMI Scanner",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (uiState.activeCoinDcxCount > 0) {
                                "CoinDCX Futures (${uiState.activeCoinDcxCount}) • ADX > ${uiState.config.adxMin.toInt()}"
                            } else {
                                "CoinDCX Futures 24h • ADX > ${uiState.config.adxMin.toInt()}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondaryDark,
                            fontSize = 10.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.isScanning) CyanAccent.copy(alpha = 0.14f) else SurfaceVariantDark,
                    border = BorderStroke(1.dp, if (uiState.isScanning) CyanAccent.copy(alpha = 0.5f) else CardBorderDark)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (uiState.isScanning) CyanAccent else TextTertiaryDark)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (uiState.isScanning) "Scanning" else "Idle",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.isScanning) CyanAccent else TextSecondaryDark,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            // Target Mode Multi-Select Switcher (CoinDCX Futures 24h Change / Volume)
            val activeModes = uiState.config.effectiveTargetModes
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val isGain = activeModes.contains(ScanTargetMode.TOP_GAINERS)
                FilterChip(
                    selected = isGain,
                    onClick = { onSelectTargetMode(ScanTargetMode.TOP_GAINERS) },
                    label = { Text("Top ${uiState.config.topGainersCount} Gain", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isGain) Icons.Default.Check else Icons.Default.ArrowUpward,
                            contentDescription = null,
                            tint = if (isGain) CyanAccent else TextTertiaryDark,
                            modifier = Modifier.size(12.dp)
                        )
                    },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isGain) CyanAccent else CardBorderDark)
                )

                val isLose = activeModes.contains(ScanTargetMode.TOP_LOSERS)
                FilterChip(
                    selected = isLose,
                    onClick = { onSelectTargetMode(ScanTargetMode.TOP_LOSERS) },
                    label = { Text("Top ${uiState.config.topLosersCount} Lose", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isLose) Icons.Default.Check else Icons.Default.ArrowDownward,
                            contentDescription = null,
                            tint = if (isLose) CyanAccent else TextTertiaryDark,
                            modifier = Modifier.size(12.dp)
                        )
                    },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isLose) CyanAccent else CardBorderDark)
                )

                val isVol = activeModes.contains(ScanTargetMode.TOP_VOLUME)
                FilterChip(
                    selected = isVol,
                    onClick = { onSelectTargetMode(ScanTargetMode.TOP_VOLUME) },
                    label = { Text("Top ${uiState.config.topSymbolsCount} Vol", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = if (isVol) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp)) }
                    } else null,
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isVol) CyanAccent else CardBorderDark)
                )

                val isLowVol = activeModes.contains(ScanTargetMode.LOW_VOLUME)
                FilterChip(
                    selected = isLowVol,
                    onClick = { onSelectTargetMode(ScanTargetMode.LOW_VOLUME) },
                    label = { Text("Low ${uiState.config.topSymbolsCount} Vol", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = if (isLowVol) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp)) }
                    } else null,
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isLowVol) CyanAccent else CardBorderDark)
                )

                val isAll = activeModes.contains(ScanTargetMode.ALL_FUTURES)
                FilterChip(
                    selected = isAll,
                    onClick = { onSelectTargetMode(ScanTargetMode.ALL_FUTURES) },
                    label = { Text("All", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = if (isAll) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp)) }
                    } else null,
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isAll) CyanAccent else CardBorderDark)
                )
            }

            HorizontalDivider(color = CardBorderDark, thickness = 1.dp)

            // Dual-TF Confluence & Timeframes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = null,
                        tint = if (uiState.config.requireMultiTimeframeConfluence) CyanAccent else TextTertiaryDark,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (uiState.config.requireMultiTimeframeConfluence) "Dual-TF Confluence" else "Any Active Timeframe",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Switch(
                    checked = uiState.config.requireMultiTimeframeConfluence,
                    onCheckedChange = { onToggleConfluence(it) },
                    colors = calmScannerSwitchColors()
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val is4h1d = uiState.config.timeframes.contains("4h") && uiState.config.timeframes.contains("1d") && uiState.config.timeframes.size == 2
                FilterChip(
                    selected = is4h1d,
                    onClick = { onSetTimeframePair(listOf("4h", "1d")) },
                    label = { Text("4h+1d", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (is4h1d) CyanAccent else CardBorderDark)
                )

                val is1h4h = uiState.config.timeframes.contains("1h") && uiState.config.timeframes.contains("4h") && uiState.config.timeframes.size == 2
                FilterChip(
                    selected = is1h4h,
                    onClick = { onSetTimeframePair(listOf("1h", "4h")) },
                    label = { Text("1h+4h", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (is1h4h) CyanAccent else CardBorderDark)
                )

                listOf("15m", "1h", "4h", "1d").forEach { tf ->
                    val isSelected = uiState.config.timeframes.contains(tf)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onToggleTimeframe(tf) },
                        label = { Text(tf.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = if (isSelected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                        } else null,
                        colors = calmScannerChipColors(),
                        border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                    )
                }
            }

            // Extra ADX + Auto-Loop + Sound Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleExtraAdx(!uiState.config.extraAdxEnabled) }
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = if (uiState.config.extraAdxEnabled) CyanAccent else TextTertiaryDark,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (uiState.config.extraAdxEnabled) "ADX+ On" else "ADX+ Off",
                        fontSize = 11.sp,
                        color = if (uiState.config.extraAdxEnabled) CyanAccent else TextTertiaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleAutoScan(!uiState.config.isAutoScanEnabled) }
                ) {
                    Text(
                        text = "Loop ${uiState.config.scanIntervalSeconds}s",
                        fontSize = 11.sp,
                        color = if (uiState.config.isAutoScanEnabled) CyanAccent else TextSecondaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = uiState.config.isAutoScanEnabled,
                        onCheckedChange = { onToggleAutoScan(it) },
                        colors = calmScannerSwitchColors()
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleSoundAlert(!uiState.config.isSoundAlertEnabled) }
                ) {
                    Text(
                        text = "Beep",
                        fontSize = 11.sp,
                        color = if (uiState.config.isSoundAlertEnabled) CyanAccent else TextSecondaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = uiState.config.isSoundAlertEnabled,
                        onCheckedChange = { onToggleSoundAlert(it) },
                        colors = calmScannerSwitchColors()
                    )
                }
            }

            // Progress bar when scanning
            AnimatedVisibility(visible = uiState.isScanning) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    LinearProgressIndicator(
                        progress = { uiState.currentProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = CyanAccent,
                        trackColor = SurfaceVariantDark
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Scanning: ${uiState.currentScanningSymbol}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "${uiState.scannedCount}/${uiState.totalSymbolsToScan}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondaryDark,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            // Status message
            Text(
                text = uiState.statusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryDark,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )

            // Subtle single-line Schedule & Telegram status integrated inside the scanner card
            val activeRules = scheduledConfig.activeRules
            if ((scheduledConfig.isEnabled && activeRules.isNotEmpty()) || scheduledStatus.pendingSignals.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceVariantDark.copy(alpha = 0.7f))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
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
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        val schedSummary = if (scheduledConfig.isEnabled && activeRules.isNotEmpty()) {
                            "Next: ${scheduledStatus.nextScheduledTimeIst} • TG ${scheduledStatus.pendingSignals.size}/${scheduledConfig.minSignalsToSend}"
                        } else {
                            "TG Queued: ${scheduledStatus.pendingSignals.size}/${scheduledConfig.minSignalsToSend}"
                        }
                        Text(
                            text = schedSummary,
                            color = TextSecondaryDark,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (scheduledStatus.pendingSignals.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(
                                onClick = onSendPendingTelegram,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(26.dp)
                                    .testTag("send_telegram_now_button")
                            ) {
                                Text("Send", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = onClearPendingTelegram,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(26.dp)
                                    .testTag("clear_telegram_queue_button")
                            ) {
                                Text("Clear", color = TextTertiaryDark, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }

            if (isBackgroundEnabled && (needsExactAlarm || needsBatteryUnrestricted)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AmberGold.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Allow BG after close:",
                            color = AmberGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (needsExactAlarm) {
                                TextButton(
                                    onClick = onOpenExactAlarmSettings,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(26.dp)
                                        .testTag("allow_exact_alarms_button")
                                ) {
                                    Text("Exact Alarms", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (needsBatteryUnrestricted) {
                                TextButton(
                                    onClick = onOpenBatterySettings,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(26.dp)
                                        .testTag("unrestrict_battery_button")
                                ) {
                                    Text("Battery", color = CyanAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Primary Scan Button (calm CyanAccent, crisp single line)
            val buttonLabel = "Scan " + ScanTargetMode.summarize(
                modes = uiState.config.effectiveTargetModes,
                topGainersCount = uiState.config.topGainersCount,
                topLosersCount = uiState.config.topLosersCount,
                topVolumeCount = uiState.config.topSymbolsCount
            )
            val tfSuffix = if (uiState.config.requireMultiTimeframeConfluence) {
                " (${uiState.config.timeframes.joinToString("+")})"
            } else {
                ""
            }

            if (uiState.isScanning) {
                Button(
                    onClick = onStopScan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("stop_scan_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Stop Scanning", fontWeight = FontWeight.Bold, color = Color.White)
                }
            } else {
                Button(
                    onClick = onStartScan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("start_scan_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Scan", tint = ObsidianDark, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$buttonLabel$tfSuffix",
                        fontWeight = FontWeight.Bold,
                        color = ObsidianDark,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerFilterBar(
    selectedTf: String,
    onSelectTf: (String) -> Unit,
    selectedSignal: String,
    onSelectSignal: (String) -> Unit,
    totalCount: Int,
    filteredCount: Int,
    onClearSignals: () -> Unit,
    onExportCsv: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Discovered Signals",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceVariantDark,
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Text(
                        text = "$filteredCount / $totalCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanAccent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (totalCount > 0) {
                    IconButton(onClick = onExportCsv) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Export CSV / Share",
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onClearSignals) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear Signals",
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Filter chips: Timeframe & Direction
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("ALL", "CONFLUENCE", "4h", "1d", "1h").forEach { tf ->
                val isSelected = selectedTf.equals(tf, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectTf(tf) },
                    label = { Text(if (tf == "ALL") "ALL" else tf.uppercase(), fontSize = 11.sp) },
                    colors = calmScannerChipColors(),
                    border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                )
            }

            listOf("ALL", "LONG", "SHORT", "SUPER$").forEach { filter ->
                val isSelected = selectedSignal.equals(filter, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectSignal(filter) },
                    label = { Text(filter, fontSize = 11.sp) },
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
    onCopySignal: () -> Unit
) {
    val isBullish = signal.isBullish
    val isSuper = signal.isSuperTrend
    val isConfluence = signal.isConfluence

    val directionColor = if (isBullish) EmeraldNeon else CoralRed
    val statusBg = if (isBullish) EmeraldDark.copy(alpha = 0.35f) else CoralRed.copy(alpha = 0.14f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signal_card_${signal.symbol}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, if (isConfluence) CyanAccent.copy(alpha = 0.45f) else CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header: Symbol, Timeframe, 24h % Change, Signal Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                        contentDescription = signal.signalType,
                        tint = directionColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = signal.symbol,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SurfaceVariantDark,
                                border = BorderStroke(1.dp, CardBorderDark)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isConfluence) {
                                        Icon(
                                            imageVector = Icons.Default.Layers,
                                            contentDescription = null,
                                            tint = CyanAccent,
                                            modifier = Modifier.size(11.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = signal.timeframe.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (signal.dayChangePercent != 0.0) {
                                Spacer(modifier = Modifier.width(4.dp))
                                val isPositive = signal.dayChangePercent > 0
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SurfaceVariantDark,
                                    border = BorderStroke(1.dp, CardBorderDark)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%+.1f%%", signal.dayChangePercent),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isPositive) EmeraldNeon else CoralRed,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = buildString {
                                if (signal.coinDcxPair.isNotBlank()) {
                                    append("${signal.coinDcxPair} • ")
                                }
                                append("${signal.timestampIst} (IST)")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiaryDark
                        )
                        if (signal.sourceLabel.isNotBlank()) {
                            Text(
                                text = signal.sourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanAccent.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Signal Pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusBg,
                    border = BorderStroke(1.dp, directionColor.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSuper) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = "Super Trend",
                                tint = directionColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        Text(
                            text = signal.dmiStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = directionColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            HorizontalDivider(color = CardBorderDark.copy(alpha = 0.5f), thickness = 1.dp)

            // Metrics Grid: Price & DMI Stop Loss
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Current Price", style = MaterialTheme.typography.labelSmall, color = TextTertiaryDark)
                    Text(
                        text = formatPrice(signal.currentPrice),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "DMI Candle SL", style = MaterialTheme.typography.labelSmall, color = TextTertiaryDark)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatPrice(signal.sl),
                            style = MaterialTheme.typography.bodyLarge,
                            color = CoralRed,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = String.format(Locale.US, "(%.1f%%)", signal.slDistancePercent),
                            style = MaterialTheme.typography.labelSmall,
                            color = CoralRed
                        )
                    }
                }
            }

            // Limit Entry (EMA) / TP / SL Strip
            if (signal.entryEma > 0.0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianDark.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Entry (EMA ${signal.emaPeriod})",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanAccent,
                                fontSize = 10.sp
                            )
                            Text(
                                text = formatPrice(signal.entryEma),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Target (TP)",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldNeon,
                                fontSize = 10.sp
                            )
                            Text(
                                text = formatPrice(signal.tpPrice),
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldNeon,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Signal SL",
                                style = MaterialTheme.typography.labelSmall,
                                color = CoralRed,
                                fontSize = 10.sp
                            )
                            Text(
                                text = formatPrice(signal.calculatedSlPrice),
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralRed,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            // Timeframe breakdown
            if (signal.timeframeDetails.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, CardBorderDark)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (signal.isConfluence) "Multi-Timeframe Breakdown:" else "Technical Metrics:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiaryDark,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )

                        signal.timeframeDetails.forEach { detail ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = ObsidianDark,
                                    border = BorderStroke(1.dp, CardBorderDark)
                                ) {
                                    Text(
                                        text = detail.timeframe.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }

                                Text(
                                    text = "RSI: ${String.format(Locale.US, "%.1f", detail.rsi)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimaryDark,
                                    fontFamily = FontFamily.Monospace
                                )

                                Text(
                                    text = "ADX: ${String.format(Locale.US, "%.1f", detail.adx)} (+DI: ${String.format(Locale.US, "%.0f", detail.plusDi)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondaryDark,
                                    fontFamily = FontFamily.Monospace
                                )

                                Text(
                                    text = detail.dmiStatus,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (detail.dmiStatus.startsWith("BULL")) EmeraldNeon else CoralRed,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Action Row: Acceleration Delta info & Copy button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (signal.adxDelta1 != 0.0) {
                    Text(
                        text = "ADX Δ1: +${String.format(Locale.US, "%.2f", signal.adxDelta1)}${if (signal.adxDelta2 != 0.0) " | Δ2: +${String.format(Locale.US, "%.2f", signal.adxDelta2)}" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (signal.extraAdxMatched) CyanAccent else TextTertiaryDark,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                OutlinedButton(
                    onClick = onCopySignal,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, CardBorderDark),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Signal",
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondaryDark
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyScannerState(
    uiState: ScannerUiState,
    onStartScan: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(22.dp)
            )

            Text(
                text = if (uiState.isScanning) "Scanning CoinDCX Futures..." else "No Active Breakout Setups",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            val modeDesc = ScanTargetMode.summarize(
                modes = uiState.config.effectiveTargetModes,
                topGainersCount = uiState.config.topGainersCount,
                topLosersCount = uiState.config.topLosersCount,
                topVolumeCount = uiState.config.topSymbolsCount
            )

            val tfDesc = if (uiState.config.requireMultiTimeframeConfluence && uiState.config.timeframes.size >= 2) {
                "Confluence [${uiState.config.timeframes.joinToString(" + ")}]"
            } else {
                "[${uiState.config.timeframes.joinToString(", ")}]"
            }

            Text(
                text = "Targeting $modeDesc ($tfDesc) with ADX > ${uiState.config.adxMin.toInt()} and RSI filter (20 - 85).",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
            )

            if (!uiState.isScanning) {
                Button(
                    onClick = onStartScan,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Start Scan Now", color = ObsidianDark, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun copySignalToClipboard(context: Context, signal: DmiSignalSetup) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val text = buildString {
        appendLine("⚡ COINDCX FUTURES DMI SIGNAL ⚡")
        appendLine("Symbol: ${signal.symbol}${if (signal.coinDcxPair.isNotBlank()) " (${signal.coinDcxPair})" else ""}")
        if (signal.sourceLabel.isNotBlank()) {
            appendLine("Source: ${signal.sourceLabel}")
        }
        appendLine("Timeframe: ${signal.timeframe}")
        appendLine("Status: ${signal.dmiStatus} (${signal.signalType})")
        appendLine("Current Price: ${formatPrice(signal.currentPrice)}")
        if (signal.entryEma > 0.0) {
            appendLine("Limit Entry (EMA ${signal.emaPeriod}): ${formatPrice(signal.entryEma)}")
            appendLine("Take Profit (TP): ${formatPrice(signal.tpPrice)}")
            appendLine("Signal SL: ${formatPrice(signal.calculatedSlPrice)}")
        }
        appendLine("DMI Candle SL: ${formatPrice(signal.sl)} (${String.format(Locale.US, "%.2f", signal.slDistancePercent)}%)")
        appendLine("RSI: ${String.format(Locale.US, "%.2f", signal.rsi)}")
        appendLine("ADX: ${String.format(Locale.US, "%.1f", signal.adx)} (+DI: ${String.format(Locale.US, "%.1f", signal.plusDi)}, -DI: ${String.format(Locale.US, "%.1f", signal.minusDi)})")
        if (signal.adxDelta1 != 0.0) {
            appendLine("ADX Velocity: Δ1=+${String.format(Locale.US, "%.2f", signal.adxDelta1)}${if (signal.adxDelta2 != 0.0) ", Δ2=+${String.format(Locale.US, "%.2f", signal.adxDelta2)}" else ""}")
        }
        if (signal.dayChangePercent != 0.0) {
            appendLine("24h % Change: ${String.format(Locale.US, "%+.2f%%", signal.dayChangePercent)}")
        }
        if (signal.timeframeDetails.size > 1) {
            appendLine("--- Timeframe Details ---")
            signal.timeframeDetails.forEach { detail ->
                appendLine("${detail.timeframe.uppercase()}: RSI ${String.format(Locale.US, "%.1f", detail.rsi)} | ADX ${String.format(Locale.US, "%.1f", detail.adx)} | ${detail.dmiStatus}")
            }
        }
        appendLine("Time: ${signal.timestampIst} IST")
    }
    val clip = ClipData.newPlainText("DMI Breakout Signal", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "Setup copied for ${signal.symbol}", Toast.LENGTH_SHORT).show()
}

private fun exportSignalsToCsv(context: Context, signals: List<DmiSignalSetup>) {
    if (signals.isEmpty()) return
    val csv = buildString {
        appendLine("Symbol,CoinDCXPair,Source,Timeframe,Status,Signal,Price,LimitEntryEMA,EmaPeriod,TP,SignalSL,DmiCandleSL,SLDistancePercent,RSI,ADX,ADXDelta1,ADXDelta2,DayChangePercent,TimeIST")
        signals.forEach { s ->
            appendLine("${s.symbol},${s.coinDcxPair},${s.sourceLabel},${s.timeframe},${s.dmiStatus},${s.signalType},${s.currentPrice},${s.entryEma},${s.emaPeriod},${s.tpPrice},${s.calculatedSlPrice},${s.sl},${s.slDistancePercent},${s.rsi},${s.adx},${s.adxDelta1},${s.adxDelta2},${s.dayChangePercent},${s.timestampIst}")
        }
    }
    val sendIntent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, csv)
        type = "text/plain"
    }
    context.startActivity(Intent.createChooser(sendIntent, "Export DMI Signals CSV"))
}

private fun formatPrice(price: Double): String {
    return when {
        price >= 1000.0 -> String.format(Locale.US, "%.2f", price)
        price >= 1.0 -> String.format(Locale.US, "%.4f", price)
        price >= 0.001 -> String.format(Locale.US, "%.6f", price)
        else -> String.format(Locale.US, "%.8f", price)
    }
}
