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
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import java.time.LocalTime
import kotlin.math.sin

enum class TvLockKind { BREAK, BEDTIME, DAILY, BLOCKED, BLOCKED_USED_UP, BLOCKED_SCHEDULED, BLOCKED_RULE }

data class TvLockContent(
    val kind: TvLockKind,
    val title: String,
    val subtitle: String,
    val clock: String,
    val appLabel: String? = null,
    val appIcon: Drawable? = null,
    val info: net.opcontrol.parental.core.TvTileInfo? = null,
    val childName: String? = null
)

enum class TvCharacterState { AWAKE, ASLEEP }

data class TvCharacterParams(
    val blink: Boolean = false,
    val antennaSwing: Float = 0f,
    val breathing: Float = 1f
)

/** ONE TV character with an awake and an asleep state, shared by both lock rooms. */
object TvCharacterPainter {
    fun draw(
        canvas: Canvas,
        state: TvCharacterState,
        cx: Float,
        cy: Float,
        scale: Float,
        rotationDeg: Float = 0f,
        params: TvCharacterParams = TvCharacterParams(),
        singleAntenna: Boolean = false
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotationDeg)
        canvas.scale(scale, scale)
        // Breathing scales around the bottom of the character.
        canvas.save()
        canvas.translate(0f, 116f)
        canvas.scale(1f, params.breathing)
        canvas.translate(0f, -116f)
        // Antennas behind the body
        drawAntenna(canvas, -14f, -112f, params.antennaSwing, -52f, -74f)
        if (!singleAntenna) drawAntenna(canvas, 14f, -112f, -params.antennaSwing, 48f, -70f)
        TvArt.oval(canvas, 0f, -112f, 44f, 12f, 0xFF8F3F33.toInt())
        TvArt.roundRect(canvas, -160f, -112f, 320f, 228f, 48f, 0xFFB14F3E.toInt())
        TvArt.roundRect(canvas, -160f, -116f, 320f, 220f, 48f, 0xFFE8795A.toInt())
        TvArt.path(canvas, null, 0xCCFFAB8A.toInt(), 7f) { moveTo(-112f, -104f); lineTo(100f, -104f) }
        TvArt.roundRect(canvas, -146f, -94f, 226f, 180f, 44f, 0xFF5A2F28.toInt())
        val screen = if (state == TvCharacterState.AWAKE) 0xFFC9F5E6.toInt() else 0xFF12333C.toInt()
        TvArt.roundRect(canvas, -136f, -84f, 206f, 160f, 36f, screen)
        val glareAlpha = if (state == TvCharacterState.AWAKE) 230 else 46
        TvArt.path(canvas, null, Color.argb(glareAlpha, 255, 255, 255), 8f) {
            moveTo(-116f, -42f); quadTo(-112f, -66f, -86f, -68f)
        }
        if (state == TvCharacterState.AWAKE) drawAwakeFace(canvas, params.blink)
        else drawAsleepFace(canvas)
        // Knobs and speaker
        TvArt.circle(canvas, 119f, -64f, 18f, 0xFFFFE2A0.toInt())
        TvArt.circle(canvas, 119f, -16f, 18f, 0xFFFFE2A0.toInt())
        canvas.drawCircle(119f, -64f, 18f, TvArt.stroke(0xFF5A2F28.toInt(), 5f))
        canvas.drawCircle(119f, -16f, 18f, TvArt.stroke(0xFF5A2F28.toInt(), 5f))
        TvArt.line(canvas, 119f, -64f, 127f, -75f, 0xFF5A2F28.toInt(), 5f)
        TvArt.line(canvas, 119f, -16f, 108f, -23f, 0xFF5A2F28.toInt(), 5f)
        TvArt.line(canvas, 102f, 24f, 136f, 24f, 0xFF5A2F28.toInt(), 7f)
        TvArt.line(canvas, 102f, 40f, 136f, 40f, 0xFF5A2F28.toInt(), 7f)
        TvArt.line(canvas, 102f, 56f, 136f, 56f, 0xFF5A2F28.toInt(), 7f)
        TvArt.line(canvas, 102f, 72f, 128f, 72f, 0xFF5A2F28.toInt(), 7f)
        if (state == TvCharacterState.ASLEEP) drawSleepingCap(canvas)
        canvas.restore()
        canvas.restore()
    }

    private fun drawAntenna(c: Canvas, baseX: Float, baseY: Float, swing: Float, dx: Float, dy: Float) {
        c.save()
        c.translate(baseX, baseY)
        c.rotate(swing)
        TvArt.line(c, 0f, 0f, dx, dy, 0xFF5A2F28.toInt(), 8f)
        TvArt.circle(c, dx - 2f, dy - 4f, 12f, 0xFFF6DC7E.toInt())
        c.restore()
    }

    private fun drawAwakeFace(c: Canvas, blink: Boolean) {
        TvArt.circle(c, -80f, -12f, 30f, 0xFFEFFFFA.toInt())
        TvArt.circle(c, 14f, -12f, 30f, 0xFFEFFFFA.toInt())
        if (blink) {
            TvArt.line(c, -91f, -3f, -65f, -3f, 0xFF17393D.toInt(), 6f)
            TvArt.line(c, 1f, -3f, 27f, -3f, 0xFF17393D.toInt(), 6f)
        } else {
            TvArt.oval(c, -78f, -3f, 11f, 15f, 0xFF17393D.toInt())
            TvArt.oval(c, 12f, -3f, 11f, 15f, 0xFF17393D.toInt())
            TvArt.circle(c, -74f, -9f, 4.5f, Color.WHITE)
            TvArt.circle(c, 16f, -9f, 4.5f, Color.WHITE)
        }
        c.drawCircle(-80f, -12f, 30f, TvArt.stroke(0xFFC25E4A.toInt(), 6f))
        c.drawCircle(14f, -12f, 30f, TvArt.stroke(0xFFC25E4A.toInt(), 6f))
        TvArt.path(c, null, 0xFFC25E4A.toInt(), 6f) { moveTo(-50f, -14f); quadTo(-33f, -24f, -16f, -14f) }
        TvArt.path(c, null, 0xFF17393D.toInt(), 7f) { moveTo(-52f, 38f); quadTo(-34f, 54f, -16f, 38f) }
        TvArt.oval(c, -114f, 20f, 15f, 9f, 0xE6FF9D8F.toInt())
        TvArt.oval(c, 48f, 20f, 15f, 9f, 0xE6FF9D8F.toInt())
    }

    private fun drawAsleepFace(c: Canvas) {
        TvArt.path(c, null, 0xFF8FE6D0.toInt(), 8f) {
            moveTo(-104f, -18f); quadTo(-84f, 0f, -64f, -18f)
            moveTo(-4f, -18f); quadTo(16f, 0f, 36f, -18f)
        }
        TvArt.path(c, null, 0xFF8FE6D0.toInt(), 7f) { moveTo(-50f, 32f); quadTo(-34f, 44f, -18f, 32f) }
        TvArt.oval(c, -114f, 20f, 15f, 9f, 0x73FF9D8F.toInt())
        TvArt.oval(c, 48f, 20f, 15f, 9f, 0x73FF9D8F.toInt())
    }

    private fun drawSleepingCap(c: Canvas) {
        TvArt.path(c, 0xFF6D85E0.toInt(), null, 0f) {
            moveTo(-28f, -114f); quadTo(4f, -222f, 104f, -214f)
            quadTo(196f, -204f, 194f, -84f); quadTo(188f, -72f, 178f, -84f)
            quadTo(168f, -140f, 108f, -114f); close()
        }
        TvArt.path(c, null, 0xFFF6DC7E.toInt(), 10f) {
            moveTo(20f, -176f); quadTo(48f, -158f, 50f, -116f)
            moveTo(92f, -212f); quadTo(116f, -170f, 112f, -122f)
            moveTo(160f, -190f); quadTo(150f, -160f, 140f, -138f)
        }
        TvArt.roundRect(c, -38f, -128f, 154f, 28f, 14f, Color.WHITE)
        TvArt.circle(c, 187f, -72f, 20f, Color.WHITE)
    }
}

/** Wide lock art redrawn from the new TV drawings. */
class TvLockSceneView(context: Context) : View(context) {
    var content: TvLockContent? = null
        set(value) {
            val old = field
            field = value
            if (isAttachedToWindow) {
                if (value == null) {
                    releaseBitmaps()
                } else if (old == null || old.kind != value.kind || old.title != value.title ||
                    old.subtitle != value.subtitle || old.appLabel != value.appLabel || roomBack == null
                ) {
                    prepareRoom()
                } else if (old.clock != value.clock) {
                    prepareTextLayer(value)
                }
            }
            invalidate()
        }
    var animate: Boolean = true
    private var startMs = SystemClock.uptimeMillis()
    private var ticking = false
    private var roomBack: Bitmap? = null
    private var roomFront: Bitmap? = null
    private var textLayer: Bitmap? = null
    private var charAwake: Bitmap? = null
    private var charBlink: Bitmap? = null
    private var charAsleep: Bitmap? = null
    private var catLayer: Bitmap? = null
    private var steamLayer: Bitmap? = null
    private var twinkleLayer: Bitmap? = null
    private var frontX = 0f
    private var frontY = 0f
    private var preparedKind: TvLockKind? = null
    private var preparedStaticKey: String? = null
    private var systemAnimationsAllowed = true
    private var powerInteractiveNow = true
    private val background = TvBackgroundRenderer()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val steamPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val twinklePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val calendar = java.util.Calendar.getInstance()
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC25E4A.toInt(); style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND
    }
    private val handThinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC25E4A.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
    }
    private val handDot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC25E4A.toInt(); style = Paint.Style.FILL
    }
    private val zPaint by lazy { TvArt.textPaint(context, 0xFFCFD8FF.toInt(), 58f, display = true) }

    private val ticker = object : Runnable {
        override fun run() {
            if (!shouldAnimate()) {
                ticking = false
                return
            }
            invalidate()
            postDelayed(this, FRAME_MS)
        }
    }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun resume() {
        refreshAnimationFlags()
        if (preparedKind == null) prepareRoom()
        if (shouldAnimate() && !ticking) {
            ticking = true
            startMs = SystemClock.uptimeMillis()
            postDelayed(ticker, FRAME_MS)
        }
        invalidate()
    }

    fun stop() {
        ticking = false
        removeCallbacks(ticker)
    }

    fun releaseBitmaps() {
        stop()
        roomBack?.recycle(); roomBack = null
        roomFront?.recycle(); roomFront = null
        textLayer?.recycle(); textLayer = null
        charAwake?.recycle(); charAwake = null
        charBlink?.recycle(); charBlink = null
        charAsleep?.recycle(); charAsleep = null
        catLayer?.recycle(); catLayer = null
        steamLayer?.recycle(); steamLayer = null
        twinkleLayer?.recycle(); twinkleLayer = null
        background.release()
        preparedKind = null
        preparedStaticKey = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prepareRoom()
        resume()
    }

    override fun onDetachedFromWindow() {
        releaseBitmaps()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        prepareRoom()
    }

    private fun refreshAnimationFlags() {
        val power = context.getSystemService(PowerManager::class.java)
        powerInteractiveNow = power == null || (power.isInteractive && !power.isPowerSaveMode)
        systemAnimationsAllowed = try {
            android.animation.ValueAnimator.areAnimatorsEnabled() &&
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) != 0f
        } catch (_: Exception) {
            true
        }
    }

    private fun shouldAnimate(): Boolean {
        if (!animate || !isAttachedToWindow || !isShown || windowVisibility != VISIBLE) return false
        return systemAnimationsAllowed && powerInteractiveNow
    }

    private fun prepareRoom() {
        val data = content ?: return
        val staticKey = "${data.kind}|${data.title}|${data.subtitle}|${data.appLabel.orEmpty()}"
        if (preparedKind == data.kind && preparedStaticKey == staticKey && roomBack != null) return
        releaseBitmaps()
        preparedKind = data.kind
        preparedStaticKey = staticKey
        when (data.kind) {
            TvLockKind.DAILY -> prepareDailyRoom()
            TvLockKind.BREAK -> prepareBreakRoom()
            TvLockKind.BEDTIME -> prepareBedroom()
            TvLockKind.BLOCKED, TvLockKind.BLOCKED_USED_UP, TvLockKind.BLOCKED_SCHEDULED, TvLockKind.BLOCKED_RULE -> {
                prepareBlockedRoom(data)
                prepareTwinkleLayer()
            }
        }
        prepareTextLayer(data)
    }

    private fun accentFor(kind: TvLockKind): Int = when (kind) {
        TvLockKind.DAILY -> 0xFF7EE8C4.toInt()
        TvLockKind.BEDTIME -> 0xFFFFE2A0.toInt()
        TvLockKind.BLOCKED, TvLockKind.BLOCKED_USED_UP, TvLockKind.BLOCKED_SCHEDULED, TvLockKind.BLOCKED_RULE -> 0xFFFFD84D.toInt()
        else -> 0xFFFFD98A.toInt()
    }

    private fun prepareDailyRoom() {
        background.prepare(
            context,
            net.opcontrol.parental.core.TvHomeConfig(theme = net.opcontrol.parental.core.TvHomeConfig.THEME_TREEHOUSE),
            DESIGN_W,
            DESIGN_H
        )
        val back = Bitmap.createBitmap(DESIGN_W, DESIGN_H, Bitmap.Config.RGB_565)
        background.draw(Canvas(back), TvArt.DESIGN_W, TvArt.DESIGN_H, 0f, false)
        roomBack = back
    }

    private fun prepareTextLayer(data: TvLockContent) {
        textLayer?.recycle()
        val bmp = Bitmap.createBitmap(600, 660, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-20f, 0f)
        drawLeftText(c, data, accentFor(data.kind))
        textLayer = bmp
    }

    private fun prepareBlockedRoom(data: TvLockContent) {
        val back = Bitmap.createBitmap(DESIGN_W, DESIGN_H, Bitmap.Config.RGB_565)
        val c = Canvas(back)
        drawBlockedWide(c, data, 0f, false, includeText = false)
        roomBack = back
    }

    private fun prepareTwinkleLayer() {
        val bmp = Bitmap.createBitmap(DESIGN_W, 360, Bitmap.Config.ARGB_8888)
        drawBlockedStars(Canvas(bmp), 0f, false)
        twinkleLayer = bmp
    }

    private fun renderCharacterLayer(state: TvCharacterState, singleAntenna: Boolean, blink: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(480, 460, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(220f, 300f)
        TvCharacterPainter.draw(
            c, state, 0f, 0f, 1f,
            params = TvCharacterParams(blink = blink, antennaSwing = 3f, breathing = 1f),
            singleAntenna = singleAntenna
        )
        return bmp
    }

    private fun prepareBedroomCharacter() {
        charAsleep?.recycle(); charAsleep = null
        charAsleep = renderCharacterLayer(TvCharacterState.ASLEEP, singleAntenna = true, blink = false)
    }

    private fun prepareCatLayer() {
        catLayer?.recycle()
        val bmp = Bitmap.createBitmap(150, 90, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(10f, 24f)
        c.scale(1.7f, 1.7f)
        drawCat(c, 0f, 0f, 1f, 1f)
        catLayer = bmp
    }

    private fun prepareSteamLayer() {
        steamLayer?.recycle()
        val bmp = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(40f, 70f)
        val paint = TvArt.stroke(0xFFE6F7EF.toInt(), 5f)
        val p1 = Path().apply { moveTo(-6f, -34f); quadTo(-14f, -44f, -6f, -54f) }
        val p2 = Path().apply { moveTo(10f, -34f); quadTo(18f, -44f, 10f, -54f) }
        c.drawPath(p1, paint)
        c.drawPath(p2, paint)
        steamLayer = bmp
    }

    private fun prepareBreakRoom() {
        val back = Bitmap.createBitmap(DESIGN_W, DESIGN_H, Bitmap.Config.RGB_565)
        val c = Canvas(back)
        drawRoomBack(c)
        roomBack = back
        val frontW = 520
        val frontH = 470
        frontX = 590f
        frontY = 196f
        val front = Bitmap.createBitmap(frontW, frontH, Bitmap.Config.ARGB_8888)
        val fc = Canvas(front)
        fc.translate(-frontX, -frontY)
        drawRoomFront(fc)
        roomFront = front
        charAwake?.recycle(); charAwake = null
        charBlink?.recycle(); charBlink = null
        charAwake = renderCharacterLayer(TvCharacterState.AWAKE, singleAntenna = false, blink = false)
        charBlink = renderCharacterLayer(TvCharacterState.AWAKE, singleAntenna = false, blink = true)
        prepareCatLayer()
        prepareSteamLayer()
    }

    private fun prepareBedroom() {
        val back = Bitmap.createBitmap(DESIGN_W, DESIGN_H, Bitmap.Config.RGB_565)
        val c = Canvas(back)
        drawBedroomBack(c)
        roomBack = back
        val frontW = 600
        val frontH = 300
        frontX = 540f
        frontY = 400f
        val front = Bitmap.createBitmap(frontW, frontH, Bitmap.Config.ARGB_8888)
        val fc = Canvas(front)
        fc.translate(-frontX, -frontY)
        drawBedroomFront(fc)
        roomFront = front
        prepareBedroomCharacter()
        prepareCatLayer()
        val now = LocalTime.now()
        calendar.timeInMillis = System.currentTimeMillis()
        calendar.set(java.util.Calendar.HOUR_OF_DAY, now.hour)
        calendar.set(java.util.Calendar.MINUTE, now.minute)
        calendar.set(java.util.Calendar.SECOND, now.second)
    }

    private fun drawRoomBack(c: Canvas) {
        TvArt.linearGradient(c, 0f, 0f, 1280f, 720f, intArrayOf(0xFF1F5558.toInt(), 0xFF174043.toInt()), floatArrayOf(0f, 1f))
        // Wallpaper stripes
        for (x in 20..1268 step 104) {
            TvArt.roundRect(c, x.toFloat(), 0f, 34f, 580f, 0f, 0x60266466.toInt())
        }
        // Floor
        TvArt.roundRect(c, 0f, 556f, 1280f, 164f, 0f, 0xFF7B4C33.toInt())
        TvArt.roundRect(c, 0f, 544f, 1280f, 16f, 0f, 0xFFF0DFC2.toInt())
        val floorLines = listOf(
            floatArrayOf(0f, 604f, 1280f, 604f), floatArrayOf(0f, 660f, 1280f, 660f),
            floatArrayOf(180f, 560f, 180f, 604f), floatArrayOf(520f, 604f, 520f, 660f),
            floatArrayOf(1010f, 560f, 1010f, 604f), floatArrayOf(300f, 660f, 300f, 720f),
            floatArrayOf(1130f, 604f, 1130f, 660f), floatArrayOf(760f, 660f, 760f, 720f)
        )
        floorLines.forEach { TvArt.line(c, it[0], it[1], it[2], it[3], 0xFF693F2A.toInt(), 4f) }
        // Window with sky and hills
        c.save()
        c.clipRect(700f, 44f, 960f, 234f)
        TvArt.linearGradient(c, 700f, 44f, 260f, 190f, intArrayOf(0xFF7CC9EE.toInt(), 0xFFFFE3B0.toInt()), floatArrayOf(0f, 1f))
        TvArt.circle(c, 912f, 92f, 24f, 0xFFFFF3C4.toInt())
        TvArt.oval(c, 752f, 96f, 34f, 12f, Color.WHITE, 230)
        TvArt.oval(c, 768f, 86f, 20f, 13f, Color.WHITE, 230)
        TvArt.path(c, 0xFF5FB07A.toInt(), null, 0f) { moveTo(690f, 206f); quadTo(760f, 150f, 830f, 190f); quadTo(900f, 220f, 970f, 176f); lineTo(970f, 240f); lineTo(690f, 240f); close() }
        TvArt.path(c, 0xFF3D8A60.toInt(), null, 0f) { moveTo(690f, 226f); quadTo(790f, 190f, 970f, 222f); lineTo(970f, 240f); lineTo(690f, 240f); close() }
        c.restore()
        TvArt.roundRect(c, 700f, 44f, 260f, 190f, 14f, 0x00000000, strokeColor = 0xFFF0DFC2.toInt(), strokeWidth = 12f)
        TvArt.line(c, 830f, 44f, 830f, 234f, 0xFFF0DFC2.toInt(), 8f)
        TvArt.line(c, 676f, 28f, 984f, 28f, 0xFF8A5A3C.toInt(), 10f)
        TvArt.path(c, 0xFFFFB547.toInt(), null, 0f) { moveTo(682f, 30f); lineTo(738f, 30f); quadTo(740f, 130f, 700f, 214f); quadTo(690f, 226f, 682f, 214f); close() }
        TvArt.path(c, 0xFFFFB547.toInt(), null, 0f) { moveTo(978f, 30f); lineTo(922f, 30f); quadTo(920f, 130f, 960f, 214f); quadTo(970f, 226f, 978f, 214f); close() }
        // Wall clock face (hands are dynamic)
        TvArt.circle(c, 602f, 150f, 56f, 0xFF8A5A3C.toInt())
        TvArt.circle(c, 602f, 150f, 48f, 0xFFF6DC7E.toInt())
        for (i in 0 until 12) {
            val len = if (i % 3 == 0) 8f else 5f
            c.save()
            c.translate(602f, 150f)
            c.rotate(i * 30f)
            TvArt.roundRect(c, -1.7f, -40f, 3.4f, len, 1.5f, 0xFF17393D.toInt())
            c.restore()
        }
        TvArt.oval(c, 586f, 143f, 3.6f, 5f, 0xFF2B2F3A.toInt())
        TvArt.oval(c, 619f, 143f, 3.6f, 5f, 0xFF2B2F3A.toInt())
        TvArt.oval(c, 579f, 156f, 5f, 3.4f, 0xFFF0A9A0.toInt())
        TvArt.oval(c, 625f, 156f, 5f, 3.4f, 0xFFF0A9A0.toInt())
        TvArt.path(c, null, 0xFF2B2F3A.toInt(), 3.2f) { moveTo(592f, 167f); quadTo(602f, 176f, 612f, 167f) }
        // Shelf and books
        TvArt.roundRect(c, 1036f, 196f, 200f, 12f, 4f, 0xFF8A5A3C.toInt())
        TvArt.line(c, 1060f, 208f, 1060f, 224f, 0xFF6B4B33.toInt(), 8f)
        TvArt.line(c, 1212f, 208f, 1212f, 224f, 0xFF6B4B33.toInt(), 8f)
        TvArt.roundRect(c, 1050f, 142f, 16f, 54f, 3f, 0xFF5B8CFF.toInt())
        TvArt.roundRect(c, 1068f, 150f, 13f, 46f, 3f, 0xFFFFB547.toInt())
        TvArt.roundRect(c, 1083f, 136f, 18f, 60f, 3f, 0xFF3DDC97.toInt())
        TvArt.roundRect(c, 1103f, 146f, 13f, 50f, 3f, 0xFFFF8FB1.toInt())
        c.save()
        c.translate(1126f, 148f)
        TvArt.line(c, 22f, 34f, 22f, 44f, 0xFFC98A5A.toInt(), 5f)
        TvArt.line(c, 10f, 47f, 34f, 47f, 0xFFC98A5A.toInt(), 5f)
        TvArt.circle(c, 22f, 18f, 18f, 0xFF5BB8E8.toInt())
        TvArt.circle(c, 17f, 14f, 6f, 0xFF3DDC97.toInt())
        TvArt.circle(c, 29f, 24f, 5f, 0xFF3DDC97.toInt())
        c.restore()
        c.save()
        c.translate(1186f, 164f)
        TvArt.line(c, 8f, 16f, 0f, -6f, 0xFF5FB07A.toInt(), 8f)
        TvArt.line(c, 14f, 16f, 14f, -12f, 0xFF5FB07A.toInt(), 8f)
        TvArt.line(c, 20f, 16f, 32f, -6f, 0xFF5FB07A.toInt(), 8f)
        TvArt.path(c, 0xFFE8795A.toInt(), null, 0f) { moveTo(0f, 10f); lineTo(30f, 10f); lineTo(25f, 32f); lineTo(5f, 32f); close() }
        c.restore()
        // Floor lamp
        TvArt.radialGlow(c, 1130f, 350f, 230f, 0xFFFFD38A.toInt(), 0.55f)
        TvArt.line(c, 1130f, 330f, 1130f, 590f, 0xFF0F2C2F.toInt(), 9f)
        TvArt.oval(c, 1130f, 594f, 44f, 10f, 0xFF0F2C2F.toInt())
        TvArt.path(c, 0xFFF6DC7E.toInt(), null, 0f) { moveTo(1096f, 268f); lineTo(1164f, 268f); lineTo(1190f, 342f); lineTo(1070f, 342f); close() }
        TvArt.line(c, 1070f, 342f, 1190f, 342f, 0xFFFFF3C4.toInt(), 8f)
        // Outlet and plug
        c.save()
        c.translate(1226f, 474f)
        TvArt.roundRect(c, -22f, -28f, 44f, 56f, 9f, 0xFFF0DFC2.toInt())
        TvArt.line(c, -8f, -12f, -8f, -2f, 0xFF2B2F3A.toInt(), 5f)
        TvArt.line(c, 8f, -12f, 8f, -2f, 0xFF2B2F3A.toInt(), 5f)
        TvArt.circle(c, 0f, 11f, 5.5f, 0xFF2B2F3A.toInt())
        c.restore()
        TvArt.path(c, null, 0xFF2B2F3A.toInt(), 8f) {
            moveTo(1020f, 572f); cubicTo(1090f, 640f, 1150f, 580f, 1160f, 632f); quadTo(1168f, 670f, 1172f, 682f)
        }
        c.save()
        c.translate(1176f, 681f)
        c.rotate(-6f)
        TvArt.path(c, 0xFF2B2F3A.toInt(), null, 0f) { moveTo(0f, -14f); lineTo(18f, -14f); quadTo(32f, -14f, 32f, 0f); quadTo(32f, 14f, 18f, 14f); lineTo(0f, 14f); close() }
        TvArt.line(c, 32f, -7f, 47f, -7f, 0xFFF6DC7E.toInt(), 5f)
        TvArt.line(c, 32f, 7f, 47f, 7f, 0xFFF6DC7E.toInt(), 5f)
        c.restore()
        // Rug
        TvArt.oval(c, 840f, 640f, 330f, 52f, 0xFFC25E4A.toInt())
        c.drawOval(RectF(550f, 598f, 1130f, 682f), TvArt.stroke(0xFFF6DC7E.toInt(), 6f))
        // Armchair back and legs
        TvArt.oval(c, 840f, 612f, 260f, 18f, 0x33000000)
        TvArt.line(c, 640f, 590f, 640f, 616f, 0xFF4A2F20.toInt(), 18f)
        TvArt.line(c, 1040f, 590f, 1040f, 616f, 0xFF4A2F20.toInt(), 18f)
        TvArt.path(c, 0xFF4A60B8.toInt(), null, 0f) { moveTo(650f, 560f); lineTo(650f, 300f); quadTo(650f, 206f, 744f, 206f); lineTo(936f, 206f); quadTo(1030f, 206f, 1030f, 300f); lineTo(1030f, 560f); close() }
        TvArt.path(c, 0xFF5B73CF.toInt(), null, 0f) { moveTo(676f, 540f); lineTo(676f, 306f); quadTo(676f, 232f, 750f, 232f); lineTo(930f, 232f); quadTo(1004f, 232f, 1004f, 306f); lineTo(1004f, 540f); close() }
        TvArt.circle(c, 700f, 286f, 6f, 0xFF4A60B8.toInt())
        TvArt.circle(c, 980f, 286f, 6f, 0xFF4A60B8.toInt())
        // Side table and cup body (steam dynamic)
        c.save()
        c.translate(556f, 470f)
        TvArt.roundRect(c, -46f, 20f, 92f, 12f, 6f, 0xFFA8703F.toInt())
        TvArt.line(c, -30f, 32f, -38f, 122f, 0xFF8A5A3C.toInt(), 10f)
        TvArt.line(c, 30f, 32f, 38f, 122f, 0xFF8A5A3C.toInt(), 10f)
        TvArt.path(c, null, 0xFFFFFFFF.toInt(), 7f) { moveTo(20f, -14f); quadTo(42f, -14f, 38f, 0f); quadTo(34f, 10f, 14f, 10f) }
        TvArt.path(c, 0xFFFFFFFF.toInt(), null, 0f) { moveTo(-18f, -22f); lineTo(22f, -22f); lineTo(22f, 6f); quadTo(22f, 20f, 8f, 20f); lineTo(-4f, 20f); quadTo(-18f, 20f, -18f, 6f); close() }
        TvArt.roundRect(c, -18f, -8f, 40f, 8f, 0f, 0xFFFF8FB1.toInt())
        c.restore()
    }

    private fun drawRoomFront(c: Canvas) {
        // Armrests and seat cushion
        TvArt.roundRect(c, 640f, 490f, 400f, 106f, 26f, 0xFF3F53A3.toInt())
        TvArt.roundRect(c, 664f, 474f, 352f, 62f, 26f, 0xFF6D85E0.toInt())
        TvArt.roundRect(c, 600f, 410f, 80f, 190f, 38f, 0xFF4A60B8.toInt())
        TvArt.roundRect(c, 600f, 410f, 80f, 60f, 30f, 0xFF7A91EA.toInt())
        TvArt.roundRect(c, 1000f, 410f, 80f, 190f, 38f, 0xFF4A60B8.toInt())
        TvArt.roundRect(c, 1000f, 410f, 80f, 60f, 30f, 0xFF7A91EA.toInt())
        // Legs and socks
        TvArt.path(c, null, 0xFF5A2F28.toInt(), 18f) { moveTo(786f, 486f); quadTo(776f, 530f, 780f, 572f); moveTo(894f, 486f); quadTo(904f, 530f, 900f, 572f) }
        TvArt.path(c, null, 0xFFF0DFC2.toInt(), 20f) { moveTo(779f, 552f); lineTo(779f, 584f); moveTo(901f, 552f); lineTo(901f, 584f) }
        TvArt.path(c, null, 0xFFC25E4A.toInt(), 20f) { moveTo(779f, 560f); lineTo(779f, 567f); moveTo(901f, 560f); lineTo(901f, 567f) }
        TvArt.path(c, 0xFF3DDC97.toInt(), null, 0f) { moveTo(738f, 606f); quadTo(736f, 580f, 768f, 580f); lineTo(792f, 580f); lineTo(792f, 606f); close() }
        TvArt.path(c, 0xFF3DDC97.toInt(), null, 0f) { moveTo(942f, 606f); quadTo(944f, 580f, 912f, 580f); lineTo(888f, 580f); lineTo(888f, 606f); close() }
        TvArt.line(c, 738f, 606f, 792f, 606f, Color.WHITE, 7f)
        TvArt.line(c, 888f, 606f, 942f, 606f, Color.WHITE, 7f)
        // Reading arms and book
        TvArt.path(c, null, 0xFF5A2F28.toInt(), 17f) { moveTo(686f, 430f); quadTo(672f, 492f, 728f, 506f); moveTo(994f, 430f); quadTo(1000f, 500f, 892f, 508f) }
        c.save()
        c.translate(808f, 494f)
        TvArt.path(c, 0xFF2F8A79.toInt(), null, 0f) { moveTo(0f, 34f); quadTo(-44f, 16f, -88f, 28f); lineTo(-88f, -30f); quadTo(-44f, -42f, 0f, -22f); quadTo(44f, -42f, 88f, -30f); lineTo(88f, 28f); quadTo(44f, 16f, 0f, 34f); close() }
        TvArt.path(c, 0xFFFFFAF0.toInt(), null, 0f) { moveTo(0f, 26f); quadTo(-44f, 8f, -80f, 20f); lineTo(-80f, -36f); quadTo(-44f, -46f, 0f, -28f); close() }
        TvArt.path(c, 0xFFEFE6D4.toInt(), null, 0f) { moveTo(0f, 26f); quadTo(44f, 8f, 80f, 20f); lineTo(80f, -36f); quadTo(44f, -46f, 0f, -28f); close() }
        TvArt.line(c, 0f, -22f, 0f, 34f, 0xFF226A5D.toInt(), 5f)
        TvArt.path(c, 0xFFF6DC7E.toInt(), null, 0f) { moveTo(40f, -20f); lineTo(46f, -8f); lineTo(59f, -6f); lineTo(50f, 3f); lineTo(52f, 16f); lineTo(40f, 10f); lineTo(28f, 16f); lineTo(30f, 3f); lineTo(21f, -6f); lineTo(34f, -8f); close() }
        c.restore()
        TvArt.circle(c, 724f, 500f, 17f, 0xFFF0DFC2.toInt())
        TvArt.circle(c, 894f, 502f, 17f, 0xFFF0DFC2.toInt())
        c.drawCircle(724f, 500f, 17f, TvArt.stroke(0xFF5A2F28.toInt(), 4f))
        c.drawCircle(894f, 502f, 17f, TvArt.stroke(0xFF5A2F28.toInt(), 4f))
    }

    private fun drawBedroomBack(c: Canvas) {
        TvArt.linearGradient(c, 0f, 0f, 1280f, 720f, intArrayOf(0xFF1C2560.toInt(), 0xFF2A3576.toInt()), floatArrayOf(0f, 1f))
        val star = listOf(
            floatArrayOf(560f, 120f), floatArrayOf(700f, 170f), floatArrayOf(610f, 300f), floatArrayOf(990f, 150f),
            floatArrayOf(1240f, 380f), floatArrayOf(1190f, 330f), floatArrayOf(420f, 60f), floatArrayOf(880f, 110f),
            floatArrayOf(30f, 300f), floatArrayOf(520f, 430f), floatArrayOf(250f, 500f), floatArrayOf(440f, 540f)
        )
        for (s in star) drawStar(c, s[0], s[1], 0xFF3A478F.toInt())
        // Floor
        TvArt.roundRect(c, 0f, 600f, 1280f, 120f, 0f, 0xFF141A45.toInt())
        TvArt.roundRect(c, 0f, 590f, 1280f, 14f, 0f, 0xFF3F4D9C.toInt())
        TvArt.line(c, 0f, 656f, 1280f, 656f, 0xFF1B2356.toInt(), 4f)
        TvArt.line(c, 220f, 604f, 220f, 656f, 0xFF1B2356.toInt(), 4f)
        TvArt.line(c, 640f, 656f, 640f, 720f, 0xFF1B2356.toInt(), 4f)
        TvArt.line(c, 1180f, 656f, 1180f, 720f, 0xFF1B2356.toInt(), 4f)
        // String lights
        val wire = Path().apply {
            moveTo(0f, 14f); quadTo(160f, 94f, 320f, 14f); quadTo(480f, 94f, 640f, 14f)
            quadTo(800f, 94f, 960f, 14f); quadTo(1120f, 94f, 1280f, 14f)
        }
        c.drawPath(wire, TvArt.stroke(0xFF0E1335.toInt(), 4f))
        val bulbs = listOf(
            floatArrayOf(57f, 38f), floatArrayOf(160f, 54f), floatArrayOf(262f, 38f), floatArrayOf(377f, 38f),
            floatArrayOf(480f, 54f), floatArrayOf(582f, 38f), floatArrayOf(697f, 38f), floatArrayOf(800f, 54f),
            floatArrayOf(902f, 38f), floatArrayOf(1017f, 38f), floatArrayOf(1120f, 54f), floatArrayOf(1222f, 38f)
        )
        val bulbColors = listOf(0xFFFFE2A0, 0xFFFF8FB1, 0xFF8FE6D0, 0xFF8FB0FF)
        bulbs.forEachIndexed { index, b ->
            val color = bulbColors[index % bulbColors.size].toInt()
            TvArt.radialGlow(c, b[0], b[1] + 8f, 26f, 0xFFFFD38A.toInt(), 0.6f)
            TvArt.roundRect(c, b[0] - 4f, b[1] - 3f, 8f, 8f, 2f, 0xFF0E1335.toInt())
            TvArt.roundRect(c, b[0] - 7f, b[1] + 4f, 14f, 8f, 4f, color)
        }
        // Moon wall decoration
        TvArt.radialGlow(c, 1150f, 196f, 170f, 0xFFF6DC7E.toInt(), 0.4f)
        c.save()
        c.clipPath(Path().apply { addCircle(1150f, 196f, 92f, Path.Direction.CW) })
        c.drawRect(1050f, 100f, 1250f, 300f, TvArt.fill(0xFF0D1238.toInt()))
        for (s in listOf(floatArrayOf(1086f, 150f, 3f), floatArrayOf(1100f, 248f, 2.5f), floatArrayOf(1212f, 140f, 3f), floatArrayOf(1222f, 232f, 2.5f), floatArrayOf(1130f, 122f, 2f))) {
            TvArt.circle(c, s[0], s[1], s[2], Color.WHITE)
        }
        c.save()
        c.translate(1152f, 196f)
        c.rotate(-8f)
        c.scale(1.35f, 1.35f)
        TvArt.circle(c, 0f, 0f, 40f, 0xFFF6DC7E.toInt())
        TvArt.circle(c, -20f, -23f, 5f, 0xFFECC964.toInt())
        TvArt.circle(c, 25f, 22f, 6f, 0xFFECC964.toInt())
        TvArt.oval(c, -24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        TvArt.oval(c, 24f, 8f, 6f, 4f, 0xFFF0A9A0.toInt(), 204)
        TvArt.path(c, null, 0xFF2B2F3A.toInt(), 4f) { moveTo(-20f, -4f); quadTo(-13f, 3f, -6f, -4f); moveTo(6f, -4f); quadTo(13f, 3f, 20f, -4f) }
        TvArt.path(c, null, 0xFF2B2F3A.toInt(), 3.4f) { moveTo(-6f, 12f); quadTo(0f, 16f, 6f, 12f) }
        c.restore()
        c.restore()
        c.drawCircle(1150f, 196f, 92f, TvArt.stroke(0xFF8A5A3C.toInt(), 13f))
        // Bed and headboard
        TvArt.oval(c, 840f, 672f, 330f, 26f, 0x990A0E2B.toInt())
        TvArt.line(c, 602f, 300f, 602f, 664f, 0xFF6B4230.toInt(), 30f)
        TvArt.line(c, 1078f, 300f, 1078f, 664f, 0xFF6B4230.toInt(), 30f)
        TvArt.circle(c, 602f, 284f, 24f, 0xFFA8703F.toInt())
        TvArt.circle(c, 1078f, 284f, 24f, 0xFFA8703F.toInt())
        TvArt.path(c, 0xFF8A5A3C.toInt(), null, 0f) { moveTo(602f, 560f); lineTo(602f, 316f); quadTo(840f, 160f, 1078f, 316f); lineTo(1078f, 560f); close() }
        TvArt.path(c, 0xFFA8703F.toInt(), null, 0f) { moveTo(630f, 560f); lineTo(630f, 332f); quadTo(840f, 200f, 1050f, 332f); lineTo(1050f, 560f); close() }
        TvArt.path(c, 0xFFE9E4FF.toInt(), null, 0f) { moveTo(654f, 356f); quadTo(648f, 306f, 700f, 308f); quadTo(840f, 290f, 980f, 308f); quadTo(1032f, 306f, 1026f, 356f); lineTo(1032f, 470f); lineTo(648f, 470f); close() }
        TvArt.path(c, null, 0xFFB9B1E0.toInt(), 6f) { moveTo(676f, 330f); quadTo(690f, 344f, 682f, 366f); moveTo(1004f, 330f); quadTo(990f, 344f, 998f, 366f) }
        // Nightstand
        TvArt.radialGlow(c, 1192f, 440f, 130f, 0xFFFFD38A.toInt(), 0.6f)
        TvArt.roundRect(c, 1136f, 500f, 116f, 150f, 12f, 0xFF8A5A3C.toInt())
        TvArt.roundRect(c, 1126f, 490f, 136f, 16f, 8f, 0xFFA8703F.toInt())
        TvArt.roundRect(c, 1150f, 524f, 88f, 44f, 8f, 0xFFA8703F.toInt())
        TvArt.roundRect(c, 1150f, 582f, 88f, 44f, 8f, 0xFFA8703F.toInt())
        TvArt.circle(c, 1194f, 546f, 6f, 0xFFF6DC7E.toInt())
        TvArt.circle(c, 1194f, 604f, 6f, 0xFFF6DC7E.toInt())
        c.save()
        c.translate(1160f, 490f)
        TvArt.line(c, -6f, 0f, -6f, -22f, 0xFF6B4230.toInt(), 7f)
        TvArt.line(c, 52f, 0f, 52f, -22f, 0xFF6B4230.toInt(), 7f)
        TvArt.roundRect(c, 6f, -74f, 34f, 72f, 12f, 0xFF0F1640.toInt(), strokeColor = 0xFF8FE6D0.toInt(), strokeWidth = 4f)
        TvArt.path(c, null, 0xFF8FE6D0.toInt(), 3f) { moveTo(13f, -50f); quadTo(17f, -46f, 21f, -50f); moveTo(25f, -50f); quadTo(29f, -46f, 33f, -50f); moveTo(20f, -40f); quadTo(23f, -37f, 26f, -40f) }
        TvArt.path(c, 0xFFFF8FB1.toInt(), null, 0f) { moveTo(-6f, -26f); quadTo(23f, -34f, 52f, -26f); lineTo(52f, 0f); lineTo(-6f, 0f); close() }
        TvArt.path(c, 0xFFFFFFFF.toInt(), null, 0f) { moveTo(-6f, -26f); quadTo(23f, -34f, 52f, -26f); lineTo(52f, -18f); quadTo(23f, -26f, -6f, -18f); close() }
        c.restore()
        c.save()
        c.translate(1238f, 460f)
        TvArt.line(c, 0f, 30f, 0f, 10f, 0xFFF0DFC2.toInt(), 7f)
        TvArt.path(c, 0xFFFFE2A0.toInt(), null, 0f) { moveTo(-14f, 12f); quadTo(-14f, -14f, 0f, -14f); quadTo(14f, -14f, 14f, 12f); close() }
        c.restore()
        // Cat rug
        TvArt.oval(c, 436f, 664f, 104f, 24f, 0xFF6D4FA8.toInt())
        TvArt.oval(c, 436f, 656f, 88f, 17f, 0xFF8A69C9.toInt())
    }

    private fun drawBedroomFront(c: Canvas) {
        c.save()
        c.clipPath(Path().apply {
            moveTo(572f, 500f); quadTo(572f, 468f, 610f, 466f); quadTo(840f, 440f, 1070f, 466f)
            quadTo(1108f, 468f, 1108f, 500f); lineTo(1108f, 640f); quadTo(1108f, 660f, 1088f, 660f)
            lineTo(592f, 660f); quadTo(572f, 660f, 572f, 640f); close()
        })
        c.drawRect(560f, 430f, 1120f, 670f, TvArt.fill(0xFF1F6A5C.toInt()))
        for (x in 590..1100 step 88) {
            c.drawRect(x.toFloat(), 430f, x + 26f, 670f, TvArt.fill(0xFF3A9482.toInt(), 153))
            c.drawRect(x + 56f, 430f, x + 61f, 670f, TvArt.fill(0xFFF6DC7E.toInt(), 128))
        }
        for (y in 440..660 step 80) {
            c.drawRect(560f, y.toFloat(), 1120f, y + 24f, TvArt.fill(0xFF3A9482.toInt(), 153))
            c.drawRect(560f, y + 52f, 1120f, y + 57f, TvArt.fill(0xFFF6DC7E.toInt(), 128))
        }
        c.restore()
        c.drawRect(572f, 640f, 1108f, 660f, TvArt.fill(0x30000000))
        // Top of blanket
        TvArt.path(c, 0xFFFFF6E4.toInt(), null, 0f) {
            moveTo(566f, 496f); quadTo(566f, 460f, 604f, 456f); quadTo(840f, 428f, 1076f, 456f)
            quadTo(1114f, 460f, 1114f, 496f); quadTo(1114f, 512f, 1096f, 508f); quadTo(840f, 482f, 584f, 508f); quadTo(566f, 512f, 566f, 496f); close()
        }
        TvArt.path(c, null, 0xFFE8D5B0.toInt(), 5f) { moveTo(590f, 484f); quadTo(840f, 456f, 1090f, 484f) }
        // Toes
        for (x in listOf(706f, 730f, 754f, 890f, 914f, 938f)) {
            val y = if (x == 730f || x == 914f) 440f else if (x == 938f) 445f else 444f
            TvArt.roundRect(c, x, y, 24f, 42f, 12f, 0xFFF0DFC2.toInt(), strokeColor = 0xFF5A2F28.toInt(), strokeWidth = 4f)
        }
    }

    private fun drawStar(c: Canvas, cx: Float, cy: Float, color: Int) {
        TvArt.path(c, color, null, 0f) {
            moveTo(cx, cy - 10f); lineTo(cx + 3f, cy - 2f); lineTo(cx + 11f, cy - 1f); lineTo(cx + 5f, cy + 4f)
            lineTo(cx + 7f, cy + 12f); lineTo(cx, cy + 8f); lineTo(cx - 7f, cy + 12f); lineTo(cx - 5f, cy + 4f)
            lineTo(cx - 11f, cy - 1f); lineTo(cx - 3f, cy - 2f); close()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val data = content ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val phase = ((SystemClock.uptimeMillis() - startMs) / 1000f)
        val animating = shouldAnimate()
        val scale = minOf(w / TvArt.DESIGN_W, h / TvArt.DESIGN_H)
        val dx = (w - TvArt.DESIGN_W * scale) / 2f
        val dy = (h - TvArt.DESIGN_H * scale) / 2f
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        val back = roomBack
        if (back != null && !back.isRecycled) canvas.drawBitmap(back, 0f, 0f, bitmapPaint)
        when (data.kind) {
            TvLockKind.DAILY -> {
                drawTextLayer(canvas)
            }
            TvLockKind.BLOCKED, TvLockKind.BLOCKED_USED_UP, TvLockKind.BLOCKED_SCHEDULED, TvLockKind.BLOCKED_RULE -> {
                val tw = twinkleLayer
                if (tw != null && !tw.isRecycled) {
                    val a = if (animating) 0.38f + 0.42f * sin(phase * 1.6f) else 0.55f
                    twinklePaint.alpha = (a.coerceIn(0f, 1f) * 255f).toInt()
                    canvas.drawBitmap(tw, 0f, 0f, twinklePaint)
                }
                drawTextLayer(canvas)
            }
            TvLockKind.BEDTIME -> {
                val breath = if (animating) 1f + 0.02f * sin(phase * 2.2f) else 1f
                drawCatLayer(canvas, 376f, 604f, breath)
                drawSleepingZs(canvas, phase, animating)
                val ch = charAsleep
                if (ch != null && !ch.isRecycled) {
                    val b = if (animating) 1f + 0.015f * sin(phase * 2.24f) else 1f
                    drawCharacterLayer(canvas, ch, 832f, 398f, -4f, b)
                }
                drawFrontBitmap(canvas)
                drawTextLayer(canvas)
            }
            else -> {
                drawClockHands(canvas)
                drawSteamLayer(canvas, phase, animating)
                val breath = if (animating) 1f + 0.02f * sin(phase * 2.2f) else 1f
                drawCatLayer(canvas, 560f, 606f, breath)
                val blink = animating && (phase % 5f) > 4.7f
                val ch = if (blink) charBlink else charAwake
                if (ch != null && !ch.isRecycled) {
                    val b = if (animating) 1f + 0.02f * sin(phase * 2.24f) else 1f
                    drawCharacterLayer(canvas, ch, 840f, 376f, 0f, b)
                }
                drawFrontBitmap(canvas)
                drawTextLayer(canvas)
            }
        }
        canvas.restore()
    }

    private fun drawTextLayer(canvas: Canvas) {
        val layer = textLayer
        if (layer != null && !layer.isRecycled) canvas.drawBitmap(layer, 20f, 0f, bitmapPaint)
    }

    private fun drawCharacterLayer(canvas: Canvas, bitmap: Bitmap, cx: Float, cy: Float, rotation: Float, breathing: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotation)
        canvas.translate(0f, 116f)
        canvas.scale(1f, breathing)
        canvas.translate(0f, -116f)
        canvas.drawBitmap(bitmap, -220f, -300f, bitmapPaint)
        canvas.restore()
    }

    private fun drawCatLayer(canvas: Canvas, x: Float, y: Float, breathing: Float) {
        val layer = catLayer ?: return
        if (layer.isRecycled) return
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(1f, breathing)
        canvas.drawBitmap(layer, -10f, -24f, bitmapPaint)
        canvas.restore()
    }

    private fun drawSteamLayer(canvas: Canvas, phase: Float, animating: Boolean) {
        val layer = steamLayer ?: return
        if (layer.isRecycled) return
        val rise = if (animating) ((phase * 0.5f) % 1f) else 0f
        val alpha = if (animating) (1f - rise) * 200f + 30f else 180f
        steamPaint.alpha = alpha.toInt().coerceIn(0, 255)
        canvas.drawBitmap(layer, 516f, 400f - rise * 20f, steamPaint)
    }

    private fun drawFrontBitmap(c: Canvas) {
        val front = roomFront
        if (front != null && !front.isRecycled) cDrawFront(c, front)
    }

    private fun cDrawFront(c: Canvas, front: Bitmap) {
        c.drawBitmap(front, frontX, frontY, bitmapPaint)
    }

    private fun drawClockHands(c: Canvas) {
        calendar.timeInMillis = System.currentTimeMillis()
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY) % 12
        val minute = calendar.get(java.util.Calendar.MINUTE)
        val second = calendar.get(java.util.Calendar.SECOND)
        val hourAngle = (hour + minute / 60f) * 30f
        val minuteAngle = minute * 6f + second * 0.1f
        c.save()
        c.translate(602f, 150f)
        c.save()
        c.rotate(hourAngle)
        c.drawLine(0f, 0f, 0f, -24f, handPaint)
        c.restore()
        c.save()
        c.rotate(minuteAngle)
        c.drawLine(0f, 0f, 0f, -34f, handThinPaint)
        c.restore()
        c.drawCircle(0f, 0f, 4.5f, handDot)
        c.restore()
    }

    private fun drawCat(c: Canvas, x: Float, y: Float, scale: Float, breath: Float) {
        c.save()
        c.translate(x, y)
        c.scale(scale, scale)
        c.save()
        c.translate(35f, 30f)
        c.scale(1f, breath)
        c.translate(-35f, -30f)
        TvArt.path(c, 0xFFE0A458.toInt(), null, 0f) { moveTo(0f, 30f); cubicTo(0f, 8f, 20f, 4f, 44f, 6f); cubicTo(62f, 7f, 70f, 18f, 70f, 30f); close() }
        TvArt.circle(c, 60f, 18f, 14f, 0xFFE0A458.toInt())
        TvArt.path(c, 0xFFE0A458.toInt(), null, 0f) {
            moveTo(50f, 10f); lineTo(51f, -3f); lineTo(60f, 5f); close()
            moveTo(62f, 5f); lineTo(71f, -3f); lineTo(72f, 10f); close()
        }
        TvArt.path(c, null, 0xFF2B2F3A.toInt(), 2f) { moveTo(54f, 18f); quadTo(57f, 21f, 60f, 18f); moveTo(64f, 18f); quadTo(67f, 21f, 70f, 18f) }
        TvArt.line(c, 18f, 8f, 18f, 17f, 0xFFB97F3B.toInt(), 4f)
        TvArt.line(c, 28f, 6f, 28f, 15f, 0xFFB97F3B.toInt(), 4f)
        TvArt.line(c, 38f, 6f, 38f, 14f, 0xFFB97F3B.toInt(), 4f)
        TvArt.path(c, null, 0xFFE0A458.toInt(), 8f) { moveTo(2f, 28f); cubicTo(-8f, 20f, -8f, 34f, 8f, 30f) }
        c.restore()
        c.restore()
    }

    private fun drawSleepingZs(c: Canvas, phase: Float, animating: Boolean) {
        for (index in 0 until 3) {
            val x = Z_X[index]
            val y = Z_Y[index]
            zPaint.textSize = Z_SIZE[index]
            val local = if (animating) ((phase / 1.4f) + index * 0.25f) % 1f else 0.4f
            val alpha = when {
                !animating -> 210
                local < 0.4f -> (local / 0.4f) * 255
                else -> ((1f - local) / 0.6f) * 255
            }
            zPaint.alpha = alpha.toInt().coerceIn(0, 255)
            val ty = if (animating) (1f - local) * 26f - 8f else 0f
            val tx = if (animating) local * 10f else 0f
            c.drawText("Z", x + tx, y + ty, zPaint)
        }
    }

    private fun drawLeftText(canvas: Canvas, data: TvLockContent, accent: Int) {
        // Clock
        val clockPaint = TvArt.clockTextPaint(context, 0xFFFFFFFF.toInt(), 112f)
        canvas.drawText(data.clock, 64f, 92f + 92f, clockPaint)
        // Title (wraps and shrinks so it stays inside the 470 px column)
        val titleType = TvArt.displayFont(context)
        val titleBottom = drawFitted(
            canvas, data.title, 64f, 92f + 104f + 34f, 470f,
            62f, 38f, 3, 64f, titleType, accent, display = true, lineHeightRatio = 1.03f
        )
        val subtitleTop = titleBottom + 18f
        val maxSubtitleHeight = 590f - subtitleTop
        val subtitleSize = if (maxSubtitleHeight < 110f) 21f else 26f
        val subType = TvArt.bodyFont(context)
        val lines = data.subtitle.split('\n')
        var y = subtitleTop
        for (line in lines) {
            if (line.isBlank()) continue
            val bottom = drawFitted(
                canvas, line, 64f, y, 470f,
                subtitleSize, 18f, 3, subtitleSize * 1.35f, subType, 0xFFEEF6FF.toInt(),
                display = false, lineHeightRatio = 1.0f
            )
            y = bottom + 4f
            if (y > 590f) break
        }
    }

    private fun drawFitted(
        canvas: Canvas,
        text: String,
        x: Float,
        top: Float,
        maxWidth: Float,
        baseSize: Float,
        minSize: Float,
        maxLines: Int,
        lineHeight: Float,
        typeface: android.graphics.Typeface,
        color: Int,
        display: Boolean,
        lineHeightRatio: Float
    ): Float {
        var size = baseSize
        val paint = TvArt.textPaint(context, color, size, display = display)
        var lines: List<String>
        while (true) {
            paint.textSize = size
            lines = if (display && maxLines >= 2) balancedWrap(text, paint, maxWidth, maxLines)
            else wrap(text, paint, maxWidth)
            if ((lines.size <= maxLines && lines.all { paint.measureText(it) <= maxWidth + 1f }) || size <= minSize) break
            size -= 2f
        }
        val step = lineHeight * (size / baseSize).coerceAtLeast(0.5f) * lineHeightRatio
        var baseline = top + size * 0.82f
        var count = 0
        for (line in lines) {
            if (count >= maxLines) break
            canvas.drawText(line, x, baseline, paint)
            baseline += step
            count++
        }
        return top + (count * step)
    }

    /** Balanced title lines like the drawings; never leaves one word alone on a line. */
    private fun balancedWrap(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val explicit = text.split('\n')
        if (explicit.size > 1) return explicit
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size <= 1) return words
        if (words.size <= maxLines) {
            // Two words can share one line if they fit; otherwise one per line.
            if (paint.measureText(words.joinToString(" ")) <= maxWidth) return listOf(words.joinToString(" "))
        }
        var best: List<String>? = null
        var bestScore = Float.MAX_VALUE
        for (split in 1 until words.size) {
            val first = words.subList(0, split).joinToString(" ")
            val second = words.subList(split, words.size).joinToString(" ")
            val w1 = paint.measureText(first)
            val w2 = paint.measureText(second)
            if (w1 > maxWidth || w2 > maxWidth) continue
            val singlePenalty = if (words.size >= 4 && (split == 1 || split == words.size - 1)) 1_000_000f else 0f
            val score = kotlin.math.abs(w1 - w2) + singlePenalty
            if (score < bestScore) {
                bestScore = score
                best = listOf(first, second)
            }
        }
        if (best != null) return best
        return wrap(text, paint, maxWidth)
    }

    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isBlank()) return emptyList()
        val words = text.trim().split(Regex("\\s+"))
        val out = ArrayList<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                out.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    private fun drawBlockedStars(canvas: Canvas, phase: Float, animating: Boolean) {
        val stars = listOf(
            floatArrayOf(120f, 80f, 2f), floatArrayOf(260f, 140f, 1.4f), floatArrayOf(380f, 60f, 2.4f),
            floatArrayOf(520f, 120f, 1.6f), floatArrayOf(760f, 70f, 2f), floatArrayOf(900f, 150f, 1.5f),
            floatArrayOf(1040f, 90f, 2.4f), floatArrayOf(1180f, 190f, 1.8f), floatArrayOf(640f, 180f, 1.4f),
            floatArrayOf(200f, 260f, 1.8f), floatArrayOf(1110f, 300f, 2f), floatArrayOf(80f, 220f, 1.4f)
        )
        stars.forEachIndexed { i, s ->
            val twinkle = if (animating) 0.65f + 0.35f * sin(phase * 1.6f + i) else 0.9f
            TvArt.circle(canvas, s[0], s[1], s[2], 0xD9FFF1C4.toInt(), (twinkle * 255).toInt())
        }
    }

    private fun drawBlockedWide(canvas: Canvas, data: TvLockContent, phase: Float, animating: Boolean, includeText: Boolean = true) {
        TvArt.linearGradient(canvas, 0f, 0f, 1280f, 720f,
            intArrayOf(0xFF1A2148.toInt(), 0xFF3B3570.toInt(), 0xFF7B4F7C.toInt(), 0xFFC9797A.toInt()),
            floatArrayOf(0f, 0.3f, 0.52f, 0.66f))
        drawBlockedStars(canvas, phase, animating)
        TvArt.path(canvas, 0xFF2A2F55.toInt(), null, 0f) {
            moveTo(0f, 600f); quadTo(340f, 560f, 640f, 590f); quadTo(960f, 620f, 1280f, 580f)
            lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        TvArt.path(canvas, 0xFF4A3D72.toInt(), null, 0f) {
            moveTo(0f, 560f); lineTo(60f, 560f); lineTo(60f, 490f); lineTo(150f, 490f); lineTo(150f, 540f)
            lineTo(240f, 540f); lineTo(240f, 480f); lineTo(300f, 440f); lineTo(360f, 480f); lineTo(360f, 560f)
            lineTo(900f, 560f); lineTo(900f, 500f); lineTo(980f, 500f); lineTo(980f, 460f); lineTo(1040f, 420f)
            lineTo(1100f, 460f); lineTo(1100f, 540f); lineTo(1200f, 540f); lineTo(1200f, 490f); lineTo(1280f, 490f)
            lineTo(1280f, 720f); lineTo(0f, 720f); close()
        }
        for (x in listOf(80f, 110f, 260f, 1000f, 1024f, 1220f, 1248f)) {
            TvArt.roundRect(canvas, x, 505f, 12f, 16f, 2f, 0xFFF6DC7E.toInt(), alpha = 190)
        }
        TvArt.circle(canvas, 180f, 610f, 46f, 0xFF20604F.toInt())
        TvArt.circle(canvas, 230f, 632f, 30f, 0xFF2F7D63.toInt())
        TvArt.circle(canvas, 1130f, 610f, 46f, 0xFF20604F.toInt())
        TvArt.circle(canvas, 1082f, 632f, 30f, 0xFF2F7D63.toInt())
        // Shop, scaled and centered to the right of the text column
        val shopScale = 1.35f
        canvas.save()
        // Whole sign including its glow sits at least 30 px below the top edge.
        canvas.translate(820f - 195f * shopScale, 40f - 82f * shopScale)
        canvas.scale(shopScale, shopScale)
        TvArt.roundRect(canvas, 84f, 286f, 222f, 270f, 8f, 0xFF8A5A3C.toInt())
        TvArt.roundRect(canvas, 92f, 296f, 206f, 170f, 6f, 0xFF543A27.toInt())
        TvArt.roundRect(canvas, 98f, 300f, 194f, 164f, 5f, 0xFF6F86C9.toInt())
        for (y in listOf(322f, 344f, 366f, 388f, 410f, 432f, 454f)) TvArt.line(canvas, 100f, y, 290f, y, 0xFF5A70B4.toInt(), 3f)
        for (y in listOf(325f, 347f, 369f, 391f, 413f, 435f)) TvArt.line(canvas, 100f, y, 290f, y, 0xFF8399D8.toInt(), 1.6f)
        val usedUp = data.kind == TvLockKind.BLOCKED_USED_UP
        if (usedUp) {
            for (x in listOf(156f, 234f)) {
                TvArt.oval(canvas, x, 372f, 12f, 14.5f, 0xFF17204A.toInt())
                TvArt.circle(canvas, x + 4f, 366f, 4.2f, Color.WHITE)
            }
            TvArt.path(canvas, null, 0xFF17204A.toInt(), 6f) { moveTo(140f, 346f); quadTo(155f, 338f, 170f, 345f); moveTo(220f, 345f); quadTo(235f, 338f, 250f, 346f) }
            TvArt.path(canvas, null, 0xFF17204A.toInt(), 6f) { moveTo(183f, 412f); quadTo(195f, 420f, 207f, 412f) }
        } else {
            TvArt.path(canvas, null, 0xFF17204A.toInt(), 6.5f) { moveTo(136f, 366f); quadTo(155f, 386f, 174f, 366f); moveTo(216f, 366f); quadTo(235f, 386f, 254f, 366f) }
            TvArt.path(canvas, null, 0xFF17204A.toInt(), 6f) { moveTo(181f, 406f); quadTo(195f, 420f, 209f, 406f) }
        }
        TvArt.oval(canvas, 136f, 404f, 14f, 8.5f, 0xFFF0A9A0.toInt(), 170)
        TvArt.oval(canvas, 254f, 404f, 14f, 8.5f, 0xFFF0A9A0.toInt(), 170)
        TvArt.roundRect(canvas, 178f, 440f, 34f, 9f, 4f, 0xFF3E4F8E.toInt())
        TvArt.roundRect(canvas, 74f, 462f, 242f, 18f, 6f, 0xFFB97F4E.toInt())
        TvArt.roundRect(canvas, 74f, 474f, 242f, 6f, 3f, 0xFF8F5F38.toInt())
        for (x in listOf(120f, 158f, 196f, 234f, 272f)) TvArt.line(canvas, x, 486f, x, 552f, 0xFF754A30.toInt(), 3f)
        drawCat(canvas, 236f, 433f, 1f, if (animating) 1f + 0.02f * sin(phase * 2.2f) else 1f)
        for (i in 0 until 8) {
            val x = 67f + i * 32f
            val tone = if (i % 2 == 0) 0xFFE8705F.toInt() else 0xFFF8EBD6.toInt()
            TvArt.path(canvas, tone, null, 0f) {
                moveTo(x + (195f - x) * 0.12f, 252f); lineTo(x + 32f + (163f - x) * 0.12f, 252f)
                lineTo(x + 32f, 300f); quadTo(x + 32f, 318f, x + 16f, 318f); quadTo(x, 318f, x, 300f); close()
            }
        }
        TvArt.roundRect(canvas, 80f, 244f, 230f, 11f, 5f, 0xFF754A30.toInt())
        TvArt.line(canvas, 168f, 246f, 168f, 214f, 0xFF543A27.toInt(), 6f)
        TvArt.line(canvas, 222f, 246f, 222f, 214f, 0xFF543A27.toInt(), 6f)
        TvArt.radialGlow(canvas, 195f, 180f, 98f, 0xFFFFD98A.toInt(), 0.38f)
        TvArt.circle(canvas, 195f, 180f, 58f, 0xFF543A27.toInt())
        TvArt.circle(canvas, 195f, 180f, 54f, 0xFFC25E4A.toInt())
        for (i in 0 until 12) {
            val angle = i * 0.5236f
            val lit = !animating || (((phase * 2f).toInt() + i) % 3 != 0)
            TvArt.circle(canvas, 195f + 47.5f * kotlin.math.cos(angle), 180f + 47.5f * kotlin.math.sin(angle), 3.6f,
                if (lit) 0xFFFFE9A8.toInt() else 0xFFDB9A63.toInt())
        }
        TvArt.circle(canvas, 195f, 180f, 41f, 0xFFFFF7E6.toInt())
        val icon = data.appIcon
        if (icon != null) {
            canvas.save()
            canvas.clipPath(Path().apply { addCircle(195f, 180f, 35f, Path.Direction.CW) })
            icon.setBounds(160, 145, 230, 215)
            icon.draw(canvas)
            canvas.restore()
        } else {
            TvArt.circle(canvas, 195f, 180f, 33f, 0xFF6F86C9.toInt())
        }
        TvArt.circle(canvas, 232f, 214f, 19f, 0xFF543A27.toInt())
        TvArt.circle(canvas, 232f, 214f, 16f, 0xFFF6DC7E.toInt())
        if (usedUp) {
            TvArt.circle(canvas, 232f, 214f, 10.5f, 0xFFFFF7E6.toInt())
            TvArt.path(canvas, null, 0xFFC25E4A.toInt(), 3f) { moveTo(232f, 207f); lineTo(232f, 214f); lineTo(237f, 217f) }
        } else {
            TvArt.path(canvas, null, 0xFF543A27.toInt(), 3.2f) { moveTo(227f, 213f); lineTo(227f, 209f); cubicTo(227f, 202f, 237f, 202f, 237f, 209f); lineTo(237f, 213f) }
            TvArt.roundRect(canvas, 223.5f, 212f, 17f, 12f, 3f, 0xFF543A27.toInt())
        }
        canvas.restore()
        if (includeText) drawLeftText(canvas, data, 0xFFFFD84D.toInt())
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) resume() else stop()
    }

    companion object {
        private const val DESIGN_W = 1280
        private const val DESIGN_H = 720
        private const val FRAME_MS = 50L
        private val Z_X = floatArrayOf(640f, 684f, 716f)
        private val Z_Y = floatArrayOf(246f, 196f, 156f)
        private val Z_SIZE = floatArrayOf(58f, 42f, 30f)
    }
}
