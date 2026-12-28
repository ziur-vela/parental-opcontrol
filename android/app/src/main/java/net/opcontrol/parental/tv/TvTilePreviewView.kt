// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import net.opcontrol.parental.core.TvAppConfig

/** Small preview of how an app tile looks on Home, reusing the Home picture cache. */
class TvTilePreviewView(context: Context) : View(context) {
    var app: TvAppConfig = TvAppConfig()
        set(value) {
            if (field == value && picture != null) return
            field = value
            picture?.let { if (!it.isRecycled) it.recycle() }
            picture = TvHomePictures.load(context, value)
            invalidate()
        }
    private var picture: Bitmap? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val bmp = picture
        if (bmp == null || bmp.isRecycled) {
            canvas.drawColor(parseColorSafe(app.color, 0xFF5B8CFF.toInt()))
            return
        }
        // Fit the whole 264x150 Home tile without cutting the icon or name.
        val scale = minOf(w / bmp.width, h / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        dst.set(left, top, left + dw, top + dh)
        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
    }
}
