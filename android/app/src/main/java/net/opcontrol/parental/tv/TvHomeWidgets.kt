// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.view.View
import android.widget.ImageView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvHomeConfig
import kotlin.math.max

internal object TvFitText {
    fun fit(
        text: String,
        paint: TextPaint,
        maxWidth: Float,
        baseSize: Float,
        minSize: Float,
        maxLines: Int
    ): List<String> {
        if (text.isBlank()) return emptyList()
        var size = baseSize
        val words = text.trim().split(Regex("\\s+"))
        while (true) {
            paint.textSize = size
            // Shrink before breaking a word in the middle.
            if (size > minSize && words.any { paint.measureText(it) > maxWidth }) {
                size -= 1f
                continue
            }
            val lines = ArrayList<String>()
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                    if (current.isEmpty() && paint.measureText(word) > maxWidth) {
                        var part = ""
                        for (ch in word) {
                            if (paint.measureText(part + ch) <= maxWidth || part.isEmpty()) {
                                part += ch
                            } else {
                                lines.add(part)
                                part = ch.toString()
                            }
                        }
                        current = part
                    } else {
                        current = candidate
                    }
                } else {
                    lines.add(current)
                    current = word
                    if (paint.measureText(current) > maxWidth) {
                        var part = ""
                        for (ch in current) {
                            if (paint.measureText(part + ch) <= maxWidth || part.isEmpty()) part += ch
                            else {
                                lines.add(part)
                                part = ch.toString()
                            }
                        }
                        current = part
                    }
                }
            }
            if (current.isNotEmpty()) lines.add(current)
            if ((lines.size <= maxLines && lines.all { paint.measureText(it) <= maxWidth + 0.5f }) || size <= minSize) {
                if (lines.size > maxLines) {
                    return lines.take(maxLines)
                }
                return lines
            }
            size -= 1f
        }
    }
}

class TvFitTextView(context: Context, private val baseSize: Float) : View(context) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = TvArt.bodyFont(context, 700)
        textAlign = Paint.Align.CENTER
        TvArt.applyWeight(this, 700)
    }
    private var lines: List<String> = emptyList()
    private var lineHeight = 0f
    private var currentText = ""
    private var currentColor = Color.WHITE
    private var currentMaxLines = 1
    private var currentSize = baseSize

    fun setSpec(text: String, color: Int, maxLines: Int, size: Float = baseSize) {
        if (text == currentText && color == currentColor && maxLines == currentMaxLines && size == currentSize) return
        currentText = text
        currentColor = color
        currentMaxLines = maxLines
        currentSize = size
        paint.color = color
        lines = if (text.isBlank()) emptyList() else TvFitText.fit(text, paint, width.coerceAtLeast(1).toFloat(), size, 9f, maxLines)
        lineHeight = paint.textSize * 1.05f
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val old = currentText
        currentText = ""
        setSpec(old, currentColor, currentMaxLines, currentSize)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (lines.isEmpty()) return
        val cx = width / 2f
        val total = (lines.size - 1) * lineHeight
        var baseline = (height - total) / 2f - (paint.ascent() + paint.descent()) / 2f
        for (line in lines) {
            canvas.drawText(line, cx, baseline, paint)
            baseline += lineHeight
        }
    }
}

/** One pre-rendered tile picture; onDraw only blits the cached bitmap and lock badge. */
class TvTileCardView(context: Context) : View(context) {
    private var picture: Bitmap? = null
    private var pictureKey: String = ""
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val lockOverlay = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x96140D36.toInt(); style = Paint.Style.FILL }
    private val lockFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD84D.toInt(); style = Paint.Style.FILL }
    private val lockStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD84D.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val lockBody = RectF()
    private val lockPath = Path()
    private var locked = false

    init {
        setWillNotDraw(false)
    }

    fun setPicture(key: String, bitmap: Bitmap?) {
        if (key == pictureKey && bitmap === picture) return
        if (picture !== bitmap && picture != null && !picture!!.isRecycled) picture!!.recycle()
        pictureKey = key
        picture = bitmap
        invalidate()
    }

    fun setLocked(value: Boolean) {
        if (locked == value) return
        locked = value
        invalidate()
    }

    fun releasePicture() {
        val old = picture ?: return
        if (!old.isRecycled) old.recycle()
        picture = null
        pictureKey = ""
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = picture
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)
        } else {
            canvas.drawColor(0xFF5B8CFF.toInt())
        }
        if (!locked) return
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 26f, 26f, lockOverlay)
        val cx = width - 34f
        val cy = 34f
        canvas.drawCircle(cx, cy, 22f, lockOverlay)
        lockBody.set(cx - 9f, cy - 1f, cx + 9f, cy + 11f)
        canvas.drawRoundRect(lockBody, 2f, 2f, lockFill)
        lockPath.reset()
        lockPath.moveTo(cx - 6f, cy - 1f)
        lockPath.lineTo(cx - 6f, cy - 5f)
        lockPath.quadTo(cx - 6f, cy - 12f, cx, cy - 12f)
        lockPath.quadTo(cx + 6f, cy - 12f, cx + 6f, cy - 5f)
        lockPath.lineTo(cx + 6f, cy - 1f)
        canvas.drawPath(lockPath, lockStroke)
    }
}

class TvHeaderView(context: Context) : View(context) {
    private var data: TvHeaderVisual? = null
    private var config: TvHomeConfig = TvHomeConfig()
    private val greetingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1FF.toInt(); textSize = 44f; typeface = TvArt.displayFont(context, 600)
        TvArt.applyWeight(this, 600)
    }
    private val clockPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1FF.toInt(); textSize = 58f; textAlign = Paint.Align.RIGHT; typeface = TvArt.clockFont(context)
        TvArt.applyWeight(this, 500)
    }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFF6C8.toInt(); textSize = 32f; typeface = TvArt.clockFont(context)
        TvArt.applyWeight(this, 500)
    }
    private val smallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD8D1FB.toInt(); textSize = 18f; typeface = TvArt.bodyFont(context, 700)
        TvArt.applyWeight(this, 700)
    }
    private val panelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE615103A.toInt(); style = Paint.Style.FILL }
    private val panelStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6A5BC0.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val barBack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A2F7A.toInt(); style = Paint.Style.FILL }
    private val barFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val panel = RectF(954f, 118f, 1216f, 222f)
    private val barRect = RectF(972f, 170f, 1198f, 180f)
    private val cat: Bitmap = run {
        val bmp = Bitmap.createBitmap(84, 84, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        TvArt.circle(c, 42f, 42f, 42f, 0xFF3DDC97.toInt())
        TvArt.drawCatFace(c, 42f, 46f, 1f)
        bmp
    }

    fun setData(config: TvHomeConfig, header: TvHeaderVisual?) {
        val changed = this.config != config || data != header
        this.config = config
        this.data = header
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = data ?: return
        canvas.drawBitmap(cat, 64f, 46f, null)
        canvas.drawText(h.greeting, 166f, 104f, greetingPaint)
        if (config.showClock) canvas.drawText(h.clock, 1216f, 92f, clockPaint)
        if (!config.showTimeLeft) return
        canvas.drawRoundRect(panel, 22f, 22f, panelFill)
        canvas.drawRoundRect(panel, 22f, 22f, panelStroke)
        canvas.drawText(h.timeText, 972f, 158f, timePaint)
        val timeWidth = timePaint.measureText(h.timeText)
        canvas.drawText(h.timeLabel, 972f + timeWidth + 8f, 156f, smallPaint)
        // Counting down to bedtime has no "used so far", so there is nothing for the bar to show.
        val percent = h.progressPercent ?: 0
        if (percent > 0 || h.timeText.startsWith("0")) canvas.drawRoundRect(barRect, 5f, 5f, barBack)
        val progress = percent.coerceIn(0, 100) / 100f
        if (progress > 0f) {
            barFill.color = h.progressColor
            canvas.drawRoundRect(barRect.left, barRect.top, barRect.left + barRect.width() * progress, barRect.bottom, 5f, 5f, barFill)
        }
        // A long schedule name gets smaller letters instead of running out of the box.
        val size = smallPaint.textSize
        val room = panel.right - 14f - 972f
        val wide = smallPaint.measureText(h.nextLockText)
        if (wide > room) smallPaint.textSize = (size * room / wide).coerceAtLeast(11f)
        canvas.drawText(h.nextLockText, 972f, 204f, smallPaint)
        smallPaint.textSize = size
    }
}

/** One pre-rendered frame+shadow layer; only its scale changes with the focused tile. */
class TvFocusFrameView(context: Context) : View(context) {
    private var frame: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun setFrame(bitmap: Bitmap) {
        if (frame === bitmap) return
        if (frame != null && !frame!!.isRecycled) frame!!.recycle()
        frame = bitmap
        invalidate()
    }

    fun release() {
        val old = frame ?: return
        if (!old.isRecycled) old.recycle()
        frame = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = frame
        if (bmp != null && !bmp.isRecycled) canvas.drawBitmap(bmp, 0f, 0f, paint)
    }
}

class TvParentButton(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE615103A.toInt(); style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6A5BC0.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val focusStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD84D.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val darkStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF140D36.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4F1FF.toInt(); textSize = 18f; typeface = TvArt.displayFont(context, 600)
        TvArt.applyWeight(this, 600)
    }
    private val lockFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD84D.toInt(); style = Paint.Style.FILL }
    private val lockStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD84D.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val lockPath = Path()
    private val lockBody = RectF()
    private val label = context.getString(R.string.tv_parents)
    private val glowRect = RectF()
    var focusedLook = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // The view is drawn in a layer of its own size, so the glow needs its room inside the view.
        val room = GLOW_ROOM.toFloat()
        val w = width - room * 2f
        val h = height - room * 2f
        canvas.save()
        canvas.translate(room, room)
        if (focusedLook) {
            glowRect.set(0f, 0f, w, h)
            TvFocus.drawSoft(canvas, glowRect, 26f, 24f, TvFocus.GLOW_COLOR, 150)
        }
        canvas.drawRoundRect(0f, 0f, w, h, 26f, 26f, fill)
        canvas.drawRoundRect(1f, 1f, w - 1f, h - 1f, 25f, 25f, stroke)
        if (focusedLook) {
            canvas.drawRoundRect(4f, 4f, w - 4f, h - 4f, 22f, 22f, darkStroke)
            canvas.drawRoundRect(2f, 2f, w - 2f, h - 2f, 24f, 24f, focusStroke)
        }
        val cx = 30f
        val cy = 22f
        lockBody.set(cx - 9f, cy - 1f, cx + 9f, cy + 11f)
        canvas.drawRoundRect(lockBody, 2f, 2f, lockFill)
        lockPath.reset()
        lockPath.moveTo(cx - 6f, cy - 1f)
        lockPath.lineTo(cx - 6f, cy - 5f)
        lockPath.quadTo(cx - 6f, cy - 12f, cx, cy - 12f)
        lockPath.quadTo(cx + 6f, cy - 12f, cx + 6f, cy - 5f)
        lockPath.lineTo(cx + 6f, cy - 1f)
        canvas.drawPath(lockPath, lockStroke)
        val baseline = (h - textPaint.ascent() - textPaint.descent()) / 2f
        canvas.drawText(label, 52f, baseline, textPaint)
        canvas.restore()
    }

    companion object {
        /** Empty space on every side of the button, for the glow. */
        const val GLOW_ROOM = 26
    }
}

/** Builds the tile pictures once per app/list/picture/version change. */
object TvHomePictures {
    const val W = 264
    const val H = 150

    fun pictureKey(context: Context, app: TvAppConfig): String {
        val version = try {
            val info = context.packageManager.getPackageInfo(app.packageName, 0)
            "${info.longVersionCode}:${info.lastUpdateTime}"
        } catch (_: Exception) {
            "missing"
        }
        return listOf(app.packageName, app.pictureMode, app.color, app.customPictureUri.orEmpty(), app.displayName, version, TvServerPictures.generation.toString()).joinToString("|")
    }

    fun load(context: Context, app: TvAppConfig): Bitmap {
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), 26f, 26f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        val bg = parseColorSafe(app.color, 0xFF5B8CFF.toInt())
        when (app.pictureMode) {
            TvAppConfig.PICTURE_CUSTOM -> {
                val custom = TvLocalPictures.appPicture(context, app)
                if (custom != null) drawCenterCrop(canvas, custom, RectF(0f, 0f, W.toFloat(), H.toFloat()))
                else {
                    canvas.drawColor(bg)
                    drawInitial(context, canvas, app, bg, RectF(0f, 0f, W.toFloat(), H.toFloat()))
                }
            }
            TvAppConfig.PICTURE_COLOR -> {
                canvas.drawColor(bg)
                drawInitial(context, canvas, app, bg, RectF(0f, 0f, W.toFloat(), H.toFloat()))
            }
            else -> {
                val banner = TvInstalledApps.banner(context, app.packageName)
                if (banner != null) {
                    val cached = banner.toCachedBitmap()
                    drawCenterCrop(canvas, cached, RectF(0f, 0f, W.toFloat(), H.toFloat()))
                    cached.recycle()
                } else {
                    canvas.drawColor(bg)
                    val icon = iconBitmap(context, app.packageName)
                    if (icon != null) {
                        canvas.drawBitmap(icon, 46f, 43f, null)
                        drawSideName(context, canvas, app.displayName, contrastColor(bg), RectF(124f, 28f, 254f, 122f))
                    } else {
                        drawInitial(context, canvas, app, bg, RectF(0f, 0f, W.toFloat(), H.toFloat()))
                    }
                }
            }
        }
        canvas.restore()
        return bitmap
    }

    private fun drawCenterCrop(canvas: Canvas, bitmap: Bitmap, bounds: RectF) {
        val scale = max(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val dst = RectF(
            bounds.left + (bounds.width() - w) / 2f,
            bounds.top + (bounds.height() - h) / 2f,
            bounds.left + (bounds.width() + w) / 2f,
            bounds.top + (bounds.height() + h) / 2f
        )
        canvas.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawInitial(context: Context, canvas: Canvas, app: TvAppConfig, bg: Int, bounds: RectF) {
        drawFittedCentered(context, canvas, app.displayName, bounds, contrastColor(bg), 34f, 12f, 2, true)
    }

    private fun drawSideName(context: Context, canvas: Canvas, text: String, color: Int, bounds: RectF) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            typeface = TvArt.displayFont(context, 600)
            TvArt.applyWeight(this, 600)
        }
        val lines = TvFitText.fit(text, paint, bounds.width(), 32f, 11f, 2)
        val lineHeight = paint.textSize * 1.05f
        val total = (lines.size - 1) * lineHeight
        var baseline = bounds.centerY() - total / 2f - (paint.ascent() + paint.descent()) / 2f
        for (line in lines) {
            canvas.drawText(line, bounds.left, baseline, paint)
            baseline += lineHeight
        }
    }

    private fun drawFittedCentered(context: Context, canvas: Canvas, text: String, bounds: RectF, color: Int, base: Float, min: Float, maxLines: Int, display: Boolean) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            this.color = color
            typeface = if (display) TvArt.displayFont(context, 600) else TvArt.bodyFont(context, 700)
            TvArt.applyWeight(this, if (display) 600 else 700)
        }
        val lines = TvFitText.fit(text, paint, bounds.width(), base, min, maxLines)
        val lineHeight = paint.textSize * 1.05f
        val total = (lines.size - 1) * lineHeight
        var baseline = bounds.centerY() - total / 2f - (paint.ascent() + paint.descent()) / 2f
        for (line in lines) {
            canvas.drawText(line, bounds.centerX(), baseline, paint)
            baseline += lineHeight
        }
    }

    private fun iconBitmap(context: Context, packageName: String): Bitmap? {
        val drawable = TvInstalledApps.icon(context, packageName) ?: return null
        val size = 64
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val clip = Path().apply { addRoundRect(RectF(4f, 4f, 60f, 60f), 14f, 14f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        try {
            if (drawable is AdaptiveIconDrawable) {
                val fg = drawable.foreground ?: drawable
                fg.setBounds(0, 0, size, size)
                fg.draw(canvas)
            } else {
                drawable.setBounds(0, 0, size, size)
                drawable.draw(canvas)
            }
        } catch (_: Exception) {
            canvas.drawColor(Color.TRANSPARENT)
        }
        canvas.restore()
        return bitmap
    }

    private fun Drawable.toCachedBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(528, 300, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        setBounds(0, 0, bmp.width, bmp.height)
        draw(c)
        return bmp
    }

    private fun contrastColor(bg: Int): Int {
        val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
        return if (luminance > 0.62) 0xFF1B1442.toInt() else 0xFFFFFFFF.toInt()
    }
}
