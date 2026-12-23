// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class RingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == RingController.ACTION_STOP_RING) {
            RingController.stop(context.applicationContext)
        }
    }
}
