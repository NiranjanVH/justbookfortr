package com.example.ui.papertrading

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.papertrading.PaperTradeLogEvent
import com.example.data.papertrading.PaperTradePosition
import com.example.data.papertrading.PaperTradingConfig
import com.example.data.papertrading.PaperTradingSummary
import com.example.data.papertrading.PositionSide
import com.example.data.papertrading.PositionStatus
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

@Composable
fun PaperTradingScreen(
    viewModel: PaperTradingViewModel,
    modifier: Modifier = Modifier
) {
    val positions by viewModel.positions.collectAsState()
    val closedPositions by viewModel.closedPositions.collectAsState()
    val config by viewModel.config.collectAsState()
    val summary by viewModel.summary.collectAsState()
    val activityLogs by viewModel.activityLogs.collectAsState()
    val isMonitoring by viewModel.isMonitoring.collectAsState()
    val lastUpdateIst by viewModel.lastUpdateIst.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()

    var showManualTradeDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showCloseAllDialog by remember { mutableStateOf(false) }
    var editingPosition by remember { mutableStateOf<PaperTradePosition?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ObsidianDark,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showManualTradeDialog = true },
                containerColor = CyanAccent,
                contentColor = ObsidianDark,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("fab_new_paper_trade")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Paper Trade")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Trade", fontWeight = FontWeight.Bold)
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Portfolio Summary Card
            item {
                PortfolioHeroCard(
                    summary = summary,
                    isMonitoring = isMonitoring,
                    lastUpdateIst = lastUpdateIst,
                    autoPaperTrade = config.isAutoPaperTradeOnSignal,
                    onToggleAutoTrade = { viewModel.toggleAutoPaperTradeOnSignal(it) },
                    onToggleMonitoring = { viewModel.toggleBackgroundMonitoring(it) },
                    onResetWallet = { showResetDialog = true },
                    onCloseAll = { showCloseAllDialog = true }
                )
            }

            // Tab Selection Header
            item {
                TabsSelectorHeader(
                    selectedTab = selectedTab,
                    openCount = positions.filter { it.isOpen }.size,
                    closedCount = closedPositions.size,
                    logCount = activityLogs.size,
                    onTabSelected = { viewModel.setSelectedTab(it) }
                )
            }

            // Tab Content
            when (selectedTab) {
                0 -> {
                    // Open Positions Tab
                    val openList = positions.filter { it.isOpen }
                    if (openList.isEmpty()) {
                        item {
                            EmptyPositionsCard(
                                autoTradeEnabled = config.isAutoPaperTradeOnSignal,
                                onOpenManualTrade = { showManualTradeDialog = true }
                            )
                        }
                    } else {
                        items(openList, key = { it.id }) { pos ->
                            OpenPositionCard(
                                position = pos,
                                onClose = { viewModel.closePosition(pos.id) },
                                onEdit = { editingPosition = pos }
                            )
                        }
                    }
                }

                1 -> {
                    // Closed Trades History Tab
                    if (closedPositions.isEmpty()) {
                        item {
                            EmptyClosedHistoryCard()
                        }
                    } else {
                        items(closedPositions, key = { it.id }) { pos ->
                            ClosedPositionCard(position = pos)
                        }
                    }
                }

                2 -> {
                    // Paper Trading Settings Tab
                    item {
                        PaperTradingSettingsCard(
                            config = config,
                            onSaveConfig = { autoTrade, margin, lev, useSigSl, slOff, actRoi, trailDist, beLock, tpPct, pollSec, sound ->
                                viewModel.updateConfig(
                                    autoTrade = autoTrade,
                                    tradeMargin = margin,
                                    leverage = lev,
                                    useSignalSl = useSigSl,
                                    customSlOffset = slOff,
                                    trailingActivationRoi = actRoi,
                                    trailingCallback = trailDist,
                                    moveSlBreakeven = beLock,
                                    takeProfitPct = tpPct,
                                    pollIntervalSeconds = pollSec,
                                    soundAlert = sound
                                )
                            }
                        )
                    }
                }

                3 -> {
                    // Live Event Logs
                    if (activityLogs.isEmpty()) {
                        item {
                            EmptyLogsCard()
                        }
                    } else {
                        items(activityLogs, key = { it.id }) { log ->
                            PaperTradeLogCard(log = log)
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showManualTradeDialog) {
        ManualPaperTradeDialog(
            defaultMargin = config.tradeMargin,
            defaultLeverage = config.defaultLeverage,
            onDismiss = { showManualTradeDialog = false },
            onConfirm = { symbol, side, entry, margin, lev, sl, tp ->
                viewModel.openManualTrade(symbol, side, entry, margin, lev, sl, tp)
                showManualTradeDialog = false
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Reset Simulation Wallet?", color = TextPrimaryDark, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This will close all active simulated positions and reset your virtual balance back to $10,000 USDT. Trade history and logs will be cleared.",
                    color = TextSecondaryDark,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetWallet(10000.0)
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed)
                ) {
                    Text("Reset to $10k", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = TextSecondaryDark)
                }
            }
        )
    }

    if (showCloseAllDialog) {
        AlertDialog(
            onDismissRequest = { showCloseAllDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Close All Positions?", color = TextPrimaryDark, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Are you sure you want to close all ${positions.filter { it.isOpen }.size} active simulated positions at current live mark prices?",
                    color = TextSecondaryDark,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.closeAllPositions()
                        showCloseAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed)
                ) {
                    Text("Close All", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloseAllDialog = false }) {
                    Text("Cancel", color = TextSecondaryDark)
                }
            }
        )
    }

    editingPosition?.let { pos ->
        EditSlTpDialog(
            position = pos,
            onDismiss = { editingPosition = null },
            onConfirm = { newSl, newTp ->
                viewModel.updatePositionSlTp(pos.id, newSl, newTp)
                editingPosition = null
            }
        )
    }
}

@Composable
fun PortfolioHeroCard(
    summary: PaperTradingSummary,
    isMonitoring: Boolean,
    lastUpdateIst: String,
    autoPaperTrade: Boolean,
    onToggleAutoTrade: (Boolean) -> Unit,
    onToggleMonitoring: (Boolean) -> Unit,
    onResetWallet: () -> Unit,
    onCloseAll: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("paper_portfolio_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            // Top Row: Title & Action Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(CyanAccent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = "Simulation",
                            tint = CyanAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "PAPER TRADING ENGINE",
                            color = TextSecondaryDark,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Simulated Futures",
                            color = TextPrimaryDark,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onResetWallet,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Reset Wallet",
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (summary.openTradesCount > 0) {
                        IconButton(
                            onClick = onCloseAll,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = "Close All",
                                tint = CoralRed,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Main Balance Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "Total Equity",
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "$${String.format(java.util.Locale.US, "%,.2f", summary.totalEquity)}",
                        color = TextPrimaryDark,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    )
                }

                // Unrealized PnL pill
                val isProfit = summary.unrealizedPnl >= 0
                val pnlColor = if (isProfit) EmeraldNeon else CoralRed
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = pnlColor.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, pnlColor.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isProfit) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = null,
                            tint = pnlColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${if (isProfit) "+" else ""}$${String.format(java.util.Locale.US, "%.2f", summary.unrealizedPnl)}",
                            color = pnlColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Metrics Grid
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceVariantDark)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text("Cash Balance", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        "$${String.format(java.util.Locale.US, "%,.2f", summary.walletBalance)}",
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Realized PnL", color = TextTertiaryDark, fontSize = 10.sp)
                    val realProfit = summary.totalRealizedPnl >= 0
                    Text(
                        "${if (realProfit) "+" else ""}$${String.format(java.util.Locale.US, "%.2f", summary.totalRealizedPnl)}",
                        color = if (realProfit) EmeraldNeon else CoralRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text("Win Rate", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        "${String.format(java.util.Locale.US, "%.0f", summary.winRatePercent)}% (${summary.winningTradesCount}W/${summary.losingTradesCount}L)",
                        color = AmberGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Bottom Switch Bar: Auto Trade on Scanner Signals & Live Monitor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Switch(
                        checked = autoPaperTrade,
                        onCheckedChange = onToggleAutoTrade,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianDark,
                            checkedTrackColor = AmberGold,
                            uncheckedThumbColor = TextTertiaryDark,
                            uncheckedTrackColor = SurfaceVariantDark
                        ),
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = "Auto-Trade Signals",
                            color = if (autoPaperTrade) AmberGold else TextSecondaryDark,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = if (autoPaperTrade) "Auto-opens trade on scan" else "Manual trades only",
                            color = TextTertiaryDark,
                            fontSize = 10.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Live Monitor Status Pill
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isMonitoring) EmeraldDark.copy(alpha = 0.3f) else SurfaceVariantDark,
                    border = BorderStroke(1.dp, if (isMonitoring) EmeraldNeon.copy(alpha = 0.5f) else CardBorderDark),
                    modifier = Modifier.clickable { onToggleMonitoring(!isMonitoring) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isMonitoring) EmeraldNeon else CoralRed)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isMonitoring) "Live ($lastUpdateIst)" else "Paused",
                            color = if (isMonitoring) EmeraldNeon else TextSecondaryDark,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TabsSelectorHeader(
    selectedTab: Int,
    openCount: Int,
    closedCount: Int,
    logCount: Int,
    onTabSelected: (Int) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TabButton(
                title = "Open",
                count = openCount,
                isSelected = selectedTab == 0,
                activeColor = CyanAccent,
                onClick = { onTabSelected(0) },
                modifier = Modifier.weight(1f)
            )
            TabButton(
                title = "Closed",
                count = closedCount,
                isSelected = selectedTab == 1,
                activeColor = AmberGold,
                onClick = { onTabSelected(1) },
                modifier = Modifier.weight(1f)
            )
            TabButton(
                title = "Settings",
                count = null,
                isSelected = selectedTab == 2,
                activeColor = CyanAccent,
                onClick = { onTabSelected(2) },
                modifier = Modifier.weight(1f)
            )
            TabButton(
                title = "Logs",
                count = logCount,
                isSelected = selectedTab == 3,
                activeColor = TextSecondaryDark,
                onClick = { onTabSelected(3) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun TabButton(
    title: String,
    count: Int?,
    isSelected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isSelected) activeColor.copy(alpha = 0.15f) else Color.Transparent
    val textColor = if (isSelected) activeColor else TextSecondaryDark

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                color = textColor,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.sp
            )
            if (count != null && count > 0) {
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) activeColor else SurfaceVariantDark
                ) {
                    Text(
                        text = count.toString(),
                        color = if (isSelected) ObsidianDark else TextSecondaryDark,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun OpenPositionCard(
    position: PaperTradePosition,
    onClose: () -> Unit,
    onEdit: () -> Unit
) {
    val isLong = position.side == PositionSide.LONG
    val sideColor = if (isLong) EmeraldNeon else CoralRed
    val pnlProfit = position.unrealizedPnl >= 0
    val pnlColor = if (pnlProfit) EmeraldNeon else CoralRed

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("paper_position_${position.symbol}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, if (position.trailingActivated) AmberGold.copy(alpha = 0.6f) else CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Header: Symbol, Side badge, Leverage, Trailing Tag, PnL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = sideColor.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, sideColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "${position.side.name} ${position.leverage}x",
                            color = sideColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = position.symbol,
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )

                    if (position.trailingActivated) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = AmberGold.copy(alpha = 0.2f),
                            border = BorderStroke(0.5.dp, AmberGold.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "TRAILING",
                                color = AmberGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Live PnL ($ and %)
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${if (pnlProfit) "+" else ""}$${String.format(java.util.Locale.US, "%.2f", position.unrealizedPnl)}",
                        color = pnlColor,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "${if (pnlProfit) "+" else ""}${String.format(java.util.Locale.US, "%.2f", position.unrealizedRoi)}%",
                        color = pnlColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Price Details Grid (3 equal weight columns)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceVariantDark)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text("Entry Price", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        formatPrice(position.entryPrice),
                        color = TextPrimaryDark,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Mark Price", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        formatPrice(position.currentPrice),
                        color = CyanAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text("Peak ROI", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        "+${String.format(java.util.Locale.US, "%.2f", position.peakRoi)}%",
                        color = EmeraldNeon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Trailing Stop Loss & Liquidation Indicators (2 equal weight columns)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Trailing SL Info
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            tint = AmberGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Trailing SL:", color = TextSecondaryDark, fontSize = 11.sp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            formatPrice(position.currentSl),
                            color = AmberGold,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        "${String.format(java.util.Locale.US, "%.2f", position.slDistancePercent)}% away from mark",
                        color = TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Liquidation Info
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = CoralRed,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Liq Price:", color = TextSecondaryDark, fontSize = 11.sp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            formatPrice(position.liquidationPrice),
                            color = CoralRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        "${String.format(java.util.Locale.US, "%.2f", position.liqDistancePercent)}% buffer margin",
                        color = TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Footer: Signal Source & Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${position.signalSource} • Margin: $${String.format(java.util.Locale.US, "%.0f", position.initialMargin)}",
                        color = TextTertiaryDark,
                        fontSize = 10.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = onEdit,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CardBorderDark),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit SL", tint = TextSecondaryDark, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SL/TP", color = TextSecondaryDark, fontSize = 11.sp)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = onClose,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRed.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Close", color = CoralRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun ClosedPositionCard(position: PaperTradePosition) {
    val isProfit = position.realizedPnl >= 0
    val pnlColor = if (isProfit) EmeraldNeon else CoralRed
    val isLong = position.side == PositionSide.LONG
    val sideColor = if (isLong) EmeraldNeon else CoralRed

    // Status label & badge styling
    val (statusLabel, statusBg, statusColor) = when {
        position.status == PositionStatus.CLOSED_TP -> Triple("TAKE PROFIT", EmeraldNeon.copy(alpha = 0.15f), EmeraldNeon)
        position.status == PositionStatus.LIQUIDATED -> Triple("LIQUIDATED", CoralRed.copy(alpha = 0.15f), CoralRed)
        position.status == PositionStatus.CLOSED_SL && position.closeReason?.contains("Trailing", ignoreCase = true) == true -> 
            Triple("TRAILING SL", AmberGold.copy(alpha = 0.15f), AmberGold)
        position.status == PositionStatus.CLOSED_SL -> Triple("STOP LOSS", CoralRed.copy(alpha = 0.15f), CoralRed)
        else -> Triple("MANUAL CLOSE", SurfaceVariantDark, TextSecondaryDark)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("closed_position_${position.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Row 1: Symbol, Side + Leverage badge, Status Badge, Realized PnL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = sideColor.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, sideColor.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "${position.side.name} ${position.leverage}x",
                            color = sideColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Text(
                        text = position.symbol,
                        color = TextPrimaryDark,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = statusBg,
                        border = BorderStroke(0.5.dp, statusColor.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = statusLabel,
                            color = statusColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Realized PnL + ROI
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${if (isProfit) "+" else ""}$${String.format(java.util.Locale.US, "%.2f", position.realizedPnl)}",
                        color = pnlColor,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "${if (isProfit) "+" else ""}${String.format(java.util.Locale.US, "%.2f", position.realizedRoi)}%",
                        color = pnlColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Row 2: Price stats grid in 3 equal columns (Entry, Exit, Margin)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceVariantDark)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text("Entry Price", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        formatPrice(position.entryPrice),
                        color = TextPrimaryDark,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Exit Price", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        formatPrice(position.closePrice ?: position.currentPrice),
                        color = if (isProfit) EmeraldNeon else CyanAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text("Margin", color = TextTertiaryDark, fontSize = 10.sp)
                    Text(
                        "$${String.format(java.util.Locale.US, "%.0f", position.initialMargin)}",
                        color = TextSecondaryDark,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Row 3: Close Reason details if available (Full width box, graceful wrapping)
            if (!position.closeReason.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ObsidianDark.copy(alpha = 0.6f))
                        .border(BorderStroke(0.5.dp, CardBorderDark), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isProfit) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isProfit) EmeraldNeon else AmberGold,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = position.closeReason,
                        color = TextSecondaryDark,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Row 4: Timestamps (Opened & Closed with clear wrapping/flexibility)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Open: ${position.openedAtIst.ifEmpty { "--" }}",
                    color = TextTertiaryDark,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Close: ${position.closedAtIst ?: "--"}",
                    color = TextTertiaryDark,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
fun PaperTradingSettingsCard(
    config: PaperTradingConfig,
    onSaveConfig: (Boolean, Double, Int, Boolean, Double, Double, Double, Boolean, Double, Int, Boolean) -> Unit
) {
    var autoTrade by remember(config) { mutableStateOf(config.isAutoPaperTradeOnSignal) }
    var tradeMargin by remember(config) { mutableStateOf(config.tradeMargin.toString()) }
    var leverage by remember(config) { mutableIntStateOf(config.defaultLeverage) }
    var useSignalSl by remember(config) { mutableStateOf(config.useSignalSl) }
    var slOffset by remember(config) { mutableStateOf(config.customSlOffsetPercent.toString()) }
    var trailingActRoi by remember(config) { mutableStateOf(config.trailingActivationRoi.toString()) }
    var trailingCallback by remember(config) { mutableStateOf(config.trailingCallbackPercent.toString()) }
    var moveSlBe by remember(config) { mutableStateOf(config.moveSlToBreakeven) }
    var takeProfit by remember(config) { mutableStateOf(config.takeProfitPercent.toString()) }
    var pollSec by remember(config) { mutableIntStateOf(config.pollIntervalSeconds) }
    var soundAlert by remember(config) { mutableStateOf(config.isSoundAlertEnabled) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "SIMULATION & TRAILING SL ENGINE CONFIG",
                color = TextSecondaryDark,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )

            // Auto Trade Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Execute on Scanner Signals", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Automatically enter paper trade when DMI Scanner finds a setup", color = TextSecondaryDark, fontSize = 11.sp)
                }
                Switch(
                    checked = autoTrade,
                    onCheckedChange = { autoTrade = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianDark, checkedTrackColor = AmberGold)
                )
            }

            // Margin USDT Input
            OutlinedTextField(
                value = tradeMargin,
                onValueChange = { tradeMargin = it },
                label = { Text("Margin per Trade (USDT)", color = TextSecondaryDark) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimaryDark,
                    unfocusedTextColor = TextPrimaryDark,
                    focusedBorderColor = CyanAccent,
                    unfocusedBorderColor = CardBorderDark
                )
            )

            // Leverage Selector Chips
            Column {
                Text("Default Leverage: ${leverage}x", color = TextPrimaryDark, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val levOptions = listOf(5, 10, 20, 25, 50, 75, 100)
                    levOptions.forEach { lev ->
                        FilterChip(
                            selected = leverage == lev,
                            onClick = { leverage = lev },
                            label = { Text("${lev}x", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanAccent,
                                selectedLabelColor = ObsidianDark,
                                containerColor = SurfaceVariantDark,
                                labelColor = TextSecondaryDark
                            )
                        )
                    }
                }
            }

            // Initial Stop Loss Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Use Signal Stop Loss", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Set SL to lowest low (Long) or highest high (Short) from DMI Scanner", color = TextSecondaryDark, fontSize = 11.sp)
                }
                Switch(
                    checked = useSignalSl,
                    onCheckedChange = { useSignalSl = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianDark, checkedTrackColor = CyanAccent)
                )
            }

            if (!useSignalSl) {
                OutlinedTextField(
                    value = slOffset,
                    onValueChange = { slOffset = it },
                    label = { Text("Fallback Stop Loss (%)", color = TextSecondaryDark) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark,
                        focusedBorderColor = CyanAccent,
                        unfocusedBorderColor = CardBorderDark
                    )
                )
            }

            // Trailing SL Activation ROI
            OutlinedTextField(
                value = trailingActRoi,
                onValueChange = { trailingActRoi = it },
                label = { Text("Trailing Activation ROI (%)", color = TextSecondaryDark) },
                supportingText = { Text("Start dynamic trailing once position reaches this % profit", color = TextTertiaryDark, fontSize = 10.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimaryDark,
                    unfocusedTextColor = TextPrimaryDark,
                    focusedBorderColor = AmberGold,
                    unfocusedBorderColor = CardBorderDark
                )
            )

            // Trailing Callback %
            OutlinedTextField(
                value = trailingCallback,
                onValueChange = { trailingCallback = it },
                label = { Text("Trailing Callback Distance (%)", color = TextSecondaryDark) },
                supportingText = { Text("Distance behind peak mark price to trail SL", color = TextTertiaryDark, fontSize = 10.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimaryDark,
                    unfocusedTextColor = TextPrimaryDark,
                    focusedBorderColor = AmberGold,
                    unfocusedBorderColor = CardBorderDark
                )
            )

            // Breakeven Lock Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Move SL to Breakeven", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Lock SL to entry price once activation ROI is reached", color = TextSecondaryDark, fontSize = 11.sp)
                }
                Switch(
                    checked = moveSlBe,
                    onCheckedChange = { moveSlBe = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianDark, checkedTrackColor = EmeraldNeon)
                )
            }

            // Take Profit %
            OutlinedTextField(
                value = takeProfit,
                onValueChange = { takeProfit = it },
                label = { Text("Take Profit Target % (0.0 = pure trailing)", color = TextSecondaryDark) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimaryDark,
                    unfocusedTextColor = TextPrimaryDark,
                    focusedBorderColor = EmeraldNeon,
                    unfocusedBorderColor = CardBorderDark
                )
            )

            // Sound Alerts Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sound Alerts", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Play audio tones when trades open, SL hits, or liquidations occur", color = TextSecondaryDark, fontSize = 11.sp)
                }
                Switch(
                    checked = soundAlert,
                    onCheckedChange = { soundAlert = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianDark, checkedTrackColor = CyanAccent)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Save Button
            Button(
                onClick = {
                    onSaveConfig(
                        autoTrade,
                        tradeMargin.toDoubleOrNull() ?: 100.0,
                        leverage,
                        useSignalSl,
                        slOffset.toDoubleOrNull() ?: 2.0,
                        trailingActRoi.toDoubleOrNull() ?: 1.5,
                        trailingCallback.toDoubleOrNull() ?: 1.2,
                        moveSlBe,
                        takeProfit.toDoubleOrNull() ?: 0.0,
                        pollSec,
                        soundAlert
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianDark)
            ) {
                Text("Save Engine Configuration", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PaperTradeLogCard(log: PaperTradeLogEvent) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${log.symbol} • ${log.action}",
                    color = if (log.action.contains("LIQ")) CoralRed else if (log.action.contains("TRAILING")) AmberGold else CyanAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Text(
                    text = log.timestampIst,
                    color = TextTertiaryDark,
                    fontSize = 10.sp
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = log.details,
                color = TextSecondaryDark,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun EmptyPositionsCard(
    autoTradeEnabled: Boolean,
    onOpenManualTrade: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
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
                    Icons.Default.Layers,
                    contentDescription = null,
                    tint = TextSecondaryDark,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "No Open Simulated Positions",
                color = TextPrimaryDark,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (autoTradeEnabled) {
                    "Auto-trading is ON. New positions will automatically open whenever the DMI Scanner detects signals."
                } else {
                    "Run the DMI Scanner or tap 'New Trade' below to start paper trading with dynamic trailing SL."
                },
                color = TextSecondaryDark,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onOpenManualTrade,
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianDark),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Open Custom Paper Trade", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun EmptyClosedHistoryCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.History, contentDescription = null, tint = TextTertiaryDark, modifier = Modifier.size(36.dp))
            Spacer(modifier = Modifier.height(10.dp))
            Text("No Closed Trades Yet", color = TextPrimaryDark, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Closed trades that hit Trailing SL, TP, or Liquidation will be recorded here.", color = TextSecondaryDark, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun EmptyLogsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, CardBorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No Activity Logs", color = TextSecondaryDark, fontSize = 13.sp)
        }
    }
}

@Composable
fun ManualPaperTradeDialog(
    defaultMargin: Double,
    defaultLeverage: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, PositionSide, Double, Double, Int, Double?, Double?) -> Unit
) {
    var symbol by remember { mutableStateOf("BTCUSDT") }
    var isLong by remember { mutableStateOf(true) }
    var entryPrice by remember { mutableStateOf("") }
    var margin by remember { mutableStateOf(defaultMargin.toString()) }
    var leverage by remember { mutableIntStateOf(defaultLeverage) }
    var stopLoss by remember { mutableStateOf("") }
    var takeProfit by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Open Simulated Trade", color = TextPrimaryDark, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { symbol = it.uppercase() },
                    label = { Text("Symbol (e.g. BTCUSDT)") },
                    modifier = Modifier.fillMaxWidth()
                )

                // Long / Short selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { isLong = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLong) EmeraldNeon else SurfaceVariantDark,
                            contentColor = if (isLong) ObsidianDark else TextSecondaryDark
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("LONG", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = { isLong = false },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (!isLong) CoralRed else SurfaceVariantDark,
                            contentColor = if (!isLong) Color.White else TextSecondaryDark
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("SHORT", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = entryPrice,
                    onValueChange = { entryPrice = it },
                    label = { Text("Entry Price (USDT)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = margin,
                    onValueChange = { margin = it },
                    label = { Text("Margin (USDT)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                // Leverage selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 10, 20, 25, 50, 75, 100).forEach { lev ->
                        FilterChip(
                            selected = leverage == lev,
                            onClick = { leverage = lev },
                            label = { Text("${lev}x", fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = stopLoss,
                    onValueChange = { stopLoss = it },
                    label = { Text("Initial Stop Loss (Optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val entry = entryPrice.toDoubleOrNull() ?: 0.0
                    val m = margin.toDoubleOrNull() ?: defaultMargin
                    val sl = stopLoss.toDoubleOrNull()
                    val tp = takeProfit.toDoubleOrNull()
                    if (entry > 0.0 && symbol.isNotBlank()) {
                        onConfirm(symbol, if (isLong) PositionSide.LONG else PositionSide.SHORT, entry, m, leverage, sl, tp)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianDark)
            ) {
                Text("Open Trade", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondaryDark)
            }
        }
    )
}

@Composable
fun EditSlTpDialog(
    position: PaperTradePosition,
    onDismiss: () -> Unit,
    onConfirm: (Double?, Double?) -> Unit
) {
    var slText by remember { mutableStateOf(position.currentSl.toString()) }
    var tpText by remember { mutableStateOf(position.takeProfit?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Edit SL / TP for ${position.symbol}", color = TextPrimaryDark, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current Mark: ${formatPrice(position.currentPrice)}", color = CyanAccent, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = slText,
                    onValueChange = { slText = it },
                    label = { Text("Trailing Stop Loss") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tpText,
                    onValueChange = { tpText = it },
                    label = { Text("Take Profit Target (Optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sl = slText.toDoubleOrNull()
                    val tp = tpText.toDoubleOrNull()
                    onConfirm(sl, tp)
                },
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = ObsidianDark)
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

fun formatPrice(price: Double): String {
    return if (price >= 1000) {
        String.format(java.util.Locale.US, "%,.2f", price)
    } else if (price >= 1) {
        String.format(java.util.Locale.US, "%.4f", price)
    } else {
        String.format(java.util.Locale.US, "%.6f", price)
    }
}
