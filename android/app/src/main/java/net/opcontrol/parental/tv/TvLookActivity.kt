// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.storage.AppRepository

/** Look: themes, own picture and the Home toggles. Behind the parent PIN. */
class TvLookActivity : TvParentActivity() {
    private lateinit var content: LinearLayout
    private var message: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (aborted) return
        AppRepository.init(applicationContext)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1B1442"))
            setPadding(dp(64), dp(52), dp(64), dp(40))
            clipChildren = false
            clipToPadding = false
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val scroll = ScrollView(this).apply {
            addView(column)
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content = column
        setContentView(root)
        rebuild()
    }

    private fun dp(value: Int): Int = TvUi.dp(this, value)

    private fun rebuild() {
        content.removeAllViews()
        val config = TvConfigStore(applicationContext).load()
        content.addView(TvUi.text(this, getString(R.string.tv_look_title), 32f, TvUi.TEXT, display = true))
        content.addView(TvUi.text(this, getString(R.string.tv_look_subtitle), 19f, TvUi.MUTED).apply {
            setPadding(0, dp(4), 0, dp(16))
        })
        val cards = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val themes = listOf(
            Triple(TvHomeConfig.THEME_SPACE, getString(R.string.tv_look_space), null as String?),
            Triple(TvHomeConfig.THEME_TREEHOUSE, getString(R.string.tv_look_treehouse), null),
            Triple(TvHomeConfig.THEME_PICTURE, getString(R.string.tv_look_my_picture), config.customWallpaperUri),
            Triple(TvHomeConfig.THEME_SHOW, getString(R.string.tv_look_show), TvFolderPictures.list(this).firstOrNull())
        )
        var focusCard: View? = null
        for ((theme, label, uri) in themes) {
            val card = TvThemeCardView(this).apply {
                // The picture show card previews its first picture.
                this.theme = if (theme == TvHomeConfig.THEME_SHOW && uri != null) TvHomeConfig.THEME_PICTURE else theme
                this.wallpaperUri = uri
                this.label = label
                this.isSelectedCard = config.theme == theme
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                contentDescription = label
                setOnClickListener { chooseTheme(theme, config) }
            }
            if (config.theme == theme || focusCard == null) focusCard = card
            cards.addView(card, LinearLayout.LayoutParams(dp(248), dp(168)).apply {
                marginEnd = dp(28)
            })
        }
        content.addView(cards, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        message?.let { msg ->
            content.addView(TvUi.text(this, msg, 15f, TvUi.RED).apply {
                setPadding(0, dp(8), 0, 0)
            })
        }
        content.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)))
        if (config.theme == TvHomeConfig.THEME_SHOW) {
            packageManager.getLeanbackLaunchIntentForPackage(TvFolderPictures.SOFADROP_PACKAGE)?.let { intent ->
                content.addView(toggleRow(getString(R.string.tv_look_sofadrop), null) {
                    try {
                        startParentChild(intent, REQUEST_SOFADROP)
                    } catch (_: Exception) {
                    }
                }, toggleParams())
            }
        }
        var focusToggle: View? = null
        focusToggle = toggleRow(getString(R.string.tv_look_moving), config.movingBackground) {
            update { it.copy(movingBackground = !it.movingBackground) }
        }
        content.addView(focusToggle, toggleParams())
        content.addView(toggleRow(getString(R.string.tv_look_clock), config.showClock) {
            update { it.copy(showClock = !it.showClock) }
        }, toggleParams())
        content.addView(toggleRow(getString(R.string.tv_look_time_left), config.showTimeLeft) {
            update { it.copy(showTimeLeft = !it.showTimeLeft) }
        }, toggleParams())
        content.addView(toggleRow(getString(R.string.tv_look_app_names), config.showAppNames) {
            update { it.copy(showAppNames = !it.showAppNames) }
        }, toggleParams())
        content.addView(toggleRow(getString(R.string.tv_look_sounds), config.sounds) {
            update { it.copy(sounds = !it.sounds) }
        }, toggleParams())
        content.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)))
        val again = refocusLabel
        refocusLabel = null
        content.post {
            val same = again?.let { label -> (0 until content.childCount).map(content::getChildAt).firstOrNull { it.tag == label } }
            (same ?: focusCard ?: focusToggle)?.requestFocus()
        }
    }

    private fun toggleParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) }

    private var refocusLabel: String? = null

    /** [value] null is a plain button instead of a switch. */
    private fun toggleRow(label: String, value: Boolean?, onClick: () -> Unit): TextView {
        val state = if (value == null) "" else getString(if (value) R.string.tv_switch_on else R.string.tv_switch_off)
        val row = TextView(this).apply {
            text = if (value == null) label else "$label    ·    $state"
            tag = label
            textSize = 20f
            typeface = TvArt.bodyFont(this@TvLookActivity, 700)
            TvUi.applyWeight(this, 700)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            isClickable = true
            contentDescription = "$label $state".trim()
            setOnClickListener {
                refocusLabel = label
                onClick()
            }
            TvFocus.attach(
                view = this,
                radiusDp = 20,
                normalFill = Color.parseColor("#231A57"),
                normalStroke = Color.TRANSPARENT,
                focusedFill = TvUi.GOLD,
                focusedStroke = Color.parseColor("#FFF6C8"),
                strokeDp = 2,
                focusedStrokeDp = 3,
                scale = TvFocus.PARENT_SCALE,
                applyText = { focused -> setTextColor(if (focused) TvUi.INK else TvUi.TEXT) }
            )
        }
        return row
    }

    private fun chooseTheme(theme: String, config: TvHomeConfig) {
        // Opens the pictures again when it is already in use, to change it for another one.
        if (theme == TvHomeConfig.THEME_PICTURE && (config.customWallpaperUri.isNullOrBlank() || config.theme == theme)) {
            pickWallpaper()
            return
        }
        if (theme == TvHomeConfig.THEME_SHOW && !TvFolderPictures.allowed(this)) {
            showAsked = true
            requestPermissions(arrayOf(TvFolderPictures.permission), REQUEST_READ_PICTURES)
            return
        }
        if (theme == TvHomeConfig.THEME_SHOW) {
            usePictureShow()
            return
        }
        update { it.copy(theme = theme) }
    }

    private var showAsked = false

    /** Some TVs bring the screen back without delivering the answer to the question. */
    override fun onResume() {
        super.onResume()
        if (aborted || !showAsked) return
        if (TvFolderPictures.allowed(this)) usePictureShow()
    }

    private fun usePictureShow() {
        showAsked = false
        val empty = TvFolderPictures.list(this).isEmpty()
        TvConfigStore(applicationContext).update { it.copy(theme = TvHomeConfig.THEME_SHOW) }
        message = if (empty) getString(R.string.tv_look_show_empty) else null
        rebuild()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (aborted || requestCode != REQUEST_READ_PICTURES || !showAsked) return
        if (TvFolderPictures.allowed(this)) {
            usePictureShow()
        } else {
            showAsked = false
            message = getString(R.string.tv_look_show_denied)
            rebuild()
        }
    }

    private fun pickWallpaper() {
        startParentChild(TvPicturePickerActivity.intent(this), REQUEST_PICK_WALLPAPER)
    }

    private fun update(block: (TvHomeConfig) -> TvHomeConfig) {
        message = null
        TvConfigStore(applicationContext).update(block)
        rebuild()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (aborted) return
        if (requestCode == REQUEST_PICK_WALLPAPER && resultCode == RESULT_OK) {
            val uri = TvPicturePickerActivity.takePicked()
            if (uri != null) {
                update { it.copy(theme = TvHomeConfig.THEME_PICTURE, customWallpaperUri = uri) }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (aborted) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
            finishParentChild(RESULT_OK)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val REQUEST_PICK_WALLPAPER = 311
        private const val REQUEST_READ_PICTURES = 312
        private const val REQUEST_SOFADROP = 313
    }
}

/** Theme preview card with its label and focus ring. */
class TvThemeCardView(context: Context) : View(context) {
    var theme: String = TvHomeConfig.THEME_SPACE
        set(value) {
            field = value
            renderer.prepare(context, TvHomeConfig(theme = value, customWallpaperUri = wallpaperUri), width, height)
            invalidate()
        }
    var wallpaperUri: String? = null
        set(value) {
            field = value
            renderer.prepare(context, TvHomeConfig(theme = theme, customWallpaperUri = value), width, height)
            invalidate()
        }
    var label: String = ""
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }
    var isSelectedCard: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    private val renderer = TvBackgroundRenderer()
    private var glowAlpha = 0.6f
    private var pulse: android.animation.ValueAnimator? = null

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        renderer.prepare(context, TvHomeConfig(theme = theme, customWallpaperUri = wallpaperUri), w, h)
    }

    override fun onDetachedFromWindow() {
        pulse?.cancel()
        pulse = null
        renderer.release()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val previewH = h - TvUi.dp(context, 28)
        val radius = TvUi.dp(context, 16).toFloat()
        if (isFocused) {
            val pad = TvUi.dp(context, 12).toFloat()
            val glowRect = android.graphics.RectF(-pad, -pad, w + pad, previewH + pad)
            TvFocus.drawNinePatch(canvas, TvFocus.glowBitmap(context), glowRect, (glowAlpha * 255f).toInt(), TvUi.dp(context, 9).toFloat())
            val shadowRect = android.graphics.RectF(-1f, 2f, w + 1f, previewH + TvUi.dp(context, 7).toFloat())
            TvFocus.drawNinePatch(canvas, TvFocus.shadowBitmap(), shadowRect, 100, TvUi.dp(context, 8).toFloat())
        }
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply {
            addRoundRect(android.graphics.RectF(0f, 0f, w, previewH), radius, radius, android.graphics.Path.Direction.CW)
        })
        renderer.draw(canvas, w, previewH, 0f, false)
        if (theme == TvHomeConfig.THEME_SHOW) drawPictureStack(canvas, w, previewH)
        canvas.restore()
        val border = if (isSelectedCard) 0xFFFFD84D.toInt() else if (isFocused) 0xFFFFF6C8.toInt() else 0x556A5BC0
        canvas.drawRoundRect(android.graphics.RectF(0f, 0f, w, previewH), radius, radius, TvArt.stroke(border, TvUi.dp(context, if (isFocused || isSelectedCard) 3 else 2).toFloat()))
        if (isFocused) {
            val gap = TvUi.dp(context, 4).toFloat()
            val frame = TvUi.dp(context, 6).toFloat()
            val yellowRect = android.graphics.RectF(-gap - frame / 2f, -gap - frame / 2f, w + gap + frame / 2f, previewH + gap + frame / 2f)
            canvas.drawRoundRect(yellowRect, radius + gap + frame / 2f, radius + gap + frame / 2f, TvArt.stroke(0xFFFFD84D.toInt(), frame))
            val darkRect = android.graphics.RectF(-gap / 2f, -gap / 2f, w + gap / 2f, previewH + gap / 2f)
            canvas.drawRoundRect(darkRect, radius + gap / 2f, radius + gap / 2f, TvArt.stroke(0xFF140D36.toInt(), gap))
        }
        val paint = TvArt.textPaint(
            context,
            if (isSelectedCard) 0xFFFFF6C8.toInt() else 0xFFF4F1FF.toInt(),
            19f * context.resources.displayMetrics.scaledDensity,
            display = false
        )
        canvas.drawText(label, TvUi.dp(context, 2).toFloat(), h - TvUi.dp(context, 4).toFloat(), paint)
    }

    /** Stands for the picture show until the folder has a picture to preview. */
    private fun drawPictureStack(canvas: Canvas, w: Float, h: Float) {
        val pw = w * 0.42f
        val ph = pw * 9f / 16f
        val colors = intArrayOf(0xFFFFB547.toInt(), 0xFF3DDC97.toInt(), 0xFF5B8CFF.toInt())
        for (i in 0..2) {
            val x = w / 2f - pw / 2f + (i - 1) * pw * 0.28f
            val y = h / 2f - ph / 2f + (1 - i) * ph * 0.16f
            val box = android.graphics.RectF(x, y, x + pw, y + ph)
            val r = ph * 0.14f
            canvas.drawRoundRect(box, r, r, TvArt.fill(colors[i]))
            canvas.drawRoundRect(box, r, r, TvArt.stroke(0xFFF4F1FF.toInt(), ph * 0.06f))
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        TvFocus.animateScale(this, gainFocus, TvFocus.PARENT_SCALE)
        pulse?.cancel()
        pulse = null
        if (gainFocus && TvFocus.animationsEnabled(context)) {
            pulse = android.animation.ValueAnimator.ofFloat(TvFocus.PULSE_MIN, TvFocus.PULSE_MAX).apply {
                duration = TvFocus.PULSE_MS
                repeatMode = android.animation.ValueAnimator.REVERSE
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    glowAlpha = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            glowAlpha = 0.6f
        }
        invalidate()
    }

}
