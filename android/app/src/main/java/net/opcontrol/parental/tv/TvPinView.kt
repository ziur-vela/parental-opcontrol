// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import net.opcontrol.parental.R
import net.opcontrol.parental.core.PinHasher
import net.opcontrol.parental.core.TvPinEvent
import net.opcontrol.parental.core.TvPinPolicy
import net.opcontrol.parental.core.TvPinSession
import net.opcontrol.parental.core.TvPinVerifyRequest
import net.opcontrol.parental.core.TvPinWheel
import net.opcontrol.parental.core.TvWheelSide
import net.opcontrol.parental.storage.PinLockoutStore
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * The parent PIN wheel from the drawing. The wheel always shows # # # and never the
 * numbers. Every entered number blinks the whole wheel yellow in the same way.
 * PBKDF2 runs on one background thread; abandoned 4+ digit entries count as one failure.
 */
class TvPinView(
    context: Context,
    private val hashProvider: () -> String?,
    private val listener: Listener
) : View(context) {
    interface Listener {
        fun onVerified()
        fun onCancelled()
    }

    private val wheel = TvPinWheel()
    private val lockout = PinLockoutStore(context)
    private val handler = Handler(Looper.getMainLooper())
    private val verifyExecutor = Executors.newSingleThreadExecutor()
    private var errorText: String? = null
    private var blinkUntilMs = 0L
    @Volatile private var released = false
    @Volatile private var latestVersion = -1L
    private var checking = false
    private val session = TvPinSession(
        hasPin = { !hashProvider().isNullOrBlank() },
        checkLockout = { lockout.check() },
        registerFailure = { lockout.registerFailure() },
        resetLockout = { lockout.reset() },
        onEvent = { event -> handleEvent(event) }
    )
    private val idleSubmit = Runnable {
        val request = session.idleSubmit()
        if (request == null) {
            latestVersion = session.currentVersion()
            checking = false
            invalidate()
        } else {
            runRequest(request)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(0xFF140D36.toInt())
    }

    override fun onDetachedFromWindow() {
        released = true
        handler.removeCallbacks(idleSubmit)
        session.abandonEntry()
        verifyExecutor.shutdownNow()
        super.onDetachedFromWindow()
    }

    private fun handleEvent(event: TvPinEvent) {
        errorText = when (event) {
            TvPinEvent.Verified -> null
            TvPinEvent.NoPin -> context.getString(R.string.tv_pin_no_pin)
            is TvPinEvent.Wrong -> if (event.attemptsRemaining > 0) {
                context.getString(R.string.tv_pin_wrong) + " " +
                    context.getString(R.string.tv_pin_attempts, event.attemptsRemaining)
            } else {
                context.getString(R.string.tv_pin_wrong)
            }
            is TvPinEvent.TooMany -> context.getString(R.string.tv_pin_too_many, event.remainingSeconds)
        }
        invalidate()
        if (event == TvPinEvent.Verified) listener.onVerified()
    }

    private fun runRequest(request: TvPinVerifyRequest?) {
        if (request == null || released) return
        val hash = hashProvider()
        if (hash.isNullOrBlank()) return
        latestVersion = request.version
        // Quiet while still typing: "Checking" made people stop before the last digits.
        checking = request.reason == net.opcontrol.parental.core.TvPinVerifyReason.SUBMIT
        invalidate()
        verifyExecutor.execute {
            if (released || request.version != latestVersion) return@execute
            val ok = PinHasher.verify(hash, request.input)
            if (released) return@execute
            handler.post {
                if (released) return@post
                if (request.version != latestVersion) return@post
                checking = false
                session.onVerifyResult(request.version, ok)
                invalidate()
            }
        }
    }

    /** Called by Back, Home/leaving, the lock overlay or detaching. Counts 4+ digits once. */
    fun abandonEntry() {
        handler.removeCallbacks(idleSubmit)
        session.abandonEntry()
        latestVersion = session.currentVersion()
        checking = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val scale = minOf(w / TvArt.DESIGN_W, h / TvArt.DESIGN_H)
        val dx = (w - TvArt.DESIGN_W * scale) / 2f
        val dy = (h - TvArt.DESIGN_H * scale) / 2f
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        canvas.drawRect(0f, 0f, TvArt.DESIGN_W, TvArt.DESIGN_H, TvArt.fill(0xFF140D36.toInt()))
        TvArt.drawLuna(canvas, 148f, 144f, 40f)
        val title = TvArt.textPaint(context, 0xFFFFF6C8.toInt(), 54f, display = true)
        canvas.drawText(context.getString(R.string.tv_parents_only), 96f, 282f, title)
        val prompt = TvArt.textPaint(context, 0xFFD8D1FB.toInt(), 23f)
        canvas.drawText(context.getString(R.string.tv_enter_pin), 96f, 326f, prompt)
        TvArt.roundRect(canvas, 96f, 572f, 112f, 56f, 28f, 0x00000000, strokeColor = 0xFF8F82D8.toInt(), strokeWidth = 2f)
        val back = TvArt.textPaint(context, 0xFFF4F1FF.toInt(), 20f, align = Paint.Align.CENTER)
        canvas.drawText(context.getString(R.string.tv_back), 152f, 607f, back)

        val entryLength = session.currentInput().length
        val count = min(entryLength, 4)
        val activeMarks = if (entryLength >= 4) 4 else entryLength
        for (i in 0 until 4) {
            val cx = 566f + 37f + i * (74f + 28f)
            TvArt.circle(canvas, cx, 104f, 12f, if (i < activeMarks || entryLength >= 4) 0xFFF6DC7E.toInt() else 0x00000000)
            val underline = if (i == count && entryLength < 4) 0xFFFFFFFF.toInt() else 0xFF6A5BC0.toInt()
            TvArt.roundRect(canvas, cx - 37f, 136f, 74f, 5f, 2.5f, underline)
        }

        val blinking = SystemClock.uptimeMillis() < blinkUntilMs
        val cx = 756f
        val cy = 420f
        TvArt.circle(canvas, cx, cy, 190f, if (blinking) 0xFFFFD84D.toInt() else 0xFFF4F1FF.toInt())
        canvas.drawCircle(cx, cy, 75f, TvArt.stroke(if (blinking) 0xFFE0A820.toInt() else 0xFFCFC7F7.toInt(), 3f))
        val hashPaint = TvArt.textPaint(context, 0xFF1B1442.toInt(), 46f, display = true, align = Paint.Align.CENTER)
        canvas.drawText("#", 626f, 436f, hashPaint)
        canvas.drawText("#", 756f, 436f, hashPaint)
        canvas.drawText("#", 886f, 436f, hashPaint)
        val upArrow = if (wheel.upDimmed) 0x334B3F94 else 0xFF4B3F94.toInt()
        TvArt.path(canvas, upArrow, null, 0f) { moveTo(756f, 279f); lineTo(774f, 301f); lineTo(738f, 301f); close() }
        if (wheel.downIsZero) {
            canvas.drawText("0", 756f, 554f, hashPaint)
        } else {
            TvArt.path(canvas, 0xFF4B3F94.toInt(), null, 0f) { moveTo(756f, 561f); lineTo(738f, 539f); lineTo(774f, 539f); close() }
        }

        var top = 290f
        for (row in 0 until 3) {
            val pillHeight = if (row == 2) 108f else 54f
            val active = row == wheel.row
            val strokeColor = if (active) 0xFFF6DC7E.toInt() else 0x00000000
            TvArt.roundRect(canvas, 1006f, top, 178f, pillHeight, 27f, 0x00000000, strokeColor = strokeColor, strokeWidth = 3f)
            val text = TvArt.textPaint(
                context,
                if (active) 0xFFFFFFFF.toInt() else 0xFFA79BE6.toInt(),
                30f,
                display = true,
                align = Paint.Align.CENTER
            )
            val digits = TvPinWheel.ROW_DIGITS[row]
            for (i in 0 until 3) {
                canvas.drawText(digits[i], 1006f + 38f + i * 51f, top + 39f, text)
            }
            if (row == 2) {
                canvas.drawText("0", 1006f + 89f, top + 54f + 39f, text)
            }
            top += pillHeight + 14f
        }

        val status = if (checking) context.getString(R.string.tv_pin_checking) else errorText
        if (!status.isNullOrBlank()) {
            val color = if (checking) 0xFFD8D1FB.toInt() else 0xFFFFB3A7.toInt()
            val statusPaint = TvArt.textPaint(context, color, 22f, align = Paint.Align.CENTER)
            canvas.drawText(status, 756f, 668f, statusPaint)
        }
        canvas.restore()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val repeatCount = event?.repeatCount ?: 0
        if (!TvPinPolicy.acceptsKeyRepeat(repeatCount)) return true
        // Moving between rows also counts as still typing.
        if (session.hasEntry()) {
            handler.removeCallbacks(idleSubmit)
            handler.postDelayed(idleSubmit, TvPinPolicy.IDLE_SUBMIT_MS)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                wheel.up()
                invalidate()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val zero = wheel.down()
                if (zero != null) addDigit(zero) else invalidate()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                addDigit(wheel.digitFor(TvWheelSide.LEFT))
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                addDigit(wheel.digitFor(TvWheelSide.RIGHT))
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                addDigit(wheel.digitFor(TvWheelSide.MIDDLE))
                true
            }
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> pressNumber(0)
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> pressNumber(1)
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> pressNumber(2)
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> pressNumber(3)
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> pressNumber(4)
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> pressNumber(5)
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> pressNumber(6)
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> pressNumber(7)
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> pressNumber(8)
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> pressNumber(9)
            KeyEvent.KEYCODE_BACK -> {
                if (session.hasEntry()) {
                    abandonEntry()
                } else {
                    listener.onCancelled()
                }
                true
            }
            else -> true
        }
    }

    private fun pressNumber(key: Int): Boolean {
        addDigit(wheel.digitForNumber(key) ?: "")
        return true
    }

    private fun addDigit(digit: String) {
        if (digit.isEmpty()) return
        blink()
        handler.removeCallbacks(idleSubmit)
        val request = session.append(digit)
        if (request == null) {
            latestVersion = session.currentVersion()
            checking = false
        } else {
            runRequest(request)
        }
        val length = session.currentInput().length
        if (session.hasEntry() && length < TvPinPolicy.MAX_LENGTH) {
            handler.postDelayed(idleSubmit, TvPinPolicy.IDLE_SUBMIT_MS)
        }
        invalidate()
    }

    private fun blink() {
        blinkUntilMs = SystemClock.uptimeMillis() + TvPinPolicy.BLINK_MS
        invalidate()
        postInvalidateDelayed(TvPinPolicy.BLINK_MS + 10)
    }
}
