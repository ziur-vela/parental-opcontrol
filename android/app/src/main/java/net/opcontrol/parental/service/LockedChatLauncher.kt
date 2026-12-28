// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.core.TabRequestPolicy
import net.opcontrol.parental.ui.LockedChatActivity

object LockedChatLauncher {
    const val PENDING_REQUEST_CODE = 44
    private const val MESSAGES_REQUEST_CODE = 45
    const val EXTRA_PREFILL = "net.opcontrol.parental.extra.CHAT_PREFILL"

    fun intent(context: Context, prefill: String? = null): Intent =
        Intent(context, LockedChatActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = PillLaunch.launchIntentFlags()
            if (!prefill.isNullOrBlank()) putExtra(EXTRA_PREFILL, prefill)
        }

    /** Starts the chat from the accessibility lock overlay (background activity start). */
    fun openFromOverlay(context: Context, prefill: String? = null) =
        launch(context, intent(context, prefill), PENDING_REQUEST_CODE)

    /** Opens the normal family messages from the blocked-app screen (device not locked). */
    fun openMessagesFromOverlay(context: Context) = launch(
        context,
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = PillLaunch.launchIntentFlags()
            putExtra(ConnectionService.EXTRA_TAB, TabRequestPolicy.MESSAGES)
        },
        MESSAGES_REQUEST_CODE
    )

    private fun launch(context: Context, launchIntent: Intent, requestCode: Int) {
        if (net.opcontrol.parental.core.TvMode.isTv(context.applicationContext)) return
        try {
            val pending = PendingIntent.getActivity(
                context,
                requestCode,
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
