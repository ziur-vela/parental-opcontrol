// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.tv.TvCrashAlerts
import net.opcontrol.parental.tv.TvMainScreen

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        AppRepository.init(app)
        val tv = TvMode.isTv(app)
        try {
            if (tv) LunaAssistantComponentSync.applyDecision(app, false, false)
            else LunaAssistantComponentSync.apply(app, AppRepository.deviceState.value)
        } catch (_: Exception) {
        }
        if (tv) {
            try {
                TvMainScreen.refreshForTv(app)
            } catch (_: Exception) {
            }
            try {
                TvCrashAlerts.sendIfPending(app)
            } catch (_: Exception) {
            }
        }
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            try {
                UpdateManager.onPackageReplaced(app)
            } catch (ex: Exception) {
                Log.w("OpControlBoot", "Update restore failed", ex)
            }
        }
        if (AppRepository.isEnrolled()) {
            // Android 14+ forbids starting a location FGS from boot (while-in-use
            // permission rule), so only 10-13 get it here; newer versions wait for
            // a visible activity. Background location still works with the
            // special-use connection service plus ACCESS_BACKGROUND_LOCATION.
            try {
                if (!tv && Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU &&
                    DevicePermissions.locationReport(context).foreground
                ) {
                    LocationForegroundService.start(context)
                }
            } catch (_: Exception) {
            }
            try {
                ConnectionService.start(app)
            } catch (ex: Exception) {
                Log.w("OpControlBoot", "Could not start connection service", ex)
            }
            try {
                DnsVpnService.ensureStarted(app)
            } catch (ex: Exception) {
                Log.w("OpControlBoot", "Could not start website filter", ex)
            }
        }
    }
}
