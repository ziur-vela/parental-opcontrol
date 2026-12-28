// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.ui.AppLanguage

enum class BlockOverlayKind {
    APP_BLOCKED,
    TIME_LIMIT,
    TAMPER
}

/**
 * Full-screen accessibility overlay for blocked apps, per-app time limits and
 * the uninstall tamper warning. Same window type and Luna look as the lock overlay.
 */
class BlockOverlayController(
    private val context: Context,
    private val onHome: () -> Unit,
    private val onAskParent: () -> Unit
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    /** Package shown on the shop sign; set before rendering a blocked app. */
    var blockedPackage: String? = null
    private var root: FrameLayout? = null
    private var contentColumn: LinearLayout? = null
    private var bottomInset = 0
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
        val key = "${kind.name}|${label.orEmpty()}|${blockedPackage.orEmpty()}"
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
            setOnApplyWindowInsetsListener { _, insets ->
                val bottom = readBottomInset(insets)
                if (bottom != bottomInset) {
                    bottomInset = bottom
                    contentColumn?.setPadding(dp(24), dp(24), dp(24), dp(20) + maxOf(bottom, dp(24)))
                }
                insets
            }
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
        UprightOverlay.apply(context, params)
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
        val container = root ?: return
        if (!attached) return
        val ctx = localized()
        val appName = label?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.app_unknown_name)
        val sceneKind = when (kind) {
            BlockOverlayKind.APP_BLOCKED -> BlockedSceneKind.APP
            BlockOverlayKind.TIME_LIMIT -> BlockedSceneKind.TIME_LIMIT
            BlockOverlayKind.TAMPER -> BlockedSceneKind.PROTECTED
        }
        val (titleText, bodyText) = when (kind) {
            BlockOverlayKind.APP_BLOCKED ->
                ctx.getString(R.string.block_title_app) to ctx.getString(R.string.block_body_app, appName)
            BlockOverlayKind.TIME_LIMIT ->
                ctx.getString(R.string.block_title_time) to ctx.getString(R.string.block_body_time, appName)
            BlockOverlayKind.TAMPER -> ctx.getString(R.string.block_title_parent) to ctx.getString(
                if (label == "location") R.string.tamper_location_body else R.string.tamper_remove_body
            )
        }

        container.removeAllViews()
        val icon = if (kind == BlockOverlayKind.TAMPER) null else appIcon()
        container.addView(BlockedSceneView(ctx, sceneKind, icon), FrameLayout.LayoutParams(MATCH, MATCH))
        container.addView(View(ctx).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT,
                    Color.TRANSPARENT, BG, BG, BG
                )
            )
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(20) + maxOf(bottomInset, dp(24)))
        }
        contentColumn = column
        column.addView(textView(ctx, titleText, 29f, TEXT, font(R.font.fredoka, Typeface.DEFAULT_BOLD), true), marginParams())
        column.addView(textView(ctx, bodyText, 16f, PALE, font(R.font.nunito, Typeface.DEFAULT), false), marginParams(top = 8, bottom = 18))
        if (kind != BlockOverlayKind.TAMPER) {
            column.addView(actionButton(ctx, ctx.getString(R.string.block_ask_parent), true) { onAskParent() }, marginParams(bottom = 10))
        }
        column.addView(
            actionButton(ctx, ctx.getString(R.string.app_blocked_home), kind == BlockOverlayKind.TAMPER) { onHome() },
            marginParams()
        )
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        scroll.addView(column, FrameLayout.LayoutParams(MATCH, WRAP))
        container.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        container.requestApplyInsets()
    }

    private fun appIcon(): Drawable? {
        val pkg = blockedPackage ?: return null
        return try {
            context.packageManager.getApplicationIcon(pkg)
        } catch (_: Exception) {
            null
        }
    }

    private fun font(id: Int, fallback: Typeface): Typeface = try {
        context.resources.getFont(id)
    } catch (_: Exception) {
        fallback
    }

    @Suppress("DEPRECATION")
    private fun readBottomInset(insets: WindowInsets): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.systemBars()).bottom
        } else {
            insets.systemWindowInsetBottom
        }

    private fun textView(ctx: Context, text: String, sizeSp: Float, color: Int, face: Typeface, bold: Boolean): TextView =
        TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            gravity = Gravity.CENTER
            typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face
            if (!bold) fontVariationSettings = "'wght' 600"
        }

    private fun actionButton(ctx: Context, label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(if (primary) DEEP_INK else TEXT)
            typeface = font(R.font.nunito, Typeface.DEFAULT)
            fontVariationSettings = "'wght' 800"
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(26).toFloat()
                setColor(if (primary) GOLD else 0xCC141A38.toInt())
                if (!primary) setStroke(dp(2).coerceAtLeast(1), OUTLINE)
            }
            minHeight = dp(52)
            minimumHeight = dp(52)
            setPadding(dp(22), dp(8), dp(22), dp(8))
            stateListAnimator = null
            setOnClickListener { onClick() }
        }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(0, dp(top), 0, dp(bottom))
        }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    companion object {
        private const val TAG = "OpControlBlockOverlay"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val BG = 0xFF141A38.toInt()
        private const val OUTLINE = 0xFF9AA6E8.toInt()
        private const val GOLD = 0xFFF6DC7E.toInt()
        private const val DEEP_INK = 0xFF23241C.toInt()
        private const val TEXT = 0xFFFFFFFF.toInt()
        private const val PALE = 0xFFDFE3FF.toInt()
    }
}
