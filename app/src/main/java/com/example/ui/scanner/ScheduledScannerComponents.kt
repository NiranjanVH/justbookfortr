package com.example.ui.scanner

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.scanner.ScanTargetMode
import com.example.data.scanner.ScannerConfig
import com.example.data.scanner.ScheduleRule
import com.example.data.scanner.ScheduledScanConfig
import com.example.ui.theme.CardBorderDark
import com.example.ui.theme.CoralRed
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.ObsidianDark
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.TextTertiaryDark
import java.util.Locale
import java.util.UUID

@Composable
private fun calmSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = CyanAccent,
    checkedTrackColor = CyanAccent.copy(alpha = 0.28f),
    checkedBorderColor = CyanAccent.copy(alpha = 0.5f),
    uncheckedThumbColor = TextTertiaryDark,
    uncheckedTrackColor = ObsidianDark,
    uncheckedBorderColor = CardBorderDark
)

@Composable
private fun calmChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = CyanAccent.copy(alpha = 0.16f),
    selectedLabelColor = CyanAccent,
    selectedLeadingIconColor = CyanAccent,
    containerColor = SurfaceVariantDark,
    labelColor = TextSecondaryDark
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TelegramScheduleSettingsDialog(
    currentConfig: ScheduledScanConfig,
    scannerConfig: ScannerConfig,
    isTestingTelegram: Boolean,
    telegramTestMessage: String?,
    onTestTelegram: (botToken: String, chatId: String, draftConfig: ScheduledScanConfig) -> Unit,
    onClearTestMessage: () -> Unit,
    onExportBackupJson: (ScheduledScanConfig) -> String = { "{}" },
    onRestoreBackupJson: (String) -> Result<ScheduledScanConfig> = { Result.failure(UnsupportedOperationException()) },
    onDismiss: () -> Unit,
    onSave: (ScheduledScanConfig, ScannerConfig) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }

    // Tab 0: Schedules state
    var masterEnabled by remember { mutableStateOf(currentConfig.isEnabled) }
    var rules by remember {
        mutableStateOf(currentConfig.rules.ifEmpty { listOf(ScheduledScanConfig.defaultMorningRule()) })
    }
    var expandedRuleId by remember { mutableStateOf(rules.firstOrNull()?.id) }

    // Tab 1: Filters & ADX state
    var selectedTargetModes by remember { mutableStateOf(scannerConfig.effectiveTargetModes) }
    var topVolumeStr by remember { mutableStateOf(scannerConfig.topSymbolsCount.toString()) }
    var topGainersStr by remember { mutableStateOf(scannerConfig.topGainersCount.toString()) }
    var topLosersStr by remember { mutableStateOf(scannerConfig.topLosersCount.toString()) }
    var requireConfluence by remember { mutableStateOf(scannerConfig.requireMultiTimeframeConfluence) }
    var adxMinStr by remember { mutableStateOf(scannerConfig.adxMin.toString()) }
    var scanIntervalStr by remember { mutableStateOf(scannerConfig.scanIntervalSeconds.toString()) }
    var extraAdxEnabled by remember { mutableStateOf(scannerConfig.extraAdxEnabled) }
    var delta1Str by remember { mutableStateOf(scannerConfig.extraAdxDelta1.toString()) }
    var delta2Str by remember { mutableStateOf(scannerConfig.extraAdxDelta2.toString()) }
    var requireBothCandles by remember { mutableStateOf(scannerConfig.extraAdxRequireBothCandles) }
    var extraAdxStrictFilter by remember { mutableStateOf(scannerConfig.extraAdxAsStrictFilter) }
    var blockedSymbolsStr by remember { mutableStateOf(scannerConfig.blockedSymbols.joinToString(", ")) }
    var v2AdxCrossMinStr by remember { mutableStateOf(scannerConfig.v2AdxCrossMin.toString()) }
    var v2CrossDiDiffMinStr by remember { mutableStateOf(scannerConfig.v2CrossDiDiffMin.toString()) }
    var v2CrossDiMinC0Str by remember { mutableStateOf(scannerConfig.v2CrossDiMinC0.toString()) }
    var v2KissAdxMinStr by remember { mutableStateOf(scannerConfig.v2KissAdxMin.toString()) }
    var v2KissDiMinC0Str by remember { mutableStateOf(scannerConfig.v2KissDiMinC0.toString()) }

    LaunchedEffect(scannerConfig) {
        selectedTargetModes = scannerConfig.effectiveTargetModes
        topVolumeStr = scannerConfig.topSymbolsCount.toString()
        topGainersStr = scannerConfig.topGainersCount.toString()
        topLosersStr = scannerConfig.topLosersCount.toString()
        requireConfluence = scannerConfig.requireMultiTimeframeConfluence
        adxMinStr = scannerConfig.adxMin.toString()
        scanIntervalStr = scannerConfig.scanIntervalSeconds.toString()
        extraAdxEnabled = scannerConfig.extraAdxEnabled
        delta1Str = scannerConfig.extraAdxDelta1.toString()
        delta2Str = scannerConfig.extraAdxDelta2.toString()
        requireBothCandles = scannerConfig.extraAdxRequireBothCandles
        extraAdxStrictFilter = scannerConfig.extraAdxAsStrictFilter
        blockedSymbolsStr = scannerConfig.blockedSymbols.joinToString(", ")
        v2AdxCrossMinStr = scannerConfig.v2AdxCrossMin.toString()
        v2CrossDiDiffMinStr = scannerConfig.v2CrossDiDiffMin.toString()
        v2CrossDiMinC0Str = scannerConfig.v2CrossDiMinC0.toString()
        v2KissAdxMinStr = scannerConfig.v2KissAdxMin.toString()
        v2KissDiMinC0Str = scannerConfig.v2KissDiMinC0.toString()
    }

    // Tab 2: Telegram state
    var minSignalsStr by remember { mutableStateOf(currentConfig.minSignalsToSend.toString()) }
    var botToken by remember { mutableStateOf(currentConfig.telegramBotToken) }
    var chatId by remember { mutableStateOf(currentConfig.telegramChatId) }
    var autoSendLiveSignals by remember { mutableStateOf(currentConfig.autoSendLiveScanToTelegram) }
    var isTokenVisible by remember { mutableStateOf(false) }
    var backupStatusMsg by remember { mutableStateOf<String?>(null) }

    fun buildDraftScheduleConfig(): ScheduledScanConfig {
        val cleanRules = rules.ifEmpty { listOf(ScheduledScanConfig.defaultMorningRule()) }
        val first = cleanRules.first()
        return currentConfig.copy(
            isEnabled = masterEnabled,
            scheduleHourIst = first.hourIst,
            scheduleMinuteIst = first.minuteIst,
            scheduledTimeframe = first.effectiveTimeframes.firstOrNull() ?: first.timeframe,
            minSignalsToSend = (minSignalsStr.toIntOrNull() ?: 3).coerceIn(1, 50),
            tpPercent = first.tpPercent,
            slPercent = first.slPercent,
            slReferenceMode = first.slReferenceMode,
            telegramBotToken = botToken.trim(),
            telegramChatId = chatId.trim(),
            autoSendLiveScanToTelegram = autoSendLiveSignals,
            rules = cleanRules
        )
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                // Save current draft before exporting so unsaved token/chatId are included
                val jsonText = onExportBackupJson(buildDraftScheduleConfig())
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonText.toByteArray(Charsets.UTF_8))
                }
                backupStatusMsg = "Backup exported successfully."
                Toast.makeText(context, "Settings backup exported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                backupStatusMsg = "Export failed: ${e.message ?: "Unknown error"}"
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val res = onRestoreBackupJson(raw)
                if (res.isSuccess) {
                    val restored = res.getOrThrow()
                    masterEnabled = restored.isEnabled
                    rules = restored.rules.ifEmpty { listOf(ScheduledScanConfig.defaultMorningRule()) }
                    expandedRuleId = rules.firstOrNull()?.id
                    minSignalsStr = restored.minSignalsToSend.toString()
                    botToken = restored.telegramBotToken
                    chatId = restored.telegramChatId
                    autoSendLiveSignals = restored.autoSendLiveScanToTelegram
                    backupStatusMsg = "Restored Bot Token, Chat ID & ${rules.size} schedule(s)!"
                    Toast.makeText(context, "Settings restored!", Toast.LENGTH_SHORT).show()
                } else {
                    backupStatusMsg = "Restore failed: ${res.exceptionOrNull()?.message ?: "Invalid file"}"
                }
            } catch (e: Exception) {
                backupStatusMsg = "Restore failed: ${e.message ?: "Unknown error"}"
            }
        }
    }

    fun buildDraftScannerConfig(): ScannerConfig {
        val normalizedModes = ScanTargetMode.normalizeModes(selectedTargetModes, scannerConfig.scanTargetMode)
        return scannerConfig.copy(
            scanTargetMode = normalizedModes.firstOrNull() ?: scannerConfig.scanTargetMode,
            scanTargetModes = normalizedModes,
            topSymbolsCount = (topVolumeStr.toIntOrNull() ?: 20).coerceIn(5, 300),
            topGainersCount = (topGainersStr.toIntOrNull() ?: 10).coerceIn(1, 100),
            topLosersCount = (topLosersStr.toIntOrNull() ?: 10).coerceIn(1, 100),
            requireMultiTimeframeConfluence = requireConfluence,
            adxMin = (adxMinStr.toDoubleOrNull() ?: 20.0).coerceIn(5.0, 50.0),
            scanIntervalSeconds = (scanIntervalStr.toIntOrNull() ?: 15).coerceIn(5, 300),
            extraAdxEnabled = extraAdxEnabled,
            extraAdxDelta1 = (delta1Str.toDoubleOrNull() ?: 1.5).coerceIn(0.0, 20.0),
            extraAdxDelta2 = (delta2Str.toDoubleOrNull() ?: 1.5).coerceIn(0.0, 20.0),
            extraAdxRequireBothCandles = requireBothCandles,
            extraAdxAsStrictFilter = extraAdxStrictFilter,
            blockedSymbols = com.example.data.engine.TrailingSlEngine.parseExcludedSymbols(blockedSymbolsStr),
            v2AdxCrossMin = (v2AdxCrossMinStr.toDoubleOrNull() ?: com.example.data.scanner.DmiScannerEngine.V2_ADX_CROSS_OR_MIN).coerceIn(0.0, 100.0),
            v2CrossDiDiffMin = (v2CrossDiDiffMinStr.toDoubleOrNull() ?: com.example.data.scanner.DmiScannerEngine.V2_CROSS_DI_OR_DIFF).coerceIn(0.0, 100.0),
            v2CrossDiMinC0 = (v2CrossDiMinC0Str.toDoubleOrNull() ?: com.example.data.scanner.DmiScannerEngine.V2_CROSS_DI_MIN_C0).coerceIn(0.0, 100.0),
            v2KissAdxMin = (v2KissAdxMinStr.toDoubleOrNull() ?: com.example.data.scanner.DmiScannerEngine.V2_ADX_MIN).coerceIn(0.0, 100.0),
            v2KissDiMinC0 = (v2KissDiMinC0Str.toDoubleOrNull() ?: com.example.data.scanner.DmiScannerEngine.V2_KISS_DI_MIN_C0).coerceIn(0.0, 100.0)
        )
    }

    AlertDialog(
        onDismissRequest = {
            onClearTestMessage()
            onDismiss()
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scanner Settings", fontWeight = FontWeight.Bold, color = TextPrimaryDark, fontSize = 17.sp)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                SecondaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = SurfaceVariantDark,
                    contentColor = CyanAccent
                ) {
                    listOf("Filters", "Telegram").forEachIndexed { idx, label ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selectedTab == idx) CyanAccent else TextSecondaryDark,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            item {
                                Text(
                                    text = "CoinDCX Futures 24h List Selection (Multi-Select):",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            }

                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ScanTargetMode.selectableChips.forEach { mode ->
                                        val isSelected = selectedTargetModes.contains(mode)
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                selectedTargetModes = ScanTargetMode.toggleMode(selectedTargetModes, mode)
                                            },
                                            label = { Text(mode.shortLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                            leadingIcon = if (isSelected) {
                                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(12.dp)) }
                                            } else null,
                                            colors = calmChipColors(),
                                            border = BorderStroke(1.dp, if (isSelected) CyanAccent else CardBorderDark)
                                        )
                                    }
                                }
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = topGainersStr,
                                        onValueChange = { topGainersStr = it },
                                        label = { Text("Gainers") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = topLosersStr,
                                        onValueChange = { topLosersStr = it },
                                        label = { Text("Losers") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = topVolumeStr,
                                        onValueChange = { topVolumeStr = it },
                                        label = { Text("Vol Count") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                            }

                            item {
                                OutlinedTextField(
                                    value = blockedSymbolsStr,
                                    onValueChange = { blockedSymbolsStr = it },
                                    label = { Text("Blocked Symbols") },
                                    placeholder = { Text("BTC, ETHUSDT, B-SOL_USDT") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("dmi_blocked_symbols_input"),
                                    supportingText = {
                                        Text(
                                            text = "Comma-separated symbols to skip in DMI signals & auto-scans.",
                                            fontSize = 10.sp,
                                            color = TextTertiaryDark
                                        )
                                    }
                                )
                            }

                            item { HorizontalDivider(color = CardBorderDark) }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Dual-TF Confluence", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Require same direction on >= 2 timeframes", color = TextTertiaryDark, fontSize = 10.sp)
                                    }
                                    Switch(
                                        checked = requireConfluence,
                                        onCheckedChange = { requireConfluence = it },
                                        colors = calmSwitchColors()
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
                                        label = { Text("Min ADX") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = scanIntervalStr,
                                        onValueChange = { scanIntervalStr = it },
                                        label = { Text("Loop (sec)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                }
                            }

                            item {
                                Text(
                                    text = "DMI Crossover & Kiss Rules (15m c0):",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = v2AdxCrossMinStr,
                                        onValueChange = { v2AdxCrossMinStr = it },
                                        label = { Text("Cross ADX") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("dmi_cross_adx_input"),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = v2CrossDiDiffMinStr,
                                        onValueChange = { v2CrossDiDiffMinStr = it },
                                        label = { Text("DI Diff") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("dmi_cross_diff_input"),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = v2CrossDiMinC0Str,
                                        onValueChange = { v2CrossDiMinC0Str = it },
                                        label = { Text("Cross DI0") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("dmi_cross_di0_input"),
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
                                        value = v2KissAdxMinStr,
                                        onValueChange = { v2KissAdxMinStr = it },
                                        label = { Text("Kiss ADX") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("dmi_kiss_adx_input"),
                                        singleLine = true
                                    )
                                    OutlinedTextField(
                                        value = v2KissDiMinC0Str,
                                        onValueChange = { v2KissDiMinC0Str = it },
                                        label = { Text("Kiss DI0") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("dmi_kiss_di0_input"),
                                        singleLine = true
                                    )
                                }
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("extra_adx Acceleration", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Detect rising ADX spikes ($ signal)", color = TextTertiaryDark, fontSize = 10.sp)
                                    }
                                    Switch(
                                        checked = extraAdxEnabled,
                                        onCheckedChange = { extraAdxEnabled = it },
                                        colors = calmSwitchColors()
                                    )
                                }
                            }

                            if (extraAdxEnabled) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = delta1Str,
                                            onValueChange = { delta1Str = it },
                                            label = { Text("ADX Δ1") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f),
                                            singleLine = true
                                        )
                                        if (requireBothCandles) {
                                            OutlinedTextField(
                                                value = delta2Str,
                                                onValueChange = { delta2Str = it },
                                                label = { Text("ADX Δ2") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                modifier = Modifier.weight(1f),
                                                singleLine = true
                                            )
                                        }
                                    }
                                }
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Require 2 Candles (Δ1 & Δ2)", color = TextSecondaryDark, fontSize = 11.sp)
                                        Switch(
                                            checked = requireBothCandles,
                                            onCheckedChange = { requireBothCandles = it },
                                            colors = calmSwitchColors()
                                        )
                                    }
                                }
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Strict Filter (Hide Non-$)", color = TextSecondaryDark, fontSize = 11.sp)
                                        Switch(
                                            checked = extraAdxStrictFilter,
                                            onCheckedChange = { extraAdxStrictFilter = it },
                                            colors = calmSwitchColors()
                                        )
                                    }
                                }
                            }
                        }

                        1 -> {
                            item {
                                OutlinedTextField(
                                    value = botToken,
                                    onValueChange = { botToken = it },
                                    label = { Text("Telegram Bot Token") },
                                    placeholder = { Text("123456:ABC-DEF...") },
                                    singleLine = true,
                                    visualTransformation = if (isTokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { isTokenVisible = !isTokenVisible }) {
                                            Icon(
                                                imageVector = if (isTokenVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = "Toggle Bot Token Visibility"
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("telegram_bot_token_input")
                                )
                            }

                            item {
                                OutlinedTextField(
                                    value = chatId,
                                    onValueChange = { chatId = it },
                                    label = { Text("Telegram Channel / Chat ID") },
                                    placeholder = { Text("@channel or -1001234567890") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("telegram_chat_id_input")
                                )
                            }

                            item {
                                OutlinedTextField(
                                    value = minSignalsStr,
                                    onValueChange = { minSignalsStr = it },
                                    label = { Text("Stop Scan After N Symbols (Default: 3)") },
                                    supportingText = {
                                        Text(
                                            text = "Scans list until N unique symbols are found (Confluence preferred over single TF), then auto-sends.",
                                            fontSize = 10.sp,
                                            color = TextTertiaryDark
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Auto-send Live Scanner", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Send new signals from manual/loop scans automatically", color = TextTertiaryDark, fontSize = 10.sp)
                                    }
                                    Switch(
                                        checked = autoSendLiveSignals,
                                        onCheckedChange = { autoSendLiveSignals = it },
                                        colors = calmSwitchColors()
                                    )
                                }
                            }

                            item {
                                OutlinedButton(
                                    onClick = { onTestTelegram(botToken, chatId, buildDraftScheduleConfig()) },
                                    enabled = !isTestingTelegram,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("test_telegram_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f))
                                ) {
                                    if (isTestingTelegram) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = CyanAccent, strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Sending Test...", color = CyanAccent, fontSize = 12.sp)
                                    } else {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Test Message", tint = CyanAccent, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Send Test Telegram Message", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }

                                if (!telegramTestMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = telegramTestMessage,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (telegramTestMessage.startsWith("Success")) EmeraldNeon else CoralRed,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }

                            item { HorizontalDivider(color = CardBorderDark) }

                            item {
                                Text(
                                    text = "Settings Backup (survives clean reinstalls):",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { exportBackupLauncher.launch("anu_settings_backup.json") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("export_backup_button"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, CardBorderDark)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = "Export Backup", tint = CyanAccent, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Export", color = TextPrimaryDark, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    OutlinedButton(
                                        onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("restore_backup_button"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, CardBorderDark)
                                    ) {
                                        Icon(Icons.Default.UploadFile, contentDescription = "Restore Backup", tint = EmeraldNeon, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Restore", color = TextPrimaryDark, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                if (!backupStatusMsg.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = backupStatusMsg!!,
                                        fontSize = 10.sp,
                                        color = if (backupStatusMsg!!.contains("fail", ignoreCase = true)) CoralRed else EmeraldNeon,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onClearTestMessage()
                    onSave(buildDraftScheduleConfig(), buildDraftScannerConfig())
                },
                modifier = Modifier.testTag("save_schedule_settings_button"),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent)
            ) {
                Text("Save Settings", color = ObsidianDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onClearTestMessage()
                    onDismiss()
                }
            ) {
                Text("Cancel", color = TextSecondaryDark)
            }
        },
        containerColor = SurfaceDark
    )
}

private fun to12Hour(hour24: Int): Pair<Int, Boolean> {
    val h = hour24.coerceIn(0, 23)
    val isPm = h >= 12
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return h12 to isPm
}

private fun to24Hour(hour12: Int, isPm: Boolean): Int {
    val h = hour12.coerceIn(1, 12)
    return when {
        !isPm && h == 12 -> 0
        !isPm -> h
        isPm && h == 12 -> 12
        else -> h + 12
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleRuleEditorCard(
    index: Int,
    rule: ScheduleRule,
    isExpanded: Boolean,
    canDelete: Boolean,
    onToggleExpand: () -> Unit,
    onUpdate: (ScheduleRule) -> Unit,
    onDelete: () -> Unit
) {
    val initial12 = to12Hour(rule.hourIst)
    var hourText by remember(rule.id) { mutableStateOf(initial12.first.toString()) }
    var minText by remember(rule.id) { mutableStateOf(String.format(Locale.US, "%02d", rule.minuteIst)) }
    var isPm by remember(rule.id) { mutableStateOf(initial12.second) }
    var showTimePicker by remember { mutableStateOf(false) }

    var repeatHoursText by remember(rule.id) { mutableStateOf(rule.effectiveRepeatHours.toString()) }
    var repeatMinutesText by remember(rule.id) {
        mutableStateOf(
            if (rule.effectiveRepeatHours > 0) {
                String.format(Locale.US, "%02d", rule.effectiveRepeatMinutes)
            } else {
                rule.effectiveRepeatMinutes.toString()
            }
        )
    }

    var emaText by remember(rule.id) { mutableStateOf(rule.emaPeriod.toString()) }
    var tpText by remember(rule.id) { mutableStateOf(rule.tpPercent.toString()) }
    var slText by remember(rule.id) { mutableStateOf(rule.slPercent.toString()) }
    var gainersText by remember(rule.id) { mutableStateOf(rule.topGainersCount.toString()) }
    var losersText by remember(rule.id) { mutableStateOf(rule.topLosersCount.toString()) }
    var volumeText by remember(rule.id) { mutableStateOf(rule.topVolumeCount.toString()) }

    LaunchedEffect(rule.hourIst, rule.minuteIst) {
        val (targetH12, targetPm) = to12Hour(rule.hourIst)
        if ((hourText.toIntOrNull() ?: -1) != targetH12 || isPm != targetPm) {
            hourText = targetH12.toString()
            isPm = targetPm
        }
        if ((minText.toIntOrNull() ?: -1) != rule.minuteIst) {
            minText = String.format(Locale.US, "%02d", rule.minuteIst)
        }
    }

    LaunchedEffect(rule.repeatHours, rule.repeatMinutes, rule.repeatIntervalMinutes) {
        if (rule.isIntervalMode) {
            val h = rule.effectiveRepeatHours
            val m = rule.effectiveRepeatMinutes
            if ((repeatHoursText.toIntOrNull() ?: -1) != h) {
                repeatHoursText = h.toString()
            }
            if ((repeatMinutesText.toIntOrNull() ?: -1) != m) {
                repeatMinutesText = if (h > 0) String.format(Locale.US, "%02d", m) else m.toString()
            }
        }
    }

    LaunchedEffect(rule.emaPeriod, rule.topGainersCount, rule.topLosersCount, rule.topVolumeCount, rule.tpPercent, rule.slPercent) {
        if ((emaText.toIntOrNull() ?: -1) != rule.emaPeriod) {
            emaText = rule.emaPeriod.toString()
        }
        if ((gainersText.toIntOrNull() ?: -1) != rule.topGainersCount) {
            gainersText = rule.topGainersCount.toString()
        }
        if ((losersText.toIntOrNull() ?: -1) != rule.topLosersCount) {
            losersText = rule.topLosersCount.toString()
        }
        if ((volumeText.toIntOrNull() ?: -1) != rule.topVolumeCount) {
            volumeText = rule.topVolumeCount.toString()
        }
        if ((tpText.toDoubleOrNull() ?: -1.0) != rule.tpPercent) {
            tpText = rule.tpPercent.toString()
        }
        if ((slText.toDoubleOrNull() ?: -1.0) != rule.slPercent) {
            slText = rule.slPercent.toString()
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = rule.hourIst.coerceIn(0, 23),
            initialMinute = rule.minuteIst.coerceIn(0, 59),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = {
                Text(
                    text = "Select Time (IST)",
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                TimePicker(
                    state = pickerState,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = SurfaceVariantDark,
                        selectorColor = CyanAccent,
                        periodSelectorSelectedContainerColor = CyanAccent.copy(alpha = 0.22f),
                        periodSelectorSelectedContentColor = CyanAccent,
                        timeSelectorSelectedContainerColor = CyanAccent.copy(alpha = 0.22f),
                        timeSelectorSelectedContentColor = CyanAccent
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdate(
                            rule.copy(
                                hourIst = pickerState.hour.coerceIn(0, 23),
                                minuteIst = pickerState.minute.coerceIn(0, 59)
                            )
                        )
                        showTimePicker = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent)
                ) {
                    Text("Set Time", color = ObsidianDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel", color = TextSecondaryDark)
                }
            },
            containerColor = SurfaceDark
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceVariantDark,
        border = BorderStroke(1.dp, if (rule.isEnabled) CyanAccent.copy(alpha = 0.35f) else CardBorderDark),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpand() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${index + 1}. ${rule.label} • ${rule.frequencyDisplay}",
                        color = if (rule.isEnabled) TextPrimaryDark else TextTertiaryDark,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    val confLabel = if (rule.requireConfluence) "Confluence " else ""
                    Text(
                        text = "$confLabel${rule.timeframeDisplay} • EMA ${rule.emaPeriod} • ${rule.targetSummary}",
                        color = if (rule.isEnabled) CyanAccent else TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = rule.isEnabled,
                        onCheckedChange = { onUpdate(rule.copy(isEnabled = it)) },
                        colors = calmSwitchColors()
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Expand Schedule Slot",
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = CardBorderDark)

                    OutlinedTextField(
                        value = rule.label,
                        onValueChange = { onUpdate(rule.copy(label = it)) },
                        label = { Text("Slot Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Frequency selector (Daily at IST time OR repeating Hr + exact Min)
                    Text(
                        text = "Frequency:",
                        fontSize = 10.sp,
                        color = TextSecondaryDark
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val freqOptions = listOf(
                            Triple(0, 0, "Daily"),
                            Triple(0, 5, "5m"),
                            Triple(0, 15, "15m"),
                            Triple(0, 30, "30m"),
                            Triple(1, 0, "1h"),
                            Triple(4, 0, "4h")
                        )
                        val curH = rule.effectiveRepeatHours
                        val curM = rule.effectiveRepeatMinutes
                        freqOptions.forEach { (hrs, mins, label) ->
                            val selected = when {
                                hrs == 0 && mins == 0 -> !rule.isIntervalMode
                                hrs > 0 -> curH == hrs
                                else -> curH == 0 && curM == mins
                            }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    repeatHoursText = hrs.toString()
                                    repeatMinutesText = if (hrs > 0) String.format(Locale.US, "%02d", mins) else mins.toString()
                                    onUpdate(
                                        rule.copy(
                                            repeatHours = hrs,
                                            repeatMinutes = mins,
                                            repeatIntervalMinutes = hrs * 60 + mins
                                        )
                                    )
                                },
                                label = { Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                colors = calmChipColors(),
                                border = BorderStroke(1.dp, if (selected) CyanAccent else CardBorderDark),
                                modifier = Modifier.testTag("schedule_freq_${hrs * 60 + mins}_$index")
                            )
                        }
                    }

                    if (rule.isIntervalMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = repeatHoursText,
                                onValueChange = { raw ->
                                    val cleaned = raw.filter { it.isDigit() }.take(2)
                                    val parsed = cleaned.toIntOrNull()
                                    if (cleaned.isEmpty() || (parsed != null && parsed <= 24)) {
                                        repeatHoursText = cleaned
                                        if (parsed != null) {
                                            val curM = rule.effectiveRepeatMinutes
                                            val nextMin = if (parsed == 0 && curM <= 0) 5 else curM
                                            if (parsed == 0 && curM <= 0) {
                                                repeatMinutesText = nextMin.toString()
                                            }
                                            onUpdate(
                                                rule.copy(
                                                    repeatHours = parsed,
                                                    repeatMinutes = nextMin,
                                                    repeatIntervalMinutes = parsed * 60 + nextMin
                                                )
                                            )
                                        }
                                    }
                                },
                                label = { Text("Every (Hr)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("schedule_freq_hours_input_$index")
                            )
                            OutlinedTextField(
                                value = repeatMinutesText,
                                onValueChange = { raw ->
                                    val cleaned = raw.filter { it.isDigit() }.take(2)
                                    val parsed = cleaned.toIntOrNull()
                                    if (cleaned.isEmpty() || (parsed != null && parsed <= 59)) {
                                        repeatMinutesText = cleaned
                                        if (parsed != null) {
                                            val curH = rule.effectiveRepeatHours
                                            if (curH > 0 || parsed >= 1) {
                                                onUpdate(
                                                    rule.copy(
                                                        repeatHours = curH,
                                                        repeatMinutes = parsed,
                                                        repeatIntervalMinutes = curH * 60 + parsed
                                                    )
                                                )
                                            }
                                        }
                                    }
                                },
                                label = {
                                    Text(if (rule.effectiveRepeatHours > 0) "At Min (0-59)" else "Every (Min)")
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("schedule_freq_mins_input_$index")
                            )
                        }
                        val exampleTimes = if (rule.effectiveRepeatHours > 0) {
                            val m = rule.effectiveRepeatMinutes
                            if (rule.effectiveRepeatHours == 1) {
                                String.format(Locale.US, " (e.g. 01:%02d, 02:%02d, 03:%02d)", m, m, m)
                            } else {
                                val nextH = rule.effectiveRepeatHours % 24
                                String.format(Locale.US, " (e.g. 00:%02d, %02d:%02d)", m, nextH, m)
                            }
                        } else {
                            ""
                        }
                        Text(
                            text = "Runs ${rule.frequencyDisplay} IST$exampleTimes using this slot's EMA, Timeframe & Coins list.",
                            fontSize = 10.sp,
                            color = TextTertiaryDark
                        )
                    } else {
                        // Time (12-Hour AM/PM IST) + Clock Picker
                        Text(
                            text = "Schedule Time (IST • AM/PM):",
                            fontSize = 10.sp,
                            color = TextSecondaryDark
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val parsedHr = hourText.toIntOrNull()
                            val hrError = hourText.isNotEmpty() && (parsedHr == null || parsedHr !in 1..12)
                            OutlinedTextField(
                                value = hourText,
                                onValueChange = { raw ->
                                    val cleaned = raw.filter { it.isDigit() }.take(2)
                                    val parsed = cleaned.toIntOrNull()
                                    if (cleaned.isEmpty() || (parsed != null && parsed <= 12)) {
                                        hourText = cleaned
                                        if (parsed != null && parsed in 1..12) {
                                            onUpdate(rule.copy(hourIst = to24Hour(parsed, isPm)))
                                        }
                                    }
                                },
                                label = { Text("Hour (1-12)") },
                                isError = hrError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("schedule_hour_input_$index")
                            )
                            Text(
                                text = ":",
                                color = TextSecondaryDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            OutlinedTextField(
                                value = minText,
                                onValueChange = { raw ->
                                    val cleaned = raw.filter { it.isDigit() }.take(2)
                                    val parsed = cleaned.toIntOrNull()
                                    if (cleaned.isEmpty() || (parsed != null && parsed <= 59)) {
                                        minText = cleaned
                                        if (parsed != null && parsed in 0..59) {
                                            onUpdate(rule.copy(minuteIst = parsed))
                                        }
                                    }
                                },
                                label = { Text("Min (00-59)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("schedule_minute_input_$index")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = !isPm,
                                    onClick = {
                                        isPm = false
                                        val h12 = (hourText.toIntOrNull()?.takeIf { it in 1..12 } ?: to12Hour(rule.hourIst).first)
                                        hourText = h12.toString()
                                        onUpdate(rule.copy(hourIst = to24Hour(h12, false)))
                                    },
                                    label = { Text("AM", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                    colors = calmChipColors(),
                                    border = BorderStroke(1.dp, if (!isPm) CyanAccent else CardBorderDark),
                                    modifier = Modifier.testTag("schedule_am_chip_$index")
                                )
                                FilterChip(
                                    selected = isPm,
                                    onClick = {
                                        isPm = true
                                        val h12 = (hourText.toIntOrNull()?.takeIf { it in 1..12 } ?: to12Hour(rule.hourIst).first)
                                        hourText = h12.toString()
                                        onUpdate(rule.copy(hourIst = to24Hour(h12, true)))
                                    },
                                    label = { Text("PM", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                    colors = calmChipColors(),
                                    border = BorderStroke(1.dp, if (isPm) CyanAccent else CardBorderDark),
                                    modifier = Modifier.testTag("schedule_pm_chip_$index")
                                )
                            }

                            OutlinedButton(
                                onClick = { showTimePicker = true },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("open_time_picker_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Pick Time",
                                    tint = CyanAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Clock", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Primary Timeframe selection (always preserved)
                    Text(
                        text = if (rule.requireConfluence) "Primary Timeframe:" else "Timeframe:",
                        fontSize = 10.sp,
                        color = TextSecondaryDark
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("15m", "1h", "4h", "1d", "1w").forEach { tf ->
                            val selected = rule.timeframe.equals(tf, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val updatedTfs = if (rule.requireConfluence) {
                                        val secondary = rule.effectiveTimeframes.firstOrNull { !it.equals(tf, ignoreCase = true) }
                                            ?: if (tf == "1d") "4h" else "1d"
                                        (listOf(tf) + rule.effectiveTimeframes.filterNot { it.equals(tf, ignoreCase = true) })
                                            .ifEmpty { listOf(tf, secondary) }
                                    } else {
                                        listOf(tf)
                                    }
                                    onUpdate(
                                        rule.copy(
                                            timeframe = tf,
                                            timeframes = updatedTfs
                                        )
                                    )
                                },
                                label = { Text(tf.uppercase(Locale.US), fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                colors = calmChipColors(),
                                border = BorderStroke(1.dp, if (selected) CyanAccent else CardBorderDark)
                            )
                        }
                    }

                    // Dual-TF Confluence Toggle inside this Time Slot
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dual-TF Confluence", color = TextPrimaryDark, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (rule.requireConfluence) {
                                    "Dual-TF (${rule.timeframeDisplay}) preferred; falls back to ${rule.timeframe.uppercase(Locale.US)} only if non-confluence"
                                } else {
                                    "Single timeframe mode (${rule.timeframe.uppercase(Locale.US)} only)"
                                },
                                color = TextTertiaryDark,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = rule.requireConfluence,
                            onCheckedChange = { enableConf ->
                                val primary = rule.timeframe.trim().lowercase(Locale.US).ifBlank { "1d" }
                                val secondaryDefault = if (primary == "1d") "4h" else "1d"
                                val nextTfs = if (enableConf) {
                                    val combined = (listOf(primary) + rule.effectiveTimeframes).distinct()
                                    if (combined.size >= 2) combined else listOf(primary, secondaryDefault)
                                } else {
                                    listOf(primary)
                                }
                                onUpdate(
                                    rule.copy(
                                        requireConfluence = enableConf,
                                        timeframe = primary,
                                        timeframes = nextTfs
                                    )
                                )
                            },
                            colors = calmSwitchColors()
                        )
                    }

                    // Secondary / Confluence Timeframe selector (when Dual-TF Confluence is ON)
                    if (rule.requireConfluence) {
                        Text(
                            text = "Confluence Partner Timeframe(s) with ${rule.timeframe.uppercase(Locale.US)}:",
                            fontSize = 10.sp,
                            color = TextSecondaryDark
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val primary = rule.timeframe.trim().lowercase(Locale.US).ifBlank { "1d" }
                            listOf(listOf("4h", "1d"), listOf("1h", "4h"), listOf("15m", "1h")).forEach { pair ->
                                val normalizedPair = (listOf(primary) + pair).distinct()
                                val isPair = rule.effectiveTimeframes.toSet() == normalizedPair.toSet()
                                FilterChip(
                                    selected = isPair,
                                    onClick = {
                                        onUpdate(
                                            rule.copy(
                                                requireConfluence = true,
                                                timeframe = primary,
                                                timeframes = normalizedPair
                                            )
                                        )
                                    },
                                    label = { Text(normalizedPair.joinToString("+") { it.uppercase(Locale.US) }, fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                    colors = calmChipColors(),
                                    border = BorderStroke(1.dp, if (isPair) CyanAccent else CardBorderDark)
                                )
                            }

                            listOf("15m", "1h", "4h", "1d", "1w").forEach { tf ->
                                val isPrimary = tf.equals(primary, ignoreCase = true)
                                val selected = rule.effectiveTimeframes.any { it.equals(tf, ignoreCase = true) }
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (!isPrimary) {
                                            val mutable = rule.effectiveTimeframes.toMutableList()
                                            if (mutable.any { it.equals(tf, ignoreCase = true) }) {
                                                if (mutable.size > 2) {
                                                    mutable.removeAll { it.equals(tf, ignoreCase = true) }
                                                }
                                            } else {
                                                mutable.add(tf)
                                            }
                                            onUpdate(
                                                rule.copy(
                                                    timeframe = primary,
                                                    timeframes = (listOf(primary) + mutable).distinct()
                                                )
                                            )
                                        }
                                    },
                                    label = { Text(tf.uppercase(Locale.US), fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                                    } else null,
                                    colors = calmChipColors(),
                                    border = BorderStroke(1.dp, if (selected) CyanAccent else CardBorderDark)
                                )
                            }
                        }
                    }

                    // Entry EMA + TP% + SL%
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = emaText,
                            onValueChange = { v ->
                                val cleaned = v.filter { it.isDigit() }.take(3)
                                emaText = cleaned
                                cleaned.toIntOrNull()?.let { parsed ->
                                    if (parsed in 2..500) {
                                        onUpdate(rule.copy(emaPeriod = parsed))
                                    }
                                }
                            },
                            label = { Text("Entry EMA") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = tpText,
                            onValueChange = { v ->
                                val cleaned = v.filter { it.isDigit() || it == '.' }.take(6)
                                tpText = cleaned
                                cleaned.toDoubleOrNull()?.let { parsed ->
                                    if (parsed >= 0.05 && parsed <= 100.0) {
                                        onUpdate(rule.copy(tpPercent = parsed))
                                    }
                                }
                            },
                            label = { Text("TP %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = slText,
                            onValueChange = { v ->
                                val cleaned = v.filter { it.isDigit() || it == '.' }.take(6)
                                slText = cleaned
                                cleaned.toDoubleOrNull()?.let { parsed ->
                                    if (parsed >= 0.05 && parsed <= 100.0) {
                                        onUpdate(rule.copy(slPercent = parsed))
                                    }
                                }
                            },
                            label = { Text("SL %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Quick EMA presets (9, 20, 25, 50)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(9, 20, 25, 50).forEach { ema ->
                            val selected = rule.emaPeriod == ema
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdate(rule.copy(emaPeriod = ema)) },
                                label = { Text("EMA $ema", fontSize = 10.sp) },
                                colors = calmChipColors(),
                                border = BorderStroke(1.dp, if (selected) CyanAccent else CardBorderDark)
                            )
                        }
                    }

                    // Multi-Select Target Universe for this schedule slot
                    val activeRuleModes = rule.effectiveTargetModes
                    Text("CoinDCX 24h Futures List Filter (Multi-Select):", fontSize = 10.sp, color = TextSecondaryDark)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ScanTargetMode.selectableChips.forEach { mode ->
                            val selected = activeRuleModes.contains(mode)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val updatedModes = ScanTargetMode.toggleMode(activeRuleModes, mode)
                                    onUpdate(
                                        rule.copy(
                                            targetMode = updatedModes.firstOrNull() ?: rule.targetMode,
                                            targetModes = updatedModes
                                        )
                                    )
                                },
                                label = { Text(mode.shortLabel, fontSize = 10.sp, fontWeight = FontWeight.SemiBold) },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(11.dp)) }
                                } else null,
                                colors = calmChipColors(),
                                border = BorderStroke(1.dp, if (selected) CyanAccent else CardBorderDark)
                            )
                        }
                    }

                    // Count inputs based on all selected modes
                    if (!activeRuleModes.contains(ScanTargetMode.ALL_FUTURES)) {
                        val showGainers = activeRuleModes.contains(ScanTargetMode.TOP_GAINERS) || activeRuleModes.contains(ScanTargetMode.GAINERS_AND_LOSERS)
                        val showLosers = activeRuleModes.contains(ScanTargetMode.TOP_LOSERS) || activeRuleModes.contains(ScanTargetMode.GAINERS_AND_LOSERS)
                        val showVolume = activeRuleModes.contains(ScanTargetMode.TOP_VOLUME) || activeRuleModes.contains(ScanTargetMode.LOW_VOLUME)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (showGainers) {
                                OutlinedTextField(
                                    value = gainersText,
                                    onValueChange = { v ->
                                        val cleaned = v.filter { it.isDigit() }.take(3)
                                        gainersText = cleaned
                                        cleaned.toIntOrNull()?.let { parsed ->
                                            if (parsed in 1..100) {
                                                onUpdate(rule.copy(topGainersCount = parsed))
                                            }
                                        }
                                    },
                                    label = { Text("Gainers") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showLosers) {
                                OutlinedTextField(
                                    value = losersText,
                                    onValueChange = { v ->
                                        val cleaned = v.filter { it.isDigit() }.take(3)
                                        losersText = cleaned
                                        cleaned.toIntOrNull()?.let { parsed ->
                                            if (parsed in 1..100) {
                                                onUpdate(rule.copy(topLosersCount = parsed))
                                            }
                                        }
                                    },
                                    label = { Text("Losers") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showVolume) {
                                OutlinedTextField(
                                    value = volumeText,
                                    onValueChange = { v ->
                                        val cleaned = v.filter { it.isDigit() }.take(3)
                                        volumeText = cleaned
                                        cleaned.toIntOrNull()?.let { parsed ->
                                            if (parsed in 5..300) {
                                                onUpdate(rule.copy(topVolumeCount = parsed))
                                            }
                                        }
                                    },
                                    label = { Text("Vol Count") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (canDelete) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onDelete) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Slot", tint = CoralRed, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remove Slot", color = CoralRed, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
