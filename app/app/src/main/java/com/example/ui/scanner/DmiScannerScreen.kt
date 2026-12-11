package com.example.ui.scanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.scanner.DmiSignalSetup
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScannerUiState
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DmiScannerScreen(
    viewModel: DmiScannerViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showConfigDialog by remember { mutableStateOf(false) }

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

    if (showConfigDialog) {
        ScannerConfigDialog(
            config = uiState.config,
            onDismiss = { showConfigDialog = false },
            onSave = { targetMode, topVol, topGain, topLose, requireConfluence, adx, interval, extraAdxEnabled, delta1, delta2, requireBoth, strictFilter ->
                viewModel.updateScannerConfig(
                    targetMode = targetMode,
                    topSymbolsCount = topVol,
                    topGainersCount = topGain,
                    topLosersCount = topLose,
                    requireConfluence = requireConfluence,
                    adxMin = adx,
                    scanIntervalSeconds = interval,
                    extraAdxEnabled = extraAdxEnabled,
                    extraAdxDelta1 = delta1,
                    extraAdxDelta2 = delta2,
                    extraAdxRequireBothCandles = requireBoth,
                    extraAdxAsStrictFilter = strictFilter
                )
                showConfigDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Control & Live Scanner Status Card
        item {
            ScannerControlCard(
                uiState = uiState,
                onStartScan = { viewModel.startScan() },
                onStopScan = { viewModel.stopScan() },
                onSelectTargetMode = { viewModel.setScanTargetMode(it) },
                onOpenConfig = { showConfigDialog = true },
                onToggleAutoScan = { viewModel.toggleAutoScan(it) },
                onToggleSoundAlert = { viewModel.toggleSoundAlert(it) },
                onToggleConfluence = { viewModel.toggleMultiTimeframeConfluence(it) },
                onSetTimeframePair = { viewModel.setTimeframes(it) },
                onToggleTimeframe = { viewModel.toggleTimeframeSelection(it) },
                onToggleExtraAdx = { viewModel.toggleExtraAdx(it) }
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
                    onCopySignal = { copySignalToClipboard(context, signal) },
                    onTakePaperTrade = {
                        viewModel.openPaperTradeOnSignal(signal, forceOpen = true)
                        Toast.makeText(
                            context,
                            "⚡ Paper Trade Opened for ${signal.symbol} with Dynamic Trailing SL",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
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
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onSelectTargetMode: (ScanTargetMode) -> Unit,
    onOpenConfig: () -> Unit,
    onToggleAutoScan: (Boolean) -> Unit,
    onToggleSoundAlert: (Boolean) -> Unit,
    onToggleConfluence: (Boolean) -> Unit,
    onSetTimeframePair: (List<String>) -> Unit,
    onToggleTimeframe: (String) -> Unit,
    onToggleExtraAdx: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_control_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Title & Status & Config Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(CyanAccent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "DMI Scanner",
                            tint = CyanAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "DMI & RSI Breakout Scanner",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Binance Futures • ADX > ${uiState.config.adxMin.toInt()} • 00:00 UTC",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondaryDark
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onOpenConfig,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Edit Scanner Settings",
                            tint = CyanAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Live status pill
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (uiState.isScanning) CyanAccent.copy(alpha = 0.15f) else SurfaceVariantDark,
                        border = BorderStroke(1.dp, if (uiState.isScanning) CyanAccent.copy(alpha = 0.5f) else CardBorderDark)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (uiState.isScanning) CyanAccent else TextTertiaryDark)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (uiState.isScanning) "Active" else "Idle",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isScanning) CyanAccent else TextSecondaryDark,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // Target Mode Switcher (Top Volume, Top Gainers, Top Losers, Gainers & Losers)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Scan Target List:",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Edit Rules in Settings ⚙️",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent,
                        modifier = Modifier.clickable { onOpenConfig() },
                        fontSize = 10.sp
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Top Volume
                    val isVol = uiState.config.scanTargetMode == ScanTargetMode.TOP_VOLUME
                    FilterChip(
                        selected = isVol,
                        onClick = { onSelectTargetMode(ScanTargetMode.TOP_VOLUME) },
                        label = { Text("Top ${uiState.config.topSymbolsCount} Vol", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        leadingIcon = if (isVol) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanAccent.copy(alpha = 0.2f),
                            selectedLabelColor = CyanAccent,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (isVol) CyanAccent else CardBorderDark)
                    )

                    // Top Gainers
                    val isGain = uiState.config.scanTargetMode == ScanTargetMode.TOP_GAINERS
                    FilterChip(
                        selected = isGain,
                        onClick = { onSelectTargetMode(ScanTargetMode.TOP_GAINERS) },
                        label = { Text("Top ${uiState.config.topGainersCount} Gainers", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                tint = if (isGain) EmeraldNeon else EmeraldNeon.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldDark.copy(alpha = 0.4f),
                            selectedLabelColor = EmeraldNeon,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (isGain) EmeraldNeon else CardBorderDark)
                    )

                    // Top Losers
                    val isLose = uiState.config.scanTargetMode == ScanTargetMode.TOP_LOSERS
                    FilterChip(
                        selected = isLose,
                        onClick = { onSelectTargetMode(ScanTargetMode.TOP_LOSERS) },
                        label = { Text("Top ${uiState.config.topLosersCount} Losers", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = if (isLose) CoralRed else CoralRed.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CoralRed.copy(alpha = 0.2f),
                            selectedLabelColor = CoralRed,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (isLose) CoralRed else CardBorderDark)
                    )

                    // Gainers & Losers Combined
                    val isBoth = uiState.config.scanTargetMode == ScanTargetMode.GAINERS_AND_LOSERS
                    FilterChip(
                        selected = isBoth,
                        onClick = { onSelectTargetMode(ScanTargetMode.GAINERS_AND_LOSERS) },
                        label = { Text("Gain + Lose (${uiState.config.topGainersCount}+${uiState.config.topLosersCount})", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.SwapVert,
                                contentDescription = null,
                                tint = if (isBoth) AmberGold else TextTertiaryDark,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                            selectedLabelColor = AmberGold,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (isBoth) AmberGold else CardBorderDark)
                    )
                }
            }

            HorizontalDivider(color = CardBorderDark, thickness = 1.dp)

            // Multi-Timeframe Confluence Section (e.g. 4h + 1d or 1h + 4h)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = null,
                            tint = if (uiState.config.requireMultiTimeframeConfluence) AmberGold else TextTertiaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "Dual-TF Confluence Filter",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (uiState.config.requireMultiTimeframeConfluence)
                                    "Must trigger in BOTH timeframes (e.g. 4h AND 1d)"
                                else "Outputs signals from ANY active timeframe",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.config.requireMultiTimeframeConfluence) AmberGold else TextTertiaryDark,
                                fontSize = 10.sp
                            )
                        }
                    }

                    Switch(
                        checked = uiState.config.requireMultiTimeframeConfluence,
                        onCheckedChange = { onToggleConfluence(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AmberGold,
                            checkedTrackColor = AmberGold.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextTertiaryDark,
                            uncheckedTrackColor = SurfaceVariantDark
                        )
                    )
                }

                // Timeframe Presets
                Text(
                    text = "Timeframe Pairs & Selection:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiaryDark
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val is4h1d = uiState.config.timeframes.contains("4h") && uiState.config.timeframes.contains("1d") && uiState.config.timeframes.size == 2
                    FilterChip(
                        selected = is4h1d,
                        onClick = { onSetTimeframePair(listOf("4h", "1d")) },
                        label = { Text("4h + 1d (Recommended)", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold.copy(alpha = 0.25f),
                            selectedLabelColor = AmberGold,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (is4h1d) AmberGold else CardBorderDark)
                    )

                    val is1h4h = uiState.config.timeframes.contains("1h") && uiState.config.timeframes.contains("4h") && uiState.config.timeframes.size == 2
                    FilterChip(
                        selected = is1h4h,
                        onClick = { onSetTimeframePair(listOf("1h", "4h")) },
                        label = { Text("1h + 4h", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold.copy(alpha = 0.25f),
                            selectedLabelColor = AmberGold,
                            containerColor = SurfaceVariantDark,
                            labelColor = TextSecondaryDark
                        ),
                        border = BorderStroke(1.dp, if (is1h4h) AmberGold else CardBorderDark)
                    )

                    listOf("15m", "1h", "4h", "1d").forEach { tf ->
                        val isSelected = uiState.config.timeframes.contains(tf)
                        FilterChip(
                            selected = isSelected,
                            onClick = { onToggleTimeframe(tf) },
                            label = { Text(tf.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanAccent.copy(alpha = 0.2f),
                                selectedLabelColor = CyanAccent,
                                containerColor = SurfaceVariantDark,
                                labelColor = TextSecondaryDark
                            ),
                            border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                        )
                    }
                }
            }

            HorizontalDivider(color = CardBorderDark, thickness = 1.dp)

            // Extra ADX Acceleration Banner & Control
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = if (uiState.config.extraAdxEnabled) CyanAccent else TextTertiaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "ADX Acceleration (extra_adx)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold
                            )
                            val conditionSummary = if (!uiState.config.extraAdxEnabled) {
                                "Condition Disabled / Off"
                            } else if (uiState.config.extraAdxRequireBothCandles) {
                                "Δ1 > ${uiState.config.extraAdxDelta1} and Δ2 > ${uiState.config.extraAdxDelta2}"
                            } else {
                                "Δ1 (curr-prev) > ${uiState.config.extraAdxDelta1}"
                            }

                            val modeLabel = if (uiState.config.extraAdxAsStrictFilter) "• [Strict Filter]" else "• [Super Signal $]"

                            Text(
                                text = "$conditionSummary $modeLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.config.extraAdxEnabled) CyanAccent else TextTertiaryDark,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Switch(
                        checked = uiState.config.extraAdxEnabled,
                        onCheckedChange = { onToggleExtraAdx(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyanAccent,
                            checkedTrackColor = CyanAccent.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextTertiaryDark,
                            uncheckedTrackColor = SurfaceVariantDark
                        )
                    )
                }
            }

            // Progress bar when active
            AnimatedVisibility(visible = uiState.isScanning) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { uiState.currentProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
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
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${uiState.scannedCount}/${uiState.totalSymbolsToScan}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondaryDark
                        )
                    }
                }
            }

            // Status message
            Text(
                text = uiState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )

            HorizontalDivider(color = CardBorderDark, thickness = 1.dp)

            // Switches: Auto-Loop and Sound Alert
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Auto Scan Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleAutoScan(!uiState.config.isAutoScanEnabled) }
                ) {
                    Switch(
                        checked = uiState.config.isAutoScanEnabled,
                        onCheckedChange = { onToggleAutoScan(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyanAccent,
                            checkedTrackColor = CyanAccent.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextTertiaryDark,
                            uncheckedTrackColor = SurfaceVariantDark
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Auto-Loop",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Every ${uiState.config.scanIntervalSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiaryDark
                        )
                    }
                }

                // Audio Alert Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleSoundAlert(!uiState.config.isSoundAlertEnabled) }
                ) {
                    Switch(
                        checked = uiState.config.isSoundAlertEnabled,
                        onCheckedChange = { onToggleSoundAlert(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AmberGold,
                            checkedTrackColor = AmberGold.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextTertiaryDark,
                            uncheckedTrackColor = SurfaceVariantDark
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Sound Alert",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "3x Beep on Signal",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiaryDark
                        )
                    }
                }
            }

            // Primary Scan Button
            val buttonText = when (uiState.config.scanTargetMode) {
                ScanTargetMode.TOP_VOLUME -> "Scan Top ${uiState.config.topSymbolsCount} Volume"
                ScanTargetMode.TOP_GAINERS -> "Scan Top ${uiState.config.topGainersCount} Gainers (00:00 UTC)"
                ScanTargetMode.TOP_LOSERS -> "Scan Top ${uiState.config.topLosersCount} Losers (00:00 UTC)"
                ScanTargetMode.GAINERS_AND_LOSERS -> "Scan Top ${uiState.config.topGainersCount} Gainers & ${uiState.config.topLosersCount} Losers"
            }

            val buttonColor = when (uiState.config.scanTargetMode) {
                ScanTargetMode.TOP_VOLUME -> CyanAccent
                ScanTargetMode.TOP_GAINERS -> EmeraldNeon
                ScanTargetMode.TOP_LOSERS -> CoralRed
                ScanTargetMode.GAINERS_AND_LOSERS -> AmberGold
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (uiState.isScanning) {
                    Button(
                        onClick = onStopScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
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
                            .height(48.dp)
                            .testTag("start_scan_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Scan", tint = ObsidianDark, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.config.requireMultiTimeframeConfluence)
                                "$buttonText (Confluence [${uiState.config.timeframes.joinToString(" + ")}])"
                            else buttonText,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianDark,
                            fontSize = 13.sp
                        )
                    }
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
                    color = CyanAccent.copy(alpha = 0.15f)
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
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onClearSignals) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear Signals",
                            tint = TextTertiaryDark,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Filter chips: Timeframe & Direction
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL", "CONFLUENCE", "4h", "1d", "1h").forEach { tf ->
                val isSelected = selectedTf.equals(tf, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectTf(tf) },
                    label = { Text(if (tf == "ALL") "ALL" else tf.uppercase()) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SurfaceVariantDark,
                        selectedLabelColor = TextPrimaryDark,
                        containerColor = ObsidianDark,
                        labelColor = TextTertiaryDark
                    ),
                    border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                )
            }

            listOf("ALL", "LONG", "SHORT", "SUPER$").forEach { filter ->
                val isSelected = selectedSignal.equals(filter, ignoreCase = true)
                val chipColor = when (filter) {
                    "LONG" -> EmeraldNeon
                    "SHORT" -> CoralRed
                    "SUPER$" -> AmberGold
                    else -> CyanAccent
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectSignal(filter) },
                    label = { Text(filter) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = chipColor.copy(alpha = 0.2f),
                        selectedLabelColor = chipColor,
                        containerColor = ObsidianDark,
                        labelColor = TextTertiaryDark
                    ),
                    border = BorderStroke(1.dp, if (isSelected) chipColor else CardBorderDark)
                )
            }
        }
    }
}

@Composable
fun DmiSignalCard(
    signal: DmiSignalSetup,
    onCopySignal: () -> Unit,
    onTakePaperTrade: () -> Unit
) {
    val isBullish = signal.isBullish
    val isSuper = signal.isSuperTrend
    val isConfluence = signal.isConfluence

    val accentColor = when {
        isConfluence -> AmberGold
        isBullish && isSuper -> AmberGold
        isBullish -> EmeraldNeon
        !isBullish && isSuper -> AmberGold
        else -> CoralRed
    }

    val statusBg = when {
        isBullish -> EmeraldDark.copy(alpha = 0.4f)
        else -> CoralRed.copy(alpha = 0.15f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signal_card_${signal.symbol}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, accentColor.copy(alpha = if (isConfluence) 0.8f else 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Symbol, Timeframe, 24h / UTC % Change, Signal Badge & Timestamp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                            contentDescription = signal.signalType,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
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
                                color = if (isConfluence) AmberGold.copy(alpha = 0.2f) else SurfaceVariantDark,
                                border = BorderStroke(1.dp, if (isConfluence) AmberGold else CardBorderDark)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isConfluence) {
                                        Icon(
                                            imageVector = Icons.Default.Layers,
                                            contentDescription = null,
                                            tint = AmberGold,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = signal.timeframe.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isConfluence) AmberGold else CyanAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (signal.dayChangePercent != 0.0) {
                                Spacer(modifier = Modifier.width(4.dp))
                                val isPositive = signal.dayChangePercent > 0
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isPositive) EmeraldDark.copy(alpha = 0.5f) else CoralRed.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, if (isPositive) EmeraldNeon.copy(alpha = 0.5f) else CoralRed.copy(alpha = 0.5f))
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
                            text = "${signal.timestampIst} (IST)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiaryDark
                        )
                    }
                }

                // Signal Pill (BULL$, BULLISH, BEAR$, BEARISH)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusBg,
                    border = BorderStroke(1.dp, accentColor)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSuper) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = "Super Trend",
                                tint = AmberGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = signal.dmiStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    }
                }
            }

            HorizontalDivider(color = CardBorderDark.copy(alpha = 0.5f), thickness = 1.dp)

            // Metrics Grid: Price & Stop Loss
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Current Price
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

                // Stop Loss
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Calculated SL", style = MaterialTheme.typography.labelSmall, color = TextTertiaryDark)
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

            // Timeframe breakdown if Confluence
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
                            color = if (signal.isConfluence) AmberGold else TextTertiaryDark,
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
                                    color = if (detail.rsi >= 70 || detail.rsi <= 30) AmberGold else TextPrimaryDark,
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
                        color = if (signal.extraAdxMatched) AmberGold else TextTertiaryDark,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onTakePaperTrade,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanAccent.copy(alpha = 0.2f),
                            contentColor = CyanAccent
                        ),
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "Paper Trade",
                            tint = CyanAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Paper Trade",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CyanAccent
                        )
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
}

@Composable
fun EmptyScannerState(
    uiState: ScannerUiState,
    onStartScan: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(CyanAccent.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(30.dp)
                )
            }

            Text(
                text = if (uiState.isScanning) "Scanning Binance USDT Futures..." else "No Active Breakout Setups",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            val modeDesc = when (uiState.config.scanTargetMode) {
                ScanTargetMode.TOP_VOLUME -> "Top ${uiState.config.topSymbolsCount} volume symbols"
                ScanTargetMode.TOP_GAINERS -> "Top ${uiState.config.topGainersCount} percentage gainers from 00:00 UTC"
                ScanTargetMode.TOP_LOSERS -> "Top ${uiState.config.topLosersCount} percentage losers from 00:00 UTC"
                ScanTargetMode.GAINERS_AND_LOSERS -> "Top ${uiState.config.topGainersCount} Gainers + Top ${uiState.config.topLosersCount} Losers"
            }

            val tfDesc = if (uiState.config.requireMultiTimeframeConfluence && uiState.config.timeframes.size >= 2) {
                "Requiring Confluence in BOTH [${uiState.config.timeframes.joinToString(" + ")}]"
            } else {
                "Scanning [${uiState.config.timeframes.joinToString(", ")}]"
            }

            val extraAdxDesc = if (uiState.config.extraAdxEnabled) {
                "with extra_adx (Δ1>${uiState.config.extraAdxDelta1}${if (uiState.config.extraAdxRequireBothCandles) " & Δ2>${uiState.config.extraAdxDelta2}" else ""})"
            } else {
                "with extra_adx disabled"
            }

            Text(
                text = "Targeting $modeDesc ($tfDesc) with Wilder's RMA DMI Crossover (ADX > ${uiState.config.adxMin.toInt()}), RSI filter (20 - 85), $extraAdxDesc.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondaryDark,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            if (!uiState.isScanning) {
                Button(
                    onClick = onStartScan,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text("Start Scan Now", color = ObsidianDark, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerConfigDialog(
    config: ScannerConfig,
    onDismiss: () -> Unit,
    onSave: (
        targetMode: ScanTargetMode,
        topVol: Int,
        topGain: Int,
        topLose: Int,
        requireConfluence: Boolean,
        adxMin: Double,
        scanInterval: Int,
        extraAdxEnabled: Boolean,
        extraAdxDelta1: Double,
        extraAdxDelta2: Double,
        extraAdxRequireBoth: Boolean,
        extraAdxStrictFilter: Boolean
    ) -> Unit
) {
    var selectedTargetMode by remember { mutableStateOf(config.scanTargetMode) }
    var topVolumeStr by remember { mutableStateOf(config.topSymbolsCount.toString()) }
    var topGainersStr by remember { mutableStateOf(config.topGainersCount.toString()) }
    var topLosersStr by remember { mutableStateOf(config.topLosersCount.toString()) }
    var requireConfluence by remember { mutableStateOf(config.requireMultiTimeframeConfluence) }
    var adxMinStr by remember { mutableStateOf(config.adxMin.toString()) }
    var scanIntervalStr by remember { mutableStateOf(config.scanIntervalSeconds.toString()) }

    // extra_adx configuration state
    var extraAdxEnabled by remember { mutableStateOf(config.extraAdxEnabled) }
    var delta1Str by remember { mutableStateOf(config.extraAdxDelta1.toString()) }
    var delta2Str by remember { mutableStateOf(config.extraAdxDelta2.toString()) }
    var requireBothCandles by remember { mutableStateOf(config.extraAdxRequireBothCandles) }
    var extraAdxStrictFilter by remember { mutableStateOf(config.extraAdxAsStrictFilter) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Tune, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scanner Target & Rules", fontWeight = FontWeight.Bold, color = TextPrimaryDark)
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Section 1: Scan Target
                item {
                    Text(
                        text = "1. Scan Mode (Target Universe):",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ScanTargetMode.values().forEach { mode ->
                            val isSelected = selectedTargetMode == mode
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) CyanAccent.copy(alpha = 0.15f) else SurfaceVariantDark,
                                border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTargetMode = mode }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = when (mode) {
                                            ScanTargetMode.TOP_VOLUME -> Icons.Default.Bolt
                                            ScanTargetMode.TOP_GAINERS -> Icons.Default.ArrowUpward
                                            ScanTargetMode.TOP_LOSERS -> Icons.Default.ArrowDownward
                                            ScanTargetMode.GAINERS_AND_LOSERS -> Icons.Default.SwapVert
                                        },
                                        contentDescription = null,
                                        tint = if (isSelected) CyanAccent else TextTertiaryDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = mode.label,
                                        color = if (isSelected) TextPrimaryDark else TextSecondaryDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    HorizontalDivider(color = CardBorderDark)
                }

                // Section 2: Multi-Timeframe Confluence
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "2. Dual-TF Confluence Filter",
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "Require symbol in BOTH timeframes (e.g. 4h + 1d or 1h + 4h)",
                                color = AmberGold,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = requireConfluence,
                            onCheckedChange = { requireConfluence = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmberGold,
                                checkedTrackColor = AmberGold.copy(alpha = 0.3f)
                            )
                        )
                    }
                }

                item {
                    HorizontalDivider(color = CardBorderDark)
                }

                // Section 3: extra_adx Condition Customization
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "3. extra_adx Condition Adjustment",
                                    color = TextPrimaryDark,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "Configure / Modify / Remove ADX acceleration condition",
                                    color = CyanAccent,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = extraAdxEnabled,
                                onCheckedChange = { extraAdxEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CyanAccent,
                                    checkedTrackColor = CyanAccent.copy(alpha = 0.3f)
                                )
                            )
                        }

                        if (extraAdxEnabled) {
                            // Quick presets for extra_adx
                            Text(
                                text = "Quick Condition Presets:",
                                fontSize = 11.sp,
                                color = TextTertiaryDark
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = delta1Str == "1.5" && delta2Str == "1.5" && requireBothCandles && !extraAdxStrictFilter,
                                    onClick = {
                                        delta1Str = "1.5"
                                        delta2Str = "1.5"
                                        requireBothCandles = true
                                        extraAdxStrictFilter = false
                                    },
                                    label = { Text("Default (>1.5 & >1.5)", fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(containerColor = SurfaceVariantDark, labelColor = TextSecondaryDark)
                                )
                                FilterChip(
                                    selected = delta1Str == "1.0" && delta2Str == "1.0" && requireBothCandles,
                                    onClick = {
                                        delta1Str = "1.0"
                                        delta2Str = "1.0"
                                        requireBothCandles = true
                                    },
                                    label = { Text("Moderate (>1.0 & >1.0)", fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(containerColor = SurfaceVariantDark, labelColor = TextSecondaryDark)
                                )
                                FilterChip(
                                    selected = delta1Str == "2.0" && delta2Str == "2.0" && requireBothCandles,
                                    onClick = {
                                        delta1Str = "2.0"
                                        delta2Str = "2.0"
                                        requireBothCandles = true
                                    },
                                    label = { Text("High Spike (>2.0 & >2.0)", fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(containerColor = SurfaceVariantDark, labelColor = TextSecondaryDark)
                                )
                                FilterChip(
                                    selected = delta1Str == "1.5" && !requireBothCandles,
                                    onClick = {
                                        delta1Str = "1.5"
                                        requireBothCandles = false
                                    },
                                    label = { Text("Single Candle (>1.5 only)", fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(containerColor = SurfaceVariantDark, labelColor = TextSecondaryDark)
                                )
                            }

                            // Delta 1 and Delta 2 Inputs
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = delta1Str,
                                    onValueChange = { delta1Str = it },
                                    label = { Text("Δ1 (curr - prev)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )

                                if (requireBothCandles) {
                                    OutlinedTextField(
                                        value = delta2Str,
                                        onValueChange = { delta2Str = it },
                                        label = { Text("Δ2 (prev - p.prev)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                            }

                            // Toggle: Require both candles (AND) vs Single recent candle
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Require 2-Candle Consecutive Jump (AND)",
                                        color = TextPrimaryDark,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (requireBothCandles) "(curr - prev > Δ1) AND (prev - prev_prev > Δ2)" else "(curr - prev > Δ1) only",
                                        color = TextTertiaryDark,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Switch(
                                    checked = requireBothCandles,
                                    onCheckedChange = { requireBothCandles = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CyanAccent,
                                        checkedTrackColor = CyanAccent.copy(alpha = 0.3f)
                                    )
                                )
                            }

                            // Toggle: Strict Filter vs Super Flag
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Strict Filter Mode",
                                        color = TextPrimaryDark,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (extraAdxStrictFilter) "Suppress/discard any signal that fails extra_adx" else "Allow normal signals, tag acceleration with BULL$ / BEAR$",
                                        color = if (extraAdxStrictFilter) CoralRed else TextTertiaryDark,
                                        fontSize = 10.sp
                                    )
                                }
                                Switch(
                                    checked = extraAdxStrictFilter,
                                    onCheckedChange = { extraAdxStrictFilter = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = AmberGold,
                                        checkedTrackColor = AmberGold.copy(alpha = 0.3f)
                                    )
                                )
                            }
                        }
                    }
                }

                item {
                    HorizontalDivider(color = CardBorderDark)
                }

                // Section 4: General Quantities & Limits
                item {
                    Text(
                        text = "4. Quantities & Thresholds:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )
                }

                item {
                    OutlinedTextField(
                        value = topVolumeStr,
                        onValueChange = { topVolumeStr = it },
                        label = { Text("Top Volume Symbols Count") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = topGainersStr,
                            onValueChange = { topGainersStr = it },
                            label = { Text("Top Gainers Count") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = topLosersStr,
                            onValueChange = { topLosersStr = it },
                            label = { Text("Top Losers Count") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = adxMinStr,
                            onValueChange = { adxMinStr = it },
                            label = { Text("Min ADX Baseline") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = scanIntervalStr,
                            onValueChange = { scanIntervalStr = it },
                            label = { Text("Loop Interval (sec)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val vol = topVolumeStr.toIntOrNull() ?: 100
                    val gain = topGainersStr.toIntOrNull() ?: 10
                    val lose = topLosersStr.toIntOrNull() ?: 10
                    val adx = adxMinStr.toDoubleOrNull() ?: 20.0
                    val interval = scanIntervalStr.toIntOrNull() ?: 15
                    val d1 = delta1Str.toDoubleOrNull() ?: 1.5
                    val d2 = delta2Str.toDoubleOrNull() ?: 1.5

                    onSave(
                        selectedTargetMode,
                        vol,
                        gain,
                        lose,
                        requireConfluence,
                        adx,
                        interval,
                        extraAdxEnabled,
                        d1,
                        d2,
                        requireBothCandles,
                        extraAdxStrictFilter
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent)
            ) {
                Text("Save Settings", color = ObsidianDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondaryDark)
            }
        },
        containerColor = SurfaceDark
    )
}

private fun copySignalToClipboard(context: Context, signal: DmiSignalSetup) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val text = buildString {
        appendLine("⚡ DMI BREAKOUT SIGNAL ⚡")
        appendLine("Symbol: ${signal.symbol}")
        appendLine("Timeframe: ${signal.timeframe}")
        appendLine("Status: ${signal.dmiStatus} (${signal.signalType})")
        appendLine("Current Price: ${formatPrice(signal.currentPrice)}")
        appendLine("Stop Loss: ${formatPrice(signal.sl)} (${String.format(Locale.US, "%.2f", signal.slDistancePercent)}%)")
        appendLine("RSI: ${String.format(Locale.US, "%.2f", signal.rsi)}")
        appendLine("ADX: ${String.format(Locale.US, "%.1f", signal.adx)} (+DI: ${String.format(Locale.US, "%.1f", signal.plusDi)}, -DI: ${String.format(Locale.US, "%.1f", signal.minusDi)})")
        if (signal.adxDelta1 != 0.0) {
            appendLine("ADX Velocity: Δ1=+${String.format(Locale.US, "%.2f", signal.adxDelta1)}${if (signal.adxDelta2 != 0.0) ", Δ2=+${String.format(Locale.US, "%.2f", signal.adxDelta2)}" else ""}")
        }
        if (signal.dayChangePercent != 0.0) {
            appendLine("00:00 UTC % Change: ${String.format(Locale.US, "%+.2f%%", signal.dayChangePercent)}")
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
        appendLine("Symbol,Timeframe,Status,Signal,Price,StopLoss,SLDistancePercent,RSI,ADX,ADXDelta1,ADXDelta2,DayChangePercent,TimeIST")
        signals.forEach { s ->
            appendLine("${s.symbol},${s.timeframe},${s.dmiStatus},${s.signalType},${s.currentPrice},${s.sl},${s.slDistancePercent},${s.rsi},${s.adx},${s.adxDelta1},${s.adxDelta2},${s.dayChangePercent},${s.timestampIst}")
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
