// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.PinHasher
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.PinLockoutStore
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.MessageTexts
import java.time.Instant
import java.util.Date

class LockOverlayController(
    private val service: Context,
    private val onOpenMessages: () -> Unit = {},
    private val onPreviewShown: (String) -> Unit = {},
    private val onPreviewAck: (String) -> Unit = {},
    private val onPreviewReply: (String) -> Unit = {}
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private var root: FrameLayout? = null
    private var attached = false
    private var mode = Mode.LOCKED
    private var input = ""
    private var error: String? = null
    private var lastPackage: String? = null
    private var lastLanguage: String? = null
    private var lockedViews: LockedViews? = null
    private var unreadMessages = 0
    private var previewMessage: ChildMessageDto? = null
    private var lastPreviewShownId: String? = null

    private enum class Mode { LOCKED, MESSAGE_PREVIEW, PIN, MENU, BONUS, BONUS_CUSTOM }

    private data class LockedViews(
        val title: TextView,
        val reason: TextView,
        val hint: TextView,
        val clock: TextView,
        val messageButton: Button
    )

    fun render(
        result: LockEngineResult?,
        foregroundPackage: String?,
        shouldShow: Boolean,
        forceReattach: Boolean = false,
        unreadMessages: Int = 0,
        previewMessage: ChildMessageDto? = null
    ) {
        if (!shouldShow || result == null || !result.isLocked) {
            hide()
            return
        }
        ensureRoot()
        val language = AppRepository.deviceState.value?.language ?: ""
        val languageChanged = language != lastLanguage
        lastLanguage = language
        val previousPreviewId = this.previewMessage?.id
        this.previewMessage = previewMessage
        this.unreadMessages = unreadMessages
        if (!attached) {
            mode = if (previewMessage != null) Mode.MESSAGE_PREVIEW else Mode.LOCKED
            input = ""
            error = null
            lockedViews = null
            attach()
            rebuild(result)
        } else {
            var rebuilt = false
            if (foregroundPackage != lastPackage || forceReattach) {
                reattach()
                if (languageChanged) {
                    lockedViews = null
                    rebuild(result)
                    rebuilt = true
                }
            } else if (languageChanged) {
                lockedViews = null
                rebuild(result)
                rebuilt = true
            }
            if (mode == Mode.LOCKED || mode == Mode.MESSAGE_PREVIEW) {
                val target = if (previewMessage != null) Mode.MESSAGE_PREVIEW else Mode.LOCKED
                val previewChanged = previousPreviewId != previewMessage?.id
                if (mode != target || (target == Mode.MESSAGE_PREVIEW && previewChanged) || (!rebuilt && languageChanged)) {
                    mode = target
                    lockedViews = null
                    rebuild(result)
                }
            }
        }
        lastPackage = foregroundPackage
        if (mode == Mode.LOCKED) {
            updateLocked(result)
        }
    }

    fun hide() {
        if (attached) {
            try {
                root?.let { windowManager.removeView(it) }
            } catch (_: Exception) {
            }
        }
        attached = false
        mode = Mode.LOCKED
        input = ""
        error = null
        lastPackage = null
        lastLanguage = null
        lockedViews = null
        previewMessage = null
        lastPreviewShownId = null
    }

    private fun ensureRoot() {
        if (root != null) return
        root = FrameLayout(service).apply {
            setBackgroundColor(BG)
            isClickable = true
        }
    }

    private fun layoutParams(): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return params
    }

    private fun attach() {
        val view = root ?: return
        try {
            windowManager.addView(view, layoutParams())
            attached = true
        } catch (ex: Exception) {
            attached = false
            Log.w(TAG, "Could not add lock overlay", ex)
        }
    }

    private fun reattach() {
        val view = root ?: return
        try {
            if (attached) windowManager.removeView(view)
        } catch (_: Exception) {
        }
        try {
            windowManager.addView(view, layoutParams())
            attached = true
        } catch (ex: Exception) {
            attached = false
            Log.w(TAG, "Could not reassert lock overlay", ex)
        }
    }

    private fun localized(): Context =
        AppLanguage.localizedContext(service, AppRepository.deviceState.value?.language)

    private fun rebuild(result: LockEngineResult) {
        if (!attached) return
        if (mode == Mode.LOCKED && previewMessage != null) mode = Mode.MESSAGE_PREVIEW
        when (mode) {
            Mode.LOCKED -> buildLocked(result)
            Mode.MESSAGE_PREVIEW -> buildPreview(result)
            Mode.PIN -> buildPin(result)
            Mode.MENU -> buildMenu(result)
            Mode.BONUS -> buildBonus(result)
            Mode.BONUS_CUSTOM -> buildBonusCustom(result)
        }
    }

    private fun newColumn(): LinearLayout {
        val ctx = localized()
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(26), dp(34), dp(26), dp(34))
        }
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(BG)
        }
        scroll.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        val container = root ?: return column
        container.removeAllViews()
        container.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        return column
    }

    private fun buildLocked(result: LockEngineResult) {
        val ctx = localized()
        val column = newColumn()
        val title = textView(ctx.getString(R.string.status_locked), 54f, TEXT, true)
        val reason = textView("", 24f, MINT, true)
        val hint = textView("", 19f, PALE, false)
        val clock = textView("", 22f, GOLD, true)
        column.addView(clock, marginParams(bottom = 18))
        column.addView(title)
        column.addView(reason, marginParams(top = 14))
        column.addView(hint, marginParams(top = 12))
        column.addView(space(34))
        val messageButton = actionButton(messagesButtonLabel(ctx, unreadMessages), primary = true) {
            onOpenMessages()
        }
        column.addView(messageButton, widthParams())
        column.addView(space(12))
        val overrideButton = actionButton(ctx.getString(R.string.lock_override_button), primary = false) {
            mode = Mode.PIN
            input = ""
            error = null
            rebuild(result)
        }
        column.addView(overrideButton, widthParams())
        column.addView(space(12))
        val callButton = actionButton(ctx.getString(R.string.lock_call_button), primary = false) {
            openDialer()
        }
        column.addView(callButton, widthParams())
        lockedViews = LockedViews(title, reason, hint, clock, messageButton)
        updateLocked(result)
    }

    private fun messagesButtonLabel(ctx: Context, unread: Int): String =
        if (unread > 0) ctx.getString(R.string.kid_tray_messages_unread, unread.toString())
        else ctx.getString(R.string.kid_message_parents)

    private fun updateLocked(result: LockEngineResult) {
        val ctx = localized()
        val views = lockedViews ?: run {
            buildLocked(result)
            return
        }
        views.title.text = ctx.getString(R.string.status_locked)
        views.reason.text = reasonText(ctx, result)
        views.hint.text = hintText(ctx, result)
        views.clock.text = formatTime(ctx, Instant.now())
        views.messageButton.text = messagesButtonLabel(ctx, unreadMessages)
    }

    private fun buildPreview(result: LockEngineResult) {
        val ctx = localized()
        val message = previewMessage ?: run {
            mode = Mode.LOCKED
            buildLocked(result)
            return
        }
        val messageId = message.id
        if (!messageId.isNullOrBlank() && messageId != lastPreviewShownId) {
            lastPreviewShownId = messageId
            onPreviewShown(messageId)
        }
        val column = newColumn()
        column.addView(textView(ctx.getString(R.string.msg_popup_title).uppercase(), 16f, MINT, true))
        column.addView(textView(MessageTexts.sender(ctx, message), 28f, TEXT, true), marginParams(top = 8))
        val time = DateFormat.getTimeFormat(ctx).format(Date.from(Instant.now()))
        column.addView(textView(time, 14f, GOLD, true), marginParams(top = 4, bottom = 14))
        val body = textView(MessageTexts.body(ctx, message), 20f, PALE, false).apply {
            gravity = Gravity.START
            maxLines = 8
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(SURFACE_VARIANT)
                setStroke(dp(1).coerceAtLeast(1), OUTLINE)
            }
        }
        column.addView(body, widthParams())
        column.addView(space(22))
        column.addView(actionButton(ctx.getString(R.string.msg_got_it), primary = true) {
            if (!messageId.isNullOrBlank()) onPreviewAck(messageId)
        }, widthParams())
        column.addView(space(12))
        column.addView(actionButton(ctx.getString(R.string.msg_reply), primary = false) {
            if (!messageId.isNullOrBlank()) onPreviewReply(messageId)
        }, widthParams())
    }

    private fun reasonText(ctx: Context, result: LockEngineResult): String {
        val state = AppRepository.deviceState.value
        val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
            ?: ctx.getString(R.string.lock_a_parent)
        val schedule = result.scheduleName?.takeIf { it.isNotBlank() }
            ?: ctx.getString(R.string.lock_a_schedule)
        return when (result.reason) {
            LockEngineReason.SCHEDULE -> ctx.getString(R.string.lock_reason_schedule, schedule)
            LockEngineReason.DAILY_LIMIT -> ctx.getString(R.string.lock_reason_daily_limit)
            LockEngineReason.LOCK_NOW -> ctx.getString(R.string.lock_reason_manual, parent)
            LockEngineReason.NONE -> ctx.getString(R.string.lock_reason_locked)
        }
    }

    private fun hintText(ctx: Context, result: LockEngineResult): String {
        if (result.reason == LockEngineReason.DAILY_LIMIT) {
            return ctx.getString(R.string.lock_resets_midnight)
        }
        val ends = result.endsUtc
        return if (ends != null) {
            ctx.getString(R.string.lock_unlocks, formatTime(ctx, ends))
        } else {
            ctx.getString(R.string.lock_ask_parent)
        }
    }

    private fun buildPin(result: LockEngineResult) {
        val ctx = localized()
        val column = newColumn()
        column.addView(textView(ctx.getString(R.string.lock_override_button), 34f, TEXT, true))
        column.addView(textView(ctx.getString(R.string.lock_pin_prompt), 18f, PALE, false), marginParams(top = 12, bottom = 18))
        val display = textView(pinDisplay(), 30f, GOLD, true)
        column.addView(display, marginParams(bottom = 10))
        val errorView = textView(error.orEmpty(), 16f, RED, true)
        errorView.visibility = if (error.isNullOrBlank()) View.GONE else View.VISIBLE
        column.addView(errorView, marginParams(bottom = 10))
        addKeypad(column, display, errorView) {
            verifyPin(result)
        }
        column.addView(space(14))
        column.addView(actionButton(ctx.getString(R.string.cancel), primary = false) {
            mode = Mode.LOCKED
            input = ""
            error = null
            rebuild(result)
        }, widthParams())
    }

    private fun pinDisplay(): String = if (input.isEmpty()) " " else "\u2022".repeat(input.length)

    private fun verifyPin(result: LockEngineResult) {
        val ctx = localized()
        val lockout = PinLockoutStore(service)
        val check = lockout.check()
        if (check.lockedOut) {
            error = ctx.getString(R.string.pin_too_many, check.remainingSeconds)
            rebuild(result)
            return
        }
        val pinHash = AppRepository.deviceState.value?.overridePinHash
        if (pinHash.isNullOrBlank()) {
            error = ctx.getString(R.string.pin_no_pin)
            rebuild(result)
            return
        }
        if (PinHasher.verify(pinHash, input)) {
            lockout.reset()
            input = ""
            error = null
            mode = Mode.MENU
            rebuild(result)
        } else {
            val failure = lockout.registerFailure()
            error = when {
                failure.lockedOut -> ctx.getString(R.string.pin_too_many, failure.remainingSeconds)
                failure.attemptsRemaining > 0 -> ctx.getString(R.string.pin_incorrect) + " " +
                    ctx.getString(R.string.pin_attempts_left, failure.attemptsRemaining)
                else -> ctx.getString(R.string.pin_incorrect)
            }
            input = ""
            rebuild(result)
        }
    }

    private fun buildMenu(result: LockEngineResult) {
        val ctx = localized()
        val column = newColumn()
        column.addView(textView(ctx.getString(R.string.lock_override_button), 34f, TEXT, true))
        column.addView(textView(ctx.getString(R.string.lock_override_subtitle), 18f, PALE, false), marginParams(top = 10, bottom = 22))
        column.addView(actionButton(ctx.getString(R.string.lock_override_unlock_next), primary = true) {
            applyOverride("unlock-until-next", null)
        }, widthParams())
        column.addView(space(12))
        column.addView(actionButton(ctx.getString(R.string.lock_override_bonus), primary = false) {
            mode = Mode.BONUS
            input = ""
            error = null
            rebuild(result)
        }, widthParams())
        column.addView(space(12))
        column.addView(actionButton(ctx.getString(R.string.cancel), primary = false) {
            mode = Mode.LOCKED
            rebuild(result)
        }, widthParams())
    }

    private fun buildBonus(result: LockEngineResult) {
        val ctx = localized()
        val column = newColumn()
        column.addView(textView(ctx.getString(R.string.lock_bonus_title), 32f, TEXT, true))
        column.addView(space(20))
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (minutes in listOf(15, 30, 60)) {
            val button = actionButton(ctx.getString(R.string.lock_bonus_minutes, minutes), primary = true) {
                applyOverride("bonus", minutes)
            }
            val lp = LinearLayout.LayoutParams(0, WRAP, 1f)
            lp.setMargins(dp(4), 0, dp(4), 0)
            row.addView(button, lp)
        }
        column.addView(row, widthParams())
        column.addView(space(14))
        column.addView(actionButton(ctx.getString(R.string.lock_bonus_custom), primary = false) {
            mode = Mode.BONUS_CUSTOM
            input = ""
            error = null
            rebuild(result)
        }, widthParams())
        column.addView(space(12))
        column.addView(actionButton(ctx.getString(R.string.cancel), primary = false) {
            mode = Mode.MENU
            rebuild(result)
        }, widthParams())
    }

    private fun buildBonusCustom(result: LockEngineResult) {
        val ctx = localized()
        val column = newColumn()
        column.addView(textView(ctx.getString(R.string.lock_bonus_custom), 32f, TEXT, true))
        column.addView(textView(ctx.getString(R.string.lock_bonus_custom_prompt), 17f, PALE, false), marginParams(top = 10, bottom = 16))
        val display = textView(if (input.isEmpty()) " " else input, 32f, GOLD, true)
        column.addView(display, marginParams(bottom = 10))
        val errorView = textView(error.orEmpty(), 16f, RED, true)
        errorView.visibility = if (error.isNullOrBlank()) View.GONE else View.VISIBLE
        column.addView(errorView, marginParams(bottom = 10))
        addKeypad(column, display, errorView) {
            val minutes = input.toIntOrNull()
            if (minutes == null || minutes !in 1..1440) {
                error = localized().getString(R.string.lock_bonus_invalid)
                rebuild(result)
            } else {
                applyOverride("bonus", minutes)
            }
        }
        column.addView(space(14))
        column.addView(actionButton(ctx.getString(R.string.cancel), primary = false) {
            mode = Mode.BONUS
            input = ""
            error = null
            rebuild(result)
        }, widthParams())
    }

    private fun addKeypad(
        column: LinearLayout,
        display: TextView,
        errorView: TextView,
        onConfirm: () -> Unit
    ) {
        val ctx = localized()
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf(ctx.getString(R.string.pin_delete), "0", ctx.getString(R.string.pin_verify_short))
        )
        for (keys in rows) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (key in keys) {
                val isDelete = key == ctx.getString(R.string.pin_delete)
                val isConfirm = key == ctx.getString(R.string.pin_verify_short)
                val label = if (isDelete) "\u232B" else key
                val button = actionButton(label, primary = isConfirm) {
                    when {
                        isDelete -> {
                            if (input.isNotEmpty()) input = input.dropLast(1)
                            error = null
                            display.text = currentDisplayText(errorView, display)
                            errorView.visibility = View.GONE
                        }
                        isConfirm -> onConfirm()
                        else -> {
                            if (input.length < 12) input += key
                            error = null
                            display.text = currentDisplayText(errorView, display)
                            errorView.visibility = View.GONE
                        }
                    }
                }
                val lp = LinearLayout.LayoutParams(0, WRAP, 1f)
                lp.setMargins(dp(4), dp(4), dp(4), dp(4))
                row.addView(button, lp)
            }
            column.addView(row, widthParams())
        }
    }

    private fun currentDisplayText(errorView: TextView, display: TextView): String {
        return if (mode == Mode.BONUS_CUSTOM) {
            if (input.isEmpty()) " " else input
        } else {
            pinDisplay()
        }
    }

    private fun applyOverride(option: String, minutes: Int?) {
        val result = AppRepository.applyLockOverride(option, minutes)
        if (result == null || result.isLocked) {
            error = localized().getString(R.string.lock_override_failed)
            mode = Mode.LOCKED
            rebuild(result ?: lastResultOrNull() ?: return)
        } else {
            hide()
        }
    }

    private fun lastResultOrNull(): LockEngineResult? = AppRepository.lockResult.value

    private fun textView(text: String, sizeSp: Float, color: Int, bold: Boolean): TextView {
        return TextView(localized()).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            gravity = Gravity.CENTER
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    private fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): Button {
        val ctx = localized()
        return Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (primary) 19f else 17f)
            setTextColor(if (primary) BG else TEXT)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(if (primary) PRIMARY else SURFACE_VARIANT)
                if (!primary) setStroke(dp(1).coerceAtLeast(1), OUTLINE)
            }
            minHeight = dp(54)
            minimumHeight = dp(54)
            setPadding(dp(22), dp(10), dp(22), dp(10))
            stateListAnimator = null
            setOnClickListener { onClick() }
        }
    }

    private fun space(dpValue: Int): View = View(service).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(dpValue))
    }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(0, dp(top), 0, dp(bottom))
        }
    }

    private fun widthParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(2), 0, dp(2)) }

    private fun openDialer() {
        try {
            val intent = Intent(Intent.ACTION_DIAL).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            service.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun formatTime(ctx: Context, instant: Instant): String =
        DateFormat.getTimeFormat(ctx).format(Date.from(instant))

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    companion object {
        private const val TAG = "OpControlOverlay"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val BG = 0xFF0B1026.toInt()
        private const val SURFACE_VARIANT = 0xFF1E2952.toInt()
        private const val OUTLINE = 0xFF334170.toInt()
        private const val PRIMARY = 0xFF8FB4FF.toInt()
        private const val TEXT = 0xFFEDF2FF.toInt()
        private const val PALE = 0xFFC8EADF.toInt()
        private const val MINT = 0xFF7EE8C4.toInt()
        private const val GOLD = 0xFFFFD27D.toInt()
        private const val RED = 0xFFFF8A8A.toInt()
    }
}
