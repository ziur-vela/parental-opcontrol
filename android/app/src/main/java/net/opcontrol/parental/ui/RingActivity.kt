// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.service.RingController
import net.opcontrol.parental.storage.AppRepository

/** Shows the "parents are ringing" screen over the lock without unlocking anything. */
class RingActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private val stoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == RingController.ACTION_RING_STOPPED) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!RingController.isRinging) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#23241c")) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(36), dp(28), dp(36))
        }
        val title = TextView(this).apply {
            text = localized.getString(R.string.ring_title)
            setTextColor(Color.parseColor("#fff6c8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = TextView(this).apply {
            text = localized.getString(R.string.ring_body)
            setTextColor(Color.parseColor("#e4e3c0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        val stop = Button(this).apply {
            text = localized.getString(R.string.ring_stop)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setOnClickListener {
                RingController.stop(applicationContext)
                finish()
            }
        }
        column.addView(title)
        column.addView(body)
        column.addView(stop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
            topMargin = dp(32)
        })
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        val filter = IntentFilter(RingController.ACTION_RING_STOPPED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stoppedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(stoppedReceiver, filter)
        }
        receiverRegistered = true
        handler.postDelayed(pollRunnable, 500)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!RingController.isRinging) {
                finish()
                return
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollRunnable)
        if (receiverRegistered) {
            try { unregisterReceiver(stoppedReceiver) } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }
}
