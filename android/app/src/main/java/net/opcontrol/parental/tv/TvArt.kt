// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import net.opcontrol.parental.R
import net.opcontrol.parental.core.TvHomeConfig
import kotlin.math.cos
import kotlin.math.sin

/** Shared Canvas helpers for the TV drawings. All designs use a 1280x720 canvas. */
object TvArt {
    const val DESIGN_W = 1280f
    const val DESIGN_H = 720f

    private val typefaces = HashMap<String, Typeface>()

    @Synchronized
    private fun weightFont(context: Context, resId: Int, weight: Int): Typeface {
        val key = "$resId:$weight"
        typefaces[key]?.let { return it }
        val typeface = try {
            Typeface.create(context.resources.getFont(resId), weight, false)
        } catch (_: Exception) {
            Typeface.DEFAULT_BOLD
        }
        typefaces[key] = typeface
        return typeface
    }

    fun displayFont(context: Context, weight: Int = 600): Typeface =
        weightFont(context.applicationContext, R.font.fredoka, weight)

    fun bodyFont(context: Context, weight: Int = 700): Typeface =
        weightFont(context.applicationContext, R.font.nunito, weight)

    /** Big clocks use Fredoka 500, lighter than titles. */
    fun clockFont(context: Context): Typeface = displayFont(context, 500)

    fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    fun fill(color: Int, alpha: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
        if (alpha >= 0) this.alpha = alpha.coerceIn(0, 255)
    }

    fun stroke(color: Int, width: Float, alpha: Int = -1): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        if (alpha >= 0) this.alpha = alpha.coerceIn(0, 255)
    }

    fun textPaint(
        context: Context,
        color: Int,
        size: Float,
        display: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
        weight: Int? = null
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        textAlign = align
        val w = weight ?: if (display) 600 else 700
        typeface = if (display) displayFont(context, w) else bodyFont(context, w)
        try {
            fontVariationSettings = "'wght' $w"
        } catch (_: Exception) {
        }
    }

    fun clockTextPaint(context: Context, color: Int, size: Float, align: Paint.Align = Paint.Align.LEFT): Paint =
        textPaint(context, color, size, display = true, align = align, weight = 500)

    fun applyWeight(paint: Paint, weight: Int) {
        try {
            paint.fontVariationSettings = "'wght' $weight"
        } catch (_: Exception) {
        }
    }

    fun circle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int = -1) {
        c.drawCircle(cx, cy, r, fill(color, alpha))
    }

    fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, color: Int, alpha: Int = -1) {
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), fill(color, alpha))
    }

    fun roundRect(
        c: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        r: Float,
        color: Int,
        strokeColor: Int? = null,
        strokeWidth: Float = 3f,
        alpha: Int = -1
    ) {
        val rect = RectF(x, y, x + w, y + h)
        c.drawRoundRect(rect, r, r, fill(color, alpha))
        if (strokeColor != null) c.drawRoundRect(rect, r, r, stroke(strokeColor, strokeWidth))
    }

    fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float, alpha: Int = -1) {
        c.drawLine(x1, y1, x2, y2, stroke(color, width, alpha))
    }

    fun path(c: Canvas, color: Int?, strokeColor: Int?, strokeWidth: Float, builder: Path.() -> Unit) {
        val p = Path().apply(builder)
        if (color != null) c.drawPath(p, fill(color))
        if (strokeColor != null) c.drawPath(p, stroke(strokeColor, strokeWidth))
    }

    fun linearGradient(c: Canvas, x: Float, y: Float, w: Float, h: Float, colors: IntArray, positions: FloatArray) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(x, y, x, y + h, colors, positions, Shader.TileMode.CLAMP)
            isDither = true
        }
        c.drawRect(x, y, x + w, y + h, paint)
    }

    fun radialGlow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        val inner = Color.argb((alpha * 255).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        val outer = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(cx, cy, r, inner, outer, Shader.TileMode.CLAMP)
            isDither = true
        })
    }

    fun drawCatFace(c: Canvas, cx: Float, cy: Float, scale: Float, color: Int = 0xFFE0A458.toInt()) {
        c.save()
        c.translate(cx, cy)
        c.scale(scale, scale)
        path(c, color, null, 0f) {
            moveTo(-26f, 8f)
            quadTo(-26f, -26f, 0f, -26f)
            quadTo(26f, -26f, 26f, 8f)
            quadTo(26f, 26f, 0f, 26f)
            quadTo(-26f, 26f, -26f, 8f)
            close()
        }
        path(c, color, null, 0f) {
            moveTo(-22f, -14f); lineTo(-20f, -40f); lineTo(-4f, -24f); close()
            moveTo(22f, -14f); lineTo(20f, -40f); lineTo(4f, -24f); close()
        }
        line(c, -6f, -25f, -6f, -16f, 0xFFB97F3B.toInt(), 4f)
        line(c, 0f, -26f, 0f, -16f, 0xFFB97F3B.toInt(), 4f)
        line(c, 6f, -25f, 6f, -16f, 0xFFB97F3B.toInt(), 4f)
        oval(c, -10f, -2f, 3.4f, 4.6f, 0xFF2B2F3A.toInt())
        oval(c, 10f, -2f, 3.4f, 4.6f, 0xFF2B2F3A.toInt())
        path(c, null, 0xFF2B2F3A.toInt(), 2.8f) { moveTo(-5f, 8f); quadTo(0f, 13f, 5f, 8f) }
        path(c, 0xFFC25E4A.toInt(), null, 0f) { moveTo(-3f, 4f); lineTo(3f, 4f); lineTo(0f, 7f); close() }
        c.restore()
    }

    /** The round Luna face used in the drawings. */
    fun drawLuna(c: Canvas, cx: Float, cy: Float, radius: Float, sleeping: Boolean = false, winking: Boolean = false, blink: Boolean = false) {
        val s = radius / 40f
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        circle(c, 0f, 0f, 40f, 0xFFF6DC7E.toInt())
        circle(c, -20f, -23f, 5f, 0xFFECC964.toInt())
        circle(c, 25f, 22f, 6f, 0xFFECC964.toInt())
        oval(c, -24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        oval(c, 24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        val ink = 0xFF2B2F3A.toInt()
        if (sleeping || blink) {
            path(c, null, ink, 4f) { moveTo(-20f, -4f); quadTo(-13f, 3f, -6f, -4f) }
            path(c, null, ink, 4f) { moveTo(6f, -4f); quadTo(13f, 3f, 20f, -4f) }
        } else if (winking) {
            oval(c, -13f, -4f, 4f, 5.5f, ink)
            path(c, null, ink, 4f) { moveTo(6f, -3f); quadTo(13f, -10f, 20f, -3f) }
        } else {
            oval(c, -13f, -4f, 4f, 5.5f, ink)
            oval(c, 13f, -4f, 4f, 5.5f, ink)
        }
        if (winking) {
            path(c, null, ink, 3.6f) { moveTo(-10f, 9f); quadTo(0f, 19f, 10f, 9f) }
        } else {
            path(c, null, ink, 3.4f) { moveTo(-6f, 12f); quadTo(0f, 16f, 6f, 12f) }
        }
        c.restore()
    }
}

/** Pre-renders the Space and Treehouse layers once and animates only their translation. */
class TvBackgroundRenderer {
    private var base: Bitmap? = null
    private var layerA: Bitmap? = null
    private var layerB: Bitmap? = null
    private var layerAX = 0f
    private var layerAY = 0f
    private var layerBX = 0f
    private var layerBY = 0f
    private var theme = TvHomeConfig.THEME_SPACE
    private var custom: Bitmap? = null
    private var preparedKey: String? = null

    fun baseImage(): Bitmap? = custom ?: base
    fun isCustomWallpaper(): Boolean = theme == TvHomeConfig.THEME_PICTURE
    fun spriteA(): Bitmap? = layerA
    fun spriteB(): Bitmap? = layerB
    fun spriteAHome(): Pair<Float, Float> = layerAX to layerAY
    fun spriteBHome(): Pair<Float, Float> = layerBX to layerBY
    fun currentTheme(): String = theme

    fun release() {
        base?.recycle(); base = null
        layerA?.recycle(); layerA = null
        layerB?.recycle(); layerB = null
        custom?.recycle(); custom = null
        preparedKey = null
    }

    fun prepare(context: Context, config: TvHomeConfig, viewWidth: Int, viewHeight: Int) {
        val key = "${config.theme}|${config.customWallpaperUri}|$viewWidth x $viewHeight|${TvServerPictures.generation}"
        if (key == preparedKey) return
        release()
        preparedKey = key
        theme = config.theme
        if (config.theme == TvHomeConfig.THEME_PICTURE) {
            custom = TvLocalPictures.wallpaper(context, config)
            return
        }
        val w = TvArt.DESIGN_W.toInt()
        val h = TvArt.DESIGN_H.toInt()
        val baseBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        base = baseBitmap
        val c = Canvas(baseBitmap)
        if (config.theme == TvHomeConfig.THEME_TREEHOUSE) {
            drawTreehouseBase(c)
            layerA = renderSprite(96, 170, 460f, 180f) { sc -> drawSwing(sc, 0f, 0f) }
            layerAX = 460f
            layerAY = 180f
        } else {
            if (config.theme == TvHomeConfig.THEME_SHOW) {
                // Plain colors until the first picture is ready.
                TvArt.linearGradient(c, 0f, 0f, 1280f, 720f, intArrayOf(0xFF1a1147.toInt(), 0xFF33257d.toInt(), 0xFF1a1147.toInt()), floatArrayOf(0f, 0.6f, 1f))
                return
            }
            drawSpaceBase(c)
            layerA = renderSprite(320, 320, 640f, 20f) { sc ->
                sc.translate(160f, 148f)
                TvArt.drawLuna(sc, 0f, 0f, 40f * 2.35f)
            }
            layerAX = 640f
            layerAY = 20f
            layerB = renderSprite(420, 300, 380f, 80f) { sc -> drawShip(sc) }
            layerBX = 380f
            layerBY = 80f
        }
    }

    /** Frees only the moving sprites; the still background bitmap stays. */
    fun releaseSprites() {
        layerA?.recycle()
        layerA = null
        layerB?.recycle()
        layerB = null
    }

    /** Recreates the tiny moving bitmap layers after resume. */
    fun ensureSprites() {
        if (theme == TvHomeConfig.THEME_TREEHOUSE) {
            if (layerA == null) layerA = renderSprite(96, 170, 460f, 180f) { sc -> drawSwing(sc, 0f, 0f) }
        } else if (theme == TvHomeConfig.THEME_SPACE) {
            if (layerA == null) {
                layerA = renderSprite(320, 320, 640f, 20f) { sc ->
                    sc.translate(160f, 148f)
                    TvArt.drawLuna(sc, 0f, 0f, 40f * 2.35f)
                }
            }
            if (layerB == null) layerB = renderSprite(420, 300, 380f, 80f) { sc -> drawShip(sc) }
        }
    }

    private fun renderSprite(w: Int, h: Int, designX: Float, designY: Float, block: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        block(c)
        return bitmap
    }

    fun draw(canvas: Canvas, width: Float, height: Float, phaseSeconds: Float, animate: Boolean) {
        canvas.drawColor(0xFF140D36.toInt())
        if (theme == TvHomeConfig.THEME_PICTURE) {
            val image = custom
            if (image != null && !image.isRecycled) {
                val scale = maxOf(width / image.width, height / image.height)
                val dw = image.width * scale
                val dh = image.height * scale
                val left = (width - dw) / 2f
                val top = (height - dh) / 2f
                canvas.drawBitmap(image, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                return
            }
            TvArt.linearGradient(canvas, 0f, 0f, width, height, intArrayOf(0xFF1a1147.toInt(), 0xFF33257d.toInt(), 0xFF1a1147.toInt()), floatArrayOf(0f, 0.6f, 1f))
            return
        }
        val scale = minOf(width / TvArt.DESIGN_W, height / TvArt.DESIGN_H)
        val dx = (width - TvArt.DESIGN_W * scale) / 2f
        val dy = (height - TvArt.DESIGN_H * scale) / 2f
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        base?.let { if (!it.isRecycled) canvas.drawBitmap(it, 0f, 0f, null) }
        if (theme == TvHomeConfig.THEME_SPACE) {
            val bob = if (animate) sin(phaseSeconds * 0.52f) * 7f + 7f else 7f
            layerA?.let { if (!it.isRecycled) canvas.drawBitmap(it, layerAX, layerAY + bob, null) }
            val driftX = if (animate) sin(phaseSeconds * 0.35f) * 13f else 3f
            val driftY = if (animate) -sin(phaseSeconds * 0.35f) * 8f else -2f
            layerB?.let { if (!it.isRecycled) canvas.drawBitmap(it, layerBX + driftX, layerBY + driftY, null) }
        } else if (theme == TvHomeConfig.THEME_TREEHOUSE) {
            val sway = if (animate) sin(phaseSeconds * 0.9f) * 9f else 0f
            layerA?.let { if (!it.isRecycled) canvas.drawBitmap(it, layerAX + sway, layerAY + kotlin.math.abs(sway) * 0.2f, null) }
        }
        canvas.restore()
    }

    private fun drawSpaceBase(c: Canvas) {
        TvArt.linearGradient(c, 0f, 0f, 1280f, 720f, intArrayOf(0xFF1a1147.toInt(), 0xFF33257d.toInt(), 0xFF1a1147.toInt()), floatArrayOf(0f, 0.6f, 1f))
        TvArt.path(c, 0xCC241a63.toInt(), null, 0f) {
            moveTo(0f, 250f); quadTo(180f, 170f, 330f, 230f); quadTo(470f, 280f, 640f, 260f)
            quadTo(800f, 240f, 960f, 210f); quadTo(1120f, 190f, 1280f, 270f); lineTo(1280f, 0f); lineTo(0f, 0f); close()
        }
        val stars = listOf(
            floatArrayOf(493f, 163f, 1.4f), floatArrayOf(990f, 87f, 1.4f), floatArrayOf(832f, 289f, 2.4f),
            floatArrayOf(1075f, 282f, 2.4f), floatArrayOf(227f, 142f, 1.8f), floatArrayOf(543f, 417f, 2.4f),
            floatArrayOf(644f, 156f, 2.4f), floatArrayOf(701f, 351f, 3f), floatArrayOf(374f, 134f, 3f),
            floatArrayOf(1131f, 161f, 1.4f), floatArrayOf(648f, 399f, 1.8f), floatArrayOf(1236f, 155f, 3f),
            floatArrayOf(487f, 164f, 2.4f), floatArrayOf(104f, 244f, 2.4f), floatArrayOf(975f, 366f, 2.4f),
            floatArrayOf(410f, 42f, 3f), floatArrayOf(913f, 149f, 1.8f), floatArrayOf(1215f, 172f, 1.8f),
            floatArrayOf(136f, 370f, 1.8f), floatArrayOf(1270f, 129f, 1.4f), floatArrayOf(605f, 243f, 1.4f),
            floatArrayOf(179f, 154f, 2.4f), floatArrayOf(601f, 172f, 1.8f), floatArrayOf(169f, 158f, 1.8f),
            floatArrayOf(289f, 136f, 3f), floatArrayOf(688f, 301f, 1.4f), floatArrayOf(941f, 94f, 2.4f),
            floatArrayOf(1180f, 57f, 3f), floatArrayOf(435f, 66f, 1.4f), floatArrayOf(355f, 312f, 1.8f),
            floatArrayOf(1128f, 259f, 1.8f), floatArrayOf(260f, 278f, 2.4f), floatArrayOf(420f, 252f, 1.8f),
            floatArrayOf(850f, 259f, 1.4f), floatArrayOf(918f, 135f, 3f), floatArrayOf(394f, 24f, 1.4f),
            floatArrayOf(506f, 277f, 1.8f), floatArrayOf(545f, 80f, 2.4f), floatArrayOf(1167f, 67f, 3f),
            floatArrayOf(92f, 261f, 3f), floatArrayOf(441f, 301f, 1.8f), floatArrayOf(975f, 417f, 2.4f),
            floatArrayOf(450f, 343f, 2.4f), floatArrayOf(1026f, 46f, 2.4f), floatArrayOf(401f, 30f, 3f),
            floatArrayOf(561f, 349f, 1.4f), floatArrayOf(961f, 299f, 3f), floatArrayOf(809f, 119f, 1.4f),
            floatArrayOf(36f, 320f, 2.4f), floatArrayOf(1255f, 177f, 3f), floatArrayOf(64f, 48f, 1.4f),
            floatArrayOf(241f, 258f, 2.4f), floatArrayOf(94f, 193f, 1.4f), floatArrayOf(939f, 203f, 1.8f),
            floatArrayOf(488f, 396f, 3f), floatArrayOf(168f, 66f, 2.4f), floatArrayOf(861f, 372f, 3f),
            floatArrayOf(411f, 334f, 2.4f), floatArrayOf(252f, 416f, 1.8f), floatArrayOf(371f, 369f, 1.8f),
            floatArrayOf(703f, 140f, 1.4f), floatArrayOf(21f, 339f, 2.4f), floatArrayOf(1076f, 133f, 3f),
            floatArrayOf(479f, 400f, 1.8f), floatArrayOf(118f, 320f, 2.4f), floatArrayOf(1173f, 164f, 3f)
        )
        stars.forEachIndexed { index, s ->
            val color = when (index % 4) {
                0 -> 0xFFFFFFFF.toInt()
                1 -> 0xFFCFD6FF.toInt()
                2 -> 0xFFF6DC7E.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            val alpha = if (index % 3 == 0) 230 else 140
            TvArt.circle(c, s[0], s[1], s[2], color, alpha)
        }
        // Pink planet
        c.save()
        c.translate(330f, 268f)
        TvArt.circle(c, 0f, 0f, 30f, 0xFFFF8FB1.toInt())
        TvArt.path(c, null, 0xFFE36A94.toInt(), 6f) { moveTo(-29f, -8f); quadTo(0f, 4f, 29f, -9f); moveTo(-27f, 12f); quadTo(0f, 22f, 26f, 13f) }
        c.save()
        c.rotate(-16f)
        c.drawOval(RectF(-50f, -12f, 50f, 12f), TvArt.stroke(0xFFFFD9E6.toInt(), 5f))
        c.restore()
        c.restore()
        // Moon glow (the moon itself is the moving layer)
        TvArt.circle(c, 800f, 168f, 128f, 0xFFF6DC7E.toInt(), 31)
        // Ground hills
        TvArt.path(c, 0xFF2A1F6B.toInt(), null, 0f) {
            moveTo(0f, 470f); quadTo(260f, 396f, 560f, 452f); quadTo(820f, 490f, 1080f, 430f)
            quadTo(1180f, 420f, 1280f, 460f); lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        TvArt.path(c, 0xFF1C144E.toInt(), null, 0f) {
            moveTo(0f, 560f); quadTo(320f, 500f, 700f, 548f); quadTo(1000f, 580f, 1280f, 540f)
            lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        TvArt.oval(c, 180f, 640f, 60f, 12f, 0xFF241A5C.toInt())
        TvArt.oval(c, 860f, 680f, 80f, 13f, 0xFF241A5C.toInt())
        TvArt.oval(c, 560f, 626f, 38f, 8f, 0xFF241A5C.toInt())
    }

    private fun drawShip(c: Canvas) {
        c.save()
        c.translate(556f - 380f, 218f - 80f)
        c.rotate(-12f)
        // Flame
        TvArt.path(c, 0xFFFFB547.toInt(), null, 0f) {
            moveTo(-74f, 34f); quadTo(-108f, 40f, -126f, 60f); quadTo(-96f, 58f, -86f, 66f); quadTo(-78f, 54f, -62f, 52f); close()
        }
        TvArt.path(c, 0xFFFFF0B8.toInt(), null, 0f) {
            moveTo(-72f, 38f); quadTo(-92f, 44f, -102f, 54f); quadTo(-84f, 54f, -76f, 58f); close()
        }
        // Box body
        TvArt.path(c, 0xFFC98A5A.toInt(), null, 0f) { moveTo(-70f, -6f); lineTo(54f, -6f); lineTo(74f, 24f); lineTo(54f, 60f); lineTo(-70f, 60f); close() }
        TvArt.path(c, 0xFFA8703F.toInt(), null, 0f) { moveTo(54f, -6f); lineTo(74f, 24f); lineTo(54f, 60f); close() }
        TvArt.path(c, 0xFFDBA574.toInt(), null, 0f) { moveTo(-70f, -6f); lineTo(-88f, -28f); lineTo(-48f, -28f); lineTo(-34f, -6f); close() }
        TvArt.path(c, 0xFFDBA574.toInt(), null, 0f) { moveTo(-14f, -6f); lineTo(0f, -28f); lineTo(38f, -28f); lineTo(54f, -6f); close() }
        TvArt.path(c, 0xFFA8703F.toInt(), null, 0f) { moveTo(-70f, 60f); lineTo(-94f, 82f); lineTo(-46f, 82f); lineTo(-36f, 60f); close() }
        TvArt.line(c, -30f, 16f, 18f, 16f, 0xFF8A5A3C.toInt(), 4f)
        TvArt.line(c, -30f, 30f, 0f, 30f, 0xFF8A5A3C.toInt(), 4f)
        TvArt.circle(c, 38f, 26f, 10f, 0xFF5BD3FF.toInt())
        c.drawCircle(38f, 26f, 10f, TvArt.stroke(0xFF8A5A3C.toInt(), 4f))
        // Cat in bubble
        c.save()
        c.translate(-14f, -30f)
        c.scale(1.05f, 1.05f)
        TvArt.circle(c, 0f, -6f, 42f, 0xFFBFE9FF.toInt(), 71)
        c.drawCircle(0f, -6f, 42f, TvArt.stroke(0xFFE8F8FF.toInt(), 3f))
        TvArt.drawCatFace(c, 0f, 0f, 1f)
        c.restore()
        c.restore()
    }

    private fun drawTreehouseBase(c: Canvas) {
        TvArt.linearGradient(c, 0f, 0f, 1280f, 720f, intArrayOf(0xFF3d2f6e.toInt(), 0xFFa9536a.toInt(), 0xFFe79a5d.toInt()), floatArrayOf(0f, 0.45f, 0.75f))
        // Clouds
        TvArt.oval(c, 380f, 230f, 90f, 12f, 0xFFF7C6A0.toInt(), 115)
        TvArt.oval(c, 880f, 270f, 110f, 12f, 0xFFF7C6A0.toInt(), 115)
        // Birds
        val bird = TvArt.stroke(0xFF2B2F48.toInt(), 3f)
        c.drawPath(Path().apply { moveTo(430f, 170f); quadTo(436f, 163f, 441f, 170f); quadTo(446f, 163f, 452f, 170f) }, bird)
        c.drawPath(Path().apply { moveTo(470f, 140f); quadTo(475f, 134f, 479f, 140f); quadTo(483f, 134f, 488f, 140f) }, bird)
        // Sun
        TvArt.circle(c, 800f, 330f, 96f, 0xFFFFD98A.toInt(), 56)
        TvArt.circle(c, 800f, 330f, 62f, 0xFFFFD98A.toInt())
        // Hills
        TvArt.path(c, 0xFF7A4A66.toInt(), null, 0f) {
            moveTo(0f, 420f); quadTo(200f, 330f, 420f, 390f); quadTo(620f, 440f, 820f, 370f)
            quadTo(1050f, 290f, 1280f, 400f); lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        TvArt.path(c, 0xFF3D3A55.toInt(), null, 0f) {
            moveTo(0f, 500f); quadTo(300f, 430f, 640f, 480f); quadTo(980f, 520f, 1280f, 460f)
            lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        // Tree and treehouse in the .86 scaled group
        c.save()
        c.translate(404f, -66f)
        c.scale(0.86f, 0.86f)
        TvArt.path(c, 0xFF6B4B33.toInt(), null, 0f) {
            moveTo(172f, 600f); cubicTo(184f, 520f, 176f, 470f, 170f, 420f)
            lineTo(176f, 330f); lineTo(220f, 330f); lineTo(228f, 424f)
            cubicTo(220f, 480f, 220f, 530f, 236f, 600f); close()
        }
        listOf(
            floatArrayOf(118f, 268f, 56f), floatArrayOf(272f, 262f, 60f), floatArrayOf(195f, 226f, 66f),
            floatArrayOf(84f, 318f, 42f), floatArrayOf(308f, 318f, 44f)
        ).forEach { TvArt.circle(c, it[0], it[1], it[2], 0xFF20604F.toInt()) }
        listOf(
            floatArrayOf(150f, 232f, 40f), floatArrayOf(238f, 216f, 38f),
            floatArrayOf(96f, 288f, 28f), floatArrayOf(296f, 276f, 32f)
        ).forEach { TvArt.circle(c, it[0], it[1], it[2], 0xFF2F7D63.toInt()) }
        TvArt.roundRect(c, 116f, 400f, 158f, 12f, 3f, 0xFF8A5A3C.toInt())
        TvArt.roundRect(c, 136f, 322f, 118f, 78f, 0f, 0xFFA8703F.toInt())
        listOf(342f, 362f, 382f).forEach { TvArt.line(c, 136f, it, 254f, it, 0xFF8A5A3C.toInt(), 3f) }
        TvArt.path(c, 0xFFC25E4A.toInt(), null, 0f) { moveTo(120f, 328f); lineTo(195f, 270f); lineTo(270f, 328f); close() }
        TvArt.circle(c, 172f, 358f, 17f, 0xFFFFE2A0.toInt())
        c.drawCircle(172f, 358f, 17f, TvArt.stroke(0xFF543A27.toInt(), 5f))
        TvArt.path(c, 0xFF543A27.toInt(), null, 0f) {
            moveTo(212f, 400f); lineTo(212f, 364f); cubicTo(212f, 345f, 240f, 345f, 240f, 364f); lineTo(240f, 400f); close()
        }
        c.restore()
        // The cat looks out from beside the treehouse, in page coordinates.
        TvArt.drawCatFace(c, 630f, 262f, 0.5f)
        TvArt.path(c, 0xFF0D2A2B.toInt(), null, 0f) {
            moveTo(0f, 548f); quadTo(360f, 510f, 700f, 536f); quadTo(1000f, 562f, 1280f, 528f)
            lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
    }

    private fun drawSwing(c: Canvas, offsetX: Float, offsetY: Float) {
        val s = 0.86f
        val ropeX = 496.9f - 460f + offsetX
        val ropeTop = 217.8f - 180f + offsetY
        val ropeBottom = 303.8f - 180f + offsetY
        TvArt.line(c, ropeX, ropeTop, ropeX, ropeBottom, 0xFFE8DCC6.toInt(), 3f)
        c.drawCircle(ropeX, 319.3f - 180f + offsetY, 18f * s, TvArt.stroke(0xFF0C2527.toInt(), 10f * s))
    }
}
