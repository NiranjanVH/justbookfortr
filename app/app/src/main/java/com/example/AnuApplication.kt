package com.example

import android.app.Application
import com.example.data.engine.TrailingExecutionManager
import com.example.data.preferences.AppPreferences

class AnuApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        TrailingExecutionManager.init(this)

        val prefs = AppPreferences(this)
        if (prefs.isAutoTrailingEnabled) {
            TrailingExecutionManager.startBackgroundService(this)
        }
    }
}
