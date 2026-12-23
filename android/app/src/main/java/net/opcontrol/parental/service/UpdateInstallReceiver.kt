// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.opcontrol.parental.storage.AppRepository

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val app = context.applicationContext
        AppRepository.init(app)
        UpdateManager.handleInstallResult(app, intent)
    }
}
