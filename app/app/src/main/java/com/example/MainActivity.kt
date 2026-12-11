package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.ui.AnuApp
import com.example.ui.AnuViewModel
import com.example.ui.papertrading.PaperTradingViewModel
import com.example.ui.scanner.DmiScannerViewModel
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AnuViewModel by viewModels()
    private val scannerViewModel: DmiScannerViewModel by viewModels()
    private val paperTradingViewModel: PaperTradingViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission result handled
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Check and request notification permission on Android 13+ (API 33+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            MyApplicationTheme(darkTheme = true) {
                AnuApp(
                    viewModel = viewModel,
                    scannerViewModel = scannerViewModel,
                    paperTradingViewModel = paperTradingViewModel
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Immediately fetch fresh live prices, open positions and SL status when user returns to Anu
        viewModel.onAppResume()
    }
}
