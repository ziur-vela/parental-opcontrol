// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TvParentSession
import net.opcontrol.parental.storage.AppRepository

/**
 * Base for the parent area on TV. It locks again on leaving, after two minutes
 * without a key, and when the screen turns off.
 */
abstract class TvParentActivity : Activity() {
    protected val parentSession = TvParentSession.shared
    protected var expectingChild = false
        private set
    private val guardHandler = Handler(Looper.getMainLooper())
    private var screenReceiverRegistered = false
    private var lockedAndFinishing = false
    protected var closingWithResult = false
        private set
    protected var aborted = false
        private set

    private val guardTicker = object : Runnable {
        override fun run() {
            if (lockedAndFinishing) return
            if (!parentSession.check()) {
                lockAndFinish()
                return
            }
            guardHandler.postDelayed(this, 500L)
        }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                parentSession.onScreenOff()
                lockAndFinish()
            }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TvDesignContext.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!TvMode.isTv(applicationContext)) {
            aborted = true
            finish()
            return
        }
        parentSession.unlock()
    }

    override fun onStart() {
        super.onStart()
        if (aborted || lockedAndFinishing) return
        if (expectingChild) parentSession.returnFromChild()
        if (!parentSession.unlocked || !parentSession.check()) {
            lockAndFinish()
            return
        }
        if (!screenReceiverRegistered) {
            try {
                val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    registerReceiver(screenOffReceiver, filter)
                }
                screenReceiverRegistered = true
            } catch (_: Exception) {
            }
        }
        guardHandler.removeCallbacks(guardTicker)
        guardHandler.post(guardTicker)
    }

    override fun onResume() {
        super.onResume()
        if (aborted) return
        AppRepository.setOtherOwnActivityVisible(true)
    }

    override fun onPause() {
        if (!aborted) AppRepository.setOtherOwnActivityVisible(false)
        super.onPause()
    }

    override fun onStop() {
        guardHandler.removeCallbacks(guardTicker)
        if (aborted) {
            super.onStop()
            return
        }
        if (!expectingChild && !closingWithResult && !isChangingConfigurations) {
            lockAndFinish()
        }
        super.onStop()
    }

    override fun onDestroy() {
        guardHandler.removeCallbacks(guardTicker)
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenOffReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (aborted) return super.dispatchKeyEvent(event)
        if (!lockedAndFinishing) {
            if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_MULTIPLE) {
                parentSession.onKey()
            }
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
                lockAndFinish()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    protected fun startParentChild(intent: Intent, requestCode: Int) {
        expectingChild = true
        parentSession.onKey()
        startActivityForResult(intent, requestCode)
    }

    protected fun leaveToOtherApp(intent: Intent) {
        expectingChild = false
        parentSession.lock()
        lockedAndFinishing = true
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (aborted) return
        expectingChild = false
        parentSession.onKey()
    }

    protected fun finishParentChild(resultCode: Int) {
        closingWithResult = true
        expectingChild = false
        setResult(resultCode)
        finish()
    }

    protected fun lockAndFinish() {
        if (lockedAndFinishing || aborted) return
        lockedAndFinishing = true
        parentSession.lock()
        guardHandler.removeCallbacks(guardTicker)
        try {
            setResult(RESULT_CANCELED)
        } catch (_: Exception) {
        }
        finish()
    }
}
