// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.core.DisplayMetricsInfo
import net.opcontrol.parental.core.FullScreenDetector
import net.opcontrol.parental.core.FullScreenInput
import net.opcontrol.parental.core.SystemBarWindow
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockTimerChange
import net.opcontrol.parental.core.LockTimerChangeKind
import net.opcontrol.parental.core.LockTimerFormat
import net.opcontrol.parental.core.LockTimerPhase
import net.opcontrol.parental.core.LockTimerPolicy
import net.opcontrol.parental.core.LockTimerSettings
import net.opcontrol.parental.core.LockTimerSnapshot
import net.opcontrol.parental.core.LockTimerStatus
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.PillDisplay
import net.opcontrol.parental.core.PillDragBounds
import net.opcontrol.parental.core.PillMessage
import net.opcontrol.parental.core.PillMessageKind
import net.opcontrol.parental.core.PillPolicy
import net.opcontrol.parental.core.ScreenBounds
import net.opcontrol.parental.core.TimerPillPolicy
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class Job35TimerPillTest {
    private val now = Instant.parse("2026-12-22T18:00:00Z")

    // ---- Formatting parity with Windows Contract LockTimerFormat ----

    @Test
    fun formatting_matches_windows_days_hours_minutes_and_last_minute() {
        val days = LockTimerSettings.Default
        val daysSeconds = LockTimerSettings.Default.copy(showSeconds = true)
        val hours = LockTimerSettings.Default.copy(daysFormat = false)
        val hoursSeconds = LockTimerSettings.Default.copy(daysFormat = false, showSeconds = true)

        assertEquals("1d 8h 45m", LockTimerFormat.format(1L * 86400 + 8 * 3600 + 45 * 60 + 52, days, "en"))
        assertEquals("1 d 8 h 45 min", LockTimerFormat.format(1L * 86400 + 8 * 3600 + 45 * 60 + 52, days, "es-MX"))
        assertEquals("1d 8h 45m 52s", LockTimerFormat.format(1L * 86400 + 8 * 3600 + 45 * 60 + 52, daysSeconds, "en"))
        assertEquals("1 d 8 h 45 min 52 s", LockTimerFormat.format(1L * 86400 + 8 * 3600 + 45 * 60 + 52, daysSeconds, "es"))

        assertEquals("3h 21m", LockTimerFormat.format(3L * 3600 + 21 * 60 + 5, hours, "en"))
        assertEquals("3 h 21 min", LockTimerFormat.format(3L * 3600 + 21 * 60 + 5, hours, "es-MX"))
        assertEquals("3h 21m 05s", LockTimerFormat.format(3L * 3600 + 21 * 60 + 5, hoursSeconds, "en"))
        assertEquals("3 h 21 min 05 s", LockTimerFormat.format(3L * 3600 + 21 * 60 + 5, hoursSeconds, "es"))

        assertEquals("21m", LockTimerFormat.format(21L * 60 + 5, days, "en"))
        assertEquals("21 min", LockTimerFormat.format(21L * 60 + 5, days, "es"))
        assertEquals("21m 05s", LockTimerFormat.format(21L * 60 + 5, daysSeconds, "en"))
        assertEquals("21 min 05 s", LockTimerFormat.format(21L * 60 + 5, daysSeconds, "es"))

        assertEquals("0:42s", LockTimerFormat.format(42, days, "en"))
        assertEquals("0:42s", LockTimerFormat.format(42, days, "es"))
        assertEquals("0:00s", LockTimerFormat.format(0, days, "en"))
        assertEquals("0:00s", LockTimerFormat.format(-4, days, "en"))
        assertEquals("2h 14m", LockTimerFormat.format(2 * 3600 + 14 * 60 + 59, hours, "en"))
        assertEquals("2h 14m 59s", LockTimerFormat.format(2 * 3600 + 14 * 60 + 59, hoursSeconds, "en"))
    }

    @Test
    fun phases_follow_windows_thresholds() {
        assertEquals(LockTimerPhase.NORMAL, LockTimerFormat.phase(300))
        assertEquals(LockTimerPhase.WARN, LockTimerFormat.phase(299))
        assertEquals(LockTimerPhase.WARN, LockTimerFormat.phase(60))
        assertEquals(LockTimerPhase.LAST, LockTimerFormat.phase(59))
        assertTrue(LockTimerFormat.phase(30) == LockTimerPhase.LAST)
        assertTrue(LockTimerFormat.forcesSeconds(59))
        assertFalse(LockTimerFormat.forcesSeconds(60))
    }

    @Test
    fun normalization_and_theme_resolution_match_windows() {
        val invalid = LockTimerSettings(look = "purple", tuckAfterSeconds = 7).normalize()
        assertEquals(LockTimerSettings.MY_THEME, invalid.look)
        assertEquals(10, invalid.tuckAfterSeconds)
        assertEquals("gray", LockTimerSettings(look = "gray", tuckAfterSeconds = 30).normalize().look)
        assertEquals("night", LockTimerSettings(look = "night", tuckAfterSeconds = 5).normalize().look)

        assertEquals("gray", LockTimerSettings.Default.copy(look = "my").resolveTheme("gray"))
        assertEquals("night", LockTimerSettings.Default.copy(look = "my").resolveTheme("night"))
        assertEquals("night", LockTimerSettings.Default.copy(look = "night").resolveTheme("gray"))
        assertEquals("gray", LockTimerSettings.Default.copy(look = "gray").resolveTheme("night"))
        assertEquals("night", LockTimerSettings.Default.resolveTheme("night"))
        assertTrue(LunaThemes.from("gray").key == "gray")
        assertEquals(LunaThemes.Gray.success, LunaThemes.Gray.success)
        assertEquals(TimerPillPolicy.ON, TimerPillPolicy.parse(null))
        assertEquals(TimerPillPolicy.OFF, TimerPillPolicy.parse("off"))
        assertEquals(TimerPillPolicy.HOME_ONLY, TimerPillPolicy.parse("home"))
        assertEquals(TimerPillPolicy.HOME_ONLY, TimerPillPolicy.parse("home-only"))
    }

    @Test
    fun lock_timer_status_detects_unlock_bonus_lock_change_and_no_lock() {
        val locked = LockTimerSnapshot(isLocked = true)
        val unlocked = LockTimerSnapshot(
            activeOverride = LockOverrideKind.UNLOCK,
            activeOverrideEndUtc = now.plusSeconds(4 * 3600),
            timeUntilLockSeconds = 4 * 3600
        )
        val change = LockTimerStatus.detect(locked, unlocked, now)
        assertEquals(LockTimerChangeKind.UNLOCKED, change.kind)
        assertEquals(now.plusSeconds(4 * 3600), change.atUtc)

        val beforeBonus = LockTimerSnapshot(
            timeUntilLockSeconds = 3600,
            nextLockAtUtc = now.plusSeconds(3600)
        )
        val afterBonus = beforeBonus.copy(
            activeOverride = LockOverrideKind.BONUS,
            activeOverrideEndUtc = now.plusSeconds(30 * 60),
            bonusMinutes = 30,
            timeUntilLockSeconds = 30 * 60,
            nextLockAtUtc = now.plusSeconds(30 * 60)
        )
        val bonus = LockTimerStatus.detect(beforeBonus, afterBonus, now)
        assertEquals(LockTimerChangeKind.BONUS_ADDED, bonus.kind)
        assertEquals(30, bonus.minutes)
        assertFalse(bonus.makesLockEarlier)

        val later = LockTimerSnapshot(timeUntilLockSeconds = 3 * 3600, nextLockAtUtc = now.plusSeconds(3 * 3600))
        val earlier = later.copy(timeUntilLockSeconds = 3600, nextLockAtUtc = now.plusSeconds(3600))
        val changed = LockTimerStatus.detect(later, earlier, now)
        assertEquals(LockTimerChangeKind.LOCK_TIME_CHANGED, changed.kind)
        assertTrue(changed.makesLockEarlier)

        val noLock = LockTimerSnapshot()
        val removed = LockTimerStatus.detect(later, noLock, now)
        assertEquals(LockTimerChangeKind.NO_LOCK_SCHEDULED, removed.kind)
        assertTrue(removed.hideAfter)
        assertEquals(LockTimerChange.None, LockTimerStatus.detect(null, later, now))
    }

    // ---- Full screen detection and pill visibility ----

    @Test
    fun fullscreen_detector_uses_hidden_system_bars_not_window_bounds() {
        val portrait = DisplayMetricsInfo(1080, 2400, 84, 126)
        val portraitBars = listOf(
            SystemBarWindow(ScreenBounds(0, 0, 1080, 84)),
            SystemBarWindow(ScreenBounds(0, 2274, 1080, 2400))
        )
        // Edge-to-edge launcher/app: window covers the display but bars are visible.
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            systemBarWindows = portraitBars
        )))
        // Immersive portrait: bars hidden, app still covers the display.
        assertTrue(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            systemBarWindows = emptyList()
        )))
        // App hides only the status bar: still full screen for the pill.
        assertTrue(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            systemBarWindows = listOf(SystemBarWindow(ScreenBounds(0, 2274, 1080, 2400)))
        )))
        // Insets probe fallback when the windows list has no bar data.
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            statusBarInsetsVisible = true
        )))
        assertTrue(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            statusBarInsetsVisible = false
        )))

        val landscape = DisplayMetricsInfo(2400, 1080, 84, 126)
        assertTrue(FullScreenDetector.isFullscreen(FullScreenInput(
            display = landscape,
            activeAppBounds = ScreenBounds(0, 0, 2400, 1080),
            applicationWindowCount = 1,
            systemBarWindows = emptyList(),
            statusBarInsetsVisible = false
        )))
        // Split screen / multi-window: never full screen.
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 2,
            systemBarWindows = emptyList()
        )))
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 2400),
            applicationWindowCount = 1,
            multiWindow = true,
            systemBarWindows = emptyList()
        )))
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = ScreenBounds(0, 0, 1080, 1200),
            applicationWindowCount = 1,
            systemBarWindows = emptyList()
        )))
        assertFalse(FullScreenDetector.isFullscreen(FullScreenInput(
            display = portrait,
            activeAppBounds = null,
            applicationWindowCount = 0
        )))
    }

    @Test
    fun fullscreen_hides_the_pill_and_only_shows_alerts_for_their_hold_time() {
        val settings = LockTimerSettings.Default
        val base = PillPolicy.decide(
            nowMs = 10_000,
            settings = settings,
            policy = TimerPillPolicy.ON,
            fullscreen = true,
            foregroundIsHome = false,
            locked = false,
            hasCountdown = true,
            phase = LockTimerPhase.NORMAL,
            message = null,
            visibleSinceMs = 0,
            tucked = false
        )
        assertEquals(PillDisplay.HIDDEN, base.display)

        val alert = PillMessage("5 minutes", PillMessageKind.WARNING, 20_000)
        val shown = PillPolicy.decide(10_000, settings, TimerPillPolicy.ON, true, false, false, true,
            LockTimerPhase.NORMAL, alert, 0, false)
        assertEquals(PillDisplay.MESSAGE, shown.display)
        assertEquals(alert, shown.message)

        val expired = PillPolicy.decide(20_001, settings, TimerPillPolicy.ON, true, false, false, true,
            LockTimerPhase.NORMAL, alert, 0, false)
        assertEquals(PillDisplay.HIDDEN, expired.display)

        val homeOnlyAlert = PillPolicy.decide(10_000, settings, TimerPillPolicy.HOME_ONLY, true, false, false,
            true, LockTimerPhase.NORMAL, alert, 0, false)
        assertEquals(PillDisplay.HIDDEN, homeOnlyAlert.display)

        val afterFullscreen = PillPolicy.decide(10_000, settings, TimerPillPolicy.ON, false, false, false,
            true, LockTimerPhase.NORMAL, null, 9_000, false)
        assertEquals(PillDisplay.FULL, afterFullscreen.display)
    }

    @Test
    fun pill_parent_policy_off_and_home_only_block_or_limit_the_pill() {
        val settings = LockTimerSettings.Default
        assertEquals(
            PillDisplay.HIDDEN,
            PillPolicy.decide(10_000, settings, TimerPillPolicy.OFF, false, true, false, true,
                LockTimerPhase.NORMAL, null, 9_000, false).display
        )
        assertEquals(
            PillDisplay.HIDDEN,
            PillPolicy.decide(10_000, settings, TimerPillPolicy.HOME_ONLY, false, false, false, true,
                LockTimerPhase.NORMAL, null, 9_000, false).display
        )
        assertEquals(
            PillDisplay.FULL,
            PillPolicy.decide(10_000, settings, TimerPillPolicy.HOME_ONLY, false, true, false, true,
                LockTimerPhase.NORMAL, null, 9_000, false).display
        )
    }

    @Test
    fun hidden_timer_still_shows_warning_phase_and_messages() {
        val disabled = LockTimerSettings(enabled = false)
        assertEquals(
            PillDisplay.HIDDEN,
            PillPolicy.decide(10_000, disabled, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, null, 0, false).display
        )
        assertEquals(
            PillDisplay.FULL,
            PillPolicy.decide(10_000, disabled, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.WARN, null, 0, false).display
        )
        val msg = PillMessage("+15 min added", PillMessageKind.GOOD, 20_000)
        assertEquals(
            PillDisplay.MESSAGE,
            PillPolicy.decide(10_000, disabled, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, msg, 0, false).display
        )
    }

    @Test
    fun tuck_timer_uses_the_selected_delay_and_never_tucks_on_warnings() {
        for (delay in listOf(5, 10, 30)) {
            val settings = LockTimerSettings(tuck = true, tuckAfterSeconds = delay)
            val before = PillPolicy.decide(
                delay * 1000L - 1, settings, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, null, 0, false
            )
            val due = PillPolicy.decide(
                delay * 1000L, settings, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, null, 0, false
            )
            assertEquals(PillDisplay.FULL, before.display)
            assertEquals(PillDisplay.TUCKED, due.display)
        }
        val settings = LockTimerSettings(tuck = true, tuckAfterSeconds = 5)
        assertEquals(
            PillDisplay.FULL,
            PillPolicy.decide(60_000, settings, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.WARN, null, 0, true).display
        )
        assertEquals(
            PillDisplay.FULL,
            PillPolicy.decide(60_000, LockTimerSettings(tuck = false), TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, null, 0, true).display
        )
        assertEquals(
            PillDisplay.TUCKED,
            PillPolicy.decide(1_000, settings, TimerPillPolicy.ON, false, false, false, true,
                LockTimerPhase.NORMAL, null, 0, true).display
        )
    }

    @Test
    fun drag_position_bounds_keep_the_pill_on_screen_and_default_to_55_percent() {
        val pillHeight = 150
        for ((screenWidth, screenHeight) in listOf(1080 to 2400, 2400 to 1080)) {
            val top = PillDragBounds.defaultTop(screenHeight, pillHeight, topInset = 80, bottomInset = 140)
            val centerFraction = (top + pillHeight / 2f) / screenHeight
            assertEquals(0.55f, centerFraction, 0.01f)
            assertEquals(80, PillDragBounds.clampTop(-500f, screenHeight, pillHeight, 80, 140))
            assertEquals(screenHeight - 140 - pillHeight,
                PillDragBounds.clampTop(99_000f, screenHeight, pillHeight, 80, 140))
            val saved = PillDragBounds.fractionForTop(top, screenHeight, pillHeight, 80, 140)
            assertEquals(top, PillDragBounds.topForFraction(saved, screenHeight, pillHeight, 80, 140))
            val x = PillDragBounds.xPosition(screenWidth, 520, 8)
            assertEquals(screenWidth - 528, x)
            assertEquals(0, PillDragBounds.xPosition(400, 520, 8))
        }
    }

    @Test
    fun alert_thresholds_include_ten_five_and_one_minutes() {
        assertTrue(LockTimerPolicy.isWarningDue(10 * 60, 10))
        assertTrue(LockTimerPolicy.isWarningDue(9 * 60 + 1, 10))
        assertFalse(LockTimerPolicy.isWarningDue(9 * 60, 10))
        assertTrue(LockTimerPolicy.isWarningDue(5 * 60, 5))
        assertTrue(LockTimerPolicy.isWarningDue(60, 1))
        assertEquals(listOf(10, 5, 1), LockTimerPolicy.PILL_ALERT_MINUTES)
    }

    @Test
    fun device_state_contract_reads_timer_pill_policy_trailing_field() {
        val gson = Gson()
        val state = gson.fromJson(
            """{"childId":"11111111-1111-1111-1111-111111111111","childName":"Emma","timerPillOnPhones":"home"}""",
            DeviceStateDto::class.java
        )
        assertEquals("home", state.timerPillOnPhones)
        assertEquals(TimerPillPolicy.HOME_ONLY, TimerPillPolicy.parse(state.timerPillOnPhones))
        val old = gson.fromJson(
            """{"childId":"11111111-1111-1111-1111-111111111111","childName":"Emma"}""",
            DeviceStateDto::class.java
        )
        assertEquals(TimerPillPolicy.ON, TimerPillPolicy.parse(old.timerPillOnPhones))
    }
}
