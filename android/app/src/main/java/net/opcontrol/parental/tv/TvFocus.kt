// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Shared focus look: yellow frame with a small dark gap, soft shadow and a pulsing
 * yellow glow drawn from cached nine-patch bitmaps. Only alpha and scale animate.
 */
object TvFocus {
    const val HEAD_TILE_SCALE = 1.10f
    const val PARENT_SCALE = 1.04f
    const val PULSE_MIN = 0.25f
    const val PULSE_MAX = 0.95f
    const val PULSE_MS = 1100L

    private var glow: Bitmap? = null
    private var shadow: Bitmap? = null

    fun glowBitmap(context: Context): Bitmap {
        val current = glow
        if (current != null && !current.isRecycled) return current
        synchronized(this) {
            val again = glow
            if (again != null && !again.isRecycled) return again
            val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFD84D")
                setShadowLayer(18f, 0f, 0f, Color.parseColor("#FFD84D"))
            }
            canvas.drawRoundRect(RectF(32f, 32f, 96f, 96f), 16f, 16f, paint)
            glow = bitmap
            return bitmap
        }
    }

    fun shadowBitmap(): Bitmap {
        val current = shadow
        if (current != null && !current.isRecycled) return current
        synchronized(this) {
            val again = shadow
            if (again != null && !again.isRecycled) return again
            val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#99000000")
                setShadowLayer(22f, 0f, 10f, Color.parseColor("#99000000"))
            }
            canvas.drawRoundRect(RectF(34f, 34f, 94f, 94f), 16f, 16f, paint)
            shadow = bitmap
            return bitmap
        }
    }

    private val softShapes = object : LinkedHashMap<Triple<Int, Int, Int>, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<Int, Int, Int>, Bitmap>): Boolean = size > 24
    }

    /** Never rounder than the shape itself: half its short side makes a pill or a circle. */
    fun softRadius(radius: Float, width: Float, height: Float): Int =
        minOf(radius, width / 2f, height / 2f).coerceAtLeast(0f).toInt()

    /**
     * Soft light or shadow that follows the corners of [shape], so nothing square shows behind a pill or a
     * circle. The corners are drawn at their real size; only the straight parts are stretched.
     */
    fun drawSoft(canvas: Canvas, shape: RectF, radius: Float, spread: Float, color: Int, alpha: Int) {
        if (shape.width() < 2f || shape.height() < 2f) return
        val r = softRadius(radius, shape.width(), shape.height())
        val s = spread.toInt().coerceAtLeast(1)
        val corner = r + s
        val bitmap = synchronized(softShapes) {
            softShapes.getOrPut(Triple(r, s, color)) {
                val size = corner * 2 + 2
                Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                    Canvas(it).drawRoundRect(
                        RectF(s.toFloat(), s.toFloat(), (size - s).toFloat(), (size - s).toFloat()), r.toFloat(), r.toFloat(),
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.color = color
                            setShadowLayer(s * 0.6f, 0f, 0f, color)
                        }
                    )
                }
            }
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha.coerceIn(0, 255) }
        val left = shape.left - s
        val top = shape.top - s
        val right = shape.right + s
        val bottom = shape.bottom + s
        val source = intArrayOf(0, corner, corner + 2, corner * 2 + 2)
        val dx = floatArrayOf(left, left + corner, right - corner, right)
        val dy = floatArrayOf(top, top + corner, bottom - corner, bottom)
        val src = Rect()
        val dst = RectF()
        for (row in 0..2) for (col in 0..2) {
            dst.set(dx[col], dy[row], dx[col + 1], dy[row + 1])
            if (dst.width() <= 0f || dst.height() <= 0f) continue
            src.set(source[col], source[row], source[col + 1], source[row + 1])
            canvas.drawBitmap(bitmap, src, dst, paint)
        }
    }

    const val GLOW_COLOR = 0xFFFFD84D.toInt()
    const val SHADOW_COLOR = 0x99000000.toInt()

    fun drawNinePatch(
        canvas: Canvas,
        bitmap: Bitmap,
        dst: RectF,
        alpha: Int,
        borderDst: Float,
        paint: Paint? = null
    ) {
        if (bitmap.isRecycled || dst.width() <= 0f || dst.height() <= 0f) return
        val p = paint ?: Paint(Paint.FILTER_BITMAP_FLAG)
        p.alpha = alpha.coerceIn(0, 255)
        val sw = bitmap.width
        val sh = bitmap.height
        val sb = sw / 4f
        val db = borderDst.coerceAtMost(minOf(dst.width(), dst.height()) / 2f)
        val xs = intArrayOf(0, sb.toInt(), sw - sb.toInt(), sw)
        val ys = intArrayOf(0, sb.toInt(), sh - sb.toInt(), sh)
        val dx = floatArrayOf(dst.left, dst.left + db, dst.right - db, dst.right)
        val dy = floatArrayOf(dst.top, dst.top + db, dst.bottom - db, dst.bottom)
        val src = Rect()
        val dstRect = RectF()
        for (row in 0..2) {
            for (col in 0..2) {
                src.set(xs[col], ys[row], xs[col + 1], ys[row + 1])
                dstRect.set(dx[col], dy[row], dx[col + 1], dy[row + 1])
                if (src.width() > 0 && src.height() > 0) canvas.drawBitmap(bitmap, src, dstRect, p)
            }
        }
    }

    fun drawTileFocus(
        canvas: Canvas,
        context: Context,
        tile: RectF,
        radius: Float,
        scale: Float,
        glowAlpha: Float,
        activeScale: Float = 1f
    ) {
        // Soft shadow below the tile.
        val shadowPadding = 26f
        val shadowRect = RectF(tile.left - 8f, tile.top - 4f + 16f, tile.right + 8f, tile.bottom + 26f)
        drawNinePatch(canvas, shadowBitmap(), shadowRect, (130 * activeScale).toInt(), shadowPadding)
        // Pulsing glow halo around the tile.
        val glowPad = 30f
        val glowRect = RectF(tile.left - glowPad, tile.top - glowPad, tile.right + glowPad, tile.bottom + glowPad)
        drawNinePatch(canvas, glowBitmap(context), glowRect, (glowAlpha * 255f).toInt(), 28f)
        // Yellow frame with a small dark gap, following the tile corner.
        val gap = 5f * scale
        val frame = 6f * scale
        val yellowRect = RectF(tile.left - gap - frame / 2f, tile.top - gap - frame / 2f, tile.right + gap + frame / 2f, tile.bottom + gap + frame / 2f)
        canvas.drawRoundRect(yellowRect, radius + gap + frame / 2f, radius + gap + frame / 2f, TvArt.stroke(0xFFFFD84D.toInt(), frame))
        val darkRect = RectF(tile.left - gap / 2f, tile.top - gap / 2f, tile.right + gap / 2f, tile.bottom + gap / 2f)
        canvas.drawRoundRect(darkRect, radius + gap / 2f, radius + gap / 2f, TvArt.stroke(0xFF140D36.toInt(), gap))
    }

    fun attach(
        view: View,
        radiusDp: Int = 22,
        normalFill: Int,
        normalStroke: Int,
        focusedFill: Int = normalFill,
        focusedStroke: Int = normalStroke,
        selectedFill: Int? = null,
        selectedStroke: Int? = null,
        strokeDp: Int = 2,
        focusedStrokeDp: Int? = null,
        scale: Float = PARENT_SCALE,
        applyText: ((Boolean) -> Unit)? = null
    ): TvFocusDrawable {
        val context = view.context
        val drawable = TvFocusDrawable(
            context = context,
            radiusPx = TvUi.dp(context, radiusDp).toFloat(),
            normalFill = normalFill,
            normalStroke = normalStroke,
            focusedFill = focusedFill,
            focusedStroke = focusedStroke,
            selectedFill = selectedFill,
            selectedStroke = selectedStroke,
            strokePx = TvUi.dp(context, strokeDp).toFloat(),
            focusedStrokePx = TvUi.dp(context, focusedStrokeDp ?: (strokeDp + 1)).toFloat(),
            scale = scale
        )
        view.background = drawable
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setOnFocusChangeListener { v, hasFocus ->
            drawable.focused = hasFocus
            drawable.setPulseView(if (hasFocus) v else null)
            animateScale(v, hasFocus, scale)
            applyText?.invoke(hasFocus)
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                drawable.stopPulse()
            }
        })
        return drawable
    }

    fun animationsEnabled(context: Context): Boolean {
        val system = try {
            ValueAnimator.areAnimatorsEnabled() &&
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) != 0f
        } catch (_: Exception) {
            false
        }
        return system
    }

    fun animateScale(view: View, focused: Boolean, scale: Float) {
        view.animate().cancel()
        if (!animationsEnabled(view.context)) {
            view.scaleX = if (focused) scale else 1f
            view.scaleY = if (focused) scale else 1f
            return
        }
        val target = if (focused) scale else 1f
        view.animate()
            .scaleX(target)
            .scaleY(target)
            .setDuration(if (focused) 180L else 140L)
            .setInterpolator(if (focused) OvershootInterpolator(1.2f) else DecelerateInterpolator())
            .start()
    }
}

class TvFocusDrawable(
    private val context: Context,
    private val radiusPx: Float,
    private var normalFill: Int,
    private var normalStroke: Int,
    private var focusedFill: Int,
    private var focusedStroke: Int,
    private var selectedFill: Int? = null,
    private var selectedStroke: Int? = null,
    private var strokePx: Float,
    private var focusedStrokePx: Float,
    private val scale: Float
) : Drawable() {
    var focused: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }
    var selected: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }
    var glowAlpha: Float = if (TvFocus.animationsEnabled(context)) TvFocus.PULSE_MIN else 0.6f
        set(value) {
            field = value
            invalidateSelf()
        }
    private var pulseView: View? = null
    private var pulseAnimator: ValueAnimator? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val rect = RectF(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        if (focused) {
            val pad = TvUi.dp(context, 16).toFloat()
            TvFocus.drawSoft(canvas, rect, radiusPx, pad, TvFocus.GLOW_COLOR, (glowAlpha * 255f).toInt())
            val shadowRect = RectF(rect).apply { offset(0f, TvUi.dp(context, 3).toFloat()) }
            TvFocus.drawSoft(canvas, shadowRect, radiusPx, TvUi.dp(context, 8).toFloat(), TvFocus.SHADOW_COLOR, 100)
            val gap = TvUi.dp(context, 3).toFloat()
            val frame = TvUi.dp(context, 4).toFloat()
            val yellowRect = RectF(rect.left - gap - frame / 2f, rect.top - gap - frame / 2f, rect.right + gap + frame / 2f, rect.bottom + gap + frame / 2f)
            canvas.drawRoundRect(yellowRect, radiusPx + gap + frame / 2f, radiusPx + gap + frame / 2f, TvArt.stroke(0xFFFFD84D.toInt(), frame))
            val darkRect = RectF(rect.left - gap / 2f, rect.top - gap / 2f, rect.right + gap / 2f, rect.bottom + gap / 2f)
            canvas.drawRoundRect(darkRect, radiusPx + gap / 2f, radiusPx + gap / 2f, TvArt.stroke(0xFF140D36.toInt(), gap))
        }
        val fill = when {
            focused -> focusedFill
            selected -> selectedFill ?: normalFill
            else -> normalFill
        }
        val stroke = when {
            focused -> focusedStroke
            selected -> selectedStroke ?: normalStroke
            else -> normalStroke
        }
        val strokeWidth = if (focused) focusedStrokePx else strokePx
        fillPaint.color = fill
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
        if (strokeWidth > 0f && Color.alpha(stroke) > 0) {
            strokePaint.color = stroke
            strokePaint.strokeWidth = strokeWidth
            val inset = strokeWidth / 2f
            val strokeRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
            canvas.drawRoundRect(strokeRect, (radiusPx - inset).coerceAtLeast(0f), (radiusPx - inset).coerceAtLeast(0f), strokePaint)
        }
    }

    fun updateColors(
        normalFill: Int = this.normalFill,
        normalStroke: Int = this.normalStroke,
        focusedFill: Int = this.focusedFill,
        focusedStroke: Int = this.focusedStroke,
        selectedFill: Int? = this.selectedFill,
        selectedStroke: Int? = this.selectedStroke
    ) {
        this.normalFill = normalFill
        this.normalStroke = normalStroke
        this.focusedFill = focusedFill
        this.focusedStroke = focusedStroke
        this.selectedFill = selectedFill
        this.selectedStroke = selectedStroke
        invalidateSelf()
    }

    fun setPulseView(view: View?) {
        pulseView = view
        if (view == null) {
            stopPulse()
            return
        }
        if (!TvFocus.animationsEnabled(context)) {
            stopPulse()
            glowAlpha = 0.6f
            return
        }
        stopPulse()
        val animator = ValueAnimator.ofFloat(TvFocus.PULSE_MIN, TvFocus.PULSE_MAX).apply {
            duration = TvFocus.PULSE_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                glowAlpha = anim.animatedValue as Float
                pulseView?.invalidate()
            }
        }
        pulseAnimator = animator
        animator.start()
    }

    fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
