// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import net.opcontrol.parental.core.LunaEntryRouter
import net.opcontrol.parental.core.LunaEntrySource
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.ui.LunaChatActivity

object LunaLauncher {
    const val PENDING_REQUEST_CODE = 43

    fun intent(context: Context, source: LunaEntrySource): Intent =
        Intent(context, LunaChatActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = PillLaunch.launchIntentFlags()
            putExtra(LunaEntryRouter.EXTRA_SOURCE, LunaEntryRouter.sourceName(source))
        }

    fun open(context: Context, source: LunaEntrySource) {
        if (net.opcontrol.parental.core.TvMode.isTv(context.applicationContext)) return
        try {
            context.startActivity(intent(context, source))
        } catch (_: Exception) {
        }
    }

    /** Accessibility overlay and assistant services launch from the background. */
    fun openFromBackground(context: Context, source: LunaEntrySource) {
        if (net.opcontrol.parental.core.TvMode.isTv(context.applicationContext)) return
        val launchIntent = intent(context, source)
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
