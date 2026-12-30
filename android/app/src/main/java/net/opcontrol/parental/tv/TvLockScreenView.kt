// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.AppBlockReason
import net.opcontrol.parental.core.AppBlockRules
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockRules
import net.opcontrol.parental.core.TvLockKeyAction
import net.opcontrol.parental.core.TvAppUnlock
import net.opcontrol.parental.core.TvClockText
import net.opcontrol.parental.core.TvLockKeyRouter
import net.opcontrol.parental.core.TvLockMode
import net.opcontrol.parental.core.TvTileInfo
import net.opcontrol.parental.core.TvTileState
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant
import java.time.ZoneId
import java.util.Date

/** The app a blocked screen is about, and when its block ends by itself. */
data class TvBlockedApp(val packageName: String, val label: String, val endsUtc: Instant)

/**
 * Full TV lock overlay: one focused Parents button, the PIN wheel and the override choices.
 * It consumes every key so nothing reaches the app behind it.
 */
class TvLockScreenView(context: Context) : FrameLayout(context) {
    private val scene = TvLockSceneView(context)
    private val designLayer = FrameLayout(context)
    private val parentsButton = TvLockParentsView(context, context.getString(R.string.tv_parents))
    private val pinView: TvPinView
    private val menuLayer = FrameLayout(context)
    private var menuStatus: TextView? = null
    private var mode = TvLockMode.LOCKED
    private var hashProvider: () -> String? = { null }
    private var onOverrideApplied: (() -> Unit)? = null
    private var onBackAtLocked: (() -> Boolean)? = null
    private var content: TvLockContent? = null
    private var secureListener: ((Boolean) -> Unit)? = null
    private var secureActive = false
    private var parentFill = Color.parseColor("#4A2F20")
    private var parentStroke = Color.parseColor("#FFD98A")

    init {
        setBackgroundColor(Color.parseColor("#140D36"))
        isFocusable = true
        isFocusableInTouchMode = true
        clipChildren = false
        clipToPadding = false
        addView(scene, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pinView = TvPinView(
            context,
            hashProvider = { this.hashProvider() },
            listener = object : TvPinView.Listener {
                override fun onVerified() = showMenu()
                override fun onCancelled() = showLocked()
            }
        )
        pinView.visibility = View.GONE
        addView(pinView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        designLayer.clipChildren = false
        designLayer.clipToPadding = false
        designLayer.pivotX = 0f
        designLayer.pivotY = 0f
        designLayer.setWillNotDraw(true)
        addView(designLayer, LayoutParams(DESIGN_W, DESIGN_H))
        configureParentsButton()
        designLayer.addView(parentsButton, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, PARENTS_H, Gravity.TOP or Gravity.START).apply {
            leftMargin = PARENTS_LEFT
            topMargin = DESIGN_H - PARENTS_BOTTOM - PARENTS_H
        })
        configureMenu(null)
        menuLayer.visibility = View.GONE
        addView(menuLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val scale = minOf(w / DESIGN_W.toFloat(), h / DESIGN_H.toFloat())
        designLayer.scaleX = scale
        designLayer.scaleY = scale
        designLayer.translationX = (w - DESIGN_W * scale) / 2f
        designLayer.translationY = (h - DESIGN_H * scale) / 2f
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun configureParentsButton() {
        parentsButton.contentDescription = context.getString(R.string.parent_area_button)
        parentsButton.setOnClickListener { showPin() }
        parentsButton.setColors(parentFill, parentStroke)
    }

    private fun applyParentColors(kind: TvLockKind) {
        when (kind) {
            TvLockKind.BEDTIME, TvLockKind.DAILY -> {
                parentFill = Color.parseColor("#141A45")
                parentStroke = Color.parseColor("#FFE2A0")
            }
            else -> {
                parentFill = Color.parseColor("#4A2F20")
                parentStroke = Color.parseColor("#FFD98A")
            }
        }
        parentsButton.setColors(parentFill, parentStroke)
    }

    private fun configureMenu(app: TvBlockedApp?) {
        menuLayer.removeAllViews()
        menuLayer.setBackgroundColor(Color.parseColor("#C0140D36"))
        menuLayer.isClickable = true
        menuLayer.clipChildren = false
        menuLayer.clipToPadding = false
        clipChildren = false
        clipToPadding = false
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(dp(40), dp(32), dp(40), dp(32))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#1F1952"))
                setStroke(dp(2), Color.parseColor("#6A5BC0"))
            }
        }
        val title = TextView(context).apply {
            text = if (app != null) context.getString(R.string.tv_app_unlock_title, app.label) else context.getString(R.string.tv_parents_only)
            setTextColor(Color.parseColor("#FFF6C8"))
            textSize = 30f
            typeface = TvArt.displayFont(context)
            gravity = Gravity.CENTER
        }
        column.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val status = TextView(context).apply {
            setTextColor(Color.parseColor("#FFB3A7"))
            textSize = 16f
            typeface = TvArt.bodyFont(context)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(8))
            visibility = View.GONE
        }
        menuStatus = status
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (app != null) {
            for ((label, minutes) in listOf(
                R.string.tv_app_unlock_15 to 15,
                R.string.tv_app_unlock_30 to 30,
                R.string.tv_app_unlock_60 to 60
            )) {
                column.addView(menuButton(context.getString(label), primary = false) { applyAppTime(app, minutes) }, menuButtonParams())
            }
            val end = DateFormat.getTimeFormat(context).format(Date.from(app.endsUtc))
            column.addView(menuButton(context.getString(R.string.tv_app_unlock_until, end), primary = true) {
                applyAppTime(app, TvAppUnlock.minutesUntil(app.endsUtc, Instant.now()))
            }, menuButtonParams())
        } else {
            column.addView(menuButton(context.getString(R.string.tv_override_unlock), primary = true) {
                applyOverride("unlock-until-next", null)
            }, menuButtonParams())
            column.addView(menuButton(context.getString(R.string.tv_override_bonus_15), primary = false) {
                applyOverride("bonus", 15)
            }, menuButtonParams())
            column.addView(menuButton(context.getString(R.string.tv_override_bonus_30), primary = false) {
                applyOverride("bonus", 30)
            }, menuButtonParams())
            column.addView(menuButton(context.getString(R.string.tv_override_bonus_60), primary = false) {
                applyOverride("bonus", 60)
            }, menuButtonParams())
        }
        column.addView(menuButton(context.getString(R.string.tv_override_cancel), primary = false) {
            showLocked()
        }, menuButtonParams())
        val container = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(40), dp(24), dp(40), dp(24))
            addView(column, LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        menuLayer.addView(container, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun menuButtonParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
            topMargin = dp(8)
        }

    private fun menuButton(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 20f
            typeface = TvArt.displayFont(context)
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = label
            setTextColor(Color.parseColor(if (primary) "#FFF6C8" else "#F4F1FF"))
            TvFocus.attach(
                view = this,
                radiusDp = 28,
                normalFill = Color.parseColor(if (primary) "#3A2F7A" else "#2A2160"),
                normalStroke = Color.parseColor(if (primary) "#F6DC7E" else "#5A4BB0"),
                focusedFill = Color.parseColor("#FFD84D"),
                focusedStroke = Color.parseColor("#FFF6C8"),
                strokeDp = 2,
                focusedStrokeDp = 3,
                scale = TvFocus.PARENT_SCALE,
                applyText = { focused -> setTextColor(if (focused) Color.parseColor("#1B1442") else if (primary) Color.parseColor("#FFF6C8") else Color.parseColor("#F4F1FF")) }
            )
            setOnClickListener { onClick() }
        }
    }

    /** With [app] the parent choices give time to that app; without it they unlock the whole TV. */
    fun show(content: TvLockContent, hashProvider: () -> String?, app: TvBlockedApp? = null, onOverrideApplied: () -> Unit) {
        this.content = content
        configureMenu(app)
        applyParentColors(content.kind)
        this.hashProvider = hashProvider
        this.onOverrideApplied = onOverrideApplied
        scene.content = content
        scene.resume()
        showLocked()
    }

    fun updateContent(content: TvLockContent) {
        val kindChanged = this.content?.kind != content.kind
        this.content = content
        if (kindChanged) applyParentColors(content.kind)
        scene.content = content
    }

    fun updateClock(clock: String) {
        val current = content ?: return
        if (current.clock == clock) return
        val updated = current.copy(clock = clock)
        content = updated
        scene.content = updated
    }

    /** Lets the Home blocked screen return to Home on Back. Global locks leave it null. */
    fun setOnBackAtLocked(callback: (() -> Boolean)?) {
        onBackAtLocked = callback
    }

    fun setSecureModeListener(listener: ((Boolean) -> Unit)?) {
        secureListener = listener
        listener?.invoke(secureActive)
    }

    private fun setSecure(secure: Boolean) {
        if (secureActive == secure) return
        secureActive = secure
        secureListener?.invoke(secure)
    }

    private fun showLocked() {
        mode = TvLockMode.LOCKED
        setSecure(false)
        menuLayer.visibility = View.GONE
        menuStatus?.visibility = View.GONE
        pinView.visibility = View.GONE
        scene.visibility = View.VISIBLE
        designLayer.visibility = View.VISIBLE
        parentsButton.requestFocus()
        invalidate()
    }

    private fun showPin() {
        mode = TvLockMode.PIN
        setSecure(true)
        scene.visibility = View.GONE
        designLayer.visibility = View.GONE
        menuLayer.visibility = View.GONE
        pinView.visibility = View.VISIBLE
        pinView.requestFocus()
        invalidate()
    }

    private fun showMenu() {
        mode = TvLockMode.MENU
        setSecure(true)
        scene.visibility = View.VISIBLE
        designLayer.visibility = View.GONE
        pinView.visibility = View.GONE
        menuLayer.visibility = View.VISIBLE
        menuButtons().firstOrNull()?.requestFocus()
        invalidate()
    }

    private fun menuButtons(): List<View> {
        val column = (menuLayer.getChildAt(0) as? FrameLayout)?.getChildAt(0) as? LinearLayout ?: return emptyList()
        return (0 until column.childCount).map { column.getChildAt(it) }.filter { it.isFocusable }
    }

    private fun applyAppTime(app: TvBlockedApp, minutes: Int) {
        val applied = try {
            AppRepository.applyAppTime(app.packageName, minutes)
        } catch (_: Exception) {
            false
        }
        if (applied) {
            onOverrideApplied?.invoke()
        } else {
            menuStatus?.text = context.getString(R.string.tv_time_override_failed)
            menuStatus?.visibility = View.VISIBLE
        }
    }

    private fun applyOverride(option: String, minutes: Int?) {
        val result = try {
            AppRepository.applyLockOverride(option, minutes)
        } catch (_: Exception) {
            null
        }
        if (result == null) {
            val status = menuStatus
            status?.text = context.getString(R.string.tv_time_override_failed)
            status?.visibility = View.VISIBLE
            return
        }
        if (option == "bonus" || (result.isLocked == false)) {
            onOverrideApplied?.invoke()
        } else {
            val status = menuStatus
            status?.text = context.getString(R.string.tv_time_override_failed)
            status?.visibility = View.VISIBLE
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = TvLockKeyRouter.action(mode, event.keyCode)
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (action) {
                TvLockKeyAction.CONSUME -> {
                    if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                        val handler = onBackAtLocked
                        if (handler != null && handler()) return true
                    }
                    return true
                }
                TvLockKeyAction.OPEN_PIN -> {
                    showPin()
                    return true
                }
                TvLockKeyAction.BACK_TO_LOCKED -> {
                    if (mode == TvLockMode.PIN) pinView.abandonEntry()
                    showLocked()
                    return true
                }
                else -> Unit
            }
        } else if (action == TvLockKeyAction.CONSUME) {
            return true
        }
        if (mode == TvLockMode.MENU && event.action == KeyEvent.ACTION_DOWN) {
            val buttons = menuButtons()
            val next = TvLockKeyRouter.menuStep(event.keyCode, buttons.indexOfFirst { it.isFocused }, buttons.size)
            if (next != null) {
                buttons[next].requestFocus()
                return true
            }
        }
        val handled = super.dispatchKeyEvent(event)
        if (handled) return true
        if (mode == TvLockMode.LOCKED && action == TvLockKeyAction.OPEN_PIN) {
            return true
        }
        return TvLockKeyRouter.consumeUnhandled(mode, event.keyCode)
    }

    fun releaseBitmaps() {
        try {
            pinView.abandonEntry()
        } catch (_: Exception) {
        }
        scene.releaseBitmaps()
    }

    override fun onDetachedFromWindow() {
        releaseBitmaps()
        parentsButton.stopPulse()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val DESIGN_W = 1280
        private const val DESIGN_H = 720
        private const val PARENTS_LEFT = 64
        private const val PARENTS_BOTTOM = 40
        private const val PARENTS_H = 56
    }
}

/** Parents button drawn in the 1280x720 design space: 64 left, 40 bottom, 56 high, icon 24, weight 800. */
class TvLockParentsView(context: Context, private val label: String) : View(context) {
    private var fillColor = Color.parseColor("#4A2F20")
    private var strokeColor = Color.parseColor("#FFD98A")
    private var focusedLook = false
    private var glowAlpha = 0.6f
    private var pulse: ValueAnimator? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f
        typeface = TvArt.bodyFont(context, 800)
        TvArt.applyWeight(this, 800)
    }
    private val glowPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val glowRect = RectF()
    private val iconPath = Path()
    private val labelWidth = textPaint.measureText(label)
    private val desiredWidth = kotlin.math.ceil(24f + 24f + 10f + labelWidth + 24f).toInt()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
    }

    fun setColors(fill: Int, stroke: Int) {
        fillColor = fill
        strokeColor = stroke
        invalidate()
    }

    fun stopPulse() {
        pulse?.cancel()
        pulse = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(desiredWidth, widthMeasureSpec)
        val h = resolveSize(56, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        focusedLook = gainFocus
        TvFocus.animateScale(this, gainFocus, TvFocus.PARENT_SCALE)
        stopPulse()
        if (gainFocus && TvFocus.animationsEnabled(context)) {
            pulse = ValueAnimator.ofFloat(TvFocus.PULSE_MIN, TvFocus.PULSE_MAX).apply {
                duration = TvFocus.PULSE_MS
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    glowAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            glowAlpha = 0.6f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        if (focusedLook) {
            glowPaint.alpha = (glowAlpha.coerceIn(0f, 1f) * 255f).toInt()
            glowRect.set(-26f, -26f, w + 26f, h + 26f)
            canvas.drawBitmap(TvFocus.glowBitmap(context), null, glowRect, glowPaint)
        }
        fillPaint.color = if (focusedLook) Color.parseColor("#FFD84D") else fillColor
        strokePaint.color = if (focusedLook) Color.parseColor("#FFF6C8") else strokeColor
        canvas.drawRoundRect(0f, 0f, w, h, r, r, fillPaint)
        canvas.drawRoundRect(1.5f, 1.5f, w - 1.5f, h - 1.5f, r - 1.5f, r - 1.5f, strokePaint)
        val ink = if (focusedLook) Color.parseColor("#1B1442") else Color.parseColor("#FFFFFF")
        textPaint.color = ink
        iconPaint.color = ink
        val iconLeft = 24f
        val iconTop = (h - 24f) / 2f
        canvas.save()
        canvas.translate(iconLeft, iconTop)
        canvas.scale(24f / 28f, 24f / 28f)
        iconPath.reset()
        iconPath.addRect(6f, 13f, 22f, 24f, Path.Direction.CW)
        iconPath.moveTo(9f, 13f)
        iconPath.lineTo(9f, 9f)
        iconPath.cubicTo(9f, 3.5f, 19f, 3.5f, 19f, 9f)
        iconPath.lineTo(19f, 13f)
        canvas.drawPath(iconPath, iconPaint)
        canvas.restore()
        val baseline = (h - textPaint.ascent() - textPaint.descent()) / 2f
        canvas.drawText(label, 24f + 24f + 10f, baseline, textPaint)
    }
}

/** Builds the text and art kind for the wide TV lock overlays. */
object TvLockContentFactory {
    fun forGlobalLock(
        context: Context,
        state: DeviceStateDto?,
        result: LockEngineResult,
        now: Instant = Instant.now()
    ): TvLockContent {
        val clock = TvClockText.format(now.toEpochMilli(), DateFormat.is24HourFormat(context))
        return when (result.reason) {
            LockEngineReason.SCHEDULE -> {
                val zone = ZoneId.systemDefault()
                val active = state?.let { LockRules.activeSchedule(it.schedules.orEmpty(), zone, now) }
                val end = result.endsUtc
                val sameDay = end != null && end.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
                val startsBeforeEvening = (active?.startMinutes ?: (20 * 60)) < 18 * 60
                val endTime = end?.let { DateFormat.getTimeFormat(context).format(Date.from(it)) }
                if (sameDay && startsBeforeEvening && endTime != null) {
                    TvLockContent(
                        kind = TvLockKind.BREAK,
                        title = context.getString(R.string.tv_lock_break_title),
                        subtitle = context.getString(R.string.tv_back_at, endTime),
                        clock = clock
                    )
                } else {
                    val lines = ArrayList<String>()
                    if (endTime != null) lines.add(context.getString(R.string.tv_bedtime_wakes_line, endTime))
                    else lines.add(context.getString(R.string.tv_bedtime_simple))
                    val child = state?.childName?.trim().orEmpty()
                    lines.add(
                        if (child.isNotEmpty()) context.getString(R.string.tv_good_night, child)
                        else context.getString(R.string.tv_good_night_plain)
                    )
                    TvLockContent(
                        kind = TvLockKind.BEDTIME,
                        title = context.getString(R.string.tv_bedtime_title),
                        subtitle = lines.joinToString("\n"),
                        clock = clock,
                        childName = child.ifEmpty { null }
                    )
                }
            }
            LockEngineReason.DAILY_LIMIT -> TvLockContent(
                kind = TvLockKind.DAILY,
                title = context.getString(R.string.tv_daily_title),
                subtitle = context.getString(R.string.tv_daily_body),
                clock = clock
            )
            LockEngineReason.LOCK_NOW, LockEngineReason.NONE -> {
                val parent = state?.parentDisplayName?.trim().orEmpty()
                val lines = ArrayList<String>()
                if (parent.isNotEmpty()) lines.add(context.getString(R.string.tv_locked_by, parent))
                lines.add(context.getString(R.string.tv_ask_parent_unlock))
                TvLockContent(
                    kind = TvLockKind.BREAK,
                    title = context.getString(R.string.tv_lock_break_title),
                    subtitle = lines.joinToString("\n"),
                    clock = clock
                )
            }
        }
    }

    fun forBlockedApp(
        context: Context,
        state: DeviceStateDto?,
        packageName: String,
        appLabel: String,
        tile: TvTileInfo,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): TvLockContent {
        val clock = TvClockText.format(now.toEpochMilli(), DateFormat.is24HourFormat(context))
        val decision = AppBlockRules.evaluate(state, packageName, now, zone)
        val kind = when (tile.state) {
            TvTileState.USED_UP -> TvLockKind.BLOCKED_USED_UP
            TvTileState.SCHEDULED -> TvLockKind.BLOCKED_SCHEDULED
            TvTileState.BLOCKED -> TvLockKind.BLOCKED_RULE
            else -> if (decision.reason == AppBlockReason.TIME_LIMIT) TvLockKind.BLOCKED_USED_UP else TvLockKind.BLOCKED_RULE
        }
        val title = when (kind) {
            TvLockKind.BLOCKED_USED_UP -> context.getString(R.string.tv_blocked_used_title)
            else -> context.getString(R.string.tv_blocked_title)
        }
        val subtitle = when (kind) {
            TvLockKind.BLOCKED_USED_UP -> context.getString(R.string.tv_blocked_used_body, appLabel) + "\n" +
                context.getString(R.string.tv_ask_parent_unlock)
            TvLockKind.BLOCKED_SCHEDULED -> {
                val opens = tile.opensAtUtc?.let { DateFormat.getTimeFormat(context).format(Date.from(it)) }
                    ?: decision.scheduleName.orEmpty()
                val line = if (opens.isNotBlank()) context.getString(R.string.tv_blocked_schedule_body, appLabel, opens)
                else context.getString(R.string.tv_blocked_app_body, appLabel)
                line + "\n" + context.getString(R.string.tv_ask_parent_unlock)
            }
            else -> context.getString(R.string.tv_blocked_app_body, appLabel) + "\n" +
                context.getString(R.string.tv_ask_parent_unlock)
        }
        val icon = TvInstalledApps.icon(context, packageName)
        return TvLockContent(
            kind = kind,
            title = title,
            subtitle = subtitle,
            clock = clock,
            appLabel = appLabel,
            appIcon = icon,
            info = tile
        )
    }
}
