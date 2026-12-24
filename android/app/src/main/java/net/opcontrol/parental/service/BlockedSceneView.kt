// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

enum class BlockedSceneKind { APP, TIME_LIMIT, PROTECTED }

/**
 * "The little shop is closed" art behind the blocked-app screen, in the same Luna
 * style and with the same calm, battery-friendly animation as [LockSceneView].
 */
class BlockedSceneView(
    context: Context,
    private val kind: BlockedSceneKind,
    private val appIcon: Drawable?
) : View(context) {
    private var phase = 0f
    private var startMs = 0L
    private var ticking = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!shouldAnimate()) {
                ticking = false
                return
            }
            phase = (SystemClock.uptimeMillis() - startMs) / 1000f
            invalidate()
            postDelayed(this, FRAME_MS)
        }
    }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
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

    private fun resumeAnimation() {
        if (ticking) return
        ticking = true
        startMs = SystemClock.uptimeMillis() - (phase * 1000f).toLong()
        postDelayed(ticker, FRAME_MS)
    }

    private fun stopAnimation() {
        ticking = false
        removeCallbacks(ticker)
    }

    private fun shouldAnimate(): Boolean {
        if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE) return false
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        return power.isInteractive && !power.isPowerSaveMode && ValueAnimator.areAnimatorsEnabled()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawColor(GROUND)
        // Phones fill the width from the top; wide screens keep the whole shop visible.
        val scale = if (w / h <= PHONE_RATIO) w / DESIGN_W else minOf(w / DESIGN_W, h / DESIGN_H)
        canvas.save()
        canvas.translate((w - DESIGN_W * scale) / 2f, 0f)
        canvas.scale(scale, scale)
        drawScene(canvas)
        canvas.restore()
    }

    private fun drawScene(c: Canvas) {
        gradientRect(c, intArrayOf(0xFF1A2148.toInt(), 0xFF3B3470.toInt(), 0xFF7B4F7C.toInt(), 0xFFC9797A.toInt()), floatArrayOf(0f, 0.3f, 0.52f, 0.66f))
        drawStars(c)
        drawLuna(c)

        // Rooftops far away
        path(c, 0xFF4A3D72.toInt()) {
            moveTo(0f, 392f); lineTo(34f, 392f); lineTo(34f, 362f); lineTo(82f, 362f); lineTo(82f, 408f)
            lineTo(120f, 408f); lineTo(120f, 376f); lineTo(146f, 352f); lineTo(172f, 376f); lineTo(172f, 420f)
            lineTo(262f, 420f); lineTo(262f, 370f); lineTo(306f, 370f); lineTo(306f, 398f); lineTo(338f, 398f)
            lineTo(338f, 356f); lineTo(390f, 356f); lineTo(390f, 560f); lineTo(0f, 560f); close()
        }
        for (x in listOf(44f, 62f)) roundRect(c, x, 376f, 9f, 12f, 2f, 0xFFF6DC7E.toInt())
        for (x in listOf(276f, 292f)) roundRect(c, x, 384f, 8f, 11f, 2f, 0xFFF6DC7E.toInt())
        for (x in listOf(350f, 368f)) roundRect(c, x, 372f, 9f, 12f, 2f, 0xFFF3A55F.toInt())
        roundRect(c, 141f, 376f, 10f, 13f, 2f, 0xFFF3A55F.toInt())

        // Bushes
        circle(c, 18f, 520f, 40f, 0xFF20604F.toInt())
        circle(c, 60f, 534f, 30f, 0xFF2F7D63.toInt())
        circle(c, 372f, 520f, 42f, 0xFF20604F.toInt())
        circle(c, 334f, 536f, 28f, 0xFF2F7D63.toInt())

        // Ground
        path(c, 0xFF2A2F55.toInt()) {
            moveTo(0f, 540f); quadTo(195f, 520f, 390f, 540f); lineTo(390f, 844f); lineTo(0f, 844f); close()
        }
        oval(c, 195f, 556f, 150f, 14f, 0xFF1C2143.toInt(), 170)

        // Street lamp
        radialGlow(c, 40f, 300f, 74f, 0xFFFFD98A.toInt(), 0.42f)
        line(c, 40f, 556f, 40f, 316f, 0xFF161A38.toInt(), 7f)
        line(c, 26f, 556f, 54f, 556f, 0xFF161A38.toInt(), 8f)
        path(c, 0xFFFFE2A0.toInt()) { moveTo(28f, 286f); lineTo(52f, 286f); lineTo(48f, 316f); lineTo(32f, 316f); close() }
        path(c, 0xFF161A38.toInt()) { moveTo(22f, 288f); lineTo(40f, 268f); lineTo(58f, 288f); close() }

        // Kiosk body
        roundRect(c, 84f, 286f, 222f, 270f, 8f, 0xFF8A5A3C.toInt())
        roundRect(c, 92f, 296f, 206f, 170f, 6f, 0xFF543A27.toInt())

        // Shutter: the sleepy face of the shop
        roundRect(c, 98f, 300f, 194f, 164f, 5f, 0xFF6F86C9.toInt())
        for (y in listOf(322f, 344f, 366f, 388f, 410f, 432f, 454f)) line(c, 100f, y, 290f, y, 0xFF5A70B4.toInt(), 3f)
        for (y in listOf(325f, 347f, 369f, 391f, 413f, 435f)) line(c, 100f, y, 290f, y, 0xFF8399D8.toInt(), 1.6f)
        drawShutterFace(c)

        // Counter with cat
        roundRect(c, 74f, 462f, 242f, 18f, 6f, 0xFFB97F4E.toInt())
        roundRect(c, 74f, 474f, 242f, 6f, 3f, 0xFF8F5F38.toInt())
        for (x in listOf(120f, 158f, 196f, 234f, 272f)) line(c, x, 486f, x, 552f, 0xFF754A30.toInt(), 3f)
        drawCat(c)

        // Awning
        for (i in listOf(0f, 1f, 2f, 3f, 4f, 5f, 6f, 7f)) {
            val x = 67f + i * 32f
            val tone = if (i % 2f == 0f) 0xFFE8705F.toInt() else 0xFFF8EBD6.toInt()
            path(c, tone) {
                moveTo(x + (195f - x) * 0.12f, 252f); lineTo(x + 32f + (163f - x) * 0.12f, 252f)
                lineTo(x + 32f, 300f); quadTo(x + 32f, 318f, x + 16f, 318f); quadTo(x, 318f, x, 300f); close()
            }
        }
        line(c, 67f, 300f, 323f, 300f, 0x33543A27, 3f)
        roundRect(c, 80f, 244f, 230f, 11f, 5f, 0xFF754A30.toInt())

        // Round sign with bulbs
        line(c, 168f, 246f, 168f, 214f, 0xFF543A27.toInt(), 6f)
        line(c, 222f, 246f, 222f, 214f, 0xFF543A27.toInt(), 6f)
        radialGlow(c, 195f, 180f, 98f, 0xFFFFD98A.toInt(), 0.38f)
        circle(c, 195f, 180f, 58f, 0xFF543A27.toInt())
        circle(c, 195f, 180f, 54f, 0xFFC25E4A.toInt())
        drawBulbs(c)
        circle(c, 195f, 180f, 41f, 0xFFFFF7E6.toInt())
        drawSign(c)
    }

    private fun drawStars(c: Canvas) {
        val stars = listOf(28f, 70f, 2.2f, 74f, 118f, 1.6f, 112f, 60f, 2.6f, 158f, 92f, 1.7f, 214f, 58f, 2.1f, 262f, 104f, 1.6f, 356f, 60f, 2.4f, 22f, 176f, 1.7f, 92f, 206f, 1.9f, 366f, 226f, 2f, 300f, 250f, 1.6f)
        for (i in listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)) {
            val glow = if (ticking) 0.6f + 0.4f * sin(phase * 1.5f + i * 0.9f) else 0.9f
            oval(c, stars[i * 3], stars[i * 3 + 1], stars[i * 3 + 2], stars[i * 3 + 2], 0xFFFFF1C4.toInt(), (glow * 255f).toInt())
        }
    }

    private fun drawLuna(c: Canvas) {
        radialGlow(c, 316f, 154f, 74f, 0xFFF6DC7E.toInt(), 0.26f)
        c.save()
        c.translate(316f, 154f)
        c.rotate(8f)
        val zoom = if (ticking) 1f + 0.02f * sin(phase * 1.3f) else 1f
        c.scale(zoom, zoom)
        circle(c, 0f, 0f, 40f, 0xFFF6DC7E.toInt())
        circle(c, -20f, -23f, 5f, 0xFFECC964.toInt())
        circle(c, 25f, 22f, 6f, 0xFFECC964.toInt())
        oval(c, -24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        oval(c, 24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        if (blinkClosed()) {
            path(c, null, 0xFF2B2F3A.toInt(), 3.6f) { moveTo(-18f, -4f); quadTo(-13f, 1f, -8f, -4f); moveTo(8f, -4f); quadTo(13f, 1f, 18f, -4f) }
        } else {
            oval(c, -15f, -3f, 4f, 5.5f, 0xFF2B2F3A.toInt())
            oval(c, 11f, -3f, 4f, 5.5f, 0xFF2B2F3A.toInt())
        }
        path(c, null, 0xFF2B2F3A.toInt(), 3.6f) { moveTo(-12f, 10f); quadTo(-3f, 18f, 7f, 10f) }
        c.restore()
    }

    private fun drawShutterFace(c: Canvas) {
        if (kind == BlockedSceneKind.PROTECTED) {
            for (x in listOf(156f, 234f)) {
                oval(c, x, 372f, 12f, 14.5f, 0xFF17204A.toInt())
                circle(c, x + 4f, 366f, 4.2f, 0xFFFFFFFF.toInt())
            }
            path(c, null, 0xFF17204A.toInt(), 6f) { moveTo(140f, 346f); quadTo(155f, 338f, 170f, 345f); moveTo(220f, 345f); quadTo(235f, 338f, 250f, 346f) }
            path(c, null, 0xFF17204A.toInt(), 6f) { moveTo(183f, 412f); quadTo(195f, 420f, 207f, 412f) }
        } else {
            path(c, null, 0xFF17204A.toInt(), 6.5f) { moveTo(136f, 366f); quadTo(155f, 386f, 174f, 366f); moveTo(216f, 366f); quadTo(235f, 386f, 254f, 366f) }
            path(c, null, 0xFF17204A.toInt(), 4f) { moveTo(140f, 376f); lineTo(134f, 383f); moveTo(155f, 380f); lineTo(155f, 389f); moveTo(170f, 376f); lineTo(176f, 383f); moveTo(220f, 376f); lineTo(214f, 383f); moveTo(235f, 380f); lineTo(235f, 389f); moveTo(250f, 376f); lineTo(256f, 383f) }
            path(c, null, 0xFF17204A.toInt(), 6f) { moveTo(181f, 406f); quadTo(195f, 420f, 209f, 406f) }
        }
        oval(c, 136f, 404f, 14f, 8.5f, 0xFFF0A9A0.toInt(), 170)
        oval(c, 254f, 404f, 14f, 8.5f, 0xFFF0A9A0.toInt(), 170)
        // Shutter handle and lock
        roundRect(c, 178f, 440f, 34f, 9f, 4f, 0xFF3E4F8E.toInt())
    }

    private fun drawCat(c: Canvas) {
        val breath = if (ticking) sin(phase * 1.2f) * 1.2f else 0f
        c.save()
        c.translate(236f, 433f)
        path(c, 0xFFE0A458.toInt()) { moveTo(0f, 30f); cubicTo(0f, 8f - breath, 20f, 4f - breath, 44f, 6f - breath); cubicTo(62f, 7f, 70f, 18f, 70f, 30f); close() }
        circle(c, 60f, 18f, 14f, 0xFFE0A458.toInt())
        path(c, 0xFFE0A458.toInt()) { moveTo(50f, 10f); lineTo(51f, -3f); lineTo(60f, 5f); close(); moveTo(62f, 5f); lineTo(71f, -3f); lineTo(72f, 10f); close() }
        path(c, null, 0xFF2B2F3A.toInt(), 2f) { moveTo(54f, 18f); quadTo(57f, 21f, 60f, 18f); moveTo(64f, 18f); quadTo(67f, 21f, 70f, 18f) }
        for (x in listOf(18f, 28f, 38f)) line(c, x, 9f - breath, x, 17f - breath, 0xFFB97F3B.toInt(), 4f)
        path(c, null, 0xFFE0A458.toInt(), 8f) { moveTo(4f, 28f); cubicTo(-14f, 26f, -12f, 46f, -2f, 50f) }
        c.restore()
    }

    private fun drawBulbs(c: Canvas) {
        for (i in listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)) {
            val angle = i * 0.5236f
            val lit = !ticking || (phase * 1.4f + i).toInt() % 3 != 0
            circle(c, 195f + 47.5f * cos(angle), 180f + 47.5f * sin(angle), 3.6f, if (lit) 0xFFFFE9A8.toInt() else 0xFFDB9A63.toInt())
        }
    }

    private fun drawBadge(c: Canvas) {
        circle(c, 232f, 214f, 19f, 0xFF543A27.toInt())
        circle(c, 232f, 214f, 16f, 0xFFF6DC7E.toInt())
        if (kind == BlockedSceneKind.TIME_LIMIT) {
            circle(c, 232f, 214f, 10.5f, 0xFFFFF7E6.toInt())
            path(c, null, 0xFFC25E4A.toInt(), 3f) { moveTo(232f, 207f); lineTo(232f, 214f); lineTo(237f, 217f) }
        } else {
            path(c, null, 0xFF543A27.toInt(), 3.2f) { moveTo(227f, 213f); lineTo(227f, 209f); cubicTo(227f, 202f, 237f, 202f, 237f, 209f); lineTo(237f, 213f) }
            roundRect(c, 223.5f, 212f, 17f, 12f, 3f, 0xFF543A27.toInt())
            circle(c, 232f, 218f, 2f, 0xFFF6DC7E.toInt())
        }
    }

    private fun drawShield(c: Canvas) {
        path(c, 0xFF2F8A79.toInt()) { moveTo(195f, 152f); cubicTo(203f, 159f, 212f, 161f, 220f, 161f); cubicTo(221f, 184f, 213f, 201f, 195f, 209f); cubicTo(177f, 201f, 169f, 184f, 170f, 161f); cubicTo(178f, 161f, 187f, 159f, 195f, 152f); close() }
        path(c, null, 0xFFFFF7E6.toInt(), 5.5f) { moveTo(183f, 181f); lineTo(192f, 190f); lineTo(208f, 171f) }
    }

    private fun drawSign(c: Canvas) {
        if (kind == BlockedSceneKind.PROTECTED) {
            drawShield(c)
            return
        }
        val icon = appIcon
        if (icon != null) {
            c.save()
            c.clipPath(Path().apply { addCircle(195f, 180f, 35f, Path.Direction.CW) })
            icon.setBounds(160, 145, 230, 215)
            icon.draw(c)
            c.restore()
        } else {
            circle(c, 195f, 180f, 33f, 0xFF6F86C9.toInt())
        }
        drawBadge(c)
    }

    private fun blinkClosed(): Boolean = phase % 4.4f > 4.15f

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        c.drawCircle(cx, cy, r, fill(color))
    }

    private fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, color: Int, alpha: Int = 255) {
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), fill(color).apply { this.alpha = alpha.coerceIn(0, 255) })
    }

    private fun roundRect(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
        c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, fill(color))
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        c.drawLine(x1, y1, x2, y2, stroke(color, width))
    }

    private fun path(c: Canvas, color: Int?, strokeColor: Int? = null, strokeWidth: Float = 0f, builder: Path.() -> Unit) {
        val p = Path().apply(builder)
        if (color != null) c.drawPath(p, fill(color))
        if (strokeColor != null) c.drawPath(p, stroke(strokeColor, strokeWidth))
    }

    private fun gradientRect(c: Canvas, colors: IntArray, positions: FloatArray) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, DESIGN_H, colors, positions, Shader.TileMode.CLAMP)
        }
        c.drawRect(-DESIGN_W * 4f, 0f, DESIGN_W * 5f, DESIGN_H, paint)
    }

    private fun radialGlow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        val inner = Color.argb((alpha * 255f).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        val outer = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, r, inner, outer, Shader.TileMode.CLAMP)
        })
    }

    companion object {
        private const val DESIGN_W = 390f
        private const val DESIGN_H = 844f
        private const val PHONE_RATIO = 0.62f
        private const val FRAME_MS = 83L
        private const val GROUND = 0xFF141A38.toInt()
    }
}
