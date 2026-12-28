// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import net.opcontrol.parental.R
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.storage.AppRepository

class TvPinActivity : Activity() {
    private var pinView: TvPinView? = null
    private var uiReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        if (!TvMode.isTv(applicationContext)) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setBackgroundDrawableResource(R.color.ic_launcher_background)
        val view = TvPinView(
            this,
            hashProvider = { AppRepository.deviceState.value?.overridePinHash },
            listener = object : TvPinView.Listener {
                override fun onVerified() {
                    setResult(RESULT_OK)
                    finish()
                }

                override fun onCancelled() {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            }
        )
        pinView = view
        setContentView(view)
        uiReady = true
        view.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (!uiReady) return
        AppRepository.setOtherOwnActivityVisible(true)
        pinView?.requestFocus()
    }

    override fun onPause() {
        if (uiReady) {
            pinView?.abandonEntry()
            AppRepository.setOtherOwnActivityVisible(false)
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (uiReady) pinView?.abandonEntry()
        super.onDestroy()
    }
}
