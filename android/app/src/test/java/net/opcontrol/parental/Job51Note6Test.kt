package net.opcontrol.parental

import net.opcontrol.parental.core.TvClockText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job51Note6Test {
    private fun source(rel: String): String {
        val dir = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        return File(dir, "java/net/opcontrol/parental/$rel").readText()
    }

    private fun tvString(res: String, name: String): String {
        val dir = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val text = File(dir, "res/$res/tv_strings.xml").readText()
        val match = Regex("<string name=\"$name\">(.*?)</string>").find(text) ?: return ""
        return match.groupValues[1]
    }

    @Test
    fun tv_art_has_no_unintended_full_alpha_black_and_keeps_css_alpha_values() {
        val files = listOf(
            "tv/TvArt.kt", "tv/TvLockScenes.kt", "tv/TvLockScreenView.kt",
            "tv/TvPinView.kt", "tv/TvHomeWidgets.kt", "tv/TvHomeView.kt",
            "tv/TvFocus.kt", "tv/TvTilePreviewView.kt"
        )
        val literal = Regex("0x([0-9A-Fa-f]{8})")
        for (file in files) {
            val text = source(file)
            assertFalse("$file must not use Color.BLACK", text.contains("Color.BLACK"))
            for (match in literal.findAll(text)) {
                val value = match.groupValues[1].toLong(16)
                assertFalse("$file has full-alpha black 0x${match.groupValues[1]}", value == 0xFF000000L)
            }
        }
        val scenes = source("tv/TvLockScenes.kt")
        assertTrue(scenes.contains("0x33000000"))
        assertTrue(scenes.contains("0x30000000"))
        assertTrue(scenes.contains("0x60266466"))
        assertFalse(scenes.contains("0x00000033"))
        assertFalse(scenes.contains("0x00000030"))
        val art = source("tv/TvArt.kt")
        assertTrue(art.contains("if (alpha >= 0) this.alpha = alpha.coerceIn(0, 255)"))
        assertTrue(art.contains("isDither = true"))
    }

    @Test
    fun lock_clocks_have_no_am_pm_and_titles_use_balanced_lines() {
        assertEquals("h:mm", TvClockText.pattern(false))
        assertEquals("H:mm", TvClockText.pattern(true))
        val formatted = TvClockText.format(1_700_000_000_000L, false, java.util.Locale.US)
        assertFalse(formatted.contains("AM"))
        assertFalse(formatted.contains("PM"))
        val lock = source("tv/TvLockScreenView.kt")
        assertTrue(lock.contains("TvClockText.format"))
        // The big clock has no AM/PM; "It wakes up at 7:00 AM" keeps it.
        assertFalse(Regex("val clock = .*getTimeFormat").containsMatchIn(lock))
        assertTrue(Regex("val endTime = .*getTimeFormat").containsMatchIn(lock))
        val activity = source("service/LockAccessibilityService.kt")
        val tvUpdate = activity.substringAfter("Keep an already open blocked-app screen").substringBefore("holdTvMediaPaused()")
        assertFalse(tvUpdate.contains("getTimeFormat"))
        val scenes = source("tv/TvLockScenes.kt")
        assertTrue(scenes.contains("balancedWrap"))
        assertTrue(scenes.contains("singlePenalty"))
    }

    @Test
    fun lock_parents_button_and_blocked_shop_match_the_drawings() {
        val view = source("tv/TvLockScreenView.kt")
        assertTrue(view.contains("PARENTS_LEFT = 64"))
        assertTrue(view.contains("PARENTS_BOTTOM = 40"))
        assertTrue(view.contains("PARENTS_H = 56"))
        assertTrue(view.contains("DESIGN_H - PARENTS_BOTTOM - PARENTS_H"))
        assertTrue(view.contains("class TvLockParentsView"))
        assertTrue(view.contains("TvArt.bodyFont(context, 800)"))
        assertTrue(view.contains("TvArt.applyWeight(this, 800)"))
        assertTrue(view.contains("drawPath(iconPath, iconPaint)"))
        val scenes = source("tv/TvLockScenes.kt")
        assertTrue(scenes.contains("val shopScale = 1.35f"))
        assertTrue(scenes.contains("40f - 82f * shopScale"))
    }

    @Test
    fun parents_area_uses_weights_focus_room_preview_and_primary_style() {
        val ui = source("tv/TvUi.kt")
        assertTrue(ui.contains("fun applyWeight(view: TextView"))
        assertTrue(ui.contains("fontVariationSettings = \"'wght' \$weight\""))
        assertTrue(ui.contains("TvNavIconDrawable"))
        assertTrue(ui.contains("Color.parseColor(\"#3A2F7A\")"))
        assertTrue(ui.contains("Color.parseColor(\"#F6DC7E\")"))
        for (file in listOf("tv/TvSettingsActivity.kt", "tv/TvEditActivity.kt", "tv/TvLookActivity.kt")) {
            val text = source(file)
            assertTrue("$file clips focus", text.contains("clipChildren = false") && text.contains("clipToPadding = false"))
        }
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("dp(64)"))
        assertTrue(settings.contains("TvNavIconDrawable.NAV_APPS"))
        assertTrue(settings.contains("movingPackage"))
        assertTrue(settings.contains("shiftMovingPackage"))
        assertTrue(settings.contains("KEYCODE_DPAD_UP ->"))
        assertTrue(settings.contains("KEYCODE_DPAD_DOWN ->"))
        assertTrue(settings.contains("tv_settings_move_hint"))
        assertTrue(settings.contains("rowButtons"))
        assertTrue(tvString("values", "tv_settings_move_hint").contains("OK to place"))
        assertTrue(tvString("values-es", "tv_settings_move_hint").contains("OK para colocar"))
        val preview = source("tv/TvTilePreviewView.kt")
        assertTrue(preview.contains("TvHomePictures.load(context, value)"))
        val edit = source("tv/TvEditActivity.kt")
        assertTrue(edit.contains("TvUi.applyWeight(this, 700)"))
        val look = source("tv/TvLookActivity.kt")
        assertTrue(look.contains("TvUi.applyWeight(this, 700)"))
        val connect = source("tv/TvConnectActivity.kt")
        assertTrue(connect.contains("TvUi.applyWeight(this, 600)"))
        assertTrue(connect.contains("TvUi.applyWeight(this, 700)"))
        assertTrue(connect.contains("normalFill = if (primary) Color.parseColor(\"#3A2F7A\")"))
        assertTrue(connect.contains("normalStroke = if (primary) Color.parseColor(\"#F6DC7E\")"))
    }

    @Test
    fun home_sprites_step_at_twenty_to_twentyfour_fps_and_keep_the_glow_test_hooks() {
        val home = source("tv/TvHomeView.kt")
        assertTrue(home.contains("SPRITE_FRAME_MS = 45L"))
        assertTrue(home.contains("stepSprites()"))
        assertTrue(home.contains("postDelayed(spriteTicker, SPRITE_FRAME_MS)"))
        assertFalse(home.contains("spriteAnimators.add"))
        assertTrue(home.contains("translations/rotation"))
        assertTrue(home.contains("View.TRANSLATION_X"))
        assertTrue(home.contains("View.TRANSLATION_Y"))
        assertTrue(home.contains("View.ROTATION"))
    }

    @Test
    fun one_drawing_unit_is_one_dp_on_every_tv_size() {
        assertEquals(160, net.opcontrol.parental.tv.TvDesignContext.densityDpi(1280))
        assertEquals(240, net.opcontrol.parental.tv.TvDesignContext.densityDpi(1920))
        assertEquals(480, net.opcontrol.parental.tv.TvDesignContext.densityDpi(3840))
    }

    @Test
    fun the_check_key_and_enter_finish_typing() {
        val done = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        val next = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        assertTrue(net.opcontrol.parental.tv.TvKeyboard.isFinish(done, false))
        assertTrue(net.opcontrol.parental.tv.TvKeyboard.isFinish(next, false))
        assertTrue(net.opcontrol.parental.tv.TvKeyboard.isFinish(0, true))
        assertFalse(net.opcontrol.parental.tv.TvKeyboard.isFinish(0, false))
    }

    @Test
    fun a_long_visit_to_a_child_screen_keeps_the_parent_area_open_but_not_forever() {
        var now = 0L
        val session = net.opcontrol.parental.core.TvParentSession(nowProvider = { now })
        session.unlock()
        now += 3 * 60_000L
        session.returnFromChild()
        assertTrue(session.check())
        now += 11 * 60_000L
        session.returnFromChild()
        assertFalse(session.check())
        session.returnFromChild()
        assertFalse(session.unlocked)
    }

    @Test
    fun home_key_is_only_taken_over_while_our_screen_is_the_main_one() {
        val key = net.opcontrol.parental.core.TvHomeKey
        val show = net.opcontrol.parental.core.TvHomeKeyAction.SHOW_HOME
        val pass = net.opcontrol.parental.core.TvHomeKeyAction.PASS
        val consume = net.opcontrol.parental.core.TvHomeKeyAction.CONSUME
        assertEquals(consume, key.decide(3, isUp = false, mainScreenActive = true, crashGuardTripped = false))
        assertEquals(show, key.decide(3, isUp = true, mainScreenActive = true, crashGuardTripped = false))
        assertEquals(pass, key.decide(3, isUp = true, mainScreenActive = false, crashGuardTripped = false))
        assertEquals(pass, key.decide(3, isUp = true, mainScreenActive = true, crashGuardTripped = true))
        assertEquals(pass, key.decide(4, isUp = true, mainScreenActive = true, crashGuardTripped = false))
    }

    @Test
    fun home_sounds_can_be_turned_off_and_never_play_on_the_pin_screen() {
        val off = net.opcontrol.parental.core.TvHomeConfig(initialized = true, sounds = false)
        val codec = net.opcontrol.parental.core.TvHomeConfigCodec
        assertFalse(codec.parse(codec.toJson(off)).sounds)
        assertEquals(1f, net.opcontrol.parental.tv.TvSounds.rate(net.opcontrol.parental.tv.TvSounds.Effect.OPEN, 5), 0f)
        assertFalse(source("tv/TvPinView.kt").contains("TvSounds"))
    }

    @Test
    fun picture_show_prefers_sofadrop_and_goes_around() {
        val show = net.opcontrol.parental.core.TvPictureShow
        val mixed = listOf("a" to "Pictures/Sofadrop/", "b" to "Pictures/Family/", "c" to "Pictures/Sofadrop/")
        assertEquals(listOf("a", "c"), show.choose(mixed))
        assertEquals(listOf("b"), show.choose(listOf("b" to "Pictures/Family/")))
        assertEquals("a", show.next(listOf("a", "c"), null))
        assertEquals("c", show.next(listOf("a", "c"), "a"))
        assertEquals("a", show.next(listOf("a", "c"), "c"))
        assertEquals("a", show.next(listOf("a", "c"), "deleted"))
        assertEquals(null, show.next(emptyList(), "a"))
        assertEquals("SmartTube icon", show.niceName("SmartTube_icon.jpg"))
        assertTrue(show.isSofadrop("Pictures/Sofadrop/"))
        assertFalse(show.isSofadrop("Pictures/Icons/"))
        val config = net.opcontrol.parental.core.TvHomeConfig(theme = "show")
        assertTrue(config.usesPictures)
        assertEquals("show", net.opcontrol.parental.core.TvHomeConfigCodec.parse(net.opcontrol.parental.core.TvHomeConfigCodec.toJson(config)).theme)
    }

    @Test
    fun apps_on_the_tv_home_work_even_when_their_website_is_blocked_but_browsers_stay_filtered() {
        val rules = net.opcontrol.parental.core.TvFilterRules
        assertEquals(
            setOf("org.smarttube.stable", "com.plexapp.android"),
            rules.outsideFilter(listOf("org.smarttube.stable", "com.Browser", "com.plexapp.android", " "), setOf("com.browser"))
        )
    }

    @Test
    fun leaving_a_family_ends_the_history_with_its_server_but_keeps_the_look() {
        val leave = source("storage/AppRepository.kt").substringAfter("fun unenroll()").substringBefore("fun recordForceStopResult")
        assertTrue(leave.contains("forgetServer()"))
        assertTrue(leave.contains("TvAppsReporter.reset"))
        val forget = source("tv/TvStore.kt").substringAfter("fun forgetServer()").substringBefore("fun clearPending()")
        assertTrue(forget.contains(".remove(KEY_REVISION)"))
        assertTrue(forget.contains(".remove(KEY_BASE_REVISION)"))
        assertTrue(forget.contains(".putBoolean(KEY_PENDING, own.initialized)"))
    }

    @Test
    fun moving_an_app_is_one_place_per_press_and_saved_once() {
        fun app(name: String) = net.opcontrol.parental.core.TvAppConfig(packageName = name)
        val config = net.opcontrol.parental.core.TvHomeConfig(apps = listOf(app("a"), app("b"), app("c"), app("new")))
        assertEquals(listOf("c", "a", "b", "new"), config.ordered(listOf("c", "a", "b")).apps.map { it.packageName })
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("event.repeatCount == 0"))
        val shift = settings.substringAfter("private fun shiftMovingPackage").substringBefore("private fun finishMoving")
        assertFalse(shift.contains("showSection"))
        assertFalse(shift.contains("TvConfigStore"))
    }

    @Test
    fun family_dns_stays_after_private_dns_is_turned_off() {
        val dns = net.opcontrol.parental.core.FamilyDns
        assertTrue(dns.isFamilyProvider("Family.AdGuard-DNS.com."))
        assertFalse(dns.isFamilyProvider("dns.google"))
        assertFalse(dns.isFamilyProvider(null))
        assertEquals(listOf("94.140.14.15", "94.140.15.16", "192.168.1.1"), dns.upstreams("family.adguard-dns.com", listOf("192.168.1.1")) { it })
        assertEquals(listOf("192.168.1.1"), dns.upstreams("", listOf("192.168.1.1")) { it })
        assertEquals(listOf("192.168.1.1"), dns.upstreams("dns.google", listOf("192.168.1.1")) { it })
    }

    @Test
    fun switching_families_leaves_the_old_one_first() {
        val enroll = source("storage/AppRepository.kt").substringAfter("suspend fun enroll(").substringBefore("EnrollResult.Success")
        assertTrue(enroll.indexOf("unenroll()") in 0 until enroll.indexOf("saveEnrollment(stored)"))
        val connect = source("tv/TvConnectActivity.kt")
        assertTrue(connect.indexOf("ConnectionService.stop(") in 0 until connect.indexOf("ConnectionService.start("))
    }

    @Test
    fun a_six_digit_pin_opens_at_the_last_digit_even_with_pauses() {
        val events = mutableListOf<net.opcontrol.parental.core.TvPinEvent>()
        var failures = 0
        val clear = net.opcontrol.parental.storage.LockoutCheck(false, 0, 5)
        val session = net.opcontrol.parental.core.TvPinSession(
            hasPin = { true }, checkLockout = { clear }, registerFailure = { failures++; clear }, resetLockout = {}, onEvent = { events.add(it) }
        )
        for (digit in "135790") {
            val request = session.append(digit.toString())
            // Each check finishes before the next digit, like a parent who waits.
            if (request != null) session.onVerifyResult(request.version, request.input == "135790")
        }
        assertEquals(listOf<net.opcontrol.parental.core.TvPinEvent>(net.opcontrol.parental.core.TvPinEvent.Verified), events)
        assertEquals(0, failures)
    }

    @Test
    fun google_pin_windows_stay_open_only_during_a_settings_permit() {
        val google = "com.google.android.apps.tv.launcherx"
        val input = net.opcontrol.parental.core.TvGuardInput(
            packageName = google, ourPackage = "net.opcontrol.parental", tvMode = true, enrolled = true,
            crashGuardActive = false, mainScreenActive = true, settingsPermitUntilMs = 2_000L, nowMs = 1_000L,
            homeLauncherPackages = setOf(google), windowClass = "com.google.android.libraries.tv.reauth.ReauthActivity"
        )
        fun decide(i: net.opcontrol.parental.core.TvGuardInput) = net.opcontrol.parental.core.TvSettingsGuard.decide(i)
        assertEquals(false, decide(input).closeAndShowHome)
        // Without the parent's permit the same window is closed.
        assertEquals(true, decide(input.copy(settingsPermitUntilMs = 0L)).closeAndShowHome)
        // Google's own Home is never left open; over the settings it gives way to them again.
        val home = input.copy(windowClass = "$google.home.HomeActivity")
        assertEquals(true, decide(home).closeAndShowHome)
        assertEquals(false, decide(home).returnToSettings)
        assertEquals(true, decide(home.copy(cameFromSettings = true)).returnToSettings)
        assertEquals(false, decide(home.copy(cameFromSettings = true, settingsPermitUntilMs = 0L)).returnToSettings)
        // The profile chooser stays only while the parent is in the settings; alone it gives way to Home.
        val chooser = input.copy(windowClass = "$google.profile.chooser.ProfileChooserActivity")
        assertEquals(true, decide(chooser).closeAndShowHome)
        assertEquals(false, decide(chooser.copy(cameFromSettings = true)).closeAndShowHome)
        assertEquals(true, decide(input.copy(windowClass = null)).closeAndShowHome)
        // Other launchers stay closed even with the permit.
        assertEquals(true, decide(input.copy(packageName = "com.google.android.tvlauncher")).closeAndShowHome)
    }

    @Test
    fun lock_screens_turn_phones_upright_and_leave_tablets_alone() {
        val upright = net.opcontrol.parental.service.UprightOverlay
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, upright.orientationFor(393))
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, upright.orientationFor(800))
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, upright.orientationFor(0))
    }

    @Test
    fun the_remote_moves_through_every_parent_choice() {
        val router = net.opcontrol.parental.core.TvLockKeyRouter
        val down = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        var index = 0
        val seen = mutableListOf(index)
        repeat(6) { index = router.menuStep(down, index, 5)!!; seen.add(index) }
        assertEquals(listOf(0, 1, 2, 3, 4, 4, 4), seen)
        assertEquals(0, router.menuStep(android.view.KeyEvent.KEYCODE_DPAD_UP, 0, 5))
        assertEquals(null, router.menuStep(android.view.KeyEvent.KEYCODE_DPAD_CENTER, 0, 5))
    }

    @Test
    fun app_time_opens_the_app_until_its_own_block_ends() {
        val now = java.time.Instant.parse("2026-12-30T03:35:00Z")
        val zone = java.time.ZoneId.of("America/Hermosillo")
        val unlock = net.opcontrol.parental.core.TvAppUnlock
        val wakes = java.time.Instant.parse("2026-12-30T14:00:00Z")
        val scheduled = net.opcontrol.parental.core.TvTileInfo(net.opcontrol.parental.core.TvTileState.SCHEDULED, opensAtUtc = wakes)
        assertEquals(wakes, unlock.endsUtc(scheduled, now, zone))
        assertEquals(625, unlock.minutesUntil(wakes, now))
        val usedUp = net.opcontrol.parental.core.TvTileInfo(net.opcontrol.parental.core.TvTileState.USED_UP)
        assertEquals(java.time.Instant.parse("2026-12-30T07:00:00Z"), unlock.endsUtc(usedUp, now, zone))
    }

    @Test
    fun app_time_opens_a_blocked_app_at_once_and_keeps_a_longer_time() {
        val now = java.time.Instant.parse("2026-12-30T03:35:00Z")
        val zone = java.time.ZoneId.of("America/Hermosillo")
        val identity = "android:org.smarttube.stable"
        val runtime = net.opcontrol.parental.core.LockRuntime()
        runtime.applyServerState(com.google.gson.Gson().fromJson(
            """{"appRules":[{"appIdentity":"$identity","isBlocked":true,"mode":0}]}""",
            net.opcontrol.parental.storage.DeviceStateDto::class.java
        ))
        fun blocked(at: java.time.Instant) =
            net.opcontrol.parental.core.AppBlockRules.evaluate(runtime.deviceState(), "org.smarttube.stable", at, zone).blocked
        assertEquals(true, blocked(now))
        runtime.applyLocalAppBonus(identity, now.plusSeconds(3600), 60)
        assertEquals(false, blocked(now))
        runtime.applyLocalAppBonus(identity, now.plusSeconds(900), 15)
        assertEquals(false, blocked(now.plusSeconds(3000)))
        assertEquals(true, blocked(now.plusSeconds(3700)))
    }

    @Test
    fun the_highlight_is_as_round_as_the_button() {
        val focus = net.opcontrol.parental.tv.TvFocus
        assertEquals(42, focus.softRadius(42f, 840f, 84f))
        assertEquals(40, focus.softRadius(999f, 80f, 80f))
        assertEquals(16, focus.softRadius(16f, 300f, 200f))
        for (file in listOf("tv/TvLockScreenView.kt", "tv/TvHomeWidgets.kt", "tv/TvLookActivity.kt"))
            assertFalse(file, source(file).contains("TvFocus.glowBitmap"))
    }

    @Test
    fun a_closed_connection_service_is_started_again_and_the_state_is_fetched_meanwhile() {
        val rules = net.opcontrol.parental.core.ConnectionGuardRules
        assertTrue(rules.shouldStart(enrolled = true, running = false, sinceLastStartMs = 30_000L))
        assertFalse(rules.shouldStart(enrolled = true, running = true, sinceLastStartMs = 999_999L))
        assertFalse(rules.shouldStart(enrolled = false, running = false, sinceLastStartMs = 999_999L))
        assertFalse(rules.shouldStart(enrolled = true, running = false, sinceLastStartMs = 5_000L))
        assertTrue(rules.shouldFetch(enrolled = true, sinceHeartbeatMs = null, sinceLastFetchMs = 30_000L))
        assertTrue(rules.shouldFetch(enrolled = true, sinceHeartbeatMs = 90_000L, sinceLastFetchMs = 30_000L))
        assertFalse(rules.shouldFetch(enrolled = true, sinceHeartbeatMs = 31_000L, sinceLastFetchMs = 999_999L))
        for (file in listOf("service/LockAccessibilityService.kt", "service/DnsVpnService.kt"))
            assertTrue(file, source(file).contains("ConnectionGuard.tick(applicationContext)"))
    }
}
