// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import net.opcontrol.parental.storage.AppRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        AppRepository.init(context)
        if (AppRepository.isEnrolled()) {
            ConnectionService.start(context)
            // Android 14+ forbids starting a location FGS from boot (while-in-use
            // permission rule), so only 10-13 get it here; newer versions wait for
            // a visible activity. Background location still works with the
            // special-use connection service plus ACCESS_BACKGROUND_LOCATION.
            try {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU &&
                    DevicePermissions.locationReport(context).foreground
                ) {
                    LocationForegroundService.start(context)
                }
            } catch (_: Exception) {
            }
        }
    }
}
