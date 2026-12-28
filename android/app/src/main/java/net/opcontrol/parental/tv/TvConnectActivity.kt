// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.opcontrol.parental.R
import net.opcontrol.parental.core.DeepLinkParser
import net.opcontrol.parental.core.ServerUrl
import net.opcontrol.parental.core.TvConnectGate
import net.opcontrol.parental.core.TvConnectPolicy
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.EnrollError
import net.opcontrol.parental.storage.EnrollResult

/** How to connect the TV to the family with the remote, or with an enroll link over adb. */
class TvConnectActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private var serverField: EditText? = null
    private var codeField: EditText? = null
    private var statusView: TextView? = null
    private var connectButton: Button? = null
    private var startButton: Button? = null
    private var busy = false
    private var uiReady = false
    private var pendingServer: String? = null
    private var pendingCode: String? = null
    private var pinAsked = false

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TvDesignContext.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        if (!TvMode.isTv(applicationContext)) {
            finish()
            return
        }
        val link = DeepLinkParser.parse(intent?.dataString)
        if (link != null) {
            AppRepository.handleDeepLink(intent?.dataString)
        }
        pendingServer = intent?.getStringExtra(EXTRA_SERVER) ?: link?.serverUrl ?: AppRepository.pendingEnrollLink.value?.serverUrl
        pendingCode = intent?.getStringExtra(EXTRA_CODE) ?: link?.code ?: AppRepository.pendingEnrollLink.value?.code
        when (connectGate()) {
            TvConnectGate.PROCEED -> showConnectForm()
            TvConnectGate.ASK_PIN -> askParentPin()
            TvConnectGate.REFUSE_NO_PIN -> showNoPinRefusal()
        }
    }

    private fun connectGate(): TvConnectGate {
        val hasPin = !AppRepository.deviceState.value?.overridePinHash.isNullOrBlank()
        return TvConnectPolicy.gate(AppRepository.isEnrolled(), hasPin)
    }

    private fun showConnectForm() {
        uiReady = true
        buildUi(pendingServer, pendingCode)
    }

    private fun askParentPin() {
        if (pinAsked) return
        pinAsked = true
        setContentView(android.view.View(this).apply { setBackgroundColor(Color.parseColor("#140D36")) })
        try {
            startActivityForResult(Intent(this, TvPinActivity::class.java), REQUEST_CONNECT_PIN)
        } catch (_: Exception) {
            finish()
        }
    }

    private fun showNoPinRefusal() {
        uiReady = true
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#140D36"))
            setPadding(dp(88), dp(120), dp(88), dp(80))
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.tv_pin_no_pin)
            setTextColor(Color.parseColor("#FFB3A7"))
            textSize = 26f
            typeface = TvArt.displayFont(this@TvConnectActivity, 600)
            TvUi.applyWeight(this, 600)
            gravity = Gravity.CENTER
        })
        val back = TvUi.button(this, getString(R.string.tv_back)) { finish() }
        root.addView(back, LinearLayout.LayoutParams(dp(180), dp(52)).apply {
            topMargin = dp(28)
        })
        setContentView(root)
        back.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONNECT_PIN) return
        pinAsked = false
        if (resultCode != RESULT_OK) {
            finish()
            return
        }
        when (connectGate()) {
            TvConnectGate.PROCEED, TvConnectGate.ASK_PIN -> {
                // Already verified once on this screen; show the form without asking again.
                showConnectForm()
            }
            TvConnectGate.REFUSE_NO_PIN -> showNoPinRefusal()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!uiReady) return
        AppRepository.setOtherOwnActivityVisible(true)
    }

    override fun onPause() {
        if (uiReady) AppRepository.setOtherOwnActivityVisible(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!TvMode.isTv(applicationContext)) return
        val link = DeepLinkParser.parse(intent.dataString) ?: return
        AppRepository.handleDeepLink(intent.dataString)
        pendingServer = link.serverUrl
        pendingCode = link.code
        pinAsked = false
        when (connectGate()) {
            TvConnectGate.PROCEED -> {
                serverField?.setText(link.serverUrl)
                codeField?.setText(link.code)
                focusConnectWithoutKeyboard()
            }
            TvConnectGate.ASK_PIN -> askParentPin()
            TvConnectGate.REFUSE_NO_PIN -> showNoPinRefusal()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun focusConnectWithoutKeyboard() {
        val button = connectButton ?: return
        button.post {
            button.requestFocus()
            try {
                val imm = getSystemService(InputMethodManager::class.java)
                imm?.hideSoftInputFromWindow(button.windowToken ?: window.decorView.windowToken, 0)
            } catch (_: Exception) {
            }
        }
        try {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        } catch (_: Exception) {
        }
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow((connectButton?.windowToken ?: window.decorView.windowToken), 0)
        } catch (_: Exception) {
        }
    }

    private fun fieldHasFocus(): Boolean =
        uiReady && (serverField?.hasFocus() == true || codeField?.hasFocus() == true)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (fieldHasFocus()) {
            connectButton?.requestFocus()
            hideKeyboard()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun buildUi(prefillServer: String?, prefillCode: String?) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF140D36.toInt())
            setPadding(dp(88), dp(56), dp(88), dp(40))
            clipChildren = false
            clipToPadding = false
        }
        val title = TextView(this).apply {
            text = getString(R.string.tv_connect_title)
            setTextColor(Color.parseColor("#FFF6C8"))
            textSize = 42f
            typeface = TvArt.displayFont(this@TvConnectActivity, 600)
            TvUi.applyWeight(this, 600)
        }
        root.addView(title)
        val subtitle = TextView(this).apply {
            text = getString(R.string.tv_connect_subtitle)
            setTextColor(Color.parseColor("#D8D1FB"))
            textSize = 20f
            typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
            TvUi.applyWeight(this, 700)
            setPadding(0, dp(10), 0, dp(24))
        }
        root.addView(subtitle)
        val experimental = TextView(this).apply {
            text = getString(R.string.tv_connect_experimental)
            setTextColor(Color.parseColor("#FFD84D"))
            textSize = 16f
            typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
            TvUi.applyWeight(this, 700)
            setPadding(0, 0, 0, dp(18))
        }
        root.addView(experimental)

        val serverLabel = fieldLabel(getString(R.string.server_label))
        root.addView(serverLabel)
        serverField = EditText(this).apply {
            hint = "https://parental.example.com"
            setText(prefillServer.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#A79BE6"))
            textSize = 22f
            typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
            TvUi.applyWeight(this, 700)
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#241A56"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        attachFieldFocus(serverField!!)
        root.addView(serverField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val codeLabel = fieldLabel(getString(R.string.tv_connect_code))
        codeLabel.setPadding(0, dp(18), 0, dp(4))
        root.addView(codeLabel)
        codeField = EditText(this).apply {
            setText(prefillCode.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#A79BE6"))
            textSize = 22f
            typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
            TvUi.applyWeight(this, 700)
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#241A56"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        attachFieldFocus(codeField!!)
        root.addView(codeField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(28), dp(8), dp(12))
            clipChildren = false
            clipToPadding = false
        }
        connectButton = tvButton(getString(R.string.tv_connect_button), primary = true).apply {
            setOnClickListener { submit() }
        }
        buttons.addView(connectButton)
        startButton = tvButton(getString(R.string.tv_connect_start), primary = false).apply {
            visibility = View.GONE
            setOnClickListener {
                startActivity(Intent(this@TvConnectActivity, TvHomeActivity::class.java))
                finish()
            }
        }
        val startParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(20)
        }
        buttons.addView(startButton, startParams)
        root.addView(buttons)

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#F6DC7E"))
            textSize = 20f
            typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
            TvUi.applyWeight(this, 700)
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(statusView)

        val scroll = ScrollView(this).apply {
            addView(root)
            setBackgroundColor(0xFF140D36.toInt())
            clipChildren = false
            clipToPadding = false
        }
        setContentView(scroll)
        codeField?.let { field -> TvKeyboard.finishWithDone(this, field) { connectButton } }
        TvKeyboard.closeWhenFocusLeaves(this, scroll)
        if (AppRepository.isEnrolled() && prefillServer == null) {
            statusView?.text = getString(R.string.tv_connect_already_title)
            startButton?.visibility = View.VISIBLE
        }
        if (!prefillServer.isNullOrBlank() && !prefillCode.isNullOrBlank()) {
            focusConnectWithoutKeyboard()
        } else {
            serverField?.requestFocus()
        }
    }

    private fun attachFieldFocus(field: EditText) {
        TvFocus.attach(
            view = field,
            radiusDp = 14,
            normalFill = Color.parseColor("#241A56"),
            normalStroke = Color.parseColor("#3A2F7A"),
            focusedFill = Color.parseColor("#241A56"),
            focusedStroke = Color.parseColor("#FFD84D"),
            strokeDp = 2,
            focusedStrokeDp = 3,
            scale = 1.0f
        )
        field.setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    private fun fieldLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor("#D8D1FB"))
        textSize = 18f
        typeface = TvArt.bodyFont(this@TvConnectActivity, 700)
        TvUi.applyWeight(this, 700)
        setPadding(0, dp(6), 0, dp(4))
    }

    private fun tvButton(label: String, primary: Boolean): Button {
        val normalText = if (primary) Color.parseColor("#FFF6C8") else Color.parseColor("#F4F1FF")
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 20f
            typeface = TvArt.displayFont(this@TvConnectActivity, 600)
            TvUi.applyWeight(this, 600)
            setTextColor(normalText)
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(28), dp(12), dp(28), dp(12))
        }
        TvFocus.attach(
            view = button,
            radiusDp = 16,
            normalFill = if (primary) Color.parseColor("#3A2F7A") else Color.parseColor("#2A2160"),
            normalStroke = if (primary) Color.parseColor("#F6DC7E") else Color.parseColor("#5A4BB0"),
            focusedFill = Color.parseColor("#FFD84D"),
            focusedStroke = Color.parseColor("#FFF6C8"),
            strokeDp = 2,
            focusedStrokeDp = 3,
            scale = 1.04f,
            applyText = { focused ->
                button.setTextColor(if (focused) Color.parseColor("#1B1442") else normalText)
            }
        )
        button.setPadding(dp(28), dp(12), dp(28), dp(12))
        return button
    }

    private fun submit() {
        if (busy) return
        val server = serverField?.text?.toString()?.trim().orEmpty()
        val code = codeField?.text?.toString()?.trim().orEmpty()
        if (server.isEmpty() || code.isEmpty() || ServerUrl.normalize(server) == null) {
            statusView?.setTextColor(Color.parseColor("#FFB3A7"))
            statusView?.text = if (server.isEmpty() || code.isEmpty()) {
                getString(R.string.enroll_error_fields)
            } else {
                getString(R.string.enroll_error_bad_server)
            }
            return
        }
        busy = true
        connectButton?.isEnabled = false
        connectButton?.text = getString(R.string.tv_connect_connecting)
        statusView?.text = ""
        val deviceName = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .joinToString(" ")
            .trim()
            .ifEmpty { "Android TV" }
            .let { if (it.lowercase().startsWith("android tv")) it else "Android TV ($it)" }
        val job: Job = scope.launch {
            val result = AppRepository.enroll(server, code, deviceName)
            busy = false
            connectButton?.isEnabled = true
            connectButton?.text = getString(R.string.tv_connect_button)
            when (result) {
                is EnrollResult.Success -> {
                    AppRepository.clearPendingLink()
                    AppRepository.setOtherOwnActivityVisible(true)
                    try {
                        // A running connection still belongs to the family before this one.
                        ConnectionService.stop(applicationContext)
                        ConnectionService.start(applicationContext)
                    } catch (_: Exception) {
                    }
                    TvMainScreen.refreshForTv(applicationContext)
                    statusView?.setTextColor(Color.parseColor("#7EE8C4"))
                    statusView?.text = getString(R.string.tv_connect_done)
                    startButton?.visibility = View.VISIBLE
                    startButton?.requestFocus()
                }
                is EnrollResult.Error -> {
                    statusView?.setTextColor(Color.parseColor("#FFB3A7"))
                    statusView?.text = messageFor(result.error)
                    serverField?.requestFocus()
                }
            }
        }
        job.invokeOnCompletion { if (busy) busy = false }
    }

    private fun messageFor(error: EnrollError): String = when (error) {
        EnrollError.MissingFields -> getString(R.string.enroll_error_fields)
        EnrollError.BadServer -> getString(R.string.enroll_error_bad_server)
        EnrollError.InvalidCode -> getString(R.string.enroll_error_invalid)
        EnrollError.Unreachable -> getString(R.string.enroll_error_unreachable)
        EnrollError.LocalNetworkDenied -> getString(R.string.enroll_error_local_network)
        EnrollError.Generic -> getString(R.string.enroll_error_generic)
    }

    companion object {
        const val EXTRA_SERVER = "server"
        const val EXTRA_CODE = "code"
        private const val REQUEST_CONNECT_PIN = 501
    }
}
