// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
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
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.DurationText
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockScene
import net.opcontrol.parental.core.LockSceneResolver
import net.opcontrol.parental.core.PinHasher
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.PinLockoutStore
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.MessageTexts
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

class LockOverlayController(
    private val service: Context,
    private val onOpenMessages: (String?) -> Unit = {},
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
    private var lastConfigKey: String? = null
    private var lockedViews: LockedViews? = null
    private var sceneView: LockSceneView? = null
    private var previewMessage: ChildMessageDto? = null
    private var lastPreviewShownId: String? = null
    private var unreadMessages = 0
    private var applyInsetsAction: (() -> Unit)? = null
    private var insets = Insets(0, 0, 0, 0)
    private var currentResult: LockEngineResult? = null

    private enum class Mode { LOCKED, MESSAGE_PREVIEW, PIN, MENU, BONUS, BONUS_CUSTOM }

    private data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private data class LockedViews(
        val clock: TextView,
        val date: TextView,
        val title: TextView,
        val line1: TextView,
        val line2: TextView,
        val panel: LinearLayout,
        val callButton: Button,
        val secondButton: Button,
        val secondBadge: TextView,
        val overrideButton: Button,
        val scene: LockScene
    )

    private enum class ButtonStyle { PRIMARY, YELLOW, OUTLINE, LIGHT_OUTLINE, LIGHT_FILL }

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
        currentResult = result
        val language = AppRepository.deviceState.value?.language ?: ""
        val languageChanged = language != lastLanguage
        lastLanguage = language
        val configKey = configKey()
        val configChanged = configKey != lastConfigKey
        lastConfigKey = configKey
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
            if (configChanged) {
                lockedViews = null
                sceneView = null
                rebuild(result)
                rebuilt = true
            }
            if (foregroundPackage != lastPackage || forceReattach) {
                reattach()
                if (languageChanged) {
                    lockedViews = null
                    sceneView = null
                    rebuild(result)
                    rebuilt = true
                }
            } else if (languageChanged) {
                lockedViews = null
                sceneView = null
                rebuild(result)
                rebuilt = true
            }
            if (mode == Mode.LOCKED || mode == Mode.MESSAGE_PREVIEW) {
                val target = if (previewMessage != null) Mode.MESSAGE_PREVIEW else Mode.LOCKED
                val previewChanged = previousPreviewId != previewMessage?.id
                if (mode != target || (target == Mode.MESSAGE_PREVIEW && previewChanged) || (!rebuilt && languageChanged)) {
                    mode = target
                    lockedViews = null
                    sceneView = null
                    rebuild(result)
                }
            }
        }
        lastPackage = foregroundPackage
        when (mode) {
            Mode.LOCKED -> updateLocked(result)
            Mode.MESSAGE_PREVIEW -> Unit
            else -> Unit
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
        sceneView = null
        previewMessage = null
        lastPreviewShownId = null
        applyInsetsAction = null
    }

    private fun relayoutAfterTurn() {
        val result = currentResult ?: return
        if (!attached) return
        val key = configKey()
        if (key == lastConfigKey) return
        lastConfigKey = key
        lockedViews = null
        sceneView = null
        rebuild(result)
    }

    private fun configKey(): String {
        val cfg = service.resources.configuration
        val locale = if (cfg.locales.size() > 0) cfg.locales.get(0).toString() else ""
        return "${cfg.orientation}|${cfg.screenWidthDp}|${cfg.screenHeightDp}|${cfg.fontScale}|$locale"
    }

    private fun ensureRoot() {
        if (root != null) return
        root = object : FrameLayout(service) {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) {
                super.onConfigurationChanged(newConfig)
                // The screen turned under the lock: lay it out again now, not at the next check.
                post { relayoutAfterTurn() }
            }
        }.apply {
            setBackgroundColor(BG)
            isClickable = true
            setOnApplyWindowInsetsListener { _, windowInsets ->
                val next = readInsets(windowInsets)
                if (next != insets) {
                    insets = next
                    applyInsetsAction?.invoke()
                }
                windowInsets
            }
        }
    }

    private fun readInsets(windowInsets: WindowInsets): Insets {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val i = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                Insets(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                Insets(
                    windowInsets.systemWindowInsetLeft,
                    windowInsets.systemWindowInsetTop,
                    windowInsets.systemWindowInsetRight,
                    windowInsets.systemWindowInsetBottom
                )
            }
        } catch (_: Exception) {
            Insets(0, 0, 0, 0)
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
        UprightOverlay.apply(service, params)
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
            view.requestApplyInsets()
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
            view.requestApplyInsets()
        } catch (ex: Exception) {
            attached = false
            Log.w(TAG, "Could not reassert lock overlay", ex)
        }
    }

    private fun localized(): Context =
        AppLanguage.localizedContext(service, AppRepository.deviceState.value?.language)

    private fun rebuild(result: LockEngineResult) {
        if (!attached) return
        currentResult = result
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

    private fun currentScene(result: LockEngineResult): LockScene =
        LockSceneResolver.resolve(result, AppRepository.deviceState.value)

    private fun prepareScene(result: LockEngineResult): LockSceneView {
        val ctx = localized()
        val container = root ?: FrameLayout(ctx)
        container.removeAllViews()
        applyInsetsAction = null
        val scene = LockSceneView(ctx).apply {
            scene = currentScene(result)
            focusTime = LocalTime.now()
        }
        container.addView(scene, FrameLayout.LayoutParams(MATCH, MATCH))
        sceneView = scene
        // Dark gradient behind content so text and buttons always keep contrast over the art.
        val scrim = View(ctx).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, 0x7A0D2326, 0xE60D2326.toInt(), 0xFF0D2326.toInt())
            )
        }
        container.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        scene.resumeAnimation()
        return scene
    }

    private fun buildLocked(result: LockEngineResult) {
        val ctx = localized()
        val scene = prepareScene(result)
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }
        scroll.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))

        val clockBlock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val clock = styledText(ctx, formatTime(ctx, Instant.now()), 62f, TEXT, displayFont(ctx), true, Gravity.CENTER)
        clock.setAutoSizeTextTypeUniformWithConfiguration(
            sp(34f), sp(62f), 2, TypedValue.COMPLEX_UNIT_PX
        )
        clock.maxLines = 1
        val date = styledText(ctx, formatDate(ctx, Instant.now()), 14f, PALE, bodyFont(ctx), true, Gravity.CENTER)
        clockBlock.addView(clock)
        clockBlock.addView(date, marginParams(top = 2))
        column.addView(clockBlock)

        column.addView(View(ctx), LinearLayout.LayoutParams(1, 1, 1f))

        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(PANEL)
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val title = styledText(ctx, "", 28f, MINT, displayFont(ctx), true, Gravity.CENTER).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val line1 = styledText(ctx, "", 15f, TEXT, bodyFont(ctx), true, Gravity.CENTER).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val line2 = styledText(ctx, "", 15f, TEXT, bodyFont(ctx), true, Gravity.CENTER).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        panel.addView(title)
        panel.addView(line1, marginParams(top = 4))
        panel.addView(line2, marginParams(top = 2))
        column.addView(panel, makeParams(MATCH, WRAP, top = 0, bottom = 10))

        val callButton = pillButton(
            ctx.getString(R.string.lock_call_short),
            ButtonStyle.PRIMARY,
            R.drawable.ic_lock_call
        ) { openDialer() }
        val secondButton = pillButton(
            ctx.getString(R.string.lock_message_parents),
            ButtonStyle.OUTLINE,
            null
        ) { onOpenMessages(null) }
        val secondBadge = badgeView(ctx, 0)
        val secondHolder = FrameLayout(ctx).apply {
            addView(secondButton, FrameLayout.LayoutParams(MATCH, WRAP))
            addView(
                secondBadge,
                FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(-4)
                    marginEnd = dp(2)
                }
            )
        }
        val buttonRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftLp = LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) }
        val rightLp = LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(5) }
        buttonRow.addView(callButton, leftLp)
        buttonRow.addView(secondHolder, rightLp)
        column.addView(buttonRow, makeParams(MATCH, WRAP, bottom = 4))

        val overrideButton = textButton(ctx.getString(R.string.lock_override_button)) {
            mode = Mode.PIN
            input = ""
            error = null
            rebuild(currentResult ?: result)
        }
        column.addView(overrideButton, makeParams(MATCH, WRAP, top = 2, bottom = 2))

        root?.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        val baselineInsets = { applyContentInsets(scroll, column) }
        applyInsetsAction = baselineInsets
        applyContentInsets(scroll, column)
        root?.requestApplyInsets()

        lockedViews = LockedViews(
            clock = clock,
            date = date,
            title = title,
            line1 = line1,
            line2 = line2,
            panel = panel,
            callButton = callButton,
            secondButton = secondButton,
            secondBadge = secondBadge,
            overrideButton = overrideButton,
            scene = scene.scene
        )
        updateLocked(result)
    }

    private fun applyContentInsets(scroll: ScrollView, column: LinearLayout) {
        scroll.setPadding(insets.left, insets.top, insets.right, insets.bottom)
        val side = if (service.resources.configuration.screenWidthDp > 520) {
            dp(((service.resources.configuration.screenWidthDp - 420) / 2).coerceAtLeast(0))
        } else 0
        scroll.setPadding(insets.left + side, insets.top, insets.right + side, insets.bottom)
    }

    private fun updateLocked(result: LockEngineResult) {
        val ctx = localized()
        val views = lockedViews ?: run {
            buildLocked(result)
            return
        }
        val targetScene = currentScene(result)
        if (views.scene != targetScene) {
            lockedViews = null
            sceneView = null
            rebuild(result)
            return
        }
        val now = Instant.now()
        views.clock.text = formatTime(ctx, now)
        views.date.text = formatDate(ctx, now)
        sceneView?.focusTime = LocalTime.now()
        sceneView?.resumeAnimation()
        val content = lockedContent(ctx, result, targetScene)
        views.title.text = content.title
        views.line1.text = content.line1.orEmpty()
        views.line1.visibility = if (content.line1.isNullOrBlank()) View.GONE else View.VISIBLE
        views.line2.text = content.line2.orEmpty()
        views.line2.visibility = if (content.line2.isNullOrBlank()) View.GONE else View.VISIBLE
        if (content.askForMoreTime) {
            views.secondButton.text = ctx.getString(R.string.lock_scene_ask_more_time)
            views.secondButton.setBackgroundDrawable(pillBackground(ButtonStyle.YELLOW))
            views.secondButton.setTextColor(DEEP_INK)
            views.secondButton.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
            views.secondButton.contentDescription = ctx.getString(R.string.lock_scene_ask_more_time)
            views.secondButton.setOnClickListener {
                onOpenMessages(ctx.getString(R.string.msg_quick_more_time))
            }
        } else {
            views.secondButton.text = ctx.getString(R.string.lock_message_parents)
            views.secondButton.setBackgroundDrawable(pillBackground(ButtonStyle.OUTLINE))
            views.secondButton.setTextColor(TEXT)
            views.secondButton.contentDescription = ctx.getString(R.string.lock_message_parents)
            views.secondButton.setOnClickListener { onOpenMessages(null) }
        }
        val unread = if (content.askForMoreTime) 0 else unreadMessages
        views.secondBadge.visibility = if (unread > 0) View.VISIBLE else View.GONE
        views.secondBadge.text = if (unread > 99) "99+" else unread.toString()
        if (unread > 0) {
            views.secondButton.contentDescription = ctx.getString(R.string.lock_message_parents) + ", " +
                ctx.getString(R.string.msg_unread, unread)
        }
    }

    private data class SceneText(val title: String, val line1: String?, val line2: String?, val askForMoreTime: Boolean)

    private fun lockedContent(ctx: Context, result: LockEngineResult, scene: LockScene): SceneText {
        val state = AppRepository.deviceState.value
        val parent = state?.parentDisplayName?.trim().orEmpty()
        val timeFmt = DateFormat.getTimeFormat(ctx)
        fun timeOf(instant: Instant?): String? =
            instant?.let { timeFmt.format(Date.from(it)) }
        return when (scene) {
            LockScene.BEDTIME -> {
                val schedule = result.scheduleName?.trim().orEmpty()
                val lockLine = if (schedule.isNotEmpty()) ctx.getString(R.string.lock_reason_schedule, schedule) else null
                val wake = timeOf(result.endsUtc)?.let { ctx.getString(R.string.lock_scene_wakes_up, it) }
                SceneText(ctx.getString(R.string.lock_scene_sleep_title), lockLine, wake, false)
            }
            LockScene.DAILY_LIMIT -> {
                val daily = state?.dailyLimit
                val limitMinutes = daily?.todayMinutes ?: result.limitMinutes ?: 0
                val usedSeconds = daily?.usedTodaySeconds ?: 0
                val usedLine = if (limitMinutes > 0) {
                    ctx.getString(
                        R.string.lock_scene_daily_used,
                        DurationText.format(usedSeconds),
                        DurationText.format(limitMinutes * 60)
                    )
                } else null
                val resetInstant = TimeUtils.parseServerInstant(daily?.dayEndUtc) ?: result.endsUtc
                val resetLine = timeOf(resetInstant)?.let { ctx.getString(R.string.lock_scene_resets_at, it) }
                SceneText(ctx.getString(R.string.lock_scene_daily_title), usedLine, resetLine, true)
            }
            LockScene.FOCUS -> {
                val unlock = result.endsUtc ?: TimeUtils.parseServerInstant(state?.deviceLockUntilUtc)
                val unlockLine = timeOf(unlock)?.let { ctx.getString(R.string.lock_unlocks, it) }
                SceneText(
                    ctx.getString(R.string.lock_scene_focus_title),
                    ctx.getString(R.string.lock_scene_focus_only),
                    unlockLine,
                    false
                )
            }
            LockScene.PARENT -> {
                val lockLine = if (parent.isNotEmpty()) ctx.getString(R.string.lock_reason_manual, parent) else null
                val unlock = result.endsUtc ?: TimeUtils.parseServerInstant(state?.deviceLockUntilUtc)
                val secondLine = timeOf(unlock)?.let { ctx.getString(R.string.lock_unlocks, it) }
                    ?: ctx.getString(R.string.lock_scene_ask_parent)
                SceneText(ctx.getString(R.string.lock_scene_parent_title), lockLine, secondLine, false)
            }
        }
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
        val scene = prepareScene(result)
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }
        scroll.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))

        val clockBlock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val clock = styledText(ctx, formatTime(ctx, Instant.now()), 62f, TEXT, displayFont(ctx), true, Gravity.CENTER)
        clock.setAutoSizeTextTypeUniformWithConfiguration(sp(34f), sp(62f), 2, TypedValue.COMPLEX_UNIT_PX)
        clock.maxLines = 1
        val date = styledText(ctx, formatDate(ctx, Instant.now()), 14f, PALE, bodyFont(ctx), true, Gravity.CENTER)
        clockBlock.addView(clock)
        clockBlock.addView(date, marginParams(top = 2))
        column.addView(clockBlock)
        column.addView(View(ctx), LinearLayout.LayoutParams(1, 1, 1f))

        val sender = MessageTexts.sender(ctx, message).ifBlank { ctx.getString(R.string.msg_sender_fallback) }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(CARD_CREAM)
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(4).toFloat()
        }
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatar = styledText(
            ctx,
            sender.take(1).uppercase(),
            14f,
            Color.WHITE,
            bodyFont(ctx),
            true,
            Gravity.CENTER
        ).apply {
            setBackgroundDrawable(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AVATAR)
            })
        }
        header.addView(avatar, LinearLayout.LayoutParams(dp(28), dp(28)))
        val senderView = styledText(
            ctx,
            ctx.getString(R.string.msg_from_parent, sender),
            14f,
            CARD_INK,
            bodyFont(ctx),
            true,
            Gravity.START
        ).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        header.addView(senderView, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(8) })
        val time = styledText(
            ctx,
            timeFmt(ctx).format(Date.from(Instant.now())),
            12f,
            SUB_INK,
            bodyFont(ctx),
            true,
            Gravity.END
        )
        header.addView(time)
        card.addView(header, makeParams(MATCH, WRAP))
        val body = styledText(
            ctx,
            MessageTexts.body(ctx, message),
            16f,
            CARD_INK,
            bodyFont(ctx),
            true,
            Gravity.START
        ).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(body, makeParams(MATCH, WRAP, top = 6))
        val cardButtons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val gotIt = pillButton(ctx.getString(R.string.lock_got_it), ButtonStyle.LIGHT_OUTLINE, null) {
            if (!messageId.isNullOrBlank()) onPreviewAck(messageId)
        }
        val reply = pillButton(ctx.getString(R.string.lock_reply), ButtonStyle.LIGHT_FILL, null) {
            if (!messageId.isNullOrBlank()) onPreviewReply(messageId)
        }
        gotIt.contentDescription = ctx.getString(R.string.lock_got_it)
        reply.contentDescription = ctx.getString(R.string.lock_reply)
        cardButtons.addView(gotIt, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(4) })
        cardButtons.addView(reply, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(4) })
        card.addView(cardButtons, makeParams(MATCH, WRAP, top = 10))
        column.addView(card, makeParams(MATCH, WRAP, bottom = 10))

        val callButton = pillButton(ctx.getString(R.string.lock_call_short), ButtonStyle.PRIMARY, R.drawable.ic_lock_call) {
            openDialer()
        }
        val messageButton = pillButton(ctx.getString(R.string.lock_message_parents), ButtonStyle.OUTLINE, null) {
            onOpenMessages(null)
        }
        val previewUnread = maxOf(
            unreadMessages,
            if (message.seenUtc == null && message.deleted != true) 1 else 0
        )
        val badge = badgeView(ctx, previewUnread)
        val messageHolder = FrameLayout(ctx).apply {
            addView(messageButton, FrameLayout.LayoutParams(MATCH, WRAP))
            addView(
                badge,
                FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(-4)
                    marginEnd = dp(2)
                }
            )
        }
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(callButton, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) })
        row.addView(messageHolder, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(5) })
        column.addView(row, makeParams(MATCH, WRAP, bottom = 4))
        val override = textButton(ctx.getString(R.string.lock_override_button)) {
            mode = Mode.PIN
            input = ""
            error = null
            rebuild(currentResult ?: result)
        }
        column.addView(override, makeParams(MATCH, WRAP, top = 2, bottom = 2))

        root?.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        applyInsetsAction = { applyContentInsets(scroll, column) }
        applyContentInsets(scroll, column)
        root?.requestApplyInsets()
        // Keep the scene reference alive for the render loop.
        if (scene.scene == LockScene.FOCUS) scene.resumeAnimation()
    }

    private fun buildSheetLayer(result: LockEngineResult, titleText: String, subtitleText: String?, buildBody: (LinearLayout) -> Unit) {
        val ctx = localized()
        prepareScene(result)
        val dim = View(ctx).apply { setBackgroundColor(0x66081618) }
        root?.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val host = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            minimumHeight = service.resources.displayMetrics.heightPixels
        }
        scroll.addView(host, FrameLayout.LayoutParams(MATCH, WRAP))

        val sheet = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), dp(28).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setColor(SHEET_BG)
                setStroke(dp(2).coerceAtLeast(1), SHEET_BORDER)
            }
            setPadding(dp(20), dp(10), dp(20), dp(14))
        }
        val handle = View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(SHEET_BORDER)
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(44), dp(5)))
        val title = styledText(ctx, titleText, 26f, MINT, displayFont(ctx), true, Gravity.CENTER).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        sheet.addView(title, marginParams(top = 12))
        if (!subtitleText.isNullOrBlank()) {
            val subtitle = styledText(ctx, subtitleText, 14f, TEXT, bodyFont(ctx), true, Gravity.CENTER)
            sheet.addView(subtitle, marginParams(top = 2))
        }
        buildBody(sheet)
        val sideMargin = if (service.resources.configuration.screenWidthDp > 520) {
            dp(((service.resources.configuration.screenWidthDp - 420) / 2).coerceAtLeast(0))
        } else 0
        val hostLp = LinearLayout.LayoutParams(MATCH, WRAP).apply {
            marginStart = sideMargin
            marginEnd = sideMargin
        }
        host.addView(sheet, hostLp)
        root?.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        applyInsetsAction = {
            scroll.setPadding(insets.left, 0, insets.right, 0)
            host.setPadding(0, insets.top, 0, 0)
            sheet.setPadding(dp(20), dp(10), dp(20), dp(14) + insets.bottom)
        }
        applyInsetsAction?.invoke()
        root?.requestApplyInsets()
    }

    private fun buildPin(result: LockEngineResult) {
        val ctx = localized()
        val state = AppRepository.deviceState.value
        buildSheetLayer(
            result,
            ctx.getString(R.string.lock_override_button),
            ctx.getString(R.string.lock_pin_sheet_subtitle)
        ) { sheet ->
            val dots = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val dotHolder = FrameLayout(ctx).apply {
                addView(dots, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
            sheet.addView(dotHolder, makeParams(MATCH, WRAP, top = 12, bottom = 4))
            val errorView = styledText(ctx, error.orEmpty(), 14f, RED, bodyFont(ctx), true, Gravity.CENTER)
            errorView.visibility = if (error.isNullOrBlank()) View.GONE else View.VISIBLE
            sheet.addView(errorView, marginParams(top = 4, bottom = 2))

            fun refresh() {
                dots.removeAllViews()
                for (index in 0 until input.length) {
                    val dot = View(ctx).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(MINT)
                        }
                    }
                    dots.addView(dot, LinearLayout.LayoutParams(dp(15), dp(15)).apply {
                        if (index > 0) marginStart = dp(12)
                    })
                }
            }
            refresh()

            val pad = keypad(ctx) { key ->
                when (key) {
                    KEY_DELETE -> {
                        if (input.isNotEmpty()) input = input.dropLast(1)
                        error = null
                        errorView.visibility = View.GONE
                        refresh()
                    }
                    else -> {
                        if (input.length < 12) input += key
                        error = null
                        errorView.visibility = View.GONE
                        refresh()
                    }
                }
            }
            sheet.addView(pad, marginParams(top = 8, bottom = 6))
            val buttons = bottomButtons(
                ctx.getString(R.string.cancel),
                ctx.getString(R.string.pin_verify),
                onCancel = {
                    mode = Mode.LOCKED
                    input = ""
                    error = null
                    rebuild(currentResult ?: result)
                },
                onConfirm = { verifyPin(result) }
            )
            sheet.addView(buttons, makeParams(MATCH, WRAP, top = 6))
            // Keep the state used by verifyPin.
            if (state == null) Unit
        }
    }

    private fun pinDisplay(): String = if (input.isEmpty()) " " else "\u2022".repeat(input.length)

    private fun verifyPin(result: LockEngineResult) {
        val ctx = localized()
        val lockout = PinLockoutStore(service)
        val check = lockout.check()
        if (check.lockedOut) {
            error = ctx.getString(R.string.pin_too_many, check.remainingSeconds)
            rebuild(currentResult ?: result)
            return
        }
        val pinHash = AppRepository.deviceState.value?.overridePinHash
        if (pinHash.isNullOrBlank()) {
            error = ctx.getString(R.string.pin_no_pin)
            rebuild(currentResult ?: result)
            return
        }
        if (PinHasher.verify(pinHash, input)) {
            lockout.reset()
            input = ""
            error = null
            mode = Mode.MENU
            rebuild(currentResult ?: result)
        } else {
            val failure = lockout.registerFailure()
            error = when {
                failure.lockedOut -> ctx.getString(R.string.pin_too_many, failure.remainingSeconds)
                failure.attemptsRemaining > 0 -> ctx.getString(R.string.pin_incorrect) + " " +
                    ctx.getString(R.string.pin_attempts_left, failure.attemptsRemaining)
                else -> ctx.getString(R.string.pin_incorrect)
            }
            input = ""
            rebuild(currentResult ?: result)
        }
    }

    private fun buildMenu(result: LockEngineResult) {
        val ctx = localized()
        buildSheetLayer(
            result,
            ctx.getString(R.string.lock_override_button),
            ctx.getString(R.string.lock_override_subtitle)
        ) { sheet ->
            val unlock = pillButton(ctx.getString(R.string.lock_override_unlock_next), ButtonStyle.PRIMARY, null) {
                applyOverride("unlock-until-next", null)
            }
            sheet.addView(unlock, makeParams(MATCH, WRAP, top = 14, bottom = 4))
            val bonus = pillButton(ctx.getString(R.string.lock_override_bonus), ButtonStyle.OUTLINE, null) {
                mode = Mode.BONUS
                input = ""
                error = null
                rebuild(currentResult ?: result)
            }
            sheet.addView(bonus, makeParams(MATCH, WRAP, top = 4, bottom = 4))
            val cancel = pillButton(ctx.getString(R.string.cancel), ButtonStyle.OUTLINE, null) {
                mode = Mode.LOCKED
                rebuild(currentResult ?: result)
            }
            sheet.addView(cancel, makeParams(MATCH, WRAP, top = 4, bottom = 2))
        }
    }

    private fun buildBonus(result: LockEngineResult) {
        val ctx = localized()
        buildSheetLayer(
            result,
            ctx.getString(R.string.lock_bonus_title),
            ctx.getString(R.string.lock_override_subtitle)
        ) { sheet ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (minutes in listOf(15, 30, 60)) {
                val button = pillButton(ctx.getString(R.string.lock_bonus_minutes, minutes), ButtonStyle.PRIMARY, null) {
                    applyOverride("bonus", minutes)
                }
                val lp = LinearLayout.LayoutParams(0, WRAP, 1f)
                lp.setMargins(dp(4), 0, dp(4), 0)
                row.addView(button, lp)
            }
            sheet.addView(row, makeParams(MATCH, WRAP, top = 14))
            val custom = pillButton(ctx.getString(R.string.lock_bonus_custom), ButtonStyle.OUTLINE, null) {
                mode = Mode.BONUS_CUSTOM
                input = ""
                error = null
                rebuild(currentResult ?: result)
            }
            sheet.addView(custom, makeParams(MATCH, WRAP, top = 8, bottom = 4))
            val cancel = pillButton(ctx.getString(R.string.cancel), ButtonStyle.OUTLINE, null) {
                mode = Mode.MENU
                rebuild(currentResult ?: result)
            }
            sheet.addView(cancel, makeParams(MATCH, WRAP, top = 4, bottom = 2))
        }
    }

    private fun buildBonusCustom(result: LockEngineResult) {
        val ctx = localized()
        buildSheetLayer(
            result,
            ctx.getString(R.string.lock_bonus_custom),
            ctx.getString(R.string.lock_bonus_custom_prompt)
        ) { sheet ->
            val display = styledText(ctx, if (input.isEmpty()) " " else input, 30f, GOLD, displayFont(ctx), true, Gravity.CENTER)
            sheet.addView(display, marginParams(top = 12, bottom = 4))
            val errorView = styledText(ctx, error.orEmpty(), 14f, RED, bodyFont(ctx), true, Gravity.CENTER)
            errorView.visibility = if (error.isNullOrBlank()) View.GONE else View.VISIBLE
            sheet.addView(errorView, marginParams(top = 2, bottom = 2))
            val pad = keypad(ctx) { key ->
                when (key) {
                    KEY_DELETE -> {
                        if (input.isNotEmpty()) input = input.dropLast(1)
                        error = null
                        errorView.visibility = View.GONE
                        display.text = if (input.isEmpty()) " " else input
                    }
                    else -> {
                        if (input.length < 4) input += key
                        error = null
                        errorView.visibility = View.GONE
                        display.text = if (input.isEmpty()) " " else input
                    }
                }
            }
            sheet.addView(pad, marginParams(top = 8, bottom = 6))
            val buttons = bottomButtons(
                ctx.getString(R.string.cancel),
                ctx.getString(R.string.pin_verify),
                onCancel = {
                    mode = Mode.BONUS
                    input = ""
                    error = null
                    rebuild(currentResult ?: result)
                },
                onConfirm = {
                    val minutes = input.toIntOrNull()
                    if (minutes == null || minutes !in 1..1440) {
                        error = localized().getString(R.string.lock_bonus_invalid)
                        rebuild(currentResult ?: result)
                    } else {
                        applyOverride("bonus", minutes)
                    }
                }
            )
            sheet.addView(buttons, makeParams(MATCH, WRAP, top = 6))
        }
    }

    private fun keypad(ctx: Context, onKey: (String) -> Unit): LinearLayout {
        val pad = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val deleteLabel = ctx.getString(R.string.pin_delete)
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf(KEY_BLANK, "0", KEY_DELETE)
        )
        for (keys in rows) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (key in keys) {
                val lp = LinearLayout.LayoutParams(dp(64), dp(56)).apply {
                    setMargins(dp(6), dp(4), dp(6), dp(4))
                }
                when (key) {
                    KEY_BLANK -> row.addView(View(ctx), lp)
                    KEY_DELETE -> {
                        val delete = Button(ctx).apply {
                            text = deleteLabel
                            isAllCaps = false
                            setTextColor(PALE)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                            typeface = bodyFont(ctx)
                            background = null
                            minHeight = dp(48)
                            minimumHeight = dp(48)
                            stateListAnimator = null
                            contentDescription = deleteLabel
                            setOnClickListener { onKey(KEY_DELETE) }
                        }
                        row.addView(delete, lp)
                    }
                    else -> {
                        val keyButton = Button(ctx).apply {
                            text = key
                            isAllCaps = false
                            setTextColor(TEXT)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
                            typeface = displayFont(ctx)
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(KEY_BG)
                                setStroke(dp(2).coerceAtLeast(1), SHEET_BORDER)
                            }
                            minHeight = dp(48)
                            minimumHeight = dp(48)
                            stateListAnimator = null
                            contentDescription = key
                            setOnClickListener { onKey(key) }
                        }
                        row.addView(keyButton, lp)
                    }
                }
            }
            pad.addView(row)
        }
        return pad
    }

    private fun bottomButtons(
        cancelLabel: String,
        confirmLabel: String,
        onCancel: () -> Unit,
        onConfirm: () -> Unit
    ): LinearLayout {
        val ctx = localized()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cancel = pillButton(cancelLabel, ButtonStyle.OUTLINE, null) { onCancel() }
        val confirm = pillButton(confirmLabel, ButtonStyle.PRIMARY, null) { onConfirm() }
        row.addView(cancel, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) })
        row.addView(confirm, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(5) })
        return row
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

    private fun styledText(
        ctx: Context,
        text: String,
        sizeSp: Float,
        color: Int,
        typeface: Typeface,
        bold: Boolean,
        gravity: Int
    ): TextView {
        return TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            this.gravity = gravity
            this.typeface = if (bold) Typeface.create(typeface, Typeface.BOLD) else typeface
            includeFontPadding = false
        }
    }

    private fun pillButton(label: String, style: ButtonStyle, iconRes: Int?, onClick: () -> Unit): Button {
        val ctx = localized()
        val textColor = when (style) {
            ButtonStyle.PRIMARY, ButtonStyle.LIGHT_FILL -> Color.WHITE
            ButtonStyle.YELLOW -> DEEP_INK
            ButtonStyle.OUTLINE, ButtonStyle.LIGHT_OUTLINE -> TEXT
        }
        return Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(textColor)
            typeface = bodyFont(ctx)
            maxLines = 2
            gravity = Gravity.CENTER
            background = pillBackground(style)
            minHeight = dp(52)
            minimumHeight = dp(52)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            stateListAnimator = null
            contentDescription = label
            if (iconRes != null) {
                val icon = service.resources.getDrawable(iconRes, service.theme)
                icon.setBounds(0, 0, dp(18), dp(18))
                val tint = when (style) {
                    ButtonStyle.YELLOW -> DEEP_INK
                    else -> Color.WHITE
                }
                icon.setTint(tint)
                setCompoundDrawables(icon, null, null, null)
                compoundDrawablePadding = dp(8)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun pillBackground(style: ButtonStyle): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(26).toFloat()
            when (style) {
                ButtonStyle.PRIMARY -> {
                    setColor(GREEN)
                    setStroke(dp(1).coerceAtLeast(1), GREEN_SHADOW)
                }
                ButtonStyle.YELLOW -> setColor(GOLD)
                ButtonStyle.OUTLINE -> {
                    setColor(0xCC0B1D20.toInt())
                    setStroke(dp(2).coerceAtLeast(1), MINT)
                }
                ButtonStyle.LIGHT_OUTLINE -> {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2).coerceAtLeast(1), CARD_INK)
                }
                ButtonStyle.LIGHT_FILL -> setColor(CARD_INK)
            }
        }
    }

    private fun textButton(label: String, onClick: () -> Unit): Button {
        val ctx = localized()
        return Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(PALE)
            typeface = bodyFont(ctx)
            background = null
            stateListAnimator = null
            minHeight = dp(48)
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            contentDescription = label
            setOnClickListener { onClick() }
        }
    }

    private fun badgeView(ctx: Context, count: Int): TextView {
        return TextView(ctx).apply {
            minWidth = dp(24)
            minimumWidth = dp(24)
            minHeight = dp(24)
            minimumHeight = dp(24)
            gravity = Gravity.CENTER
            setTextColor(DEEP_INK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(bodyFont(ctx), Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(GOLD)
            }
            setPadding(dp(6), 0, dp(6), 0)
            text = if (count > 99) "99+" else count.toString()
            visibility = if (count > 0) View.VISIBLE else View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private fun displayFont(ctx: Context): Typeface {
        return try {
            service.resources.getFont(R.font.fredoka)
        } catch (_: Exception) {
            Typeface.DEFAULT_BOLD
        }
    }

    private fun bodyFont(ctx: Context): Typeface {
        return try {
            service.resources.getFont(R.font.nunito)
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
    }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(0, dp(top), 0, dp(bottom))
        }
    }

    private fun makeParams(width: Int, height: Int, top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(width, height).apply {
            setMargins(0, dp(top), 0, dp(bottom))
        }
    }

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

    private fun timeFmt(ctx: Context): java.text.DateFormat = DateFormat.getTimeFormat(ctx)

    private fun formatDate(ctx: Context, instant: Instant): String {
        val zone = ZoneId.systemDefault()
        val local = LocalDateTime.ofInstant(instant, zone)
        val locale = ctx.resources.configuration.locales.takeIf { it.size() > 0 }?.get(0)
            ?: java.util.Locale.getDefault()
        return DateTimeFormatter.ofPattern("EEE, MMM d", locale).format(local)
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun sp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, service.resources.displayMetrics).toInt()

    companion object {
        private const val TAG = "OpControlOverlay"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val KEY_DELETE = "__delete__"
        private const val KEY_BLANK = "__blank__"
        private const val BG = 0xFF17393D.toInt()
        private const val SHEET_BG = 0xFF0D2326.toInt()
        private const val SHEET_BORDER = 0xFF2F6B63.toInt()
        private const val KEY_BG = 0xFF16403F.toInt()
        private const val PANEL = 0xD90D2F2B.toInt()
        private const val MINT = 0xFF7EE8C4.toInt()
        private const val PALE = 0xFFC8EADF.toInt()
        private const val TEXT = 0xFFE6F7EF.toInt()
        private const val MUTED = 0xFFA9D8C9.toInt()
        private const val GOLD = 0xFFF6DC7E.toInt()
        private const val DEEP_INK = 0xFF23241C.toInt()
        private const val CARD_INK = 0xFF17393D.toInt()
        private const val SUB_INK = 0xFF4A6361.toInt()
        private const val GREEN = 0xFF15803D.toInt()
        private const val GREEN_SHADOW = 0xFF0C5A2A.toInt()
        private const val RED = 0xFFFF8A8A.toInt()
        private const val CARD_CREAM = 0xFFF4EAD6.toInt()
        private const val AVATAR = 0xFFC25E4A.toInt()
    }
}
