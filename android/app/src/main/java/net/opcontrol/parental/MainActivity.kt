// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import android.content.Intent
import android.os.Bundle
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.tv.TvConnectActivity
import net.opcontrol.parental.tv.TvHomeActivity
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
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        if (TvMode.isTv(applicationContext)) {
            AppRepository.handleDeepLink(intent?.dataString)
            val link = AppRepository.pendingEnrollLink.value
            val target = if (link != null || !AppRepository.isEnrolled()) TvConnectActivity::class.java else TvHomeActivity::class.java
            startActivity(Intent(this, target).apply {
                if (link != null) {
                    putExtra(TvConnectActivity.EXTRA_SERVER, link.serverUrl)
                    putExtra(TvConnectActivity.EXTRA_CODE, link.code)
                }
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            finish()
            return
        }
        enableEdgeToEdge()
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
        if (TvMode.isTv(applicationContext)) {
            super.onStart()
            return
        }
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
        if (TvMode.isTv(applicationContext)) {
            super.onStop()
            return
        }
        AppRepository.setMainActivityVisible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppRepository.handleDeepLink(intent.dataString)
        if (TvMode.isTv(applicationContext)) {
            val link = AppRepository.pendingEnrollLink.value
            if (link != null) {
                startActivity(Intent(this, TvConnectActivity::class.java).apply {
                    putExtra(TvConnectActivity.EXTRA_SERVER, link.serverUrl)
                    putExtra(TvConnectActivity.EXTRA_CODE, link.code)
                })
            }
            finish()
            return
        }
        AppRepository.requestTab(intent.getStringExtra(ConnectionService.EXTRA_TAB))
    }
}
