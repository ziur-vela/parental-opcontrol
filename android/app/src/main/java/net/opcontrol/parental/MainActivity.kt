// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.service.LocationForegroundService
import net.opcontrol.parental.service.LunaAssistantComponentSync
import net.opcontrol.parental.ui.ParentalApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        try {
            LunaAssistantComponentSync.apply(applicationContext, AppRepository.deviceState.value)
        } catch (_: Exception) {
        }
        AppRepository.handleDeepLink(intent?.dataString)
        AppRepository.requestTab(intent?.getStringExtra(ConnectionService.EXTRA_TAB))
        if (AppRepository.isEnrolled()) {
            ConnectionService.start(applicationContext)
        }
        setContent { ParentalApp() }
    }

    override fun onStart() {
        super.onStart()
        AppRepository.setMainActivityVisible(true)
        try {
            if (AppRepository.isEnrolled() && DevicePermissions.locationReport(applicationContext).foreground) {
                LocationForegroundService.ensureStartedIfAllowed(applicationContext)
            }
        } catch (_: Exception) {
        }
    }

    override fun onStop() {
        AppRepository.setMainActivityVisible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppRepository.handleDeepLink(intent.dataString)
        AppRepository.requestTab(intent.getStringExtra(ConnectionService.EXTRA_TAB))
    }
}
