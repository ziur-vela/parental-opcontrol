// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.ui.LockedChatActivity

object LockedChatLauncher {
    const val PENDING_REQUEST_CODE = 44
    const val EXTRA_PREFILL = "net.opcontrol.parental.extra.CHAT_PREFILL"

    fun intent(context: Context, prefill: String? = null): Intent =
        Intent(context, LockedChatActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = PillLaunch.launchIntentFlags()
            if (!prefill.isNullOrBlank()) putExtra(EXTRA_PREFILL, prefill)
        }

    /** Starts the chat from the accessibility lock overlay (background activity start). */
    fun openFromOverlay(context: Context, prefill: String? = null) {
        val launchIntent = intent(context, prefill)
        try {
            val pending = PendingIntent.getActivity(
                context,
                PENDING_REQUEST_CODE,
                launchIntent,
                PillLaunch.pendingIntentFlags()
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }
                pending.send(context, 0, null, null, null, null, options.toBundle())
            } else {
                pending.send()
            }
        } catch (_: Exception) {
            try {
                context.startActivity(launchIntent)
            } catch (_: Exception) {
            }
        }
    }
}
