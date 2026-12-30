package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.data.engine.TrailingSlEngine
import com.example.ui.btc.BtcScannerScreen
import com.example.ui.btc.BtcScannerViewModel
import com.example.ui.scanner.DmiScannerScreen
import com.example.ui.scanner.DmiScannerViewModel
import com.example.ui.zec.ZecStrategyScreen
import com.example.ui.zec.ZecStrategyViewModel
import com.example.data.model.ActivityLog
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingSlPlan
import com.example.data.model.TrailingStatus
import java.util.Locale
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

enum class AnuNavigationTab {
    TRAILING_POSITIONS,
    DMI_SCANNER,
    BTC_SCANNER,
    ZEC_STRATEGY
}

@Composable
fun AnuApp(
    viewModel: AnuViewModel,
    scannerViewModel: DmiScannerViewModel? = null,
    btcViewModel: BtcScannerViewModel? = null,
    zecViewModel: ZecStrategyViewModel? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(AnuNavigationTab.TRAILING_POSITIONS) }

    val actualScannerVm = scannerViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel<DmiScannerViewModel>()
    val actualBtcVm = btcViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel<BtcScannerViewModel>()
    val actualZecVm = zecViewModel ?: androidx.lifecycle.viewmodel.compose.viewModel<ZecStrategyViewModel>()
    val scannerState by actualScannerVm.uiState.collectAsState()
    val btcStatus by actualBtcVm.status.collectAsState()
    val zecConfig by actualZecVm.config.collectAsState()
    val zecStatus by actualZecVm.status.collectAsState()
    val isBackgroundEnabled by actualScannerVm.isBackgroundEnabled.collectAsState()
    val btcSignalBadgeCount = listOfNotNull(btcStatus.latest1d, btcStatus.latest4h).count { it.hasSignal }
    val zecHasBadge = zecStatus.activeOrder != null || zecStatus.hasOpenPosition || zecStatus.latestEval?.hasSignal == true

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            when (currentTab) {
                AnuNavigationTab.TRAILING_POSITIONS -> {
                    AnuTopBar(
                        isAutoTrailing = isBackgroundEnabled,
                        intervalSeconds = uiState.config.pollIntervalSeconds,
                        onToggleAutoTrailing = { actualScannerVm.setBackgroundServiceEnabled(it) },
                        onOpenSettings = { viewModel.setShowSettings(true) },
                        onManualRefresh = { viewModel.checkAndSyncPositions(autoApplySl = false) },
                        isLoading = uiState.isLoading
                    )
                }
                AnuNavigationTab.DMI_SCANNER -> {
                    ScannerTopBar(
                        isBackgroundEnabled = isBackgroundEnabled,
                        onToggleBackground = { actualScannerVm.setBackgroundServiceEnabled(it) },
                        onOpenScheduleSettings = { actualScannerVm.setShowScheduleSettings(true) }
                    )
                }
                AnuNavigationTab.BTC_SCANNER -> {
                    BtcTopBar(
                        isBackgroundEnabled = isBackgroundEnabled,
                        onToggleBackground = { actualBtcVm.setBackgroundServiceEnabled(it) }
                    )
                }
                AnuNavigationTab.ZEC_STRATEGY -> {
                    ZecTopBar(
                        emaPeriod = zecConfig.targetEmaPeriod,
                        isBackgroundEnabled = isBackgroundEnabled,
                        onToggleBackground = { actualZecVm.setBackgroundServiceEnabled(it) }
                    )
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = SurfaceDark,
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    selected = currentTab == AnuNavigationTab.TRAILING_POSITIONS,
                    onClick = { currentTab = AnuNavigationTab.TRAILING_POSITIONS },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (uiState.plans.isNotEmpty()) {
                                    Badge(
                                        containerColor = EmeraldNeon,
                                        contentColor = ObsidianDark
                                    ) {
                                        Text(uiState.plans.size.toString(), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.ShowChart, contentDescription = "Positions & Trailing")
                        }
                    },
                    label = { Text("CoinDCX SL", fontWeight = FontWeight.SemiBold, fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanAccent,
                        selectedTextColor = CyanAccent,
                        indicatorColor = CyanAccent.copy(alpha = 0.15f),
                        unselectedIconColor = TextTertiaryDark,
                        unselectedTextColor = TextTertiaryDark
                    )
                )

                NavigationBarItem(
                    selected = currentTab == AnuNavigationTab.DMI_SCANNER,
                    onClick = { currentTab = AnuNavigationTab.DMI_SCANNER },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (scannerState.signals.isNotEmpty()) {
                                    Badge(
                                        containerColor = CyanAccent,
                                        contentColor = ObsidianDark
                                    ) {
                                        Text(scannerState.signals.size.toString(), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = "DMI Scanner")
                        }
                    },
                    label = { Text("Scanner", fontWeight = FontWeight.SemiBold, fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanAccent,
                        selectedTextColor = CyanAccent,
                        indicatorColor = CyanAccent.copy(alpha = 0.15f),
                        unselectedIconColor = TextTertiaryDark,
                        unselectedTextColor = TextTertiaryDark
                    )
                )

                NavigationBarItem(
                    selected = currentTab == AnuNavigationTab.BTC_SCANNER,
                    onClick = { currentTab = AnuNavigationTab.BTC_SCANNER },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (btcSignalBadgeCount > 0) {
                                    Badge(
                                        containerColor = AmberGold,
                                        contentColor = ObsidianDark
                                    ) {
                                        Text(btcSignalBadgeCount.toString(), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.CurrencyBitcoin, contentDescription = "BTC 1D and 4H Scanner")
                        }
                    },
                    label = { Text("BTC", fontWeight = FontWeight.SemiBold, fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AmberGold,
                        selectedTextColor = AmberGold,
                        indicatorColor = AmberGold.copy(alpha = 0.15f),
                        unselectedIconColor = TextTertiaryDark,
                        unselectedTextColor = TextTertiaryDark
                    )
                )

                NavigationBarItem(
                    selected = currentTab == AnuNavigationTab.ZEC_STRATEGY,
                    onClick = { currentTab = AnuNavigationTab.ZEC_STRATEGY },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (zecHasBadge) {
                                    Badge(
                                        containerColor = EmeraldNeon,
                                        contentColor = ObsidianDark
                                    ) {
                                        Text("!", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.AutoGraph, contentDescription = "ZEC 100EMA Strategy")
                        }
                    },
                    label = { Text("ZEC", fontWeight = FontWeight.SemiBold, fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = EmeraldNeon,
                        selectedTextColor = EmeraldNeon,
                        indicatorColor = EmeraldNeon.copy(alpha = 0.15f),
                        unselectedIconColor = TextTertiaryDark,
                        unselectedTextColor = TextTertiaryDark
                    )
                )
            }
        }
    ) { paddingValues ->
        when (currentTab) {
            AnuNavigationTab.DMI_SCANNER -> {
                DmiScannerScreen(
                    viewModel = actualScannerVm,
                    modifier = Modifier.padding(paddingValues)
                )
            }
            AnuNavigationTab.BTC_SCANNER -> {
                BtcScannerScreen(
                    viewModel = actualBtcVm,
                    modifier = Modifier.padding(paddingValues)
                )
            }
            AnuNavigationTab.ZEC_STRATEGY -> {
                ZecStrategyScreen(
                    viewModel = actualZecVm,
                    modifier = Modifier.padding(paddingValues)
                )
            }
            AnuNavigationTab.TRAILING_POSITIONS -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                // Summary Banner
                item {
                    TradingOverviewCard(
                        totalPnl = uiState.totalPnl,
                        totalMargin = uiState.totalMargin,
                        positionCount = uiState.plans.size,
                        pendingSlUpdates = uiState.pendingSlUpdateCount,
                        lastCheckTime = uiState.lastCheckTime
                    )
                }

                // Hero Action Card (One-Tap Check & Trail + Auto-Execute SL Toggle + Bulk Controls)
                item {
                    HeroActionCard(
                        isLoading = uiState.isLoading,
                        pendingUpdates = uiState.pendingSlUpdateCount,
                        autoExecuteSl = uiState.config.autoExecuteSl,
                        onToggleAutoExecuteSl = { viewModel.toggleAutoExecuteSl(it) },
                        isAutoTrailing = uiState.isAutoTrailing,
                        intervalSeconds = uiState.config.pollIntervalSeconds,
                        autoSlEnabledCount = uiState.autoSlEnabledCount,
                        totalPositionsCount = uiState.plans.size,
                        onEnableAllAutoSl = { viewModel.setAllPositionsAutoSl(true) },
                        onDisableAllAutoSl = { viewModel.setAllPositionsAutoSl(false) },
                        onCheckAndTrail = { viewModel.checkAndSyncPositions(autoApplySl = true) },
                        onApplyAllRecommended = { viewModel.applySlForAllRecommended() }
                    )
                }

                // Currency Filter Chips
                item {
                    CurrencyFilterRow(
                        selected = uiState.selectedCurrencyFilter,
                        onSelect = { viewModel.setCurrencyFilter(it) },
                        totalAll = uiState.plans.size,
                        totalUsdt = uiState.plans.count { it.position.marginCurrency.equals("USDT", ignoreCase = true) },
                        totalInr = uiState.plans.count { it.position.marginCurrency.equals("INR", ignoreCase = true) }
                    )
                }

                // Section Header + quick Blocked Coins / Skip SL chip
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OPEN POSITIONS (${uiState.filteredPlans.size})",
                                color = TextSecondaryDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                letterSpacing = 1.sp
                            )
                            if (uiState.isAutoTrailing) {
                                Text(
                                    text = "● Auto-Trailing Active",
                                    color = EmeraldNeon,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        val blockedCount = uiState.config.excludedSymbols.size
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (blockedCount > 0) AmberGold.copy(alpha = 0.16f) else SurfaceVariantDark,
                            border = BorderStroke(
                                1.dp,
                                if (blockedCount > 0) AmberGold.copy(alpha = 0.6f) else CardBorderDark
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { viewModel.setShowSettings(true) }
                                .testTag("open_sl_blocklist_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Block,
                                    contentDescription = "Blocked coins for trailing SL",
                                    tint = if (blockedCount > 0) AmberGold else TextSecondaryDark,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (blockedCount > 0) "Skip SL ($blockedCount)" else "Block SL",
                                    color = if (blockedCount > 0) AmberGold else TextSecondaryDark,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Positions List or Empty State
                if (uiState.filteredPlans.isEmpty()) {
                    item {
                        EmptyPositionsCard(
                            isLoading = uiState.isLoading,
                            onRefresh = { viewModel.checkAndSyncPositions(autoApplySl = false) }
                        )
                    }
                } else {
                    items(uiState.filteredPlans, key = { it.position.safeId }) { plan ->
                        PositionCard(
                            plan = plan,
                            isLoading = uiState.isLoading,
                            onToggleAutoSl = { viewModel.togglePositionAutoSl(plan, it) },
                            onApplySl = { viewModel.applySlForPlan(plan) }
                        )
                    }
                }

                // Live Activity Logs Card
                item {
                    ActivityLogsSection(
                        logs = uiState.logs,
                        onClearLogs = { viewModel.clearLogs() }
                    )
                }
            }
        }
    }
}

    // Settings & API Configuration Dialog
    if (uiState.showSettingsDialog) {
        SettingsDialog(
            currentApiKey = uiState.apiKey,
            currentApiSecret = uiState.apiSecret,
            currentProxyUrl = uiState.proxyUrl,
            currentConfig = uiState.config,
            onDismiss = { viewModel.setShowSettings(false) },
            onSaveCredentials = { key, secret, proxyUrl -> viewModel.saveApiCredentials(key, secret, proxyUrl) },
            onSaveConfig = { config -> viewModel.saveConfig(config) }
        )
    }
}

@Composable
fun AnuTopBar(
    isAutoTrailing: Boolean,
    intervalSeconds: Int = 10,
    onToggleAutoTrailing: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onManualRefresh: () -> Unit,
    isLoading: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmeraldDark)
                    .border(1.dp, EmeraldNeon.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Shield",
                    tint = EmeraldNeon,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Anu",
                        color = TextPrimaryDark,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isAutoTrailing) EmeraldNeon else CoralRed)
                    )
                }
                Text(
                    text = "CoinDCX Trailing SL",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BackgroundServiceToggleChip(
                isEnabled = isAutoTrailing,
                labelPrefix = "BG",
                onToggle = onToggleAutoTrailing
            )

            IconButton(
                onClick = onManualRefresh,
                enabled = !isLoading,
                modifier = Modifier.testTag("refresh_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = EmeraldNeon,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh",
                        tint = TextSecondaryDark
                    )
                }
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = TextPrimaryDark,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun BackgroundServiceToggleChip(
    isEnabled: Boolean,
    labelPrefix: String = "BG",
    onToggle: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isEnabled) EmeraldDark.copy(alpha = 0.55f) else SurfaceVariantDark,
        border = BorderStroke(1.dp, if (isEnabled) EmeraldNeon.copy(alpha = 0.6f) else CardBorderDark),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onToggle(!isEnabled) }
            .testTag("bg_service_toggle_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isEnabled) EmeraldNeon else CoralRed)
            )
            Text(
                text = if (isEnabled) "$labelPrefix: ON" else "$labelPrefix: OFF",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isEnabled) EmeraldNeon else TextSecondaryDark
            )
        }
    }
}

@Composable
fun ScannerTopBar(
    isBackgroundEnabled: Boolean,
    onToggleBackground: (Boolean) -> Unit,
    onOpenScheduleSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = "Scanner",
                tint = CyanAccent,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Anu Signals",
                    color = TextPrimaryDark,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "CoinDCX DMI Scanner",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BackgroundServiceToggleChip(
                isEnabled = isBackgroundEnabled,
                labelPrefix = "BG",
                onToggle = onToggleBackground
            )

            IconButton(
                onClick = onOpenScheduleSettings,
                modifier = Modifier.testTag("scanner_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Scanner Settings",
                    tint = TextPrimaryDark,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun BtcTopBar(
    isBackgroundEnabled: Boolean,
    onToggleBackground: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CurrencyBitcoin,
                contentDescription = "BTC Scanner",
                tint = AmberGold,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "BTC 1D • 4H",
                    color = TextPrimaryDark,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "BTCUSDT V2 Monitor & Loud Alert",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        BackgroundServiceToggleChip(
            isEnabled = isBackgroundEnabled,
            labelPrefix = "BG",
            onToggle = onToggleBackground
        )
    }
}

@Composable
fun ZecTopBar(
    emaPeriod: Int = 100,
    isBackgroundEnabled: Boolean,
    onToggleBackground: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoGraph,
                contentDescription = "ZEC EMA$emaPeriod",
                tint = EmeraldNeon,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ZEC ${emaPeriod}EMA",
                    color = TextPrimaryDark,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "1m Limit Auto-Order with TP & SL",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        BackgroundServiceToggleChip(
            isEnabled = isBackgroundEnabled,
            labelPrefix = "BG",
            onToggle = onToggleBackground
        )
    }
}

@Composable
fun TradingOverviewCard(
    totalPnl: Double,
    totalMargin: Double,
    positionCount: Int,
    pendingSlUpdates: Int,
    lastCheckTime: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(SurfaceVariantDark))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PORTFOLIO DERIVATIVES",
                    color = TextTertiaryDark,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Synced: $lastCheckTime",
                    color = TextTertiaryDark,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "Total Unrealized PnL",
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                    val isProfit = totalPnl >= 0
                    Text(
                        text = "${if (isProfit) "+" else ""}${String.format(Locale.US, "%.2f", totalPnl)} USDT",
                        color = if (isProfit) EmeraldNeon else CoralRed,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Active Positions",
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "$positionCount positions",
                        color = TextPrimaryDark,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Margin Invested: $${String.format(Locale.US, "%.2f", totalMargin)}",
                    color = TextSecondaryDark,
                    fontSize = 12.sp
                )
                if (pendingSlUpdates > 0) {
                    Text(
                        text = "$pendingSlUpdates Trailing Update(s) Ready",
                        color = AmberGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Text(
                        text = "All Positions Protected",
                        color = EmeraldNeon,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun HeroActionCard(
    isLoading: Boolean,
    pendingUpdates: Int,
    autoExecuteSl: Boolean,
    onToggleAutoExecuteSl: (Boolean) -> Unit,
    isAutoTrailing: Boolean,
    intervalSeconds: Int,
    autoSlEnabledCount: Int,
    totalPositionsCount: Int,
    onEnableAllAutoSl: () -> Unit,
    onDisableAllAutoSl: () -> Unit,
    onCheckAndTrail: () -> Unit,
    onApplyAllRecommended: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(EmeraldNeon.copy(alpha = 0.3f)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TRAILING STOP LOSS CONTROLLER",
                    color = EmeraldNeon,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                // Polling badge
                Text(
                    text = if (isAutoTrailing) "Loop: Active (${intervalSeconds}s)" else "Loop: Paused",
                    color = if (isAutoTrailing) EmeraldNeon else TextTertiaryDark,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Scans CoinDCX positions, computes live Binance ROI & ATR, and adjusts stop loss as price rises.",
                color = TextSecondaryDark,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Setting SL on its own (Auto-Execute) Toggle Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (autoExecuteSl) EmeraldDark.copy(alpha = 0.35f) else SurfaceVariantDark
                ),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (autoExecuteSl) EmeraldNeon.copy(alpha = 0.4f) else CardBorderDark
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (autoExecuteSl) EmeraldNeon.copy(alpha = 0.2f) else CardBorderDark),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = "Auto SL",
                                tint = if (autoExecuteSl) EmeraldNeon else TextTertiaryDark,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Auto-Set SL on its own: ",
                                    color = TextPrimaryDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (autoExecuteSl) "ON" else "OFF",
                                    color = if (autoExecuteSl) EmeraldNeon else AmberGold,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Text(
                                text = if (autoExecuteSl) "Automatically updates SL on CoinDCX without interaction"
                                       else "Manual mode: You click 'Update SL' to confirm",
                                color = TextSecondaryDark,
                                fontSize = 11.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }

                    Switch(
                        checked = autoExecuteSl,
                        onCheckedChange = onToggleAutoExecuteSl,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
            }

            // Per-Position Auto-SL Summary & Quick Controls
            if (totalPositionsCount > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceVariantDark.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, CardBorderDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Per-Position Auto-SL: ",
                                color = TextTertiaryDark,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "$autoSlEnabledCount of $totalPositionsCount Enabled",
                                color = if (autoSlEnabledCount > 0) EmeraldNeon else AmberGold,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = onEnableAllAutoSl,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(
                                    text = "Enable All",
                                    color = EmeraldNeon,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = onDisableAllAutoSl,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(
                                    text = "Disable All",
                                    color = TextSecondaryDark,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Primary Check & Trail SL button
            Button(
                onClick = onCheckAndTrail,
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("check_and_trail_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldNeon,
                    contentColor = ObsidianDark
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = ObsidianDark,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Syncing CoinDCX & Binance...",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Run",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (autoExecuteSl) "Check & Auto-Apply Trailing SL" else "Check Positions & Refresh Recommendations",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            // If pending recommendations exist, show direct batch execution
            if (pendingUpdates > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onApplyAllRecommended,
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("apply_all_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberGold)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Apply All",
                        modifier = Modifier.size(18.dp),
                        tint = AmberGold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Execute $pendingUpdates Recommended Update(s)",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
fun CurrencyFilterRow(
    selected: String,
    onSelect: (String) -> Unit,
    totalAll: Int,
    totalUsdt: Int,
    totalInr: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == "ALL",
            onClick = { onSelect("ALL") },
            label = { Text("All ($totalAll)") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = EmeraldDark,
                selectedLabelColor = EmeraldNeon
            )
        )
        FilterChip(
            selected = selected == "USDT",
            onClick = { onSelect("USDT") },
            label = { Text("USDT ($totalUsdt)") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = EmeraldDark,
                selectedLabelColor = EmeraldNeon
            )
        )
        FilterChip(
            selected = selected == "INR",
            onClick = { onSelect("INR") },
            label = { Text("INR ($totalInr)") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = EmeraldDark,
                selectedLabelColor = EmeraldNeon
            )
        )
    }
}

@Composable
fun PositionCard(
    plan: TrailingSlPlan,
    isLoading: Boolean,
    onToggleAutoSl: (Boolean) -> Unit,
    onApplySl: () -> Unit
) {
    val pos = plan.position
    val isLong = pos.positionSide == "LONG"
    val isProfit = plan.currentRoi >= 0
    val roiColor = if (isProfit) EmeraldNeon else CoralRed

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("position_card_${pos.safeId}"),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = androidx.compose.ui.graphics.SolidColor(
                if (plan.isSlChangeRecommended) AmberGold.copy(alpha = 0.5f) else SurfaceVariantDark
            )
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Card Header: Symbol + Side Badge + Leverage + Currency
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = pos.normalizedSymbol,
                        color = TextPrimaryDark,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )

                    // LONG / SHORT Badge
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isLong) EmeraldDark else CoralRed.copy(alpha = 0.2f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isLong) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                contentDescription = pos.positionSide,
                                tint = if (isLong) EmeraldNeon else CoralRed,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = pos.positionSide,
                                color = if (isLong) EmeraldNeon else CoralRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Leverage badge
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceVariantDark)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${pos.leverage ?: "1"}x",
                            color = CyanAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Currency Tag
                Text(
                    text = pos.marginCurrency ?: "USDT",
                    color = TextTertiaryDark,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Pricing & ROI Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(text = "Entry Price", color = TextTertiaryDark, fontSize = 11.sp)
                    Text(
                        text = "$${pos.entryPrice}",
                        color = TextSecondaryDark,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column {
                    Text(text = "Live Price", color = TextTertiaryDark, fontSize = 11.sp)
                    Text(
                        text = "$${plan.livePrice}",
                        color = TextPrimaryDark,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(text = "PnL / ROI", color = TextTertiaryDark, fontSize = 11.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${if (isProfit) "+" else ""}${String.format(Locale.US, "%.2f", plan.currentRoi)}%",
                            color = roiColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Per-Position Auto-Update SL Switch (or Excluded banner)
            val isExcluded = plan.isExcludedFromTrailing || plan.status == TrailingStatus.EXCLUDED
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    isExcluded -> AmberGold.copy(alpha = 0.12f)
                    plan.isAutoSlEnabled -> EmeraldDark.copy(alpha = 0.22f)
                    else -> SurfaceVariantDark.copy(alpha = 0.6f)
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        isExcluded -> AmberGold.copy(alpha = 0.5f)
                        plan.isAutoSlEnabled -> EmeraldNeon.copy(alpha = 0.35f)
                        else -> CardBorderDark
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        isExcluded -> AmberGold.copy(alpha = 0.2f)
                                        plan.isAutoSlEnabled -> EmeraldNeon.copy(alpha = 0.2f)
                                        else -> CardBorderDark
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isExcluded) Icons.Default.Block else Icons.Default.Bolt,
                                contentDescription = if (isExcluded) "Excluded from trailing SL" else "Auto SL",
                                tint = when {
                                    isExcluded -> AmberGold
                                    plan.isAutoSlEnabled -> EmeraldNeon
                                    else -> TextTertiaryDark
                                },
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (isExcluded) "Trailing SL: " else "Auto-Update SL: ",
                                    color = TextPrimaryDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        isExcluded -> "EXCLUDED"
                                        plan.isAutoSlEnabled -> "ON"
                                        else -> "OFF"
                                    },
                                    color = when {
                                        isExcluded -> AmberGold
                                        plan.isAutoSlEnabled -> EmeraldNeon
                                        else -> AmberGold
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Text(
                                text = when {
                                    isExcluded -> "Skipped by Settings exclusion list"
                                    plan.isAutoSlEnabled -> "Auto-updates SL on CoinDCX as profit grows"
                                    else -> "Manual mode: Tap 'Update SL' to apply"
                                },
                                color = TextSecondaryDark,
                                fontSize = 10.sp
                            )
                        }
                    }

                    Switch(
                        checked = if (isExcluded) false else plan.isAutoSlEnabled,
                        enabled = !isExcluded,
                        onCheckedChange = onToggleAutoSl,
                        modifier = Modifier.testTag("auto_sl_switch_${pos.safeId}"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldNeon,
                            checkedTrackColor = EmeraldDark
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Trailing Stop Loss Status Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceVariantDark)
                    .padding(10.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Current SL: ",
                                color = TextTertiaryDark,
                                fontSize = 12.sp
                            )
                            Text(
                                text = plan.currentSl?.let { "$$it" } ?: "None",
                                color = if (plan.currentSl != null) TextPrimaryDark else CoralRed,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Strategy Status Tag
                        val tagColor = when (plan.status) {
                            TrailingStatus.EXCLUDED -> AmberGold
                            TrailingStatus.TIERED_LOCKED -> AmberGold
                            TrailingStatus.ATR_VOLATILITY -> CyanAccent
                            TrailingStatus.ROI_ACTIVATED -> EmeraldNeon
                            TrailingStatus.BASE_SL_PROTECTION -> TextSecondaryDark
                            else -> TextTertiaryDark
                        }
                        Text(
                            text = plan.updateReason,
                            color = tagColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Target SL: ",
                                color = TextTertiaryDark,
                                fontSize = 12.sp
                            )
                            Text(
                                text = if (isExcluded) "Skipped" else "$${plan.proposedSl}",
                                color = if (isExcluded) AmberGold else EmeraldNeon,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        // Apply Button
                        Button(
                            onClick = onApplySl,
                            enabled = !isLoading && !isExcluded && plan.isSlChangeRecommended,
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("apply_sl_button_${pos.safeId}"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (plan.isSlChangeRecommended) {
                                    if (plan.isAutoSlEnabled) EmeraldNeon else AmberGold
                                } else SurfaceVariantDark,
                                contentColor = ObsidianDark,
                                disabledContainerColor = SurfaceVariantDark,
                                disabledContentColor = TextTertiaryDark
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            if (isExcluded) {
                                Text(
                                    text = "Excluded",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AmberGold
                                )
                            } else if (plan.isSlChangeRecommended) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (plan.isAutoSlEnabled) {
                                        Icon(
                                            imageVector = Icons.Default.Bolt,
                                            contentDescription = "Auto",
                                            tint = ObsidianDark,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = if (plan.isAutoSlEnabled) "Update Now" else "Update SL",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Synced",
                                    tint = EmeraldNeon,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "SL Synced",
                                    fontSize = 11.sp,
                                    color = EmeraldNeon
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyPositionsCard(
    isLoading: Boolean,
    onRefresh: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(SurfaceVariantDark),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = TextTertiaryDark,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No Active Positions",
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "There are currently no active futures positions found for your CoinDCX account.",
                color = TextSecondaryDark,
                fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = onRefresh,
                enabled = !isLoading,
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Check Again")
            }
        }
    }
}

@Composable
fun ActivityLogsSection(
    logs: List<ActivityLog>,
    onClearLogs: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(SurfaceVariantDark))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "EXECUTION & ACTIVITY LOG",
                    color = TextTertiaryDark,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                if (logs.isNotEmpty()) {
                    TextButton(
                        onClick = onClearLogs,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Clear", color = TextTertiaryDark, fontSize = 11.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (logs.isEmpty()) {
                Text(
                    text = "Logs will display here as positions are checked and stop losses are executed.",
                    color = TextTertiaryDark,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    logs.take(12).forEach { log ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "[${log.timestamp}]",
                                color = TextTertiaryDark,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val textColor = when {
                                log.isAlert -> CoralRed
                                log.isSuccess -> TextSecondaryDark
                                else -> TextPrimaryDark
                            }
                            Text(
                                text = log.message,
                                color = textColor,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    currentApiKey: String,
    currentApiSecret: String,
    currentProxyUrl: String,
    currentConfig: TrailingConfig,
    onDismiss: () -> Unit,
    onSaveCredentials: (String, String, String) -> Unit,
    onSaveConfig: (TrailingConfig) -> Unit
) {
    var key by remember { mutableStateOf(currentApiKey) }
    var secret by remember { mutableStateOf(currentApiSecret) }
    var proxyUrl by remember { mutableStateOf(currentProxyUrl) }
    var isSecretVisible by remember { mutableStateOf(false) }

    var baseSlRoi by remember { mutableStateOf(currentConfig.baseSlRoi.toString()) }
    var activationRoi by remember { mutableStateOf(currentConfig.activationRoi.toString()) }
    var feeProtectionRoi by remember { mutableStateOf(currentConfig.feeProtectionRoi.toString()) }
    var pollInterval by remember { mutableStateOf(currentConfig.pollIntervalSeconds.toString()) }
    var autoExecuteSl by remember { mutableStateOf(currentConfig.autoExecuteSl) }
    var autoTrailingEnabled by remember { mutableStateOf(currentConfig.autoTrailingEnabled) }
    var useAtr by remember { mutableStateOf(currentConfig.useAtr) }
    var excludedSymbolsText by remember { mutableStateOf(currentConfig.excludedSymbols.joinToString(", ")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Anu Settings & Logic",
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Blocked Coins (visible right at the top of Settings so user never has to scroll)
                item {
                    Text(
                        text = "Blocked Coins (Skip Trailing SL)",
                        color = AmberGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                item {
                    OutlinedTextField(
                        value = excludedSymbolsText,
                        onValueChange = { excludedSymbolsText = it },
                        label = { Text("Skip Trailing SL Symbols") },
                        placeholder = { Text("BTC, ETHUSDT, B-SOL_USDT") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("excluded_sl_symbols_input"),
                        singleLine = true,
                        supportingText = {
                            Text(
                                "Comma-separated symbols. Trailing SL will never be placed or updated for these positions.",
                                fontSize = 10.sp,
                                color = TextTertiaryDark
                            )
                        }
                    )
                }

                // Section 1: Auto Execution & Polling Interval
                item {
                    Text(
                        text = "Auto-Update SL & Refresh Timing",
                        color = EmeraldNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                // Setting SL on its own (Auto-Execute)
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (autoExecuteSl) EmeraldDark.copy(alpha = 0.4f) else SurfaceVariantDark
                        ),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (autoExecuteSl) EmeraldNeon.copy(alpha = 0.4f) else CardBorderDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "Set SL on its own: ",
                                            color = TextPrimaryDark,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (autoExecuteSl) "ON" else "OFF",
                                            color = if (autoExecuteSl) EmeraldNeon else AmberGold,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (autoExecuteSl) "App will automatically update the SL on CoinDCX without your interaction."
                                               else "Manual mode: App calculates trailing SL, but you click 'Update SL' to confirm.",
                                        color = TextSecondaryDark,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                                Switch(
                                    checked = autoExecuteSl,
                                    onCheckedChange = { autoExecuteSl = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = EmeraldNeon,
                                        checkedTrackColor = EmeraldDark
                                    )
                                )
                            }
                        }
                    }
                }

                // Auto-Refresh background loop
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CardBorderDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Background Auto-Refresh",
                                        color = TextPrimaryDark,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (autoTrailingEnabled) "Active: Polling CoinDCX & Binance every ${pollInterval}s"
                                               else "Paused: Only syncs when manual refresh is tapped",
                                        color = TextSecondaryDark,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                                Switch(
                                    checked = autoTrailingEnabled,
                                    onCheckedChange = { autoTrailingEnabled = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = EmeraldNeon,
                                        checkedTrackColor = EmeraldDark
                                    )
                                )
                            }
                        }
                    }
                }

                // Poll interval input
                item {
                    OutlinedTextField(
                        value = pollInterval,
                        onValueChange = { pollInterval = it },
                        label = { Text("Auto-Trailing Interval (seconds)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        supportingText = {
                            Text("How often data and positions refresh (min: 3s)", fontSize = 10.sp, color = TextTertiaryDark)
                        }
                    )
                }

                // Quick Interval presets
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 10, 15, 30, 60).forEach { sec ->
                            FilterChip(
                                selected = (pollInterval == sec.toString()),
                                onClick = { pollInterval = sec.toString() },
                                label = { Text("${sec}s", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldDark,
                                    selectedLabelColor = EmeraldNeon,
                                    labelColor = TextSecondaryDark
                                )
                            )
                        }
                    }
                }

                // Section 2: CoinDCX API Credentials
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "CoinDCX API Credentials",
                        color = EmeraldNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                item {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("API Key") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

                item {
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = { Text("API Secret") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (isSecretVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { isSecretVisible = !isSecretVisible }) {
                                Icon(
                                    imageVector = if (isSecretVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle Secret"
                                )
                            }
                        }
                    )
                }

                item {
                    OutlinedTextField(
                        value = proxyUrl,
                        onValueChange = { proxyUrl = it },
                        label = { Text("Proxy Server URL") },
                        placeholder = { Text("http://35.208.231.235:8000") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("proxy_url_input"),
                        singleLine = true,
                        supportingText = {
                            Text(
                                "Routes CoinDCX positions & SL orders via proxy. Leave blank for direct api.coindcx.com.",
                                fontSize = 10.sp,
                                color = TextTertiaryDark
                            )
                        }
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = proxyUrl.trim().trimEnd('/') == "http://35.208.231.235:8000",
                            onClick = { proxyUrl = "http://35.208.231.235:8000" },
                            label = { Text("Default Proxy", fontSize = 11.sp) },
                            modifier = Modifier.testTag("proxy_default_chip"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldDark,
                                selectedLabelColor = EmeraldNeon,
                                labelColor = TextSecondaryDark
                            )
                        )
                        FilterChip(
                            selected = proxyUrl.isBlank(),
                            onClick = { proxyUrl = "" },
                            label = { Text("Direct API", fontSize = 11.sp) },
                            modifier = Modifier.testTag("proxy_direct_chip"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldDark,
                                selectedLabelColor = EmeraldNeon,
                                labelColor = TextSecondaryDark
                            )
                        )
                    }
                }

                // Section 3: Trailing Strategy Logic
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "RSL USDT Trailing Strategy Logic",
                        color = EmeraldNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                item {
                    OutlinedTextField(
                        value = baseSlRoi,
                        onValueChange = { baseSlRoi = it },
                        label = { Text("Initial Base SL ROI % (e.g. -5.0)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }

                item {
                    OutlinedTextField(
                        value = activationRoi,
                        onValueChange = { activationRoi = it },
                        label = { Text("Trailing Activation ROI % (e.g. 1.0)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }

                item {
                    OutlinedTextField(
                        value = feeProtectionRoi,
                        onValueChange = { feeProtectionRoi = it },
                        label = { Text("Fee Protection Locked ROI % (e.g. 2.0)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Enable ATR(14) Volatility Trailing",
                            color = TextSecondaryDark,
                            fontSize = 13.sp
                        )
                        Switch(
                            checked = useAtr,
                            onCheckedChange = { useAtr = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = EmeraldNeon)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveCredentials(key, secret, proxyUrl)
                    val newConfig = currentConfig.copy(
                        baseSlRoi = baseSlRoi.toDoubleOrNull() ?: -5.0,
                        activationRoi = activationRoi.toDoubleOrNull() ?: 1.0,
                        feeProtectionRoi = feeProtectionRoi.toDoubleOrNull() ?: 2.0,
                        pollIntervalSeconds = (pollInterval.toIntOrNull() ?: 10).coerceIn(3, 3600),
                        autoTrailingEnabled = autoTrailingEnabled,
                        autoExecuteSl = autoExecuteSl,
                        useAtr = useAtr,
                        excludedSymbols = TrailingSlEngine.parseExcludedSymbols(excludedSymbolsText)
                    )
                    onSaveConfig(newConfig)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldNeon, contentColor = ObsidianDark)
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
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
