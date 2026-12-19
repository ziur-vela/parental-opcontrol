// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.opcontrol.parental.storage.AppRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        AppRepository.init(context)
        if (AppRepository.isEnrolled()) {
            ConnectionService.start(context)
        }
    }
}
