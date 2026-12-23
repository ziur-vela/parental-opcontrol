// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.ActiveBonus
import net.opcontrol.parental.core.LanguageResolution
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockTimerChangeKind
import net.opcontrol.parental.core.LockTimerFormat
import net.opcontrol.parental.core.LockTimerPhase
import net.opcontrol.parental.core.LockTimerPolicy
import net.opcontrol.parental.core.LockTimerSettings
import net.opcontrol.parental.core.LockTimerSnapshot
import net.opcontrol.parental.core.LockTimerStatus
import net.opcontrol.parental.core.PillColors
import net.opcontrol.parental.core.PillDecision
import net.opcontrol.parental.core.PillDisplay
import net.opcontrol.parental.core.PillDragBounds
import net.opcontrol.parental.core.PillMessage
import net.opcontrol.parental.core.PillLabelKind
import net.opcontrol.parental.core.PillMessageKind
import net.opcontrol.parental.core.PillPalette
import net.opcontrol.parental.core.PillPresentationRules
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.core.PillMetrics
import net.opcontrol.parental.core.PillPolicy
import net.opcontrol.parental.core.PillTapOutcome
import net.opcontrol.parental.core.PillTapPolicy
import net.opcontrol.parental.core.PillVisualPhase
import net.opcontrol.parental.core.TimerPillPolicy
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.AppLanguage
import java.time.Instant
import java.time.LocalDate
import java.util.Calendar
import java.util.Date

private enum class PillContentMode { FULL, TUCKED, MESSAGE }

private data class PillRenderState(
    val mode: PillContentMode,
    val theme: String,
    val phase: PillVisualPhase,
    val label: String = "",
    val time: String = "",
    val message: String = "",
    val messageKind: PillMessageKind = PillMessageKind.NEUTRAL
)

class TimerPillController(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private val prefs = TimerPrefs(service)
    private val touchSlop = ViewConfiguration.get(service).scaledTouchSlop
    private var view: PillView? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false
    private var theme = "night"
    private var dragFraction = prefs.dragFraction()
    private var lastSnapshot: LockTimerSnapshot? = null
    private var currentMessage: PillMessage? = null
    private var lastMessageActive = false
    private var visibleSinceMs = 0L
    private var tucked = false
    private var lastDisplay = PillDisplay.HIDDEN
    private var lastPhase = LockTimerPhase.NORMAL
    private var lastResultLocked = false
    private var warnedThresholds = mutableSetOf<Int>()
    private var warningTargetKey: String? = null
    private var warningDay: LocalDate? = null
    private var dragStartTop = 0
    private var downRawY = 0f
    private var downRawX = 0f
    private var downTimeMs = 0L
    private var dragging = false
    private var touchMoved = false
    private var currentSettings = LockTimerSettings.Default
    private var lastResult: LockEngineResult? = null
    private var lastState: DeviceStateDto? = null
    private var lastForegroundIsHome = false
    private var lastFullscreen = false
    private var touchViewWidthPx = 0
    private var probeView: View? = null
    @Volatile private var probeStatusBarVisible: Boolean? = null

    init {
        attachInsetsProbe()
    }

    /** 1x1 invisible, non-touchable overlay only used to read real WindowInsets. */
    private fun attachInsetsProbe() {
        if (probeView != null) return
        try {
            val probe = View(service).apply {
                alpha = 0f
                setBackgroundColor(Color.TRANSPARENT)
                isFocusable = false
                isFocusableInTouchMode = false
                isClickable = false
                isLongClickable = false
                elevation = 0f
                setDefaultFocusHighlightEnabled(false)
                clipToOutline = false
                setOnApplyWindowInsetsListener { _, insets ->
                    probeStatusBarVisible = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        insets.isVisible(WindowInsets.Type.statusBars())
                    } else {
                        @Suppress("DEPRECATION")
                        insets.systemWindowInsetTop > 0
                    }
                    insets
                }
            }
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            val params = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSPARENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            windowManager.addView(probe, params)
            probeView = probe
            probe.post { try { probe.requestApplyInsets() } catch (_: Exception) {} }
        } catch (ex: Exception) {
            Log.w(TAG, "Could not add insets probe", ex)
        }
    }

    fun statusBarInsetsVisible(): Boolean? = probeStatusBarVisible

    fun update(
        result: LockEngineResult?,
        state: DeviceStateDto?,
        foregroundIsHome: Boolean,
        fullscreen: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        try {
            updateInternal(result, state, foregroundIsHome, fullscreen, nowMs)
        } catch (ex: Exception) {
            Log.w(TAG, "Timer pill update failed", ex)
        }
    }

    private fun updateInternal(
        result: LockEngineResult?,
        state: DeviceStateDto?,
        foregroundIsHome: Boolean,
        fullscreen: Boolean,
        nowMs: Long
    ) {
        lastResult = result
        lastState = state
        lastForegroundIsHome = foregroundIsHome
        lastFullscreen = fullscreen
        val settings = prefs.readSettings()
        currentSettings = settings
        val kidTheme = prefs.kidTheme()
        val resolvedTheme = settings.resolveTheme(kidTheme)
        theme = resolvedTheme
        val ctx = AppLanguage.localizedContext(service, state?.language)
        val language = LanguageResolution.effective(state?.language)
        val policy = TimerPillPolicy.parse(state?.timerPillOnPhones)
        val nowUtc = Instant.ofEpochMilli(nowMs)
        val locked = result?.isLocked == true
        val seconds = result?.timeUntilLockSeconds ?: 0
        val hasCountdown = result?.hasPill == true && !locked && seconds > 0
        val pillText = PillPresentationRules.compute(state, result, nowUtc)
        val hasPillContent = pillText.visible
        val phase = when {
            pillText.label == PillLabelKind.UNLOCKED_UNTIL || pillText.label == PillLabelKind.UNLOCKED ->
                LockTimerPhase.NORMAL
            pillText.label == PillLabelKind.BONUS_LEFT ->
                LockTimerFormat.phase((pillText.durationSeconds ?: seconds).toLong())
            hasCountdown -> LockTimerFormat.phase(seconds.toLong())
            else -> LockTimerPhase.NORMAL
        }

        val snapshot = snapshotOf(result, state, nowUtc)
        val change = LockTimerStatus.detect(lastSnapshot, snapshot, nowUtc)
        lastSnapshot = snapshot

        val today = LocalDate.now()
        if (today != warningDay) {
            warningDay = today
            warnedThresholds.clear()
        }
        val targetKey = "${result?.nextLockAtUtc}|${result?.nextScheduleLockUtc}|${result?.timeUntilLockKind}|${result?.limitMinutes}|${result?.isLocked}"
        if (targetKey != warningTargetKey) {
            warningTargetKey = targetKey
            warnedThresholds.clear()
        }

        val holdMs = settings.tuckAfterSeconds.coerceAtLeast(5) * 1000L
        var newMessage: PillMessage? = null
        if (hasCountdown) {
            for (minutes in LockTimerPolicy.PILL_ALERT_MINUTES) {
                if (!LockTimerPolicy.isWarningDue(seconds, minutes)) continue
                if (!warnedThresholds.add(minutes)) continue
                val daily = result?.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT
                val text = if (daily) {
                    ctx.getString(
                        if (minutes == 1) R.string.notice_minutes_left_one else R.string.notice_minutes_left_many,
                        minutes
                    )
                } else {
                    ctx.getString(
                        if (minutes == 1) R.string.notice_lock_in_one else R.string.notice_lock_in_many,
                        minutes
                    )
                }
                newMessage = PillMessage(text, PillMessageKind.WARNING, nowMs + holdMs)
                break
            }
        }

        if (newMessage == null && change.hasMessage && (settings.enabled || change.makesLockEarlier)) {
            val at = change.atUtc?.let { formatTime(ctx, it) } ?: ""
            val text = when (change.kind) {
                LockTimerChangeKind.UNLOCKED -> ctx.getString(R.string.pill_msg_unlocked, at)
                LockTimerChangeKind.BONUS_ADDED -> ctx.getString(R.string.pill_msg_bonus, change.minutes ?: 0)
                LockTimerChangeKind.LOCK_TIME_CHANGED -> ctx.getString(R.string.pill_msg_lock_at, at)
                LockTimerChangeKind.NO_LOCK_SCHEDULED -> ctx.getString(R.string.pill_msg_no_lock)
                else -> null
            }
            if (!text.isNullOrBlank()) {
                val kind = when (change.kind) {
                    LockTimerChangeKind.UNLOCKED, LockTimerChangeKind.BONUS_ADDED -> PillMessageKind.GOOD
                    LockTimerChangeKind.LOCK_TIME_CHANGED ->
                        if (change.makesLockEarlier) PillMessageKind.WARNING else PillMessageKind.NEUTRAL
                    else -> PillMessageKind.NEUTRAL
                }
                newMessage = PillMessage(text, kind, nowMs + holdMs)
            }
        }

        if (newMessage == null && locked && !lastResultLocked) {
            newMessage = PillMessage(
                ctx.getString(R.string.pill_tooltip_lock_now),
                PillMessageKind.WARNING,
                nowMs + holdMs
            )
        }
        lastResultLocked = locked

        if (newMessage != null) {
            currentMessage = newMessage
            visibleSinceMs = nowMs
            tucked = false
        } else if (currentMessage != null && nowMs >= currentMessage!!.holdUntilMs) {
            currentMessage = null
            visibleSinceMs = nowMs
            tucked = false
        }

        if (phase != lastPhase) {
            if (phase != LockTimerPhase.NORMAL) {
                tucked = false
            } else if (lastPhase != LockTimerPhase.NORMAL) {
                visibleSinceMs = nowMs
                tucked = false
            }
            lastPhase = phase
        }

        val messageActive = currentMessage != null && nowMs < currentMessage!!.holdUntilMs
        if (messageActive != lastMessageActive) {
            visibleSinceMs = nowMs
            tucked = false
        }
        lastMessageActive = messageActive

        var decision = PillPolicy.decide(
            nowMs = nowMs,
            settings = settings,
            policy = policy,
            fullscreen = fullscreen,
            foregroundIsHome = foregroundIsHome,
            locked = locked,
            hasCountdown = hasPillContent,
            phase = phase,
            message = currentMessage,
            visibleSinceMs = visibleSinceMs,
            tucked = tucked
        )

        if (lastDisplay == PillDisplay.HIDDEN && decision.display != PillDisplay.HIDDEN) {
            visibleSinceMs = nowMs
            tucked = false
            decision = PillPolicy.decide(
                nowMs = nowMs,
                settings = settings,
                policy = policy,
                fullscreen = fullscreen,
                foregroundIsHome = foregroundIsHome,
                locked = locked,
                hasCountdown = hasPillContent,
                phase = phase,
                message = currentMessage,
                visibleSinceMs = visibleSinceMs,
                tucked = tucked
            )
        }

        if (decision.display == PillDisplay.TUCKED) tucked = true
        if (decision.display == PillDisplay.HIDDEN) {
            detachView()
            lastDisplay = PillDisplay.HIDDEN
            return
        }

        val render = when (decision.display) {
            PillDisplay.MESSAGE -> PillRenderState(
                mode = PillContentMode.MESSAGE,
                theme = resolvedTheme,
                phase = PillVisualPhase.NORMAL,
                message = decision.message?.text.orEmpty(),
                messageKind = decision.message?.kind ?: PillMessageKind.NEUTRAL
            )
            PillDisplay.TUCKED -> PillRenderState(
                mode = PillContentMode.TUCKED,
                theme = resolvedTheme,
                phase = PillVisualPhase.NORMAL
            )
            else -> {
                val visualPhase = when (phase) {
                    LockTimerPhase.WARN -> PillVisualPhase.WARN
                    LockTimerPhase.LAST -> PillVisualPhase.LAST
                    else -> PillVisualPhase.NORMAL
                }
                val label = when (pillText.label) {
                    PillLabelKind.LEFT_TODAY -> ctx.getString(R.string.pill_left_today)
                    PillLabelKind.LOCK_IN -> ctx.getString(R.string.pill_lock_in)
                    PillLabelKind.UNLOCKED_UNTIL -> ctx.getString(R.string.pill_unlocked_until_label)
                    PillLabelKind.UNLOCKED -> ctx.getString(R.string.kid_status_unlocked)
                    PillLabelKind.BONUS_LEFT -> ctx.getString(R.string.pill_bonus_left)
                }
                val time = when {
                    pillText.label == PillLabelKind.UNLOCKED_UNTIL ->
                        pillText.endUtc?.let { formatTime(ctx, it) } ?: ""
                    pillText.label == PillLabelKind.UNLOCKED -> ""
                    pillText.durationSeconds != null ->
                        LockTimerFormat.format(pillText.durationSeconds.toLong(), settings, language)
                    else -> ""
                }
                PillRenderState(
                    mode = PillContentMode.FULL,
                    theme = resolvedTheme,
                    phase = visualPhase,
                    label = label,
                    time = time
                )
            }
        }

        showOrUpdate(render)
        lastDisplay = decision.display
    }

    private fun snapshotOf(result: LockEngineResult?, state: DeviceStateDto?, nowUtc: Instant): LockTimerSnapshot {
        val activeOverride = result?.activeOverride ?: LockOverrideKind.NONE
        val activeBonus = ActiveBonus.fromState(state, nowUtc)
        val overrideEnd = if (activeOverride == LockOverrideKind.BONUS) {
            activeBonus.untilUtc ?: result?.activeOverrideEndUtc
        } else {
            result?.activeOverrideEndUtc
        }
        return LockTimerSnapshot(
            isLocked = result?.isLocked == true,
            activeOverride = activeOverride,
            activeOverrideEndUtc = overrideEnd,
            bonusMinutes = activeBonus.minutes,
            timeUntilLockSeconds = result?.timeUntilLockSeconds,
            nextScheduleLockUtc = result?.nextScheduleLockUtc,
            nextLockAtUtc = result?.nextLockAtUtc
        )
    }

    private fun showOrUpdate(render: PillRenderState) {
        val pill = view ?: PillView(service).also { created ->
            created.setOnTouchListener { v, event -> handleTouch(v, event) }
            view = created
        }
        pill.setState(render)
        pill.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val width = pill.measuredWidth.coerceAtLeast(1)
        val height = pill.measuredHeight.coerceAtLeast(1)
        touchViewWidthPx = width
        val metrics = screenMetrics()
        val top = if (dragging && params != null) {
            params!!.y
        } else {
            PillDragBounds.topForFraction(dragFraction, metrics.height, height, metrics.topInset, metrics.bottomInset)
        }
        val x = PillDragBounds.xPosition(metrics.width, width, dp(2f).toInt())
        val existing = params
        if (!attached || existing == null) {
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            val layoutParams = WindowManager.LayoutParams(
                width,
                height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = x
                this.y = top
                alpha = 1f
                dimAmount = 0f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            try {
                windowManager.addView(pill, layoutParams)
                params = layoutParams
                attached = true
            } catch (ex: Exception) {
                attached = false
                Log.w(TAG, "Could not add timer pill overlay", ex)
            }
        } else {
            if (existing.width != width || existing.height != height || existing.x != x || existing.y != top) {
                existing.width = width
                existing.height = height
                existing.x = x
                existing.y = top
                try {
                    windowManager.updateViewLayout(pill, existing)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun handleTouch(view: View, event: MotionEvent): Boolean {
        val current = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = event.rawY
                downRawX = event.rawX
                dragStartTop = current.y
                downTimeMs = SystemClock.uptimeMillis()
                dragging = false
                touchMoved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val distance = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (distance > touchSlop) touchMoved = true
                if (!currentSettings.lockPosition && !dragging && kotlin.math.abs(dy) > touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    val metrics = screenMetrics()
                    val newTop = PillDragBounds.clampTop(
                        dragStartTop + dy,
                        metrics.height,
                        current.height,
                        metrics.topInset,
                        metrics.bottomInset
                    )
                    current.y = newTop
                    try {
                        windowManager.updateViewLayout(view, current)
                    } catch (_: Exception) {
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    val metrics = screenMetrics()
                    dragFraction = PillDragBounds.fractionForTop(
                        current.y,
                        metrics.height,
                        current.height,
                        metrics.topInset,
                        metrics.bottomInset
                    )
                    prefs.setDragFraction(dragFraction)
                    dragging = false
                    return true
                }
                if (!touchMoved && SystemClock.uptimeMillis() - downTimeMs < 600L) {
                    handleTap(view, event.x)
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                touchMoved = false
                return true
            }
        }
        return false
    }

    private fun handleTap(view: View, x: Float) {
        val display = lastDisplay
        val width = view.width.toFloat().takeIf { it > 0f }
            ?: touchViewWidthPx.toFloat().takeIf { it > 0f }
            ?: return
        val region = PillTapPolicy.regionForTap(display, x, width, density)
        when (PillTapPolicy.outcome(display, region)) {
            PillTapOutcome.REVEAL -> {
                tucked = false
                visibleSinceMs = System.currentTimeMillis()
                refreshFromLast()
            }
            PillTapOutcome.OPEN_AND_TUCK -> {
                tucked = true
                visibleSinceMs = System.currentTimeMillis()
                refreshFromLast()
                openMyOpControl()
            }
            PillTapOutcome.OPEN_LUNA -> {
                tucked = false
                visibleSinceMs = System.currentTimeMillis()
                refreshFromLast()
                openLuna()
            }
            PillTapOutcome.RESTART_TUCK -> {
                tucked = false
                visibleSinceMs = System.currentTimeMillis()
                refreshFromLast()
            }
            PillTapOutcome.OPEN -> openMyOpControl()
            PillTapOutcome.NONE -> Unit
        }
    }

    fun showMessage(text: String) {
        try {
            val nowMs = System.currentTimeMillis()
            val holdMs = prefs.readSettings().tuckAfterSeconds.coerceAtLeast(5) * 1000L
            currentMessage = PillMessage(text, PillMessageKind.GOOD, nowMs + holdMs)
            visibleSinceMs = nowMs
            tucked = false
            updateInternal(lastResult, lastState, lastForegroundIsHome, lastFullscreen, nowMs)
        } catch (ex: Exception) {
            Log.w(TAG, "Timer pill message failed", ex)
        }
    }

    private fun refreshFromLast() {
        try {
            updateInternal(lastResult, lastState, lastForegroundIsHome, lastFullscreen, System.currentTimeMillis())
        } catch (_: Exception) {
        }
    }

    private fun openLuna() {
        net.opcontrol.parental.service.LunaLauncher.openFromBackground(
            service,
            net.opcontrol.parental.core.LunaEntrySource.PILL_MOON
        )
    }

    private fun openMyOpControl() {
        val intent = Intent(service, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = PillLaunch.launchIntentFlags()
            if (lastDisplay == PillDisplay.MESSAGE) {
                putExtra(ConnectionService.EXTRA_TAB, "messages")
            }
        }
        try {
            val pending = PendingIntent.getActivity(
                service,
                PillLaunch.PENDING_REQUEST_CODE,
                intent,
                PillLaunch.pendingIntentFlags()
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }
                pending.send(service, 0, null, null, null, null, options.toBundle())
            } else {
                pending.send()
            }
        } catch (_: Exception) {
            try {
                service.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun detachView() {
        val pill = view ?: return
        if (attached) {
            try {
                windowManager.removeView(pill)
            } catch (_: Exception) {
            }
        }
        attached = false
    }

    fun hide() {
        detachView()
        lastDisplay = PillDisplay.HIDDEN
        currentMessage = null
    }

    fun destroy() {
        hide()
        view = null
        params = null
        val probe = probeView
        probeView = null
        if (probe != null) {
            try {
                windowManager.removeView(probe)
            } catch (_: Exception) {
            }
        }
        probeStatusBarVisible = null
    }

    private data class Metrics(val width: Int, val height: Int, val topInset: Int, val bottomInset: Int)

    private fun screenMetrics(): Metrics {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val metrics = windowManager.currentWindowMetrics
                val bounds = metrics.bounds
                val insets = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars())
                Metrics(
                    bounds.width(),
                    bounds.height(),
                    insets.top + dp(4f).toInt(),
                    insets.bottom + dp(4f).toInt()
                )
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(dm)
                Metrics(
                    dm.widthPixels,
                    dm.heightPixels,
                    systemBarHeight("status_bar_height") + dp(4f).toInt(),
                    systemBarHeight("navigation_bar_height") + dp(4f).toInt()
                )
            }
        } catch (_: Exception) {
            val dm = service.resources.displayMetrics
            Metrics(dm.widthPixels, dm.heightPixels, 0, 0)
        }
    }

    private fun systemBarHeight(name: String): Int {
        val id = service.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else 0
    }

    private fun dp(value: Float): Float = value * density

    private fun formatTime(ctx: Context, instant: Instant): String {
        val calendar = Calendar.getInstance().apply { time = Date.from(instant) }
        return android.text.format.DateFormat.getTimeFormat(ctx).format(calendar.time)
    }

    companion object {
        private const val TAG = "OpControlTimerPill"
    }
}

private class PillView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val pillHeight = PillMetrics.PILL_HEIGHT_DP * density
    private val shadowOffset = PillMetrics.SHADOW_DP * density
    private val totalHeight = pillHeight + shadowOffset
    private val faceSize = PillMetrics.FACE_SIZE_DP * density
    private val padLeft = PillMetrics.PAD_LEFT_DP * density
    private val gap = PillMetrics.GAP_DP * density
    private val padRight = PillMetrics.PAD_RIGHT_DP * density
    private val clockSize = PillMetrics.CLOCK_SIZE_DP * density
    private val tuckedVisibleWidth = PillMetrics.tuckedVisibleWidthPx(density)
    private val tuckedTouchWidth = PillMetrics.tuckedTouchTargetPx(density)
    private val borderWidth = 2f * density

    private val displayTypeface: Typeface = try {
        resources.getFont(R.font.fredoka)
    } catch (_: Exception) {
        Typeface.DEFAULT_BOLD
    }
    private val bodyTypeface: Typeface = try {
        resources.getFont(R.font.nunito)
    } catch (_: Exception) {
        Typeface.DEFAULT_BOLD
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(bodyTypeface, Typeface.BOLD)
        textSize = 13f * scaledDensity
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(displayTypeface, Typeface.BOLD)
        textSize = 18f * scaledDensity
    }
    private val messagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(displayTypeface, Typeface.BOLD)
        textSize = 15f * scaledDensity
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
        strokeCap = Paint.Cap.BUTT
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val faceStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var render: PillRenderState? = null
    private var labelWidth = 0f
    private var timeWidth = 0f
    private var messageWidth = 0f

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        isLongClickable = false
        isHapticFeedbackEnabled = false
        elevation = 0f
        setDefaultFocusHighlightEnabled(false)
        clipToOutline = false
    }

    fun setState(state: PillRenderState) {
        if (render == state) return
        render = state
        when (state.mode) {
            PillContentMode.FULL -> {
                labelWidth = labelPaint.measureText(state.label)
                timeWidth = timePaint.measureText(state.time)
                messageWidth = 0f
            }
            PillContentMode.MESSAGE -> {
                messageWidth = messagePaint.measureText(state.message)
                labelWidth = 0f
                timeWidth = 0f
            }
            PillContentMode.TUCKED -> {
                labelWidth = 0f
                timeWidth = 0f
                messageWidth = 0f
            }
        }
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val state = render
        val width = when (state?.mode) {
            PillContentMode.TUCKED -> tuckedTouchWidth
            PillContentMode.MESSAGE -> PillMetrics.messageWidthPx(messageWidth, density)
            PillContentMode.FULL -> PillMetrics.fullWidthPx(labelWidth, timeWidth, density)
            null -> tuckedTouchWidth
        }
        setMeasuredDimension(width.toInt().coerceAtLeast(1), totalHeight.toInt().coerceAtLeast(1))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val state = render ?: return
        val width = width.toFloat()
        val palette: PillPalette = PillColors.colors(state.theme, state.phase)
        val accent = PillColors.accent(state.theme, state.messageKind)
        val radius = pillHeight / 2f
        val pillLeft = if (state.mode == PillContentMode.TUCKED) width - tuckedVisibleWidth else 0f

        val shadowPath = pillPath(pillLeft, shadowOffset, width, pillHeight + shadowOffset, radius)
        fillPaint.color = palette.shadow
        canvas.drawPath(shadowPath, fillPaint)

        val pillPath = pillPath(pillLeft, 0f, width, pillHeight, radius)
        fillPaint.color = palette.bg
        canvas.drawPath(pillPath, fillPaint)

        strokePaint.color = if (state.mode == PillContentMode.MESSAGE) accent else palette.border
        val border = Path().apply {
            moveTo(width, 0f)
            lineTo(pillLeft + radius, 0f)
            arcTo(RectF(pillLeft, 0f, pillLeft + radius * 2f, pillHeight), -90f, -180f, false)
            lineTo(width, pillHeight)
        }
        canvas.drawPath(border, strokePaint)

        val faceY = (pillHeight - faceSize) / 2f
        val clockY = (pillHeight - clockSize) / 2f
        when (state.mode) {
            PillContentMode.TUCKED -> {
                val save = canvas.save()
                canvas.clipPath(pillPath)
                drawClock(canvas, pillLeft + padLeft + density, clockY, clockSize)
                canvas.restoreToCount(save)
            }
            PillContentMode.FULL -> {
                drawFace(canvas, padLeft, faceY, faceSize, state.phase)
                val textStart = padLeft + faceSize + gap
                val centerY = pillHeight / 2f
                labelPaint.color = palette.label
                timePaint.color = palette.text
                val labelY = centerY - (labelPaint.ascent() + labelPaint.descent()) / 2f
                canvas.drawText(state.label, textStart, labelY, labelPaint)
                val timeY = centerY - (timePaint.ascent() + timePaint.descent()) / 2f
                canvas.drawText(state.time, textStart + labelWidth + gap, timeY, timePaint)
            }
            PillContentMode.MESSAGE -> {
                drawFace(canvas, padLeft, faceY, faceSize, state.phase)
                val textStart = padLeft + faceSize + gap
                val centerY = pillHeight / 2f
                messagePaint.color = accent
                val y = centerY - (messagePaint.ascent() + messagePaint.descent()) / 2f
                canvas.drawText(state.message, textStart, y, messagePaint)
            }
        }
    }

    private fun pillPath(left: Float, top: Float, right: Float, bottom: Float, radius: Float): Path {
        val path = Path()
        val r = radius.coerceAtMost((bottom - top) / 2f)
        path.addRoundRect(
            RectF(left, top, right, bottom),
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r),
            Path.Direction.CW
        )
        return path
    }

    private fun drawFace(canvas: Canvas, x: Float, y: Float, size: Float, phase: PillVisualPhase) {
        val save = canvas.save()
        canvas.translate(x, y)
        val scale = size / 172f
        canvas.scale(scale, scale)
        when (phase) {
            PillVisualPhase.WARN -> drawGrimace(canvas)
            PillVisualPhase.LAST -> drawFear(canvas)
            PillVisualPhase.NORMAL -> drawCalm(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun moonBase(canvas: Canvas) {
        facePaint.color = Color.parseColor("#f6dc7e")
        canvas.drawCircle(86f, 86f, 83f, facePaint)
        faceStroke.color = Color.parseColor("#e2bd52")
        faceStroke.strokeWidth = 4f
        canvas.drawCircle(86f, 86f, 83f, faceStroke)
        facePaint.color = Color.parseColor("#ecc964")
        canvas.drawCircle(52f, 48f, 11f, facePaint)
    }

    private fun eye(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float) {
        facePaint.color = Color.parseColor("#2b2f3a")
        canvas.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), facePaint)
    }

    private fun drawCalm(canvas: Canvas) {
        moonBase(canvas)
        eye(canvas, 64f, 78f, 9f, 12f)
        eye(canvas, 108f, 78f, 9f, 12f)
        val mouth = Path().apply {
            moveTo(60f, 106f)
            cubicTo(74f, 124f, 98f, 124f, 112f, 106f)
        }
        faceStroke.color = Color.parseColor("#2b2f3a")
        faceStroke.strokeWidth = 9f
        faceStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(mouth, faceStroke)
    }

    private fun drawGrimace(canvas: Canvas) {
        moonBase(canvas)
        eye(canvas, 62f, 70f, 10f, 14f)
        eye(canvas, 110f, 70f, 10f, 14f)
        facePaint.color = Color.WHITE
        canvas.drawRoundRect(RectF(42f, 100f, 130f, 136f), 16f, 16f, facePaint)
        faceStroke.color = Color.parseColor("#2b2f3a")
        faceStroke.strokeWidth = 7f
        canvas.drawRoundRect(RectF(42f, 100f, 130f, 136f), 16f, 16f, faceStroke)
        faceStroke.strokeWidth = 5f
        canvas.drawLine(45f, 118f, 127f, 118f, faceStroke)
        canvas.drawLine(64f, 103f, 64f, 133f, faceStroke)
        canvas.drawLine(86f, 103f, 86f, 133f, faceStroke)
        canvas.drawLine(108f, 103f, 108f, 133f, faceStroke)
    }

    private fun drawFear(canvas: Canvas) {
        val rect = RectF(3f, 3f, 169f, 169f)
        val gradient = LinearGradient(3f, 3f, 3f, 169f, intArrayOf(
            Color.parseColor("#5b9be8"),
            Color.parseColor("#a9cdf2"),
            Color.parseColor("#f6dc7e"),
            Color.parseColor("#f6dc7e")
        ), floatArrayOf(0f, 0.48f, 0.62f, 1f), Shader.TileMode.CLAMP)
        facePaint.shader = gradient
        canvas.drawOval(rect, facePaint)
        facePaint.shader = null
        faceStroke.color = Color.parseColor("#e2bd52")
        faceStroke.strokeWidth = 4f
        canvas.drawOval(rect, faceStroke)
        faceStroke.color = Color.parseColor("#2b2f3a")
        faceStroke.strokeWidth = 8f
        faceStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(40f, 52f, 72f, 40f, faceStroke)
        canvas.drawLine(132f, 52f, 100f, 40f, faceStroke)
        facePaint.color = Color.WHITE
        canvas.drawOval(RectF(43f, 60f, 77f, 100f), facePaint)
        canvas.drawOval(RectF(95f, 60f, 129f, 100f), facePaint)
        faceStroke.strokeWidth = 5f
        canvas.drawOval(RectF(43f, 60f, 77f, 100f), faceStroke)
        canvas.drawOval(RectF(95f, 60f, 129f, 100f), faceStroke)
        eye(canvas, 60f, 82f, 8f, 8f)
        eye(canvas, 112f, 82f, 8f, 8f)
        facePaint.color = Color.parseColor("#2b2f3a")
        canvas.drawOval(RectF(68f, 112f, 104f, 152f), facePaint)
        facePaint.color = Color.parseColor("#e8706a")
        canvas.drawOval(RectF(75f, 132f, 97f, 148f), facePaint)
    }

    private fun drawClock(canvas: Canvas, x: Float, y: Float, size: Float) {
        val save = canvas.save()
        canvas.translate(x, y)
        val scale = size / 172f
        canvas.scale(scale, scale)
        facePaint.color = Color.parseColor("#f6dc7e")
        canvas.drawCircle(86f, 86f, 82f, facePaint)
        faceStroke.color = Color.parseColor("#2b2f3a")
        faceStroke.strokeWidth = 9f
        faceStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(86f, 86f, 82f, faceStroke)
        canvas.drawLine(86f, 18f, 86f, 32f, faceStroke)
        canvas.drawLine(86f, 140f, 86f, 154f, faceStroke)
        canvas.drawLine(18f, 86f, 32f, 86f, faceStroke)
        canvas.drawLine(140f, 86f, 154f, 86f, faceStroke)
        val calendar = Calendar.getInstance()
        val hourAngle = ((calendar.get(Calendar.HOUR) % 12) + calendar.get(Calendar.MINUTE) / 60f) * 30f
        val minuteAngle = calendar.get(Calendar.MINUTE) * 6f
        faceStroke.strokeWidth = 11f
        val hour = pointOnCircle(86f, 86f, 40f, hourAngle)
        val minute = pointOnCircle(86f, 86f, 56f, minuteAngle)
        canvas.drawLine(86f, 86f, hour.x, hour.y, faceStroke)
        canvas.drawLine(86f, 86f, minute.x, minute.y, faceStroke)
        facePaint.color = Color.parseColor("#2b2f3a")
        canvas.drawCircle(86f, 86f, 8f, facePaint)
        canvas.restoreToCount(save)
    }

    private fun pointOnCircle(cx: Float, cy: Float, radius: Float, degrees: Float): android.graphics.PointF {
        val radians = Math.toRadians((degrees - 90f).toDouble())
        return android.graphics.PointF(
            cx + radius * kotlin.math.cos(radians).toFloat(),
            cy + radius * kotlin.math.sin(radians).toFloat()
        )
    }
}
