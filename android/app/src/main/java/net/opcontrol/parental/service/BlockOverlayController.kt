// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.ui.AppLanguage

enum class BlockOverlayKind {
    APP_BLOCKED,
    TIME_LIMIT,
    TAMPER
}

/**
 * Full-screen accessibility overlay for blocked apps, per-app time limits and
 * the uninstall tamper warning. Same window type and styling as the lock overlay.
 */
class BlockOverlayController(
    private val context: Context,
    private val onHome: () -> Unit
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var root: FrameLayout? = null
    private var attached = false
    private var currentKey: String? = null
    private var lastLanguage: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var autoHideRunnable: Runnable? = null

    fun render(
        kind: BlockOverlayKind,
        label: String?,
        shouldShow: Boolean,
        forceReattach: Boolean = false,
        autoHideMs: Long? = null
    ) {
        if (!shouldShow) {
            hide()
            return
        }
        ensureRoot()
        val language = AppRepository.deviceState.value?.language ?: ""
        val languageChanged = language != lastLanguage
        lastLanguage = language
        val key = "${kind.name}|${label.orEmpty()}"
        if (!attached) {
            currentKey = key
            attach()
            rebuild(kind, label)
        } else {
            if (forceReattach) reattach()
            if (key != currentKey || languageChanged) {
                currentKey = key
                rebuild(kind, label)
            }
        }
        cancelAutoHide()
        if (autoHideMs != null && autoHideMs > 0) {
            val runnable = Runnable { hide() }
            autoHideRunnable = runnable
            handler.postDelayed(runnable, autoHideMs)
        }
    }

    private fun cancelAutoHide() {
        autoHideRunnable?.let { handler.removeCallbacks(it) }
        autoHideRunnable = null
    }

    fun hide() {
        cancelAutoHide()
        if (attached) {
            try {
                root?.let { windowManager.removeView(it) }
            } catch (_: Exception) {
            }
        }
        attached = false
        currentKey = null
        lastLanguage = null
    }

    private fun ensureRoot() {
        if (root != null) return
        root = FrameLayout(context).apply {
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
            Log.w(TAG, "Could not add block overlay", ex)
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
            Log.w(TAG, "Could not reassert block overlay", ex)
        }
    }

    private fun localized(): Context =
        AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)

    private fun rebuild(kind: BlockOverlayKind, label: String?) {
        if (!attached) return
        val ctx = localized()
        val column = newColumn(ctx)
        val (titleText, bodyText) = when (kind) {
            BlockOverlayKind.APP_BLOCKED -> ctx.getString(R.string.app_blocked_title) to
                ctx.getString(R.string.app_blocked_body)
            BlockOverlayKind.TIME_LIMIT -> ctx.getString(
                R.string.app_time_limit_title,
                label?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.app_unknown_name)
            ) to ctx.getString(R.string.app_time_limit_body)
            BlockOverlayKind.TAMPER -> if (label == "location") {
                ctx.getString(R.string.tamper_location_title) to ctx.getString(R.string.tamper_location_body)
            } else {
                ctx.getString(R.string.tamper_remove_title) to ctx.getString(R.string.tamper_remove_body)
            }
        }
        column.addView(textView(ctx, titleText, 42f, TEXT, true))
        column.addView(textView(ctx, bodyText, 22f, MINT, false), marginParams(top = 18))
        if (!label.isNullOrBlank() && kind == BlockOverlayKind.APP_BLOCKED) {
            column.addView(textView(ctx, label, 20f, PALE, false), marginParams(top = 12))
        }
        column.addView(space(36))
        column.addView(actionButton(ctx, ctx.getString(R.string.app_blocked_home), true) {
            onHome()
        }, widthParams())
    }

    private fun newColumn(ctx: Context): LinearLayout {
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

    private fun textView(ctx: Context, text: String, sizeSp: Float, color: Int, bold: Boolean): TextView {
        return TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            gravity = Gravity.CENTER
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    private fun actionButton(ctx: Context, label: String, primary: Boolean, onClick: () -> Unit): Button {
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

    private fun space(dpValue: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(dpValue))
    }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(0, dp(top), 0, dp(bottom))
        }

    private fun widthParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(2), 0, dp(2)) }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    companion object {
        private const val TAG = "OpControlBlockOverlay"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val BG = 0xFF0B1026.toInt()
        private const val SURFACE_VARIANT = 0xFF1E2952.toInt()
        private const val OUTLINE = 0xFF334170.toInt()
        private const val PRIMARY = 0xFF8FB4FF.toInt()
        private const val TEXT = 0xFFEDF2FF.toInt()
        private const val PALE = 0xFFC8EADF.toInt()
        private const val MINT = 0xFF7EE8C4.toInt()
    }
}
