// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppBlockRules
import net.opcontrol.parental.core.LockRuntime
import net.opcontrol.parental.core.LockRules
import net.opcontrol.parental.core.MetricsPolicy
import net.opcontrol.parental.core.PinHasher
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvCrashGuard
import net.opcontrol.parental.core.TvCrashGuardState
import net.opcontrol.parental.core.TvGuardInput
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.core.TvHomeConfigCodec
import net.opcontrol.parental.core.TvLockKeyAction
import net.opcontrol.parental.core.TvLockKeyRouter
import net.opcontrol.parental.core.TvLockMode
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TvParentSession
import net.opcontrol.parental.core.TvPinPolicy
import net.opcontrol.parental.core.TvPinWheel
import net.opcontrol.parental.core.TvSettingsGuard
import net.opcontrol.parental.core.TvTileRules
import net.opcontrol.parental.core.TvTileState
import net.opcontrol.parental.core.TvTileTextKind
import net.opcontrol.parental.core.TvWheelSide
import net.opcontrol.parental.storage.AppDailyUsageDto
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.PinLockoutRules
import net.opcontrol.parental.storage.PinLockoutState
import net.opcontrol.parental.storage.ScheduleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

class Job51TvTest {
    private val now = Instant.parse("2026-12-27T20:00:00Z")
    private val utc = ZoneOffset.UTC

    private fun mainRoot(): File = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
    private fun source(relative: String): String = File(mainRoot(), "java/net/opcontrol/parental/$relative").readText()
    private fun manifest(): String = File(mainRoot(), "AndroidManifest.xml").readText()
    private fun strings(name: String): String = File(mainRoot(), "res/values$name/strings.xml").let {
        if (it.exists()) it.readText() else ""
    }
    private fun tvStrings(name: String): String = File(mainRoot(), "res/values$name/tv_strings.xml").readText()

    private fun schedule(
        id: String = "s1",
        name: String = "Bedtime",
        start: Int = 19 * 60,
        end: Int = 22 * 60,
        mask: Int = 0x7F,
        enabled: Boolean = true
    ) = ScheduleDto(id, name, mask, start, end, enabled)

    private fun state(
        rules: List<AppRuleDto> = emptyList(),
        usage: List<AppDailyUsageDto> = emptyList(),
        schedules: List<ScheduleDto> = emptyList()
    ) = DeviceStateDto(
        childId = "child-1",
        childName = "Sam",
        parentDisplayName = "Dad",
        manualLock = false,
        schedules = schedules,
        appRules = rules,
        appUsage = usage,
        serverUtc = now.toString()
    )

    // A. TV mode
    @Test
    fun tv_mode_is_true_for_television_ui_or_leanback_feature() {
        assertTrue(TvMode.isTv(TvMode.UI_MODE_TYPE_TELEVISION, false))
        assertTrue(TvMode.isTv(0, true))
        assertTrue(TvMode.isTv(TvMode.UI_MODE_TYPE_TELEVISION, true))
        assertFalse(TvMode.isTv(0, false))
        assertFalse(TvMode.isTv(1, false))
        assertEquals(4, TvMode.UI_MODE_TYPE_TELEVISION)
    }

    @Test
    fun manifest_declares_tv_support_and_disabled_home_alias() {
        val manifest = manifest()
        for (feature in listOf(
            "android.hardware.touchscreen",
            "android.hardware.telephony",
            "android.hardware.camera",
            "android.hardware.location",
            "android.hardware.microphone",
            "android.software.leanback"
        )) {
            val regex = Regex("""<uses-feature\s+android:name="$feature"\s+android:required="false"\s*/>""")
            assertTrue("missing optional feature $feature", regex.containsMatchIn(manifest))
        }
        assertTrue(manifest.contains("android:banner=\"@drawable/tv_banner\""))
        assertTrue(manifest.contains("android.intent.category.LEANBACK_LAUNCHER"))
        assertTrue(manifest.contains("android:name=\".tv.TvHomeAlias\""))
        val aliasBlock = manifest.substringAfter("android:name=\".tv.TvHomeAlias\"").substringBefore("</activity-alias>")
        assertTrue(aliasBlock.contains("android:enabled=\"false\""))
        assertTrue(aliasBlock.contains("android.intent.category.HOME"))
        assertFalse(manifest.contains("LOCKED_BOOT_COMPLETED"))
        assertFalse(manifest.contains("directBootAware"))
        assertTrue(File(mainRoot(), "res/drawable/tv_banner.xml").exists())
    }

    @Test
    fun metrics_report_tv_form_factor_without_changing_phone_or_tablet() {
        assertEquals("tv", MetricsPolicy.formFactor(320, true))
        assertEquals("phone", MetricsPolicy.formFactor(320, false))
        assertEquals("tablet", MetricsPolicy.formFactor(720, false))
        assertTrue(source("sync/MetricsReporter.kt").contains("TvMode.isTv(app)"))
    }

    // C. Parent PIN wheel, note 2 rules
    @Test
    fun wheel_maps_three_rows_and_enters_zero_on_third_row_down() {
        val wheel = TvPinWheel()
        assertEquals(0, wheel.row)
        assertEquals("1", wheel.digitFor(TvWheelSide.LEFT))
        assertEquals("2", wheel.digitFor(TvWheelSide.MIDDLE))
        assertEquals("3", wheel.digitFor(TvWheelSide.RIGHT))
        assertTrue(wheel.upDimmed)
        assertFalse(wheel.downIsZero)
        wheel.up()
        assertEquals(0, wheel.row)

        assertNull(wheel.down())
        assertEquals(1, wheel.row)
        assertEquals("4", wheel.digitFor(TvWheelSide.LEFT))
        assertEquals("5", wheel.digitFor(TvWheelSide.MIDDLE))
        assertEquals("6", wheel.digitFor(TvWheelSide.RIGHT))
        assertNull(wheel.down())
        assertEquals(2, wheel.row)
        assertTrue(wheel.downIsZero)
        assertFalse(wheel.upDimmed)
        assertEquals("7", wheel.digitFor(TvWheelSide.LEFT))
        assertEquals("8", wheel.digitFor(TvWheelSide.MIDDLE))
        assertEquals("9", wheel.digitFor(TvWheelSide.RIGHT))

        assertEquals("0", wheel.down())
        assertEquals(2, wheel.row)
        assertEquals("0", wheel.down())
        assertEquals(2, wheel.row)

        wheel.up()
        assertEquals(1, wheel.row)
        assertEquals("4", wheel.digitFor(TvWheelSide.LEFT))
        wheel.up()
        assertEquals(0, wheel.row)
        wheel.up()
        assertEquals(0, wheel.row)
    }

    @Test
    fun digit_keys_cover_zero_to_nine_and_repeats_are_ignored() {
        val wheel = TvPinWheel()
        for (digit in 0..9) assertEquals(digit.toString(), wheel.digitForNumber(digit))
        assertNull(wheel.digitForNumber(10))
        assertNull(wheel.digitForNumber(-1))
        assertTrue(TvPinPolicy.acceptsKeyRepeat(0))
        assertFalse(TvPinPolicy.acceptsKeyRepeat(1))
        assertFalse(TvPinPolicy.acceptsKeyRepeat(5))
        val view = source("tv/TvPinView.kt")
        assertTrue(Regex("""drawText\("#"""").findAll(view).count() >= 3)
        assertTrue(view.contains("TvPinPolicy.acceptsKeyRepeat(repeatCount)"))
        assertTrue(view.contains("KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> pressNumber(0)"))
        assertTrue(view.contains("KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> pressNumber(9)"))
        // Row moves do not blink; entered digits (including zero) do.
        val upBlock = view.substringAfter("KeyEvent.KEYCODE_DPAD_UP ->").substringBefore("KeyEvent.KEYCODE_DPAD_DOWN ->")
        assertFalse(upBlock.contains("blink()"))
        val downBlock = view.substringAfter("KeyEvent.KEYCODE_DPAD_DOWN ->").substringBefore("KeyEvent.KEYCODE_DPAD_LEFT ->")
        assertTrue(downBlock.contains("addDigit(zero)"))
    }

    @Test
    fun pin_accepts_any_hash_length_and_uses_existing_pin_hasher() {
        val pin = "246810"
        val salt = ByteArray(16) { it.toByte() }
        val stored = "pbkdf2-sha256$1000$" + Base64.getEncoder().encodeToString(salt) + "$" +
            Base64.getEncoder().encodeToString(pinHash(pin, salt))
        assertTrue(PinHasher.verify(stored, pin))
        assertFalse(PinHasher.verify(stored, "2468"))
        val view = source("tv/TvPinView.kt")
        assertTrue(view.contains("PinHasher.verify(hash, request.input)"))
        assertTrue(view.contains("TvPinSession"))
        assertTrue(view.contains("PinLockoutStore(context)"))
        assertTrue(view.contains("R.string.tv_pin_no_pin"))
        assertTrue(view.contains("tv_pin_no_pin"))
        val pinStrings = tvStrings("")
        assertTrue(pinStrings.contains("Set a PIN in the dashboard first"))
        val activity = source("tv/TvPinActivity.kt")
        assertTrue(activity.contains("FLAG_SECURE"))
    }

    private fun pinHash(pin: String, salt: ByteArray): ByteArray {
        val hmac = javax.crypto.Mac.getInstance("HmacSHA256")
        hmac.init(javax.crypto.spec.SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val block = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, block, 0, salt.size)
        block[salt.size + 3] = 1
        var u = hmac.doFinal(block)
        val t = u.copyOf()
        for (round in 2..1000) {
            u = hmac.doFinal(u)
            for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        return t
    }

    @Test
    fun lockout_allows_five_failures_then_locks_for_sixty_seconds() {
        var state = PinLockoutState()
        val check = PinLockoutRules.check(state, now)
        assertFalse(check.lockedOut)
        assertEquals(5, check.attemptsRemaining)
        for (i in 1..4) {
            state = PinLockoutRules.registerFailure(state, now)
            assertFalse(PinLockoutRules.check(state, now).lockedOut)
            assertEquals(5 - i, PinLockoutRules.check(state, now).attemptsRemaining)
        }
        state = PinLockoutRules.registerFailure(state, now)
        val locked = PinLockoutRules.check(state, now)
        assertTrue(locked.lockedOut)
        assertEquals(60, locked.remainingSeconds)
        assertTrue(PinLockoutRules.check(state, now.plusSeconds(30)).lockedOut)
        assertFalse(PinLockoutRules.check(state, now.plusSeconds(60)).lockedOut)
        assertEquals(5, PinLockoutRules.check(state, now.plusSeconds(60)).attemptsRemaining)
        assertEquals(0, PinLockoutRules.reset().failedAttempts)
    }

    // B. Config
    @Test
    fun config_round_trip_unknown_fields_and_damaged_file() {
        val defaults = TvHomeConfigCodec.parse(null)
        assertEquals(TvHomeConfig.VERSION, defaults.version)
        assertEquals(TvHomeConfig.THEME_SPACE, defaults.theme)
        assertTrue(defaults.movingBackground)
        assertTrue(defaults.showClock)
        assertTrue(defaults.showTimeLeft)
        assertTrue(defaults.showAppNames)
        assertTrue(defaults.sounds)
        assertTrue(defaults.apps.isEmpty())

        val config = TvHomeConfig(
            initialized = true,
            apps = listOf(
                TvAppConfig("com.example.one", "One", "Uno", TvAppConfig.PICTURE_COLOR, "#3ddc97", null),
                TvAppConfig("com.example.two", "Two", "", TvAppConfig.PICTURE_CUSTOM, "#ff8fb1", "content://pictures/two")
            ),
            theme = TvHomeConfig.THEME_TREEHOUSE,
            customWallpaperUri = "content://pictures/wall",
            movingBackground = false,
            showClock = false,
            showTimeLeft = false,
            showAppNames = true,
            mainScreenChosen = true
        )
        val json = TvHomeConfigCodec.toJson(config)
        val loaded = TvHomeConfigCodec.parse(json)
        assertEquals(config, loaded)

        val unknown = json.substring(0, json.lastIndexOf('}')) + ",\"futureField\":{\"a\":[1,2,3]},\"extra\":true}"
        val withUnknown = TvHomeConfigCodec.parse(unknown)
        assertEquals(config, withUnknown)

        assertEquals(defaults, TvHomeConfigCodec.parse("{damaged json"))
        assertEquals(defaults, TvHomeConfigCodec.parse("[1,2,3]"))
        assertEquals(defaults, TvHomeConfigCodec.parse("{\"version\":99,\"theme\":\"space\"}"))
        assertEquals(defaults, TvHomeConfigCodec.parse("{}"))

        val dirty = """
            {"version":1,"initialized":true,"theme":"moon","movingBackground":"yes",
             "apps":[
               {"packageName":"com.example.one","name":"  A  ","pictureMode":"weird","color":"#zzzzzz"},
               {"packageName":"com.example.one","name":"dup"},
               {"packageName":"","name":"empty"},
               null,
               123
             ]}
        """.trimIndent()
        val sanitized = TvHomeConfigCodec.parse(dirty)
        assertEquals(TvHomeConfig.THEME_SPACE, sanitized.theme)
        assertTrue(sanitized.movingBackground)
        assertEquals(1, sanitized.apps.size)
        assertEquals("A", sanitized.apps[0].name)
        assertEquals(TvAppConfig.PICTURE_APP, sanitized.apps[0].pictureMode)
        assertEquals(TvAppConfig.DEFAULT_COLOR, sanitized.apps[0].color)
        assertTrue(TvHomeConfigCodec.parse("{\"version\":1,\"apps\":[{\"packageName\":\"com.x\"}], \"unknown\":[1]}")
            .apps.single().packageName == "com.x")
    }

    @Test
    fun config_store_and_picture_source_are_wired() {
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("TvConfigStore(applicationContext).load()"))
        assertTrue(home.contains("TvInstalledApps.firstRunApps(applicationContext)"))
        assertTrue(home.contains("store.update"))
        val store = source("tv/TvStore.kt")
        assertTrue(store.contains("interface TvPictureSource"))
        assertTrue(store.contains("object TvLocalPictures : TvPictureSource"))
        val edit = source("tv/TvEditActivity.kt")
        assertTrue(edit.contains("TvLocalPictures") || edit.contains("TvTilePreviewView"))
        assertTrue(edit.contains("TvPicturePickerActivity"))
    }

    // Crash guard
    @Test
    fun crash_guard_disables_home_after_three_crashes_in_two_minutes() {
        val start = 1_000_000L
        var state = TvCrashGuardState()
        state = TvCrashGuard.record(state, start)
        assertFalse(state.tripped)
        state = TvCrashGuard.record(state, start + 30_000L)
        assertFalse(state.tripped)
        state = TvCrashGuard.record(state, start + 60_000L)
        assertTrue(state.tripped)
        assertTrue(state.crashesMs.isEmpty())
        val still = TvCrashGuard.record(state, start + 120_000L)
        assertTrue(still.tripped)

        var spread = TvCrashGuardState()
        spread = TvCrashGuard.record(spread, start)
        spread = TvCrashGuard.record(spread, start + 100_000L)
        spread = TvCrashGuard.record(spread, start + 220_000L)
        assertFalse(spread.tripped)
        assertEquals(2, spread.crashesMs.size)
        assertFalse(TvCrashGuard.reset().tripped)
    }

    @Test
    fun crash_guard_wiring_disables_alias_alerts_parents_and_home_checks_trip() {
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("Thread.setDefaultUncaughtExceptionHandler"))
        assertTrue(home.contains("store.recordCrash()"))
        assertTrue(home.contains("TvMainScreen.setEnabled(applicationContext, false)"))
        assertTrue(source("tv/TvStore.kt").contains("tv-home-crash-guard"))
        assertTrue(home.contains("leaveToOriginalLauncher()"))
        assertTrue(home.contains("leaveToOriginalLauncher"))
        val mainScreen = source("tv/TvStore.kt")
        assertTrue(mainScreen.contains("TvCrashGuardStore(context).load().tripped"))
        assertTrue(mainScreen.contains("ALIAS_CLASS = \"net.opcontrol.parental.tv.TvHomeAlias\""))
        assertFalse(mainScreen.contains("com.google.android.tvlauncher\")"))
    }

    // D. Settings guard packages
    @Test
    fun settings_guard_closes_settings_installers_store_and_foreign_launchers() {
        val base = TvGuardInput(
            packageName = "com.android.tv.settings",
            ourPackage = "net.opcontrol.parental",
            tvMode = true,
            enrolled = true,
            crashGuardActive = false,
            mainScreenActive = true,
            settingsPermitUntilMs = 0L,
            nowMs = now.toEpochMilli(),
            homeApps = setOf("com.example.allowed", "com.example.home.launcher"),
            imePackages = setOf("com.example.ime"),
            homeLauncherPackages = setOf("com.google.android.tvlauncher", "com.example.home.launcher", "com.other.launcher")
        )
        fun decide(pkg: String, input: TvGuardInput = base) = TvSettingsGuard.decide(input.copy(packageName = pkg))
        assertTrue(decide("com.android.tv.settings").closeAndShowHome)
        assertTrue(decide("com.android.settings").closeAndShowHome)
        assertTrue(decide("com.android.packageinstaller").closeAndShowHome)
        assertTrue(decide("com.google.android.packageinstaller").closeAndShowHome)
        assertTrue(decide("com.android.vending").closeAndShowHome)
        assertTrue(decide("com.google.android.tvlauncher").closeAndShowHome)
        assertTrue(decide("com.other.launcher").closeAndShowHome)
        assertEquals("other-launcher", decide("com.google.android.tvlauncher").reason)

        // Keeps working: own package, system UI, keyboard, permission dialogs, Google sign-in and Cast.
        for (allowed in listOf(
            "net.opcontrol.parental",
            "com.android.systemui",
            "com.example.ime",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.gms.auth",
            "com.google.android.apps.mediashell",
            "com.google.android.apps.cast",
            "com.google.android.backdrop"
        )) {
            assertFalse("$allowed should stay allowed", decide(allowed).closeAndShowHome)
        }
        // Apps on Home are allowed, and a launcher deliberately on Home stays usable.
        assertFalse(decide("com.example.allowed").closeAndShowHome)
        assertFalse(decide("com.example.home.launcher").closeAndShowHome)
        assertFalse(decide("com.google.android.tvlauncher", base.copy(homeApps = setOf("com.google.android.tvlauncher"))).closeAndShowHome)
        // Ordinary apps are not the settings guard's business.
        assertFalse(decide("com.example.other").closeAndShowHome)
    }

    @Test
    fun settings_guard_never_runs_on_phone_unconnected_or_during_crash_guard_and_honors_permit() {
        val base = TvGuardInput(
            packageName = "com.android.tv.settings",
            ourPackage = "net.opcontrol.parental",
            tvMode = true,
            enrolled = true,
            crashGuardActive = false,
            mainScreenActive = true,
            settingsPermitUntilMs = 0L,
            nowMs = now.toEpochMilli()
        )
        assertFalse(TvSettingsGuard.decide(base.copy(tvMode = false)).closeAndShowHome)
        assertFalse(TvSettingsGuard.decide(base.copy(enrolled = false)).closeAndShowHome)
        assertFalse(TvSettingsGuard.decide(base.copy(crashGuardActive = true)).closeAndShowHome)
        assertFalse(TvSettingsGuard.decide(base.copy(settingsPermitUntilMs = now.toEpochMilli() + 60_000L)).closeAndShowHome)
        assertTrue(TvSettingsGuard.decide(base.copy(settingsPermitUntilMs = now.toEpochMilli() - 1L)).closeAndShowHome)
        assertFalse(
            TvSettingsGuard.decide(
                base.copy(packageName = "com.android.packageinstaller", settingsPermitUntilMs = now.toEpochMilli() + 60_000L)
            ).closeAndShowHome
        )
        assertTrue(TvSettingsGuard.decide(base.copy(packageName = "com.android.packageinstaller")).closeAndShowHome)
        assertEquals(TvSettingsGuard.SETTINGS_PERMIT_MS, 10 * 60 * 1000L)
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("TvSettingsAllowance.permit(applicationContext)"))
        assertTrue(settings.contains("com.android.tv.settings"))
        val service = source("service/LockAccessibilityService.kt")
        assertTrue(service.contains("TvSettingsGuard.decide(tvGuardInput(pkg))"))
        assertTrue(service.contains("TvHomeActivity::class.java"))
    }

    // B/E tile states and text kinds
    @Test
    fun tile_states_cover_free_limited_used_up_blocked_and_scheduled() {
        val pkg = "com.example.app"
        val identity = "android:$pkg"
        assertEquals(TvTileState.FREE, TvTileRules.evaluate(state(), pkg, now, utc).state)
        assertEquals(TvTileTextKind.EMPTY, TvTileRules.textKind(TvTileRules.evaluate(state(), pkg, now, utc)))

        val freeUnknown = TvTileRules.evaluate(null, pkg, now, utc)
        assertEquals(TvTileState.FREE, freeUnknown.state)

        val limited = TvTileRules.evaluate(
            state(usage = listOf(AppDailyUsageDto(identity, usedTodaySeconds = 1200, limitMinutes = 45))),
            pkg, now, utc
        )
        assertEquals(TvTileState.LIMITED, limited.state)
        assertEquals(25, limited.minutesLeft)
        assertEquals(TvTileTextKind.MINUTES_LEFT, TvTileRules.textKind(limited))
        assertFalse(limited.locked)

        val usedUp = TvTileRules.evaluate(
            state(usage = listOf(AppDailyUsageDto(identity, usedTodaySeconds = 1800, limitMinutes = 30))),
            pkg, now, utc
        )
        assertEquals(TvTileState.USED_UP, usedUp.state)
        assertEquals(0, usedUp.minutesLeft)
        assertTrue(usedUp.locked)
        assertEquals(TvTileTextKind.USED_UP, TvTileRules.textKind(usedUp))

        val blocked = TvTileRules.evaluate(
            state(rules = listOf(AppRuleDto("r1", identity, "App", null, isBlocked = true, mode = 0))),
            pkg, now, utc
        )
        assertEquals(TvTileState.BLOCKED, blocked.state)
        assertTrue(blocked.locked)
        assertEquals(TvTileTextKind.BLOCKED, TvTileRules.textKind(blocked))

        val scheduled = TvTileRules.evaluate(
            state(
                rules = listOf(AppRuleDto("r2", identity, "App", null, isBlocked = true, mode = 1, scheduleId = "s1")),
                schedules = listOf(schedule())
            ),
            pkg, now, utc
        )
        assertEquals(TvTileState.SCHEDULED, scheduled.state)
        assertNotNull(scheduled.opensAtUtc)
        assertEquals(Instant.parse("2026-12-27T22:00:00Z"), scheduled.opensAtUtc)
        assertEquals("Bedtime", scheduled.scheduleName)
        assertEquals(TvTileTextKind.OPENS_AT, TvTileRules.textKind(scheduled))

        val alwaysAllowed = TvTileRules.evaluate(
            state(
                rules = listOf(AppRuleDto("r3", identity, "App", null, isBlocked = true, alwaysAllowed = true)),
                usage = listOf(AppDailyUsageDto(identity, usedTodaySeconds = 9999, limitMinutes = 1))
            ),
            pkg, now, utc
        )
        assertEquals(TvTileState.FREE, alwaysAllowed.state)

        val scheduledButInactive = TvTileRules.evaluate(
            state(
                rules = listOf(AppRuleDto("r4", identity, "App", null, isBlocked = true, mode = 1, scheduleId = "s1")),
                schedules = listOf(schedule(start = 1, end = 2))
            ),
            pkg, now, utc
        )
        assertEquals(TvTileState.FREE, scheduledButInactive.state)

        // The Home activity maps the kinds to the drawing texts.
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("TvTileTextKind.MINUTES_LEFT"))
        assertTrue(home.contains("TvTileTextKind.USED_UP"))
        assertTrue(home.contains("TvTileTextKind.OPENS_AT"))
        assertTrue(home.contains("TvTileTextKind.BLOCKED"))
        val english = tvStrings("")
        assertTrue(english.contains("Time is used up"))
        assertTrue(english.contains("Opens at %1\$s"))
        assertTrue(english.contains("%1\$d min left"))
        val spanish = tvStrings("-es")
        assertTrue(spanish.contains("Ya se acabó el tiempo"))
        assertTrue(spanish.contains("Abre a las %1\$s"))
        assertTrue(spanish.contains("Quedan %1\$d min"))
    }

    // E. Lock overlay key routing, text and performance
    @Test
    fun lock_key_router_keeps_every_key_inside_the_overlay() {
        for (mode in TvLockMode.values()) {
            assertTrue(TvLockKeyRouter.consumeUnhandled(mode, android.view.KeyEvent.KEYCODE_A))
            assertTrue(TvLockKeyRouter.consumeUnhandled(mode, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        }
        assertEquals(TvLockKeyAction.OPEN_PIN, TvLockKeyRouter.action(TvLockMode.LOCKED, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(TvLockKeyAction.OPEN_PIN, TvLockKeyRouter.action(TvLockMode.LOCKED, android.view.KeyEvent.KEYCODE_ENTER))
        assertEquals(TvLockKeyAction.CONSUME, TvLockKeyRouter.action(TvLockMode.LOCKED, android.view.KeyEvent.KEYCODE_BACK))
        assertEquals(TvLockKeyAction.BACK_TO_LOCKED, TvLockKeyRouter.action(TvLockMode.PIN, android.view.KeyEvent.KEYCODE_BACK))
        assertEquals(TvLockKeyAction.BACK_TO_LOCKED, TvLockKeyRouter.action(TvLockMode.MENU, android.view.KeyEvent.KEYCODE_BACK))
        assertEquals(TvLockKeyAction.PASS_TO_CHILD, TvLockKeyRouter.action(TvLockMode.PIN, android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(TvLockKeyAction.PASS_TO_CHILD, TvLockKeyRouter.action(TvLockMode.MENU, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        val service = source("service/LockAccessibilityService.kt")
        assertTrue(service.contains("WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY"))
        assertTrue(service.contains("FLAG_SECURE"))
        assertTrue(service.contains("tvLockView?.updateContent(content)"))
        val paramsBlock = service.substringAfter("WindowManager.LayoutParams(").substringBefore("PixelFormat.TRANSLUCENT")
        assertFalse(paramsBlock.contains("FLAG_NOT_FOCUSABLE"))
        assertFalse(paramsBlock.contains("FLAG_NOT_TOUCHABLE"))
        val view = source("tv/TvLockScreenView.kt")
        assertTrue(view.contains("parentsButton.requestFocus()"))
        assertTrue(view.contains("TvLockKeyRouter.action(mode, event.keyCode)"))
        assertTrue(view.contains("TvLockKeyRouter.consumeUnhandled(mode, event.keyCode)"))
        assertTrue(view.contains("TvPinView"))
        assertTrue(view.contains("tv_override_unlock"))
        assertTrue(view.contains("applyOverride(\"bonus\", 15)"))
        assertTrue(view.contains("applyOverride(\"bonus\", 30)"))
        assertTrue(view.contains("applyOverride(\"bonus\", 60)"))
    }

    @Test
    fun lock_texts_follow_note1_rules_and_schedule_rule() {
        val factory = source("tv/TvLockScreenView.kt")
        assertTrue(factory.contains("LockEngineReason.SCHEDULE ->"))
        assertTrue(factory.contains("TvLockKind.BREAK"))
        assertTrue(factory.contains("startsBeforeEvening"))
        assertTrue(factory.contains("tv_back_at"))
        assertTrue(factory.contains("tv_bedtime_wakes_line"))
        assertTrue(factory.contains("tv_good_night"))
        assertTrue(factory.contains("tv_locked_by"))
        assertTrue(factory.contains("tv_ask_parent_unlock"))
        val english = tvStrings("")
        assertTrue(english.contains("The TV is on a break"))
        assertTrue(english.contains("Locked by %1\$s."))
        assertTrue(english.contains("Ask a parent to unlock it."))
        assertTrue(english.contains("Shhh, the TV is asleep"))
        assertTrue(english.contains("It wakes up at %1\$s."))
        assertTrue(english.contains("Good night, %1\$s!"))
        assertTrue(english.contains("back at %1\$s."))
        assertTrue(english.contains("all for today"))
        assertTrue(english.contains("The TV is on a break"))
        val spanish = tvStrings("-es")
        assertTrue(spanish.contains("La TV está en descanso"))
        assertTrue(spanish.contains("Bloqueada por %1\$s."))
        assertTrue(spanish.contains("Shhh, la TV está dormida"))
        assertTrue(spanish.contains("¡Buenas noches, %1\$s!"))
        assertTrue(spanish.contains("Regresa a las %1\$s."))
        assertTrue(spanish.contains("Es todo por hoy"))
        val scenes = source("tv/TvLockScenes.kt")
        assertTrue(scenes.contains("object TvCharacterPainter"))
        assertTrue(scenes.contains("TvCharacterState.AWAKE"))
        assertTrue(scenes.contains("TvCharacterState.ASLEEP"))
        assertTrue(scenes.contains("Bitmap.Config.RGB_565"))
        assertTrue(scenes.contains("releaseBitmaps()"))
        assertTrue(scenes.contains("ANIMATOR_DURATION_SCALE"))
        assertTrue(scenes.contains("FRAME_MS = 50L"))
        assertTrue(scenes.contains("LocalTime.now()"))
    }

    @Test
    fun tv_home_performance_and_remote_rules_are_in_place() {
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("class TvHomeActivity : Activity()"))
        assertFalse(home.contains("ComponentActivity"))
        assertFalse(home.contains("setContent {"))
        assertFalse(home.contains("androidx.compose"))
        assertTrue(home.contains("if (!TvMode.isTv(applicationContext))"))
        assertTrue(home.contains("handler.removeCallbacks(ticker)"))
        assertTrue(home.contains("homeView?.stop()"))
        val view = source("tv/TvHomeView.kt")
        assertTrue(view.contains("private const val FRAME_MS = 33L"))
        assertTrue(view.contains("config.movingBackground"))
        assertTrue(view.contains("ANIMATOR_DURATION_SCALE"))
        assertTrue(view.contains("ValueAnimator.areAnimatorsEnabled()"))
        assertTrue(view.contains("onPause") || view.contains("onDetachedFromWindow"))
        assertTrue(view.contains("KeyEvent.KEYCODE_BACK -> true"))
        assertTrue(view.contains("onKeyLongPress"))
        assertTrue(view.contains("264f"))
        assertTrue(view.contains("150f"))
        assertTrue(view.contains("26f"))
        assertTrue(view.contains("1.05f"))
        val art = source("tv/TvArt.kt")
        assertTrue(art.contains("class TvBackgroundRenderer"))
        assertTrue(art.contains("enum class TvLockKind") || art.contains("drawSpaceBase"))
        assertTrue(art.contains("bitmap") || art.contains("Bitmap.createBitmap"))
        val homeStrings = tvStrings("")
        assertTrue(homeStrings.contains("Hi, %1\$s!"))
        assertEquals(true, tvStrings("-es").contains("¡Hola, %1\$s!"))
    }

    @Test
    fun lock_now_override_uses_the_existing_local_override_code() {
        val runtime = LockRuntime(nowProvider = { now }, zoneProvider = { utc })
        runtime.initialize(state())
        assertFalse(runtime.compute(now)?.isLocked == true)
        val updated = runtime.applyLocalOverride("lock-now", null, now)
        assertNotNull(updated)
        assertTrue(updated?.deviceLockActive == true)
        assertTrue(runtime.compute(now)?.isLocked == true)
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("AppRepository.applyLockOverride(\"lock-now\", null)"))
        assertTrue(source("storage/AppRepository.kt").contains("fun applyLocalLockNow"))
        assertTrue(source("core/LockRuntime.kt").contains("\"lock-now\" ->"))
    }

    @Test
    fun experimental_labels_are_only_in_parent_or_setup_places() {
        val tvStrings = tvStrings("")
        val tvEs = tvStrings("-es")
        val phoneStrings = strings("")
        val phoneEs = strings("-es")
        assertTrue(tvStrings.contains("Experimental beta, for experts"))
        assertTrue(tvEs.contains("Beta experimental, para expertos"))
        assertTrue(tvStrings.contains("This TV version is experimental. It is for expert users and needs a computer to set up."))
        assertTrue(tvEs.contains("Esta versión para TV es experimental. Es para usuarios expertos y necesita una computadora para configurarla."))
        assertTrue(phoneStrings.contains("Experimental beta"))
        assertTrue(phoneEs.contains("Beta experimental"))
        assertTrue(source("tv/TvSettingsActivity.kt").contains("R.string.tv_experimental_label"))
        assertTrue(source("tv/TvConnectActivity.kt").contains("R.string.tv_connect_experimental"))
        assertTrue(source("ui/ParentalApp.kt").contains("R.string.experimental_beta"))
        // Never on the child's Home or lock screens.
        assertFalse(source("tv/TvHomeActivity.kt").contains("experimental"))
        assertFalse(source("tv/TvHomeView.kt").contains("experimental"))
        assertFalse(source("tv/TvLockScenes.kt").contains("experimental"))
        assertFalse(source("tv/TvLockScreenView.kt").contains("experimental"))
        assertFalse(source("tv/TvPinView.kt").contains("experimental"))
        // Fast repeated keys change focus synchronously, never through a queued state.
        val home = source("tv/TvHomeView.kt")
        assertTrue(home.contains("private fun setFocus(newIndex: Int)"))
        assertTrue(home.contains("moveFocus(direction: Int)"))
        assertTrue(home.contains("restoreFocus()"))
    }

    @Test
    fun parent_session_locks_on_leaving_timeout_and_screen_off() {
        var nowMs = 1_000L
        val session = TvParentSession(nowProvider = { nowMs })
        assertFalse(session.unlocked)
        session.unlock()
        assertTrue(session.unlocked)
        nowMs += 119_999L
        assertTrue(session.check())
        session.onKey()
        nowMs += 60_000L
        assertTrue(session.check())
        nowMs += 60_000L
        assertFalse(session.check())
        assertFalse(session.unlocked)
        session.unlock()
        session.onScreenOff()
        assertFalse(session.unlocked)
        session.unlock()
        session.lock()
        assertFalse(session.unlocked)
        val base = source("tv/TvParentActivity.kt")
        assertTrue(base.contains("ACTION_SCREEN_OFF"))
        assertTrue(base.contains("parentSession.check()"))
        assertTrue(base.contains("parentSession.onKey()"))
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("getString(R.string.tv_settings_done)"))
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.contains("startActivityForResult(Intent(this, TvPinActivity::class.java)"))
    }

    // Phone behavior unchanged
    @Test
    fun phone_flows_never_start_tv_classes_or_enable_the_alias() {
        val main = source("MainActivity.kt")
        val guardIndex = main.indexOf("TvMode.isTv(applicationContext)")
        val composeIndex = main.indexOf("setContent {")
        assertTrue(guardIndex >= 0 && composeIndex > guardIndex)
        val guardBlock = main.substring(guardIndex, composeIndex)
        assertTrue(guardBlock.contains("finish()"))
        assertTrue(guardBlock.contains("return"))
        assertTrue(main.contains("TvConnectActivity::class.java"))
        assertTrue(main.contains("TvHomeActivity::class.java"))

        val boot = source("service/BootReceiver.kt")
        assertTrue(boot.contains("TvMainScreen.refreshForTv(app)"))
        assertFalse(boot.substringBefore("if (tv)").contains("TvHomeActivity"))

        val connection = source("service/ConnectionService.kt")
        assertTrue(connection.contains("if (!TvMode.isTv(applicationContext)) checkWarnings(result)"))
        assertTrue(connection.contains("if (tv) LunaAssistantComponentSync.applyDecision(applicationContext, false, false)"))
        assertTrue(connection.contains("if (!tv) speaker = MessageSpeaker(applicationContext)"))
        assertTrue(connection.contains("if (!tv) {\n            if (locationTracker == null)"))
        assertTrue(connection.contains("if (!tv) onIncomingParentMessage(message)"))
        assertTrue(connection.contains("if (!tvCamera) RemoteSessionManager.handleRequested"))
        assertTrue(connection.contains("if (TvMode.isTv(applicationContext)) {\n            reportLocationCommand(id, kind, \"failed\", \"not-available-on-tv\")"))

        val widget = source("widget/MyOpControlWidgetProvider.kt")
        assertTrue(widget.contains("if (TvMode.isTv(appContext)) return"))

        val tvStore = source("tv/TvStore.kt")
        assertTrue(tvStore.contains("fun setEnabled(context: Context, enabled: Boolean): Boolean {\n        if (!TvMode.isTv(context)) return false"))
        assertFalse(tvStore.contains("com.google.android.tvlauncher\"))\n"))

        // No em dashes in the TV strings.
        assertFalse(tvStrings("").contains("\u2014"))
        assertFalse(tvStrings("-es").contains("\u2014"))
    }

    @Test
    fun tv_connect_activity_accepts_the_enroll_link_and_prefills_the_server() {
        val connect = source("tv/TvConnectActivity.kt")
        assertTrue(connect.contains("DeepLinkParser.parse(intent?.dataString)"))
        assertTrue(connect.contains("AppRepository.handleDeepLink"))
        assertTrue(connect.contains("EXTRA_SERVER"))
        assertTrue(connect.contains("EXTRA_CODE"))
        assertTrue(connect.contains("AppRepository.enroll(server, code, deviceName)"))
        assertTrue(connect.contains("ConnectionService.start(applicationContext)"))
        assertTrue(connect.contains("if (!TvMode.isTv(applicationContext))"))
        val main = source("MainActivity.kt")
        assertTrue(main.contains("putExtra(TvConnectActivity.EXTRA_SERVER, link.serverUrl)"))
        assertTrue(main.contains("putExtra(TvConnectActivity.EXTRA_CODE, link.code)"))
    }
}
