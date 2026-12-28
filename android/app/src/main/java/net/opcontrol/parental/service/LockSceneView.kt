// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.PowerManager
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import net.opcontrol.parental.core.LockScene
import java.time.LocalTime

/**
 * Native Canvas art for the four lock scenes from the approved 390x844 mockups.
 * Calm animations are capped at ~12 fps and stop when the view is detached/hidden,
 * the screen is off, battery saver is on, or system animator scale is 0.
 */
class LockSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var scene: LockScene = LockScene.PARENT
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var focusTime: LocalTime = LocalTime.now()
        set(value) {
            field = value
            invalidate()
        }

    private var phase = 0f
    private var startMs = 0L
    private var ticking = false
    private var screenInteractive = true

    private val ticker = object : Runnable {
        override fun run() {
            if (!shouldAnimate()) {
                ticking = false
                return
            }
            phase = ((SystemClock.uptimeMillis() - startMs) / 1000f)
            invalidate()
            postDelayed(this, FRAME_MS)
        }
    }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        contentDescription = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val power = context.getSystemService(PowerManager::class.java)
        screenInteractive = power?.isInteractive ?: true
        startMs = SystemClock.uptimeMillis()
        resumeAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) resumeAnimation() else stopAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) resumeAnimation() else stopAnimation()
    }

    fun resumeAnimation() {
        val power = context.getSystemService(PowerManager::class.java)
        screenInteractive = power?.isInteractive ?: true
        if (!shouldAnimate()) {
            stopAnimation()
            return
        }
        if (!ticking) {
            ticking = true
            startMs = SystemClock.uptimeMillis() - (phase * 1000f).toLong()
            postDelayed(ticker, FRAME_MS)
        }
    }

    fun stopAnimation() {
        ticking = false
        removeCallbacks(ticker)
    }

    private fun shouldAnimate(): Boolean {
        if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE) return false
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        screenInteractive = power.isInteractive
        if (!screenInteractive || power.isPowerSaveMode) return false
        return animationsEnabled()
    }

    private fun animationsEnabled(): Boolean {
        return try {
            android.animation.ValueAnimator.areAnimatorsEnabled()
        } catch (_: Exception) {
            true
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return
        val scale = minOf(width / DESIGN_W, height / DESIGN_H)
        val dx = (width - DESIGN_W * scale) / 2f
        val dy = (height - DESIGN_H * scale) / 2f
        val sideways = dx > width * 0.1f
        if (sideways) canvas.saveLayer(dx, 0f, width - dx, height, null)
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        when (scene) {
            LockScene.BEDTIME -> drawBedtime(canvas, sleepingLuna = true, peeking = false)
            LockScene.DAILY_LIMIT -> drawDailyLimit(canvas)
            LockScene.FOCUS -> drawFocus(canvas)
            LockScene.PARENT -> drawBedtime(canvas, sleepingLuna = false, peeking = true)
        }
        canvas.restore()
        if (sideways) {
            val clear = Color.TRANSPARENT
            val solid = Color.BLACK
            canvas.drawRect(dx, 0f, width - dx, height, Paint().apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                shader = LinearGradient(dx, 0f, width - dx, 0f,
                    intArrayOf(clear, solid, solid, clear), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
            })
            canvas.restore()
        }
    }

    private fun paintFill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun paintStroke(color: Int, width: Float, cap: Paint.Cap = Paint.Cap.ROUND): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.color = color
            strokeWidth = width
            strokeCap = cap
            strokeJoin = Paint.Join.ROUND
        }

    private fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        c.drawCircle(cx, cy, r, paintFill(color))
    }

    private fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, color: Int, alpha: Int = 255) {
        val p = paintFill(color).apply { this.alpha = alpha }
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), p)
    }

    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, alpha: Int = 255) {
        val p = paintFill(color).apply { this.alpha = alpha }
        c.drawRect(x, y, x + w, y + h, p)
    }

    private fun roundRect(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, stroke: Int? = null, strokeW: Float = 3f) {
        val rf = RectF(x, y, x + w, y + h)
        c.drawRoundRect(rf, r, r, paintFill(color))
        if (stroke != null) c.drawRoundRect(rf, r, r, paintStroke(stroke, strokeW))
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float, alpha: Int = 255) {
        val p = paintStroke(color, width).apply { this.alpha = alpha }
        c.drawLine(x1, y1, x2, y2, p)
    }

    private fun path(c: Canvas, color: Int?, strokeColor: Int?, strokeWidth: Float, builder: Path.() -> Unit) {
        val p = Path().apply(builder)
        if (color != null) c.drawPath(p, paintFill(color))
        if (strokeColor != null) c.drawPath(p, paintStroke(strokeColor, strokeWidth))
    }

    private fun gradientRect(c: Canvas, colors: IntArray, positions: FloatArray? = null) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, DESIGN_H, colors, positions, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, paint)
    }

    private fun radialGlow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, r,
                intArrayOf(withAlpha(color, (alpha * 255).toInt()), withAlpha(color, 0)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(cx, cy, r, paint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blinkClosed(): Boolean {
        val t = phase % 4.4f
        return t > 4.15f
    }

    private fun drawBedtime(c: Canvas, sleepingLuna: Boolean, peeking: Boolean) {
        c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, paintFill(BG))
        val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0.5f * DESIGN_W, 0.4f * DESIGN_H, 0.75f * DESIGN_H,
                intArrayOf(0xFF2B6A69.toInt(), 0xFF17393D.toInt()),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, face)

        // Curtains
        path(c, 0xFF3B4F9A.toInt(), null, 0f) {
            moveTo(0f, 0f); lineTo(DESIGN_W, 0f); lineTo(DESIGN_W, 20f)
            quadTo(195f, 46f, 0f, 20f); close()
        }
        path(c, 0xFF3B4F9A.toInt(), null, 0f) {
            moveTo(250f, 0f); lineTo(DESIGN_W, 0f); lineTo(DESIGN_W, 206f)
            cubicTo(388f, 226f, 366f, 226f, 364f, 206f)
            cubicTo(360f, 130f, 330f, 66f, 250f, 34f); close()
        }
        val twinkles = listOf(
            floatArrayOf(40f, 10f, 4f), floatArrayOf(110f, 18f, 3f), floatArrayOf(190f, 12f, 4f),
            floatArrayOf(270f, 16f, 3f), floatArrayOf(356f, 92f, 4f), floatArrayOf(376f, 140f, 3f)
        )
        twinkles.forEachIndexed { index, s ->
            val twinkle = if (ticking) 0.55f + 0.45f * kotlin.math.sin(phase * 1.6f + index * 0.9f) else 0.9f
            val p = paintFill(0xFFF6DC7E.toInt()).apply { alpha = (twinkle * 255).toInt().coerceIn(60, 255) }
            c.drawCircle(s[0], s[1], s[2], p)
        }
        path(c, 0xFFF4EAD6.toInt(), null, 0f) {
            moveTo(0f, 18f); quadTo(195f, 44f, DESIGN_W, 18f)
            lineTo(DESIGN_W, 36f); quadTo(195f, 62f, 0f, 36f); close()
        }

        drawLunaTopRight(c, sleeping = sleepingLuna, winking = peeking, zoom = if (sleepingLuna) breathingScale() else 1f)

        // Blanket grid
        val blanketClip = Path().apply {
            moveTo(0f, 500f); quadTo(195f, 462f, DESIGN_W, 500f)
            lineTo(DESIGN_W, DESIGN_H); lineTo(0f, DESIGN_H); close()
        }
        c.save()
        c.clipPath(blanketClip)
        rect(c, 0f, 460f, DESIGN_W, 384f, 0xFF1A5148.toInt())
        for (x in listOf(18f, 80f, 142f, 204f, 266f, 328f)) {
            rect(c, x, 470f, 16f, 374f, 0xFF2F7D6F.toInt(), 140)
        }
        for (y in listOf(560f, 622f, 684f, 746f, 808f)) {
            rect(c, 0f, y, DESIGN_W, 16f, 0xFF2F7D6F.toInt(), 140)
        }
        for (x in listOf(50f, 112f, 174f, 236f, 298f, 360f)) {
            rect(c, x, 470f, 3f, 374f, 0xFFE9B45C.toInt(), 90)
        }
        for (y in listOf(592f, 654f, 716f, 778f, 840f)) {
            rect(c, 0f, y, DESIGN_W, 3f, 0xFFE9B45C.toInt(), 90)
        }
        c.restore()

        path(c, 0xFFF4EAD6.toInt(), null, 0f) {
            moveTo(0f, 500f); quadTo(195f, 462f, DESIGN_W, 500f)
            lineTo(DESIGN_W, 552f); quadTo(195f, 514f, 0f, 552f); close()
        }
        path(c, null, 0xFFCDBF9F.toInt(), 3f) {
            moveTo(0f, 552f); quadTo(195f, 514f, DESIGN_W, 552f)
        }
        // Toes
        val toes = listOf(
            floatArrayOf(76f, 462f), floatArrayOf(99f, 459f), floatArrayOf(122f, 457f),
            floatArrayOf(247f, 457f), floatArrayOf(270f, 459f), floatArrayOf(293f, 462f)
        )
        for (t in toes) {
            roundRect(c, t[0], t[1], 21f, 46f, 10.5f, 0xFF2B6A69.toInt(), stroke = 0xFF0C2527.toInt(), strokeW = 3f)
        }

        // Blanket face: sleeping (closed eyes) or peeking (one eye open)
        val ink = 0xFF0C2527.toInt()
        path(c, null, ink, 9f) {
            moveTo(78f, 306f); quadTo(113f, 342f, 148f, 306f)
        }
        if (peeking) {
            path(c, null, ink, 8f) {
                moveTo(242f, 280f); quadTo(277f, 252f, 312f, 278f)
            }
            oval(c, 277f, 318f, 19f, 23f, ink)
            circle(c, 284f, 309f, 7f, Color.WHITE)
            oval(c, 270f, 327f, 3.5f, 3.5f, Color.WHITE, 204)
            val eyelash = paintStroke(ink, 5f)
            c.drawLine(84f, 326f, 74f, 336f, eyelash)
            c.drawLine(113f, 334f, 113f, 348f, eyelash)
            c.drawLine(142f, 326f, 152f, 336f, eyelash)
        } else {
            path(c, null, ink, 9f) {
                moveTo(242f, 306f); quadTo(277f, 342f, 312f, 306f)
            }
            val eyelash = paintStroke(ink, 5f)
            c.drawLine(84f, 326f, 74f, 336f, eyelash)
            c.drawLine(113f, 334f, 113f, 348f, eyelash)
            c.drawLine(142f, 326f, 152f, 336f, eyelash)
            c.drawLine(248f, 326f, 238f, 336f, eyelash)
            c.drawLine(277f, 334f, 277f, 348f, eyelash)
            c.drawLine(306f, 326f, 316f, 336f, eyelash)
        }
        path(c, null, ink, 8f) {
            moveTo(172f, 384f); quadTo(195f, 402f, 218f, 384f)
        }
        oval(c, 78f, 374f, 28f, 17f, 0xFFF0A9A0.toInt(), 140)
        oval(c, 312f, 374f, 28f, 17f, 0xFFF0A9A0.toInt(), 140)

        if (sleepingLuna) drawZzz(c)
    }

    private fun drawLunaTopRight(c: Canvas, sleeping: Boolean, winking: Boolean, zoom: Float) {
        radialGlow(c, 346f, 214f, 58f, 0xFFF6DC7E.toInt(), 0.16f)
        c.save()
        c.translate(346f, 214f)
        c.rotate(-8f)
        c.scale(0.9f * zoom, 0.9f * zoom)
        circle(c, 0f, 0f, 40f, 0xFFF6DC7E.toInt())
        circle(c, -20f, -23f, 5f, 0xFFECC964.toInt())
        circle(c, 25f, 22f, 6f, 0xFFECC964.toInt())
        oval(c, -24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        oval(c, 24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        val ink = 0xFF2B2F3A.toInt()
        if (sleeping) {
            path(c, null, ink, 4f) {
                moveTo(-20f, -4f); quadTo(-13f, 3f, -6f, -4f)
            }
            path(c, null, ink, 4f) {
                moveTo(6f, -4f); quadTo(13f, 3f, 20f, -4f)
            }
        } else if (winking) {
            oval(c, -13f, -4f, 4f, 5.5f, ink)
            path(c, null, ink, 4f) {
                moveTo(6f, -3f); quadTo(13f, -10f, 20f, -3f)
            }
        } else if (blinkClosed()) {
            path(c, null, ink, 4f) {
                moveTo(-20f, -4f); quadTo(-13f, 3f, -6f, -4f)
            }
            path(c, null, ink, 4f) {
                moveTo(6f, -4f); quadTo(13f, 3f, 20f, -4f)
            }
        } else {
            oval(c, -13f, -4f, 4f, 5.5f, ink)
            oval(c, 13f, -4f, 4f, 5.5f, ink)
        }
        if (winking) {
            path(c, null, ink, 3.6f) {
                moveTo(-10f, 9f); quadTo(0f, 19f, 10f, 9f)
            }
        } else {
            path(c, null, ink, 3.6f) {
                moveTo(-6f, 12f); quadTo(0f, 16f, 6f, 12f)
            }
        }
        c.restore()
    }

    private fun breathingScale(): Float {
        if (!ticking) return 1f
        return 1f + 0.025f * kotlin.math.sin(phase * 1.3f)
    }

    private fun drawZzz(c: Canvas) {
        val drift = if (ticking) kotlin.math.sin(phase * 1.1f) * 3f else 0f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFC8EADF.toInt()
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        paint.textSize = 28f
        paint.alpha = if (ticking) (150 + 80 * kotlin.math.sin(phase * 1.4f)).toInt().coerceIn(90, 240) else 220
        c.drawText("z", 246f, 276f + drift, paint)
        paint.textSize = 21f
        c.drawText("z", 268f, 254f - drift * 0.8f, paint)
        paint.textSize = 15f
        c.drawText("z", 284f, 236f + drift * 0.6f, paint)
    }

    private fun drawDailyLimit(c: Canvas) {
        gradientRect(c, intArrayOf(0xFF3D2F6E.toInt(), 0xFFB2596A.toInt(), 0xFFF3A55F.toInt()), floatArrayOf(0f, 0.55f, 1f))
        radialGlow(c, 56f, 184f, 56f, 0xFFF6DC7E.toInt(), 0.14f)
        c.save()
        c.translate(56f, 184f)
        c.rotate(-6f)
        c.scale(0.85f * breathingScale(), 0.85f * breathingScale())
        circle(c, 0f, 0f, 40f, 0xFFF6DC7E.toInt())
        circle(c, -20f, -23f, 5f, 0xFFECC964.toInt())
        circle(c, 25f, 22f, 6f, 0xFFECC964.toInt())
        oval(c, -24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        oval(c, 24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        val ink = 0xFF2B2F3A.toInt()
        if (blinkClosed()) {
            path(c, null, ink, 3.6f) {
                moveTo(-17f, -4f); quadTo(-13f, 0f, -9f, -4f)
            }
            path(c, null, ink, 3.6f) {
                moveTo(9f, -4f); quadTo(13f, 0f, 17f, -4f)
            }
        } else {
            oval(c, -13f, -4f, 4f, 5.5f, ink)
            oval(c, 13f, -4f, 4f, 5.5f, ink)
        }
        path(c, null, ink, 3.6f) {
            moveTo(-10f, 9f); quadTo(0f, 19f, 10f, 9f)
        }
        c.restore()

        val bird = paintStroke(0xFF2B2F48.toInt(), 3f)
        listOf(
            floatArrayOf(106f, 190f, 6f, -7f, 11f, 0f, 5f, -7f, 11f, 0f),
            floatArrayOf(96f, 150f, 5f, -6f, 9f, 0f, 4f, -6f, 9f, 0f),
            floatArrayOf(324f, 176f, 7f, -8f, 12f, 0f, 5f, -8f, 12f, 0f)
        ).forEach { b ->
            val p = Path().apply {
                moveTo(b[0], b[1])
                quadTo(b[0] + b[2], b[1] + b[3], b[0] + b[2] + b[4], b[1])
                quadTo(b[0] + b[2] + b[4] + b[5], b[1] + b[3], b[0] + b[2] + b[4] + b[6], b[1])
                quadTo(b[0] + b[2] + b[4] + b[6] + b[7], b[1] + b[8], b[0] + b[2] + b[4] + b[6] + b[9], b[1])
            }
            c.drawPath(p, bird)
        }
        oval(c, 30f, 236f, 46f, 8f, 0xFFF7C6A0.toInt(), 128)
        oval(c, 362f, 226f, 40f, 7f, 0xFFF7C6A0.toInt(), 128)

        circle(c, 336f, 452f, 70f, 0x3AFFD98A)
        circle(c, 336f, 452f, 46f, 0xFFFFD98A.toInt())
        path(c, 0xFF7A4A66.toInt(), null, 0f) {
            moveTo(0f, 500f); quadTo(70f, 430f, 150f, 480f)
            quadTo(230f, 530f, 310f, 470f); quadTo(350f, 440f, 390f, 490f)
            lineTo(390f, 600f); lineTo(0f, 600f); close()
        }
        path(c, 0xFF3D3A55.toInt(), null, 0f) {
            moveTo(0f, 548f); quadTo(90f, 500f, 200f, 540f)
            quadTo(300f, 580f, 390f, 530f); lineTo(390f, 620f); lineTo(0f, 620f); close()
        }
        // Dark trees
        path(c, 0xFF2B2F48.toInt(), null, 0f) { moveTo(20f, 560f); lineTo(42f, 490f); lineTo(64f, 560f); close() }
        path(c, 0xFF2B2F48.toInt(), null, 0f) { moveTo(26f, 520f); lineTo(42f, 470f); lineTo(58f, 520f); close() }
        path(c, 0xFF2B2F48.toInt(), null, 0f) { moveTo(330f, 556f); lineTo(354f, 478f); lineTo(378f, 556f); close() }
        path(c, 0xFF2B2F48.toInt(), null, 0f) { moveTo(337f, 512f); lineTo(354f, 458f); lineTo(371f, 512f); close() }

        // Tree trunk
        path(c, 0xFF6B4B33.toInt(), null, 0f) {
            moveTo(172f, 600f); cubicTo(184f, 520f, 176f, 470f, 170f, 420f)
            lineTo(176f, 330f); lineTo(220f, 330f); lineTo(228f, 424f)
            cubicTo(220f, 480f, 220f, 530f, 236f, 600f); close()
        }
        path(c, null, 0xFF543A27.toInt(), 5f) {
            moveTo(196f, 590f); cubicTo(200f, 530f, 196f, 480f, 194f, 430f)
        }
        // Foliage
        circle(c, 118f, 268f, 56f, 0xFF20604F.toInt())
        circle(c, 272f, 262f, 60f, 0xFF20604F.toInt())
        circle(c, 195f, 226f, 66f, 0xFF20604F.toInt())
        circle(c, 84f, 318f, 42f, 0xFF20604F.toInt())
        circle(c, 308f, 318f, 44f, 0xFF20604F.toInt())
        circle(c, 150f, 232f, 40f, 0xFF2F7D63.toInt())
        circle(c, 238f, 216f, 38f, 0xFF2F7D63.toInt())
        circle(c, 96f, 288f, 28f, 0xFF2F7D63.toInt())
        circle(c, 296f, 276f, 32f, 0xFF2F7D63.toInt())
        radialGlow(c, 195f, 360f, 120f, 0xFFFFD38A.toInt(), 0.5f)

        // Treehouse
        roundRect(c, 116f, 400f, 158f, 12f, 3f, 0xFF8A5A3C.toInt())
        line(c, 134f, 412f, 172f, 452f, 0xFF543A27.toInt(), 8f)
        line(c, 256f, 412f, 222f, 452f, 0xFF543A27.toInt(), 8f)
        rect(c, 136f, 322f, 118f, 78f, 0xFFA8703F.toInt())
        for (y in listOf(342f, 362f, 382f)) line(c, 136f, y, 254f, y, 0xFF8A5A3C.toInt(), 3f)
        path(c, 0xFFC25E4A.toInt(), null, 0f) { moveTo(120f, 328f); lineTo(195f, 270f); lineTo(270f, 328f); close() }
        path(c, null, 0xFF9E4636.toInt(), 6f) {
            moveTo(120f, 328f); lineTo(195f, 270f); lineTo(270f, 328f)
        }
        circle(c, 172f, 358f, 17f, 0xFFFFE2A0.toInt())
        val windowRing = paintStroke(0xFF543A27.toInt(), 5f)
        c.drawCircle(172f, 358f, 17f, windowRing)
        line(c, 172f, 341f, 172f, 375f, 0xFF543A27.toInt(), 3f)
        line(c, 155f, 358f, 189f, 358f, 0xFF543A27.toInt(), 3f)
        path(c, 0xFF543A27.toInt(), null, 0f) {
            moveTo(212f, 400f); lineTo(212f, 364f)
            cubicTo(212f, 345f, 240f, 345f, 240f, 364f)
            lineTo(240f, 400f); close()
        }
        circle(c, 234f, 382f, 2.4f, 0xFFFFB547.toInt())
        line(c, 250f, 412f, 256f, 584f, 0xFFE8DCC6.toInt(), 3f)
        line(c, 276f, 412f, 282f, 584f, 0xFFE8DCC6.toInt(), 3f)
        for (y in listOf(432f, 456f, 480f, 504f, 528f, 552f)) line(c, 251f, y, 277f, y, 0xFFE8DCC6.toInt(), 3f)
        line(c, 108f, 330f, 108f, 470f, 0xFFE8DCC6.toInt(), 3f)
        c.drawCircle(108f, 492f, 20f, paintStroke(0xFF0C2527.toInt(), 11f))

        // Little owl / cat on branch
        c.save()
        c.translate(286f, 384f)
        oval(c, 14f, 20f, 14f, 18f, 0xFF8A6A4A.toInt())
        oval(c, 14f, 26f, 8f, 10f, 0xFFD9C19A.toInt())
        path(c, 0xFF8A6A4A.toInt(), null, 0f) {
            moveTo(4f, 8f); lineTo(2f, -2f); lineTo(11f, 4f); close()
            moveTo(24f, 8f); lineTo(26f, -2f); lineTo(17f, 4f); close()
        }
        path(c, null, 0xFF0C2527.toInt(), 2.4f) {
            moveTo(5f, 13f); quadTo(9f, 17f, 12f, 13f)
            moveTo(16f, 13f); quadTo(20f, 17f, 23f, 13f)
        }
        path(c, 0xFFFFB547.toInt(), null, 0f) { moveTo(12f, 18f); lineTo(14f, 22f); lineTo(16f, 18f); close() }
        c.restore()
        line(c, 276f, 422f, 330f, 422f, 0xFF6B4B33.toInt(), 7f)

        // Foreground grass
        path(c, 0xFF0D2A2B.toInt(), null, 0f) {
            moveTo(0f, 586f); quadTo(110f, 560f, 220f, 582f)
            quadTo(300f, 598f, 390f, 574f); lineTo(390f, DESIGN_H); lineTo(0f, DESIGN_H); close()
        }
        path(c, 0xFF16423F.toInt(), null, 0f) {
            moveTo(30f, 582f); lineTo(35f, 566f); lineTo(40f, 582f); lineTo(45f, 570f); lineTo(49f, 582f); close()
            moveTo(300f, 578f); lineTo(305f, 562f); lineTo(310f, 578f); lineTo(315f, 566f); lineTo(319f, 578f); close()
        }
    }

    private fun drawFocus(c: Canvas) {
        gradientRect(c, intArrayOf(0xFF1C464A.toInt(), 0xFF12302F.toInt()))
        radialGlow(c, 205f, 450f, 150f, 0xFFFFD38A.toInt(), 0.5f)

        // Shelves
        roundRect(c, 22f, 232f, 196f, 9f, 3f, 0xFF8A5A3C.toInt())
        roundRect(c, 22f, 318f, 196f, 9f, 3f, 0xFF8A5A3C.toInt())
        for (x in listOf(36f, 198f)) {
            rect(c, x, 241f, 7f, 12f, 0xFF6B4B33.toInt())
            rect(c, x, 327f, 7f, 12f, 0xFF6B4B33.toInt())
        }
        // Top books
        roundRect(c, 32f, 188f, 13f, 44f, 2f, 0xFF5B8CFF.toInt())
        roundRect(c, 47f, 194f, 10f, 38f, 2f, 0xFFFFB547.toInt())
        roundRect(c, 59f, 184f, 15f, 48f, 2f, 0xFF3DDC97.toInt())
        roundRect(c, 76f, 192f, 10f, 40f, 2f, 0xFFFF8FB1.toInt())

        // Globe
        c.save()
        c.translate(108f, 186f)
        line(c, 22f, 34f, 22f, 42f, 0xFFC98A5A.toInt(), 5f)
        val standPaint = paintStroke(0xFFC98A5A.toInt(), 5f)
        c.drawLine(10f, 46f, 34f, 46f, standPaint)
        circle(c, 22f, 18f, 17f, 0xFF5BB8E8.toInt())
        path(c, 0xFF3DDC97.toInt(), null, 0f) {
            moveTo(12f, 9f); quadTo(20f, 6f, 21f, 13f); quadTo(22f, 20f, 14f, 22f); quadTo(8f, 17f, 12f, 9f); close()
            moveTo(27f, 18f); quadTo(34f, 17f, 35f, 23f); lineTo(28f, 30f); quadTo(23f, 25f, 27f, 18f); close()
        }
        val globeRing = Path().apply {
            arcTo(RectF(1f, -3f, 43f, 39f), -60f, 115f)
        }
        c.drawPath(globeRing, paintStroke(0xFFC98A5A.toInt(), 3f))
        c.restore()

        // Plant
        c.save()
        c.translate(160f, 200f)
        line(c, 8f, 16f, 2f, 0f, 0xFF5FB07A.toInt(), 6f)
        line(c, 14f, 16f, 14f, -5f, 0xFF5FB07A.toInt(), 6f)
        line(c, 20f, 16f, 30f, -1f, 0xFF5FB07A.toInt(), 6f)
        path(c, 0xFFC98A5A.toInt(), null, 0f) {
            moveTo(0f, 12f); lineTo(28f, 12f); lineTo(24f, 32f); lineTo(4f, 32f); close()
        }
        c.restore()

        // Cat
        c.save()
        c.translate(34f, 288f)
        path(c, 0xFFE0A458.toInt(), null, 0f) {
            moveTo(0f, 30f); cubicTo(0f, 8f, 20f, 4f, 44f, 6f)
            cubicTo(62f, 7f, 70f, 18f, 70f, 30f); close()
        }
        circle(c, 60f, 18f, 14f, 0xFFE0A458.toInt())
        path(c, 0xFFE0A458.toInt(), null, 0f) {
            moveTo(50f, 10f); lineTo(51f, -3f); lineTo(60f, 5f); close()
            moveTo(62f, 5f); lineTo(71f, -3f); lineTo(72f, 10f); close()
        }
        path(c, null, 0xFF2B2F3A.toInt(), 2f) {
            moveTo(54f, 18f); quadTo(57f, 21f, 60f, 18f)
            moveTo(64f, 18f); quadTo(67f, 21f, 70f, 18f)
        }
        for (x in listOf(18f, 28f, 38f)) line(c, x, if (x == 18f) 8f else if (x == 28f) 6f else 6f, x, if (x == 18f) 17f else if (x == 28f) 15f else 14f, 0xFFB97F3B.toInt(), 4f)
        val tail = Path().apply {
            moveTo(2f, 28f); cubicTo(-8f, 20f, -8f, 34f, 8f, 30f)
        }
        c.drawPath(tail, paintStroke(0xFFE0A458.toInt(), 8f))
        c.restore()

        // Lower books
        roundRect(c, 122f, 278f, 14f, 40f, 2f, 0xFFB18CFF.toInt())
        roundRect(c, 138f, 272f, 10f, 46f, 2f, 0xFFC25E4A.toInt())
        roundRect(c, 150f, 280f, 12f, 38f, 2f, 0xFF5BD3FF.toInt())
        roundRect(c, 164f, 276f, 10f, 42f, 2f, 0xFFF6DC7E.toInt())
        roundRect(c, 176f, 270f, 14f, 48f, 2f, 0xFF2F8A79.toInt())

        drawFocusClock(c)

        // Lamp
        line(c, 306f, 0f, 306f, 206f, 0xFF0C2527.toInt(), 4f)
        path(c, 0xFFC25E4A.toInt(), null, 0f) {
            moveTo(262f, 250f); quadTo(268f, 206f, 306f, 204f)
            quadTo(344f, 206f, 350f, 250f); close()
        }
        oval(c, 306f, 250f, 44f, 8f, 0xFFFFE2A0.toInt())
        path(c, 0x22FFE2A0, null, 0f) {
            moveTo(264f, 254f); lineTo(196f, 484f); lineTo(384f, 484f); lineTo(348f, 254f); close()
        }

        // Corkboard
        c.save()
        c.translate(244f, 296f)
        roundRect(c, 0f, 0f, 122f, 84f, 5f, 0xFFB98352.toInt(), stroke = 0xFF8A5A3C.toInt(), strokeW = 5f)
        c.save(); c.rotate(-5f, 27f, 28f); rect(c, 12f, 14f, 30f, 28f, 0xFFF6DC7E.toInt()); c.restore()
        rect(c, 50f, 12f, 28f, 34f, 0xFFEFE6D4.toInt())
        for (y in listOf(20f, 27f, 34f)) line(c, 55f, y, 73f, y, 0xFF8FA7A5.toInt(), 2.5f)
        c.save(); c.rotate(6f, 99f, 31f); rect(c, 86f, 18f, 26f, 26f, 0xFF9FE0F5.toInt()); c.restore()
        path(c, null, 0xFF15803D.toInt(), 3.5f) { moveTo(92f, 32f); lineTo(97f, 37f); lineTo(106f, 26f) }
        path(c, null, 0xFFEFE6D4.toInt(), 4f) { moveTo(20f, 62f); lineTo(25f, 68f); lineTo(34f, 56f) }
        line(c, 46f, 62f, 100f, 62f, 0xFFEFE6D4.toInt(), 4f)
        for (p in listOf(floatArrayOf(27f, 15f), floatArrayOf(64f, 13f), floatArrayOf(99f, 19f))) circle(c, p[0], p[1], 3f, 0xFFC25E4A.toInt())
        c.restore()

        // Desk
        roundRect(c, 18f, 484f, 354f, 13f, 4f, 0xFFA8703F.toInt())
        rect(c, 34f, 497f, 11f, 92f, 0xFF6B4B33.toInt())
        rect(c, 345f, 497f, 11f, 92f, 0xFF6B4B33.toInt())
        rect(c, 262f, 497f, 83f, 34f, 0xFF8A5A3C.toInt())
        circle(c, 303f, 514f, 4f, 0xFFF6DC7E.toInt())

        // Math tablet
        c.save()
        c.translate(128f, 398f)
        roundRect(c, 0f, 0f, 122f, 78f, 7f, 0xFF0C2527.toInt())
        roundRect(c, 6f, 6f, 110f, 66f, 3f, 0xFFE6F7EF.toInt())
        val eqPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF17393D.toInt()
            textSize = 21f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        c.drawText("7 × 8 = ?", 61f, 35f, eqPaint)
        line(c, 24f, 48f, 98f, 48f, 0xFF8FC9B8.toInt(), 4f)
        line(c, 24f, 59f, 72f, 59f, 0xFF8FC9B8.toInt(), 4f)
        path(c, 0xFF4C6A6B.toInt(), null, 0f) { moveTo(-10f, 78f); lineTo(132f, 78f); lineTo(126f, 86f); lineTo(-4f, 86f); close() }
        c.restore()

        // Open book on desk
        c.save()
        c.translate(36f, 462f)
        path(c, 0xFFFFFAF0.toInt(), null, 0f) {
            moveTo(0f, 20f); quadTo(19f, 10f, 38f, 18f); lineTo(38f, 2f); quadTo(19f, -6f, 0f, 4f); close()
        }
        path(c, 0xFFEFE6D4.toInt(), null, 0f) {
            moveTo(38f, 18f); quadTo(57f, 10f, 76f, 20f); lineTo(76f, 4f); quadTo(57f, -6f, 38f, 2f); close()
        }
        val bookLines = paintStroke(0xFFA9B8B0.toInt(), 1.8f)
        c.drawLine(7f, 8f, 31f, 7f, bookLines)
        c.drawLine(7f, 13f, 31f, 12f, bookLines)
        c.drawLine(45f, 7f, 69f, 8f, bookLines)
        c.drawLine(45f, 12f, 69f, 13f, bookLines)
        c.restore()

        // Pencil cup
        c.save()
        c.translate(268f, 442f)
        line(c, 6f, 14f, 2f, -12f, 0xFFFFB547.toInt(), 5f)
        line(c, 13f, 14f, 13f, -18f, 0xFFFF8FB1.toInt(), 5f)
        line(c, 20f, 14f, 26f, -10f, 0xFFFFB547.toInt(), 5f)
        path(c, 0xFF5B8CFF.toInt(), null, 0f) { moveTo(0f, 10f); lineTo(26f, 10f); lineTo(23f, 42f); lineTo(3f, 42f); close() }
        c.restore()

        // Small framed Luna picture
        c.save()
        c.translate(308f, 446f)
        path(c, 0xFFC25E4A.toInt(), null, 0f) { moveTo(2f, 38f); lineTo(48f, 38f); lineTo(42f, 24f); lineTo(8f, 24f); close() }
        roundRect(c, 9f, -14f, 32f, 46f, 6f, 0xFF0C2527.toInt(), stroke = 0xFF7EE8C4.toInt(), strokeW = 3f)
        line(c, 15f, 8f, 22f, 8f, 0xFF7EE8C4.toInt(), 2.4f)
        line(c, 28f, 8f, 35f, 8f, 0xFF7EE8C4.toInt(), 2.4f)
        path(c, null, 0xFF7EE8C4.toInt(), 2.4f) { moveTo(21f, 17f); quadTo(25f, 20f, 29f, 17f) }
        c.restore()

        // Doorway and backpack
        path(c, 0xFF2F7D6F.toInt(), null, 0f) {
            moveTo(146f, 590f); lineTo(146f, 516f); quadTo(146f, 500f, 164f, 500f)
            lineTo(214f, 500f); quadTo(232f, 500f, 232f, 516f); lineTo(232f, 590f); close()
        }
        path(c, 0xFF256358.toInt(), null, 0f) {
            moveTo(160f, 590f); lineTo(160f, 524f); quadTo(160f, 514f, 170f, 514f)
            lineTo(208f, 514f); quadTo(218f, 514f, 218f, 524f); lineTo(218f, 590f); close()
        }
        c.save()
        c.translate(62f, 520f)
        val strap = Path().apply { moveTo(18f, 8f); quadTo(32f, -8f, 46f, 8f) }
        c.drawPath(strap, paintStroke(0xFF3B4F9A.toInt(), 6f))
        path(c, 0xFF5B73CF.toInt(), null, 0f) {
            moveTo(4f, 70f); lineTo(4f, 26f); quadTo(4f, 6f, 32f, 6f)
            quadTo(60f, 6f, 60f, 26f); lineTo(60f, 70f); close()
        }
        roundRect(c, 13f, 36f, 38f, 27f, 6f, 0xFF3B4F9A.toInt())
        line(c, 13f, 46f, 51f, 46f, 0xFFF6DC7E.toInt(), 3f)
        c.restore()

        rect(c, 0f, 586f, DESIGN_W, 258f, 0xFF0B1D20.toInt())
        rect(c, 0f, 586f, DESIGN_W, 4f, 0xFF24524F.toInt())
    }

    private fun drawFocusClock(c: Canvas) {
        c.save()
        c.translate(66f, 116f)
        circle(c, 0f, 0f, 49f, 0xFF8A5A3C.toInt())
        circle(c, 0f, 0f, 43f, 0xFFF6DC7E.toInt())
        val tick = paintFill(0xFF17393D.toInt())
        for (i in 0 until 12) {
            c.save()
            c.rotate(i * 30f)
            val major = i % 3 == 0
            val h = if (major) 8f else 5f
            c.drawRoundRect(RectF(-1.7f, -40f, 1.7f, -40f + h), 1.5f, 1.5f, tick)
            c.restore()
        }
        val ink = 0xFF2B2F3A.toInt()
        if (blinkClosed()) {
            path(c, null, ink, 3.4f) {
                moveTo(-20f, -7f); quadTo(-16f, -3f, -12f, -7f)
                moveTo(13f, -7f); quadTo(17f, -3f, 21f, -7f)
            }
        } else {
            oval(c, -16f, -7f, 3.6f, 5f, ink)
            oval(c, 17f, -7f, 3.6f, 5f, ink)
        }
        oval(c, -23f, 6f, 5f, 3.4f, 0xFFF0A9A0.toInt())
        oval(c, 23f, 6f, 5f, 3.4f, 0xFFF0A9A0.toInt())
        path(c, null, ink, 3.2f) { moveTo(-10f, 17f); quadTo(0f, 26f, 10f, 17f) }

        val time = focusTime
        val hourAngle = ((time.hour % 12) + time.minute / 60f) * 30f
        val minuteAngle = time.minute * 6f + time.second * 0.1f
        val hand = paintStroke(0xFFC25E4A.toInt(), 4.4f)
        c.save()
        c.rotate(hourAngle)
        c.drawLine(0f, 0f, 0f, -18f, hand)
        c.restore()
        c.save()
        c.rotate(minuteAngle)
        c.drawLine(0f, 0f, 0f, -27f, hand)
        c.restore()
        circle(c, 0f, 0f, 4f, 0xFFC25E4A.toInt())
        c.restore()
    }

    companion object {
        private const val DESIGN_W = 390f
        private const val DESIGN_H = 844f
        private const val FRAME_MS = 83L
        private const val BG = 0xFF17393D.toInt()
    }
}
