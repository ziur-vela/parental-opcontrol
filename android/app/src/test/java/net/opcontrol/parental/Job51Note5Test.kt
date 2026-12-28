package net.opcontrol.parental

import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TvHomeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job51Note5Test {
    private fun source(rel: String): String {
        val dir = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        return File(dir, "java/net/opcontrol/parental/$rel").readText()
    }

    @Test
    fun tv_time_bar_shows_share_of_time_left() {
        assertEquals(100, TvHomeRules.timeLeftBarPercent(TimerLeftLabel.TIME_LEFT_TODAY, 0))
        assertEquals(0, TvHomeRules.timeLeftBarPercent(TimerLeftLabel.TIME_LEFT_TODAY, 100))
        assertEquals(25, TvHomeRules.timeLeftBarPercent(TimerLeftLabel.TIME_LEFT_TODAY, 75))
        assertEquals(70, TvHomeRules.timeLeftBarPercent(TimerLeftLabel.BONUS_TIME_LEFT, 70))
        assertEquals(100, TvHomeRules.timeLeftBarPercent(TimerLeftLabel.UNLOCKED_UNTIL, 100))
        assertNull(TvHomeRules.timeLeftBarPercent(TimerLeftLabel.TIME_LEFT_TODAY, null))
    }

    @Test
    fun home_uses_real_child_views_cached_pictures_and_no_package_or_config_reads_per_tick() {
        val view = source("tv/TvHomeView.kt")
        val widgets = source("tv/TvHomeWidgets.kt")
        val activity = source("tv/TvHomeActivity.kt")
        assertTrue(view.contains("class TvHomeView(context: Context) : FrameLayout(context)"))
        assertTrue(view.contains("ImageView(context)"))
        assertTrue(view.contains("TRANSLATION_Y") && view.contains("TRANSLATION_X") && view.contains("ROTATION"))
        assertTrue(view.contains("View.LAYER_TYPE_HARDWARE"))
        assertTrue(view.contains("TvTileCardView"))
        assertTrue(view.contains("TvHeaderView"))
        assertTrue(view.contains("releaseSprites()"))
        assertTrue(view.contains("fun updateContent("))
        assertFalse(view.contains("override fun onDraw("))
        assertFalse(view.contains("PackageManager"))
        assertFalse(view.contains("SharedPreferences"))
        assertFalse(view.contains("getFont("))
        assertTrue(widgets.contains("fun setPicture(key: String, bitmap: Bitmap?)"))
        assertTrue(widgets.contains("canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)"))
        assertTrue(widgets.contains("fun pictureKey("))
        assertTrue(widgets.contains("AdaptiveIconDrawable"))
        assertTrue(widgets.contains("TvFitText.fit"))
        val ticker = activity.substringAfter("private val ticker").substringBefore("override fun onCreate")
        assertFalse(ticker.contains("TvConfigStore"))
        assertFalse(ticker.contains("PackageManager"))
        assertTrue(ticker.contains("refreshContent(full = false)"))
        val refresh = activity.substringAfter("private fun refreshContent(full: Boolean)").substringBefore("private fun TimeFormat")
        assertTrue(refresh.contains("homeView?.updateContent"))
        assertTrue(activity.contains("TvHomeRules.timeLeftBarPercent"))
        val art = source("tv/TvArt.kt")
        assertTrue(art.contains("typefaces = HashMap"))
        assertTrue(art.contains("fontVariationSettings = \"'wght' \$w\""))
        assertTrue(art.contains("clockFont"))
        assertTrue(view.contains("if (index == focusIndex && index in tiles.indices) TvFocus.HEAD_TILE_SCALE else 1f"))
        assertFalse(view.contains("clipRect(ROW_LEFT"))
    }

    @Test
    fun lock_scenes_render_rooms_and_text_once_and_only_animate_small_layers() {
        val scenes = source("tv/TvLockScenes.kt")
        assertTrue(scenes.contains("private var textLayer: Bitmap?"))
        assertTrue(scenes.contains("private var charAwake: Bitmap?"))
        assertTrue(scenes.contains("private var catLayer: Bitmap?"))
        assertTrue(scenes.contains("private var steamLayer: Bitmap?"))
        assertTrue(scenes.contains("private var twinkleLayer: Bitmap?"))
        assertTrue(scenes.contains("prepareBlockedRoom("))
        assertTrue(scenes.contains("prepareTextLayer("))
        val draw = scenes.substringAfter("override fun onDraw").substringBefore("private fun drawTextLayer")
        assertFalse(draw.contains("TvCharacterPainter.draw"))
        assertFalse(draw.contains("drawLeftText"))
        assertFalse(draw.contains("drawBlockedWide"))
        assertFalse(draw.contains("Paint("))
        assertFalse(draw.contains("TvArt.textPaint"))
        assertFalse(draw.contains("Path()"))
    }

    @Test
    fun connect_focus_button_when_filled_back_moves_focus_first_and_controls_have_frames() {
        val connect = source("tv/TvConnectActivity.kt")
        assertTrue(connect.contains("focusConnectWithoutKeyboard()"))
        assertTrue(connect.contains("SOFT_INPUT_STATE_ALWAYS_HIDDEN"))
        assertTrue(connect.contains("override fun onBackPressed()"))
        assertTrue(connect.contains("if (fieldHasFocus())"))
        assertTrue(connect.contains("connectButton?.requestFocus()"))
        assertTrue(connect.contains("attachFieldFocus(serverField"))
        assertTrue(connect.contains("attachFieldFocus(codeField"))
        assertTrue(connect.contains("TvFocus.attach("))
        assertTrue(connect.contains("if (!prefillServer.isNullOrBlank() && !prefillCode.isNullOrBlank())"))
    }

    @Test
    fun flag_secure_only_on_pin_or_override_menu() {
        val view = source("tv/TvLockScreenView.kt")
        assertTrue(view.contains("fun setSecureModeListener("))
        val locked = view.substringAfter("private fun showLocked()").substringBefore("private fun showPin()")
        assertTrue(locked.contains("setSecure(false)"))
        val pin = view.substringAfter("private fun showPin()").substringBefore("private fun showMenu()")
        assertTrue(pin.contains("setSecure(true)"))
        val menu = view.substringAfter("private fun showMenu()").substringBefore("private fun applyOverride")
        assertTrue(menu.contains("setSecure(true)"))
        val service = source("service/LockAccessibilityService.kt")
        val paramsBlock = service.substringAfter("WindowManager.LayoutParams(").substringBefore("PixelFormat.TRANSLUCENT")
        assertFalse(paramsBlock.contains("FLAG_SECURE"))
        assertTrue(service.contains("view.setSecureModeListener"))
        assertTrue(service.contains("current.flags or WindowManager.LayoutParams.FLAG_SECURE"))
        assertTrue(service.contains("current.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()"))
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("overlay.setSecureModeListener"))
        assertTrue(home.contains("window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
        assertTrue(home.contains("window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
        val pinActivity = source("tv/TvPinActivity.kt")
        assertTrue(pinActivity.contains("FLAG_SECURE"))
    }
}
