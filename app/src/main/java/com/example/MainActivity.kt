package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.ui.AnuApp
import com.example.ui.AnuViewModel
import com.example.ui.scanner.DmiScannerViewModel
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AnuViewModel by viewModels()
    private val scannerViewModel: DmiScannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ -> }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            MyApplicationTheme(darkTheme = true) {
                AnuApp(
                    viewModel = viewModel,
                    scannerViewModel = scannerViewModel
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (AppPreferences(this).isBackgroundServiceEnabled &&
            !TrailingExecutionManager.isServiceRunning.value
        ) {
            TrailingExecutionManager.startBackgroundService(this, fromUi = true)
        }
        // Immediately fetch fresh live prices, open positions and SL status when user returns to Anu
        viewModel.onAppResume()
    }
}
