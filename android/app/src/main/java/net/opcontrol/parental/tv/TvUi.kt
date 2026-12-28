// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** Shared plain-View styling for the TV parent area. */
object TvUi {
    val BG = Color.parseColor("#140D36")
    val SIDEBAR = Color.parseColor("#1B1447")
    val SURFACE = Color.parseColor("#1F1952")
    val TEXT = Color.parseColor("#F4F1FF")
    val MUTED = Color.parseColor("#D8D1FB")
    val CREAM = Color.parseColor("#FFF6C8")
    val GOLD = Color.parseColor("#FFD84D")
    val GREEN = Color.parseColor("#7EE8C4")
    val RED = Color.parseColor("#FFB3A7")
    val OUTLINE = Color.parseColor("#6A5BC0")
    val INK = Color.parseColor("#1B1442")

    /** Space between buttons side by side: more than the focus frame plus its growth. */
    const val FOCUS_GAP = 22

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun applyWeight(view: TextView, weight: Int) {
        try {
            view.fontVariationSettings = "'wght' $weight"
        } catch (_: Exception) {
        }
    }

    fun rounded(fill: Int, stroke: Int, radiusDp: Int, context: Context, strokeDp: Int = 2): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(context, strokeDp), stroke)
        }

    fun text(context: Context, value: String, sizeSp: Float, color: Int, display: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            typeface = if (display) TvArt.displayFont(context, 600) else TvArt.bodyFont(context, 700)
            applyWeight(this, if (display) 600 else 700)
        }

    fun button(
        context: Context,
        label: String,
        primary: Boolean = false,
        radiusDp: Int = 16,
        fill: Int? = null,
        stroke: Int? = null,
        textSize: Float = 18f,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        this.textSize = textSize
        typeface = TvArt.displayFont(context, 600)
        applyWeight(this, 600)
        gravity = Gravity.CENTER
        isClickable = true
        contentDescription = label
        minHeight = dp(context, 44)
        minWidth = dp(context, 84)
        setPadding(dp(context, 20), dp(context, 8), dp(context, 20), dp(context, 8))
        val normalFill = fill ?: if (primary) Color.parseColor("#3A2F7A") else Color.parseColor("#2A2160")
        val normalStroke = stroke ?: if (primary) Color.parseColor("#F6DC7E") else Color.parseColor("#5A4BB0")
        val normalText = if (primary) CREAM else TEXT
        setTextColor(normalText)
        var drawable: TvFocusDrawable? = null
        drawable = TvFocus.attach(
            view = this,
            radiusDp = radiusDp,
            normalFill = normalFill,
            normalStroke = normalStroke,
            focusedFill = GOLD,
            focusedStroke = Color.parseColor("#FFF6C8"),
            selectedFill = Color.parseColor("#3A2F7A"),
            selectedStroke = GOLD,
            strokeDp = 2,
            focusedStrokeDp = 3,
            scale = TvFocus.PARENT_SCALE,
            applyText = { focused ->
                setTextColor(
                    if (focused) INK
                    else if (drawable?.selected == true) CREAM
                    else if (primary) CREAM else TEXT
                )
            }
        )
        setOnClickListener { onClick() }
    }

    fun navItem(
        context: Context,
        label: String,
        selected: Boolean,
        iconKind: Int? = null,
        onClick: () -> Unit
    ): TextView {
        var drawable: TvFocusDrawable? = null
        val item = text(context, label, 20f, if (selected) Color.WHITE else Color.parseColor("#CFC7F7"), display = false).apply {
            isClickable = true
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12))
            if (iconKind != null) {
                val icon = TvNavIconDrawable(context, iconKind, if (selected) Color.WHITE else Color.parseColor("#CFC7F7"))
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
                compoundDrawablePadding = dp(context, 14)
            }
            drawable = TvFocus.attach(
                view = this,
                radiusDp = 18,
                normalFill = Color.TRANSPARENT,
                normalStroke = Color.TRANSPARENT,
                focusedFill = GOLD,
                focusedStroke = Color.parseColor("#FFF6C8"),
                selectedFill = Color.parseColor("#3A2F7A"),
                selectedStroke = Color.TRANSPARENT,
                strokeDp = 2,
                focusedStrokeDp = 3,
                scale = TvFocus.PARENT_SCALE,
                applyText = { focused ->
                    setTextColor(if (focused) INK else if (drawable?.selected == true) Color.WHITE else Color.parseColor("#CFC7F7"))
                }
            )
            drawable?.selected = selected
            setOnClickListener { onClick() }
        }
        return item
    }

    fun ring(context: Context, focused: Boolean, primary: Boolean = false): GradientDrawable =
        rounded(
            if (focused) GOLD else if (primary) Color.parseColor("#3A2F7A") else Color.parseColor("#2A2160"),
            if (focused) Color.parseColor("#FFF6C8") else if (primary) Color.parseColor("#F6DC7E") else Color.parseColor("#5A4BB0"),
            22, context, if (focused) 3 else 2
        )
}

/** Line icons for the Parents sidebar, drawn in the 28x28 viewBox of the drawings. */
class TvNavIconDrawable(context: Context, private val kind: Int, var color: Int) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val size = (26f * density + 0.5f).toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    override fun getIntrinsicWidth(): Int = size
    override fun getIntrinsicHeight(): Int = size

    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 28f
        val dx = b.left + (b.width() - 28f * s) / 2f
        val dy = b.top + (b.height() - 28f * s) / 2f
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(s, s)
        paint.color = color
        paint.strokeWidth = 2.4f
        fill.color = color
        when (kind) {
            NAV_APPS -> {
                canvas.drawRect(4f, 4f, 12f, 12f, paint)
                canvas.drawRect(16f, 4f, 24f, 12f, paint)
                canvas.drawRect(4f, 16f, 12f, 24f, paint)
                canvas.drawRect(16f, 16f, 24f, 24f, paint)
            }
            NAV_LOOK -> {
                canvas.drawRect(4f, 5f, 24f, 23f, paint)
                path.reset(); path.moveTo(4f, 19f); path.lineTo(10f, 13f); path.lineTo(15f, 18f); path.lineTo(19f, 15f); path.lineTo(24f, 19f)
                canvas.drawPath(path, paint)
                canvas.drawCircle(18f, 10f, 2f, paint)
            }
            NAV_TIME -> {
                canvas.drawCircle(14f, 14f, 10f, paint)
                path.reset(); path.moveTo(14f, 8f); path.lineTo(14f, 14f); path.lineTo(18f, 17f)
                canvas.drawPath(path, paint)
            }
            NAV_ANDROID -> {
                path.reset(); path.moveTo(3f, 11f); path.quadTo(10f, 4f, 25f, 11f)
                canvas.drawPath(path, paint)
                path.reset(); path.moveTo(7f, 15.5f); path.quadTo(14f, 9f, 21f, 15.5f)
                canvas.drawPath(path, paint)
                path.reset(); path.moveTo(11f, 20f); path.quadTo(14f, 17f, 17f, 20f)
                canvas.drawPath(path, paint)
            }
            NAV_THIS_TV -> {
                canvas.drawCircle(14f, 14f, 4f, paint)
                canvas.drawLine(14f, 3f, 14f, 7f, paint)
                canvas.drawLine(14f, 21f, 14f, 25f, paint)
                canvas.drawLine(3f, 14f, 7f, 14f, paint)
                canvas.drawLine(21f, 14f, 25f, 14f, paint)
                canvas.drawLine(6.2f, 6.2f, 9f, 9f, paint)
                canvas.drawLine(19f, 19f, 21.8f, 21.8f, paint)
                canvas.drawLine(6.2f, 21.8f, 9f, 19f, paint)
                canvas.drawLine(19f, 9f, 21.8f, 6.2f, paint)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSPARENT

    companion object {
        const val NAV_APPS = 0
        const val NAV_LOOK = 1
        const val NAV_TIME = 2
        const val NAV_ANDROID = 3
        const val NAV_THIS_TV = 4
    }
}
