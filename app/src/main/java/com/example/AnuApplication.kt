package com.example

import android.app.Application
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences
import com.example.data.scanner.BtcScannerManager
import com.example.data.scanner.ScheduledScannerManager
import com.example.data.scanner.ZecStrategyManager
import com.example.service.BackgroundScanJobService
import com.example.service.TrailingForegroundService

class AnuApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        TrailingExecutionManager.init(this)
        ScheduledScannerManager.init(this)
        BtcScannerManager.init(this)
        ZecStrategyManager.init(this)

        val prefs = AppPreferences(this)
        if (prefs.isBackgroundServiceEnabled) {
            ScheduledScannerManager.scheduleDailyAlarm(this)
            BackgroundScanJobService.schedulePeriodicWatchdog(this)
            TrailingForegroundService.startIfAllowedFromBackground(this)
        } else {
            ScheduledScannerManager.cancelDailyAlarm(this)
            BackgroundScanJobService.cancelAllJobs(this)
        }
    }
}
