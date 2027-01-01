// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.core.TvTileInfo
import net.opcontrol.parental.R
import java.util.ArrayList
import kotlin.math.roundToInt

data class TvTileVisual(
    val config: TvAppConfig,
    val info: TvTileInfo,
    val text: String
)

data class TvHeaderVisual(
    val greeting: String,
    val clock: String,
    val timeText: String,
    val timeLabel: String,
    val progressPercent: Int?,
    val progressColor: Int,
    val nextLockText: String
)

private class TvTileItem(
    context: Context,
    var config: TvAppConfig,
    val root: FrameLayout,
    val card: TvTileCardView,
    val time: TvFitTextView,
    val name: TvFitTextView
) {
    var pictureKey: String = ""
}

/**
 * Child Home built from real child views: one still background bitmap, two small sprite
 * ImageViews moved with translation/rotation animators, a header view, one pre-rendered
 * picture per tile, one glow ImageView and one frame view. No package lookups, font loading,
 * JSON or preference reads happen in draw or in the per-second tick.
 */
class TvHomeView(context: Context) : FrameLayout(context) {
    private val background = TvBackgroundRenderer()
    private val contentRoot = FrameLayout(context)
    private val backgroundImage = ImageView(context)
    private val showImage = ImageView(context)
    private val pictureScrim = View(context)
    private val showHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var showThread: java.util.concurrent.ExecutorService? = null
    private var showCurrent: String? = null
    private var showChangedAt = 0L
    private val showNext = Runnable { loadNextShowPicture() }
    private val spriteA = ImageView(context)
    private val spriteB = ImageView(context)
    private val headerView = TvHeaderView(context)
    private val rowContainer = FrameLayout(context)
    private val focusLayer = FrameLayout(context)
    private val glowView = ImageView(context)
    private val frameView = TvFocusFrameView(context)
    private val parentButton = TvParentButton(context)
    private val emptyView = TvFitTextView(context, 24f)
    private val tileItems = ArrayList<TvTileItem>()
    private var spriteTickerRunning = false
    private var spriteStartMs = 0L
    private val spriteTicker = object : Runnable {
        override fun run() {
            if (!spriteTickerRunning || !canAnimateBackground()) {
                spriteTickerRunning = false
                return
            }
            stepSprites()
            postDelayed(this, SPRITE_FRAME_MS)
        }
    }
    private var pulseAnimator: ValueAnimator? = null
    private var config: TvHomeConfig = TvHomeConfig()
    private var header: TvHeaderVisual? = null
    private var tiles: List<TvTileVisual> = emptyList()
    private var focusIndex = 0
    private var lastTileFocus = 0
    private var scrollTarget = 0f
    private var structureKey = ""
    private var themeKey = ""
    private var active = false
    private var animationsAllowed = true
    private var activationBusy = false
    private var shakeAnimator: ObjectAnimator? = null
    private var onTile: ((TvTileVisual) -> Unit)? = null
    private var onParents: (() -> Unit)? = null
    private val glowBitmap: Bitmap = makeGlowBitmap()
    private val frameBitmap: Bitmap = makeFrameBitmap()

    init {
        setWillNotDraw(true)
        clipChildren = true
        clipToPadding = true
        contentRoot.clipChildren = true
        contentRoot.pivotX = 0f
        contentRoot.pivotY = 0f
        backgroundImage.scaleType = ImageView.ScaleType.FIT_XY
        contentRoot.addView(backgroundImage, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()))
        showImage.scaleType = ImageView.ScaleType.CENTER_CROP
        showImage.visibility = View.GONE
        contentRoot.addView(showImage, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()))
        pictureScrim.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xB3140D36.toInt(), 0x33140D36, 0x33140D36, 0xCC140D36.toInt())
        )
        pictureScrim.visibility = View.GONE
        contentRoot.addView(pictureScrim, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()))
        spriteA.visibility = View.GONE
        spriteB.visibility = View.GONE
        spriteA.scaleType = ImageView.ScaleType.FIT_XY
        spriteB.scaleType = ImageView.ScaleType.FIT_XY
        contentRoot.addView(spriteA, LayoutParams(1, 1))
        contentRoot.addView(spriteB, LayoutParams(1, 1))
        contentRoot.addView(headerView, LayoutParams(DESIGN_W.toInt(), 230).apply { leftMargin = 0; topMargin = 0 })
        rowContainer.clipChildren = false
        rowContainer.clipToPadding = false
        rowContainer.setWillNotDraw(true)
        rowContainer.addView(focusLayer, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()))
        contentRoot.addView(rowContainer, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()).apply { leftMargin = 0; topMargin = 0 })
        focusLayer.clipChildren = false
        focusLayer.clipToPadding = false
        focusLayer.setWillNotDraw(true)
        glowView.scaleType = ImageView.ScaleType.FIT_XY
        glowView.setImageBitmap(glowBitmap)
        glowView.visibility = View.GONE
        glowView.pivotX = GLOW_W / 2f
        glowView.pivotY = GLOW_H / 2f
        glowView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        frameView.visibility = View.GONE
        frameView.pivotX = GLOW_W / 2f
        frameView.pivotY = GLOW_H / 2f
        frameView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        frameView.setFrame(frameBitmap)
        focusLayer.addView(glowView, LayoutParams(GLOW_W, GLOW_H))
        focusLayer.addView(frameView, LayoutParams(GLOW_W, GLOW_H))
        parentButton.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        val room = TvParentButton.GLOW_ROOM
        contentRoot.addView(parentButton, LayoutParams(PARENT_W + room * 2, PARENT_H + room * 2).apply {
            leftMargin = PARENT_LEFT - room
            topMargin = PARENT_TOP - room
        })
        emptyView.visibility = View.GONE
        contentRoot.addView(emptyView, LayoutParams(800, 60).apply {
            leftMargin = 240
            topMargin = 450
        })
        addView(contentRoot, LayoutParams(DESIGN_W.toInt(), DESIGN_H.toInt()))
        isFocusable = true
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun makeGlowBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(GLOW_W, GLOW_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        TvFocus.drawNinePatch(
            canvas = canvas,
            bitmap = TvFocus.glowBitmap(context),
            dst = RectF(0f, 0f, GLOW_W.toFloat(), GLOW_H.toFloat()),
            alpha = 255,
            borderDst = 28f,
            paint = Paint(Paint.FILTER_BITMAP_FLAG)
        )
        clearTileArea(canvas)
        return bmp
    }

    /** Glow and shadow live around the tile, never over its picture. */
    private fun clearTileArea(canvas: Canvas) {
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        }
        canvas.drawRoundRect(RectF(TILE_PAD, TILE_PAD, TILE_PAD + TILE_W, TILE_PAD + TILE_H), 26f, 26f, clear)
    }

    private fun makeFrameBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(GLOW_W, GLOW_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val shadow = RectF(TILE_PAD - 8f, TILE_PAD - 4f + 16f, TILE_PAD + TILE_W + 8f, TILE_PAD + TILE_H + 26f)
        TvFocus.drawNinePatch(c, TvFocus.shadowBitmap(), shadow, 130, 26f, Paint(Paint.FILTER_BITMAP_FLAG))
        clearTileArea(c)
        val gap = 5f
        val frame = 6f
        val yellow = RectF(
            TILE_PAD - gap - frame / 2f, TILE_PAD - gap - frame / 2f,
            TILE_PAD + TILE_W + gap + frame / 2f, TILE_PAD + TILE_H + gap + frame / 2f
        )
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFD84D.toInt(); style = Paint.Style.STROKE; strokeWidth = frame
        }
        c.drawRoundRect(yellow, 26f + gap + frame / 2f, 26f + gap + frame / 2f, framePaint)
        val dark = RectF(
            TILE_PAD - gap / 2f, TILE_PAD - gap / 2f,
            TILE_PAD + TILE_W + gap / 2f, TILE_PAD + TILE_H + gap / 2f
        )
        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF140D36.toInt(); style = Paint.Style.STROKE; strokeWidth = gap
        }
        c.drawRoundRect(dark, 26f + gap / 2f, 26f + gap / 2f, darkPaint)
        return bmp
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (sounds == null) sounds = TvSounds(context)
        resume()
    }

    override fun onDetachedFromWindow() {
        showHandler.removeCallbacksAndMessages(null)
        showThread?.shutdownNow()
        showThread = null
        sounds?.release()
        sounds = null
        stop()
        cancelPulse()
        setRenderLayers(false)
        shakeAnimator?.cancel()
        shakeAnimator = null
        background.release()
        backgroundImage.setImageDrawable(null)
        frameView.release()
        tileItems.forEach { it.card.releasePicture() }
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) resume() else stop()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) resume() else stop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val scale = minOf(w / DESIGN_W, h / DESIGN_H)
        contentRoot.scaleX = scale
        contentRoot.scaleY = scale
        contentRoot.translationX = (w - DESIGN_W * scale) / 2f
        contentRoot.translationY = (h - DESIGN_H * scale) / 2f
        if (themeKey.isNotEmpty()) prepareBackground()
    }

    fun resume() {
        active = true
        animationsAllowed = animationsEnabled() && powerInteractive()
        setRenderLayers(true)
        if (themeKey.isNotEmpty()) prepareBackground()
        refreshPictures(tiles)
        ensureSpritesForVisible()
        syncSprites()
        startSpriteAnimators()
        startPulseIfNeeded()
        applyFocusVisual(immediate = true)
    }

    fun stop() {
        active = false
        showHandler.removeCallbacks(showNext)
        cancelSpriteAnimators()
        cancelPulse()
        shakeAnimator?.cancel()
        shakeAnimator = null
        rowContainer.animate().cancel()
        tileItems.forEach { it.card.animate().cancel() }
        parentButton.animate().cancel()
        glowView.animate().cancel()
        frameView.animate().cancel()
        background.releaseSprites()
        spriteA.setImageDrawable(null)
        spriteB.setImageDrawable(null)
        spriteA.visibility = View.GONE
        spriteB.visibility = View.GONE
        setRenderLayers(false)
    }

    private fun setRenderLayers(hardware: Boolean) {
        val type = if (hardware) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
        for (v in listOf(spriteA, spriteB, glowView, frameView, parentButton)) {
            if (v.layerType != type) v.setLayerType(type, null)
        }
    }

    private fun animationsEnabled(): Boolean = try {
        ValueAnimator.areAnimatorsEnabled() &&
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) != 0f
    } catch (_: Exception) {
        false
    }

    private fun powerInteractive(): Boolean = try {
        val power = context.getSystemService(PowerManager::class.java)
        power == null || (power.isInteractive && !power.isPowerSaveMode)
    } catch (_: Exception) {
        true
    }

    private fun canAnimateBackground(): Boolean =
        active && !config.usesPictures && config.movingBackground &&
            animationsAllowed && animationsEnabled() && powerInteractive() &&
            isAttachedToWindow && isShown && windowVisibility == VISIBLE

    fun setContent(config: TvHomeConfig, header: TvHeaderVisual, tiles: List<TvTileVisual>, emptyText: String) {
        this.config = config
        this.header = header
        this.tiles = tiles
        if (focusIndex < 0) focusIndex = 0
        if (focusIndex > tiles.size) focusIndex = tiles.size
        if (focusIndex in tiles.indices) lastTileFocus = focusIndex
        val nextStructure = tiles.joinToString("|") {
            listOf(it.config.packageName, it.config.pictureMode, it.config.color, it.config.customPictureUri.orEmpty(), it.config.displayName).joinToString(",")
        }
        if (nextStructure != structureKey) {
            structureKey = nextStructure
            rebuildTiles(tiles)
        } else {
            refreshPictures(tiles)
        }
        val nextTheme = "${config.theme}|${config.customWallpaperUri.orEmpty()}"
        val themeChanged = nextTheme != themeKey
        themeKey = nextTheme
        if (themeChanged) prepareBackground()
        headerView.setData(config, header)
        emptyView.setSpec(emptyText, 0xFFD8D1FB.toInt(), 2, 24f)
        applyTiles(tiles, emptyText)
        ensureVisible(focusIndex, immediate = true)
        applyFocusVisual(immediate = true)
        if (active) {
            ensureSpritesForVisible()
            syncSprites()
            startSpriteAnimators()
            startPulseIfNeeded()
        }
    }

    /** Per-second path: updates views only when a displayed value changed. */
    fun updateContent(header: TvHeaderVisual, tiles: List<TvTileVisual>, emptyText: String) {
        this.header = header
        this.tiles = tiles
        headerView.setData(config, header)
        emptyView.setSpec(emptyText, 0xFFD8D1FB.toInt(), 2, 24f)
        applyTiles(tiles, emptyText)
    }

    private fun applyTiles(tiles: List<TvTileVisual>, emptyText: String) {
        val hasTiles = tiles.isNotEmpty()
        val emptyChanged = emptyView.visibility != if (hasTiles) View.GONE else View.VISIBLE
        emptyView.visibility = if (hasTiles) View.GONE else View.VISIBLE
        emptyView.setSpec(emptyText, 0xFFD8D1FB.toInt(), 2, 24f)
        if (emptyChanged) emptyView.invalidate()
        val count = minOf(tileItems.size, tiles.size)
        for (i in 0 until count) {
            val item = tileItems[i]
            val tile = tiles[i]
            item.card.setLocked(tile.info.locked)
            item.time.setSpec(tile.text, 0xFFF6DC7E.toInt(), 1, 18f)
            item.time.translationY = if (config.showAppNames) TIME_BELOW_NAME else 0f
            if (config.showAppNames) {
                item.name.visibility = View.VISIBLE
                item.name.setSpec(tile.config.displayName, 0xFFFFFFFF.toInt(), 1, 22f)
            } else {
                item.name.visibility = View.GONE
            }
        }
    }

    private fun rebuildTiles(tiles: List<TvTileVisual>) {
        cancelPulse()
        for (item in tileItems) {
            item.card.releasePicture()
            rowContainer.removeView(item.root)
        }
        tileItems.clear()
        focusLayer.bringToFront()
        // The row must be as wide as all its tiles, or the ones scrolled in are cut off.
        val rowWidth = maxOf(DESIGN_W, ROW_LEFT * 2 + tiles.size * STEP + DESIGN_W).toInt()
        for (view in listOf(rowContainer, focusLayer)) {
            view.layoutParams = view.layoutParams.apply { width = rowWidth }
        }
        for ((index, tile) in tiles.withIndex()) {
            val root = FrameLayout(context)
            val card = TvTileCardView(context)
            card.pivotX = TILE_W / 2f
            card.pivotY = TILE_H / 2f
            root.addView(card, LayoutParams(TILE_W.toInt(), TILE_H.toInt()).apply { leftMargin = 0; topMargin = 0 })
            val time = TvFitTextView(context, 19f)
            root.addView(time, LayoutParams(TILE_W.toInt(), 36).apply { leftMargin = 0; topMargin = 168 })
            val name = TvFitTextView(context, 16f)
            root.addView(name, LayoutParams(TILE_W.toInt(), 36).apply { leftMargin = 0; topMargin = 168 })
            val item = TvTileItem(context, tile.config, root, card, time, name)
            tileItems.add(item)
            val left = (ROW_LEFT + index * STEP).toInt()
            rowContainer.addView(root, LayoutParams(TILE_W.toInt(), 240).apply {
                leftMargin = left
                topMargin = ROW_TOP.toInt()
            })
            loadPicture(item, tile.config)
        }
        focusLayer.bringToFront()
        if (focusIndex in tiles.indices) tileItems.getOrNull(focusIndex)?.root?.bringToFront()
        focusLayer.bringToFront()
        updateFocusOverlayPosition()
    }

    private fun refreshPictures(tiles: List<TvTileVisual>) {
        for (i in tileItems.indices) {
            val item = tileItems[i]
            if (i >= tiles.size) break
            val app = tiles[i].config
            if (item.config != app) {
                item.config = app
            }
            loadPicture(item, app)
        }
    }

    private fun loadPicture(item: TvTileItem, app: TvAppConfig) {
        val key = TvHomePictures.pictureKey(context, app)
        if (key == item.pictureKey) return
        item.pictureKey = key
        item.card.setPicture(key, TvHomePictures.load(context, app))
    }

    private fun prepareBackground() {
        background.prepare(context, config, DESIGN_W.toInt(), DESIGN_H.toInt())
        val image = background.baseImage()
        backgroundImage.scaleType = if (background.isCustomWallpaper()) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY
        backgroundImage.setImageBitmap(image)
        pictureScrim.visibility = if (config.usesPictures) View.VISIBLE else View.GONE
        syncPictureShow()
    }

    /** Starts or stops the "Picture show" background. The drawn sky stays below until a picture is ready. */
    private fun syncPictureShow() {
        showHandler.removeCallbacks(showNext)
        if (config.theme != TvHomeConfig.THEME_SHOW) {
            showImage.animate().cancel()
            showImage.setImageDrawable(null)
            showImage.visibility = View.GONE
            showCurrent = null
            return
        }
        if (!active) return
        // A new picture after coming back from an app, unless it was only a moment.
        val since = android.os.SystemClock.elapsedRealtime() - showChangedAt
        val due = config.movingBackground && since >= net.opcontrol.parental.core.TvPictureShow.SECONDS_PER_PICTURE * 1000L
        if (showImage.drawable == null || due) loadNextShowPicture() else scheduleNextPicture()
    }

    private fun scheduleNextPicture() {
        showHandler.removeCallbacks(showNext)
        if (active && config.theme == TvHomeConfig.THEME_SHOW && config.movingBackground) {
            showHandler.postDelayed(showNext, net.opcontrol.parental.core.TvPictureShow.SECONDS_PER_PICTURE * 1000L)
        }
    }

    private fun loadNextShowPicture() {
        if (!active || config.theme != TvHomeConfig.THEME_SHOW) return
        val app = context.applicationContext
        val before = showCurrent
        val hasPicture = showImage.drawable != null
        val thread = showThread ?: java.util.concurrent.Executors.newSingleThreadExecutor().also { showThread = it }
        thread.execute {
            val next = net.opcontrol.parental.core.TvPictureShow.next(TvFolderPictures.list(app), before)
            val bitmap = if (next == null || (next == before && hasPicture)) null else TvFolderPictures.load(app, next)
            showHandler.post {
                if (!active || config.theme != TvHomeConfig.THEME_SHOW) return@post
                if (next != null) showCurrent = next
                if (bitmap != null) crossfadeTo(bitmap)
                scheduleNextPicture()
            }
        }
    }

    private fun crossfadeTo(bitmap: android.graphics.Bitmap) {
        showChangedAt = android.os.SystemClock.elapsedRealtime()
        showImage.animate().cancel()
        val previous = showImage.drawable
        if (previous != null) {
            backgroundImage.scaleType = ImageView.ScaleType.CENTER_CROP
            backgroundImage.setImageDrawable(previous)
        }
        showImage.setImageBitmap(bitmap)
        showImage.visibility = View.VISIBLE
        if (animationsEnabled() && powerInteractive()) {
            showImage.alpha = 0f
            showImage.animate().alpha(1f).setDuration(900L).start()
        } else {
            showImage.alpha = 1f
        }
    }

    private fun ensureSpritesForVisible() {
        if (!active || !isAttachedToWindow || !isShown) return
        if (config.usesPictures) return
        background.ensureSprites()
    }

    private fun syncSprites() {
        if (!active || !isAttachedToWindow || !isShown || config.usesPictures) {
            spriteA.visibility = View.GONE
            spriteB.visibility = View.GONE
            return
        }
        val a = background.spriteA()
        val b = background.spriteB()
        if (a != null && !a.isRecycled) {
            spriteA.setImageBitmap(a)
            val home = background.spriteAHome()
            setSpriteLayout(spriteA, home.first.toInt(), home.second.toInt(), a.width, a.height)
            spriteA.visibility = View.VISIBLE
        } else {
            spriteA.setImageDrawable(null)
            spriteA.visibility = View.GONE
        }
        if (b != null && !b.isRecycled) {
            spriteB.setImageBitmap(b)
            val home = background.spriteBHome()
            setSpriteLayout(spriteB, home.first.toInt(), home.second.toInt(), b.width, b.height)
            spriteB.visibility = View.VISIBLE
        } else {
            spriteB.setImageDrawable(null)
            spriteB.visibility = View.GONE
        }
    }

    private fun setSpriteLayout(view: ImageView, x: Int, y: Int, w: Int, h: Int) {
        val lp = view.layoutParams as? LayoutParams ?: LayoutParams(w, h)
        if (lp.width != w || lp.height != h || lp.leftMargin != x || lp.topMargin != y) {
            lp.width = w
            lp.height = h
            lp.leftMargin = x
            lp.topMargin = y
            view.layoutParams = lp
        }
        view.translationX = 0f
        view.translationY = 0f
        view.rotation = 0f
    }

    private fun startSpriteAnimators() {
        cancelSpriteAnimators()
        if (!canAnimateBackground()) return
        if (config.theme == TvHomeConfig.THEME_TREEHOUSE) {
            spriteA.pivotX = 37f
            spriteA.pivotY = 38f
        }
        spriteStartMs = SystemClock.uptimeMillis()
        stepSprites()
        spriteTickerRunning = true
        // Step the sprite translations/rotation at 22 fps instead of running at 60.
        postDelayed(spriteTicker, SPRITE_FRAME_MS)
    }

    /** Stepped animation on View.TRANSLATION_X / View.TRANSLATION_Y / View.ROTATION at SPRITE_FRAME_MS. */
    private fun stepSprites() {
        val phase = (SystemClock.uptimeMillis() - spriteStartMs) / 1000f
        if (config.theme == TvHomeConfig.THEME_SPACE) {
            spriteA.translationY = 7f + 7f * kotlin.math.sin(phase * 0.52f)
            spriteB.translationX = 13f * kotlin.math.sin(phase * 0.35f)
            spriteB.translationY = -8f * kotlin.math.sin(phase * 0.35f)
        } else if (config.theme == TvHomeConfig.THEME_TREEHOUSE) {
            spriteA.rotation = 7f * kotlin.math.sin(phase * 0.9f)
        }
    }

    private fun cancelSpriteAnimators() {
        spriteTickerRunning = false
        removeCallbacks(spriteTicker)
        spriteA.translationX = 0f
        spriteA.translationY = 0f
        spriteB.translationX = 0f
        spriteB.translationY = 0f
        spriteA.rotation = 0f
    }

    private fun startPulseIfNeeded() {
        cancelPulse()
        if (!active || focusIndex !in tileItems.indices) return
        if (!animationsEnabled() || !powerInteractive()) {
            glowView.alpha = 0.6f
            return
        }
        val anim = ValueAnimator.ofFloat(TvFocus.PULSE_MIN, TvFocus.PULSE_MAX).apply {
            duration = TvFocus.PULSE_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { glowView.alpha = it.animatedValue as Float }
        }
        pulseAnimator = anim
        anim.start()
    }

    private fun cancelPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
    }

    private fun targetScale(index: Int): Float = if (index == focusIndex && index in tiles.indices) TvFocus.HEAD_TILE_SCALE else 1f

    private fun updateFocusOverlayPosition() {
        if (focusIndex !in tiles.indices || focusIndex >= tileItems.size) {
            glowView.visibility = View.GONE
            frameView.visibility = View.GONE
            return
        }
        val left = (ROW_LEFT + focusIndex * STEP - TILE_PAD).toInt()
        val top = (ROW_TOP - TILE_PAD).toInt()
        for (v in listOf(glowView, frameView)) {
            val lp = v.layoutParams as? LayoutParams ?: LayoutParams(GLOW_W, GLOW_H)
            if (lp.width != GLOW_W || lp.height != GLOW_H || lp.leftMargin != left || lp.topMargin != top) {
                lp.width = GLOW_W
                lp.height = GLOW_H
                lp.leftMargin = left
                lp.topMargin = top
                v.layoutParams = lp
            }
            v.visibility = if (focusIndex in tiles.indices) View.VISIBLE else View.GONE
            v.pivotX = GLOW_W / 2f
            v.pivotY = GLOW_H / 2f
        }
    }

    private fun applyFocusVisual(immediate: Boolean) {
        val parentFocused = focusIndex == tiles.size && tiles.isNotEmpty()
        for (i in tileItems.indices) {
            val selected = i == focusIndex && !parentFocused
            val target = if (selected) TvFocus.HEAD_TILE_SCALE else 1f
            val card = tileItems[i].card
            card.animate().cancel()
            if (immediate || !animationsEnabled() || !powerInteractive()) {
                card.scaleX = target
                card.scaleY = target
            } else {
                animateScale(card, target, if (selected) 200L else 140L, if (selected) OvershootInterpolator(1.2f) else DecelerateInterpolator())
            }
        }
        parentButton.animate().cancel()
        if (parentFocused) {
            parentButton.focusedLook = true
            val target = TvFocus.PARENT_SCALE
            if (immediate || !animationsEnabled() || !powerInteractive()) {
                parentButton.scaleX = target
                parentButton.scaleY = target
            } else {
                animateScale(parentButton, target, 180L, OvershootInterpolator(1.2f))
            }
        } else {
            parentButton.focusedLook = false
            parentButton.scaleX = 1f
            parentButton.scaleY = 1f
        }
        updateFocusOverlayPosition()
        if (parentFocused) {
            glowView.visibility = View.GONE
            frameView.visibility = View.GONE
            cancelPulse()
        } else {
            val target = if (focusIndex in tiles.indices) TvFocus.HEAD_TILE_SCALE else 1f
            for (v in listOf(glowView, frameView)) {
                v.animate().cancel()
                if (immediate || !animationsEnabled() || !powerInteractive()) {
                    v.scaleX = target
                    v.scaleY = target
                } else {
                    animateScale(v, target, 200L, OvershootInterpolator(1.2f))
                }
            }
            startPulseIfNeeded()
        }
        if (focusIndex in tiles.indices && focusIndex < tileItems.size) {
            tileItems[focusIndex].root.bringToFront()
            focusLayer.bringToFront()
            updateFocusOverlayPosition()
        }
    }

    private fun animateScale(view: View, target: Float, duration: Long, interpolator: Interpolator) {
        view.animate()
            .scaleX(target)
            .scaleY(target)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
    }

    private fun setFocus(newIndex: Int) {
        val clamped = newIndex.coerceIn(0, tiles.size)
        if (clamped == focusIndex) return
        val old = focusIndex
        focusIndex = clamped
        if (old in tiles.indices && old != clamped) {
            tileItems.getOrNull(old)?.let { item ->
                item.card.animate().cancel()
                if (animationsEnabled() && powerInteractive()) animateScale(item.card, 1f, 140L, DecelerateInterpolator())
                else {
                    item.card.scaleX = 1f
                    item.card.scaleY = 1f
                }
            }
        }
        if (clamped in tiles.indices) lastTileFocus = clamped
        ensureVisible(clamped)
        applyFocusVisual(immediate = false)
    }

    private fun ensureVisible(index: Int, immediate: Boolean = false) {
        if (index !in tiles.indices) {
            scrollTarget = 0f
            animateScroll(immediate)
            return
        }
        val maxStart = maxOf(0, tiles.size - VISIBLE_TILES)
        var start = (scrollTarget / STEP).roundToInt().coerceIn(0, maxStart)
        if (index < start) start = index
        else if (index > start + VISIBLE_TILES - 1) start = index - (VISIBLE_TILES - 1)
        start = start.coerceIn(0, maxStart)
        scrollTarget = start * STEP
        animateScroll(immediate)
    }

    private fun animateScroll(immediate: Boolean) {
        rowContainer.animate().cancel()
        val target = -scrollTarget
        if (immediate || !animationsEnabled() || !powerInteractive()) {
            rowContainer.translationX = target
        } else {
            rowContainer.animate()
                .translationX(target)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun restoreFocus() {
        if (focusIndex < 0) focusIndex = 0
        if (focusIndex > tiles.size) focusIndex = tiles.size
        if (focusIndex in tiles.indices) lastTileFocus = focusIndex
        ensureVisible(focusIndex, immediate = true)
        requestFocus()
        applyFocusVisual(immediate = true)
        active = true
        startPulseIfNeeded()
    }

    fun setListeners(onTile: (TvTileVisual) -> Unit, onParents: () -> Unit) {
        this.onTile = onTile
        this.onParents = onParents
    }

    private var sounds: TvSounds? = null

    private fun play(effect: TvSounds.Effect, step: Int = 0) {
        if (!config.sounds) return
        sounds?.play(effect, step)
    }

    fun moveFocus(direction: Int): Boolean {
        val total = tiles.size + 1
        if (total <= 0) return false
        val inTiles = focusIndex in tiles.indices
        val next = when (direction) {
            KEY_LEFT -> if (inTiles) (focusIndex - 1).coerceAtLeast(0) else if (tiles.isNotEmpty()) lastTileFocus.coerceIn(0, tiles.size - 1) else 0
            KEY_RIGHT -> if (inTiles) (focusIndex + 1).coerceAtMost(tiles.size - 1) else if (tiles.isNotEmpty()) lastTileFocus.coerceIn(0, tiles.size - 1) else 0
            KEY_UP -> if (focusIndex == tiles.size && tiles.isNotEmpty()) lastTileFocus.coerceIn(0, tiles.size - 1) else focusIndex
            KEY_DOWN -> if (inTiles) tiles.size else focusIndex
            else -> focusIndex
        }
        if (next != focusIndex) {
            setFocus(next)
            play(TvSounds.Effect.MOVE, if (next in tiles.indices) next else 0)
            return true
        }
        return false
    }

    fun activateFocused() {
        if (activationBusy) return
        val index = focusIndex
        if (index in tiles.indices) {
            val tile = tiles[index]
            play(if (tile.info.locked) TvSounds.Effect.LOCKED else TvSounds.Effect.OPEN)
            val item = tileItems.getOrNull(index)
            val canAnimate = animationsEnabled() && powerInteractive() && item != null
            if (!canAnimate) {
                if (tile.info.locked) activationHandler.postDelayed({ if (!activationBusy) onTile?.invoke(tile) }, 0)
                else onTile?.invoke(tile)
                return
            }
            activationBusy = true
            animateScale(item!!.card, DIP_SCALE, DIP_MS, DecelerateInterpolator())
            if (item.card.scaleX < 1.05f) item.card.scaleY = DIP_SCALE
            activationHandler.postDelayed({
                if (tile.info.locked) {
                    startShake(index)
                    activationHandler.postDelayed({
                        activationBusy = false
                        onTile?.invoke(tile)
                    }, SHAKE_MS.toLong())
                } else {
                    activateScaleBack(index)
                    activationBusy = false
                    onTile?.invoke(tile)
                }
            }, 110L)
        } else {
            val canAnimate = animationsEnabled() && powerInteractive()
            if (!canAnimate) {
                onParents?.invoke()
                return
            }
            activationBusy = true
            animateScale(parentButton, DIP_SCALE, DIP_MS, DecelerateInterpolator())
            activationHandler.postDelayed({
                activationBusy = false
                onParents?.invoke()
            }, 110L)
        }
    }

    private fun activateScaleBack(index: Int) {
        val item = tileItems.getOrNull(index) ?: return
        if (focusIndex == index) animateScale(item.card, TvFocus.HEAD_TILE_SCALE, 160L, OvershootInterpolator(1.1f))
    }

    private val activationHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun startShake(index: Int) {
        val item = tileItems.getOrNull(index) ?: return
        shakeAnimator?.cancel()
        shakeAnimator = ObjectAnimator.ofFloat(item.card, View.TRANSLATION_X, 0f, -SHAKE_AMP, SHAKE_AMP, -SHAKE_AMP, SHAKE_AMP, 0f).apply {
            duration = SHAKE_MS.toLong()
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    item.card.translationX = 0f
                    animateScale(item.card, TvFocus.HEAD_TILE_SCALE, 160L, OvershootInterpolator(1.1f))
                }
            })
            start()
        }
    }

    fun focusParents() {
        setFocus(tiles.size)
    }

    fun focusFirstTile() {
        if (tiles.isNotEmpty()) setFocus(0) else requestFocus()
        requestFocus()
        resume()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = handleKey(keyCode)

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean = true

    private fun handleKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveFocus(KEY_LEFT)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveFocus(KEY_RIGHT)
            KeyEvent.KEYCODE_DPAD_UP -> moveFocus(KEY_UP)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveFocus(KEY_DOWN)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                activateFocused()
                true
            }
            KeyEvent.KEYCODE_BACK -> true
            else -> true
        }
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean = true

    companion object {
        private const val DESIGN_W = 1280f
        private const val DESIGN_H = 720f
        private const val FRAME_MS = 33L
        private const val SPRITE_FRAME_MS = 45L
        private const val TILE_W = 264f
        private const val TILE_H = 150f
        private const val STEP = 296f
        private const val ROW_LEFT = 64f
        private const val ROW_TOP = 414f
        private const val TIME_BELOW_NAME = 32f
        private const val VISIBLE_TILES = 4
        private const val TILE_PAD = 30f
        private const val GLOW_W = 324
        private const val GLOW_H = 210
        private const val PARENT_LEFT = 1072
        private const val PARENT_TOP = 640
        private const val PARENT_W = 144
        private const val PARENT_H = 52
        private const val GAIN_MS = 200L
        private const val PARENT_GAIN_MS = 180L
        private const val LOST_MS = 140L
        private const val DIP_MS = 100L
        private const val DIP_SCALE = 1.03f
        private const val SHAKE_MS = 220
        private const val SHAKE_AMP = 10f
        private const val KEY_LEFT = -1
        private const val KEY_RIGHT = 1
        private const val KEY_UP = 2
        private const val KEY_DOWN = 3
    }
}
