// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import net.opcontrol.parental.service.RemoteSessionManager
import net.opcontrol.parental.storage.AppRepository

/**
 * Invisible 1x1 foreground activity that lets the phone camera run while the app has
 * no visible UI. Nothing is drawn; the parent-dashboard notice (when enabled) is an
 * accessibility overlay owned by the accessibility service, never this activity.
 */
class RemoteCameraActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        AppRepository.setOtherOwnActivityVisible(true)
        try {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            )
            window.setLayout(1, 1)
            window.setGravity(Gravity.TOP or Gravity.START)
        } catch (_: Exception) {
        }
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)
        val facing = intent?.getStringExtra(EXTRA_FACING) ?: "front"
        if (sessionId.isNullOrBlank()) {
            finish()
            return
        }
        RemoteSessionManager.onCameraActivityCreated(this, sessionId, facing)
    }

    override fun onDestroy() {
        super.onDestroy()
        AppRepository.setOtherOwnActivityVisible(false)
        try {
            RemoteSessionManager.onCameraActivityDestroyed(this)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val EXTRA_SESSION_ID = "net.opcontrol.parental.extra.REMOTE_SESSION"
        const val EXTRA_FACING = "net.opcontrol.parental.extra.REMOTE_FACING"
        private const val PENDING_REQUEST_CODE = 44

        private fun intent(context: Context, sessionId: String, facing: String): Intent =
            Intent(context, RemoteCameraActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_FACING, facing)
            }

        /** Background activity start using the same pattern as the Luna pill window. */
        fun openFromBackground(context: Context, sessionId: String, facing: String): Boolean {
        if (net.opcontrol.parental.core.TvMode.isTv(context.applicationContext)) return false
            val launchIntent = intent(context, sessionId, facing)
            return try {
                val pending = PendingIntent.getActivity(
                    context,
                    PENDING_REQUEST_CODE,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
                true
            } catch (_: Exception) {
                try {
                    context.startActivity(launchIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }

        /** Test seam: build the launch intent without starting an activity. */
        fun launchIntentForTest(context: Context, sessionId: String, facing: String): Intent =
            intent(context, sessionId, facing)
    }
}
