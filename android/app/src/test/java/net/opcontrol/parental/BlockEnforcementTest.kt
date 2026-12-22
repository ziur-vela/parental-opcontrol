// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppBlockReason
import net.opcontrol.parental.core.AutomatedVisitGuard
import net.opcontrol.parental.core.BlockEnforcementEngine
import net.opcontrol.parental.core.EnforcementActions
import net.opcontrol.parental.core.EnforcementMode
import net.opcontrol.parental.core.EnforcementSnapshot
import net.opcontrol.parental.core.ForceStopTargetPolicy
import net.opcontrol.parental.core.ForceStopUiPolicy
import net.opcontrol.parental.core.MediaPausePolicy
import net.opcontrol.parental.core.RemovalScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockEnforcementTest {
    private val ourPackage = "net.opcontrol.parental"
    private val neverBlocked = setOf(
        "com.android.dialer",
        "com.android.incallui",
        "com.android.systemui",
        "net.opcontrol.parental"
    )

    private fun snapshot(
        nowMs: Long,
        blockedPackage: String? = null,
        blockedReason: AppBlockReason? = AppBlockReason.RULE,
        fullLockVisible: Boolean = false,
        tamperScreen: RemovalScreen = RemovalScreen.NONE,
        forceStopEnabled: Boolean = true,
        deviceOwner: Boolean = false,
        mediaControlAvailable: Boolean = true,
        stillBlocked: (String) -> Boolean = { false }
    ) = EnforcementSnapshot(
        nowMs = nowMs,
        fullLockVisible = fullLockVisible,
        foregroundPackage = blockedPackage,
        blockedPackage = blockedPackage,
        blockedReason = blockedReason,
        tamperScreen = tamperScreen,
        forceStopEnabled = forceStopEnabled,
        deviceOwner = deviceOwner,
        mediaControlAvailable = mediaControlAvailable,
        ourPackage = ourPackage,
        neverBlocked = { it in neverBlocked },
        stillBlocked = stillBlocked
    )

    private class FakeControllers {
        val backs = mutableListOf<Long>()
        val homes = mutableListOf<Long>()
        val focusRequests = mutableListOf<Long>()
        val pausedPackages = mutableListOf<String>()
        val pausedAll = mutableListOf<Long>()
        val forceStops = mutableListOf<String>()
        val suspended = mutableListOf<String>()
        val unsuspended = mutableListOf<String>()
        val notifications = mutableListOf<EnforcementMode>()
        val briefOverlays = mutableListOf<EnforcementMode>()

        fun apply(nowMs: Long, actions: EnforcementActions) {
            if (actions.tamperBack) backs.add(nowMs)
            if (actions.tamperHome || actions.leaveBlockedApp) homes.add(nowMs)
            if (actions.requestAudioFocus) focusRequests.add(nowMs)
            actions.pauseBlockedMedia?.let { pausedPackages.add(it) }
            if (actions.pauseAllMedia) pausedAll.add(nowMs)
            actions.startForceStop?.let { forceStops.add(it) }
            suspended.addAll(actions.suspendPackages)
            unsuspended.addAll(actions.unsuspendPackages)
            if (actions.showBlockedNotification) notifications.add(actions.blockedMode ?: EnforcementMode.TAMPER_PAGE)
            if (actions.tamperNotification) notifications.add(EnforcementMode.TAMPER_PAGE)
            if (actions.showBriefOverlay) briefOverlays.add(actions.blockedMode ?: EnforcementMode.BLOCKED_APP)
        }
    }

    @Test
    fun blocked_app_runs_all_available_layers() {
        val engine = BlockEnforcementEngine()
        val fakes = FakeControllers()
        val actions = engine.evaluate(snapshot(1_000L, blockedPackage = "com.example.youtube"))
        fakes.apply(1_000L, actions)

        assertTrue(actions.leaveBlockedApp)
        assertEquals(EnforcementMode.BLOCKED_APP, actions.blockedMode)
        assertEquals("com.example.youtube", actions.blockedPackage)
        assertTrue(actions.requestAudioFocus)
        assertEquals("com.example.youtube", actions.pauseBlockedMedia)
        assertTrue(actions.showBlockedNotification)
        assertTrue(actions.showBriefOverlay)
        assertEquals("com.example.youtube", actions.startForceStop)
        assertEquals(listOf("com.example.youtube"), fakes.forceStops)
        assertEquals(1, fakes.homes.size)
        assertEquals(1, fakes.focusRequests.size)
    }

    @Test
    fun time_limit_uses_time_limit_mode_and_no_media_listener_skips_pause() {
        val engine = BlockEnforcementEngine()
        val actions = engine.evaluate(
            snapshot(
                1_000L,
                blockedPackage = "com.example.game",
                blockedReason = AppBlockReason.TIME_LIMIT,
                mediaControlAvailable = false
            )
        )
        assertEquals(EnforcementMode.TIME_LIMIT, actions.blockedMode)
        assertNull(actions.pauseBlockedMedia)
        assertTrue(actions.leaveBlockedApp)
        assertTrue(actions.showBriefOverlay)
    }

    @Test
    fun force_stop_setting_off_skips_only_force_stop_layer() {
        val engine = BlockEnforcementEngine()
        val actions = engine.evaluate(
            snapshot(1_000L, blockedPackage = "com.example.game", forceStopEnabled = false)
        )
        assertNull(actions.startForceStop)
        assertTrue(actions.leaveBlockedApp)
        assertTrue(actions.requestAudioFocus)
        assertEquals("com.example.game", actions.pauseBlockedMedia)
        assertTrue(actions.showBlockedNotification)
    }

    @Test
    fun never_blocked_own_app_and_settings_are_never_force_stopped() {
        assertFalse(ForceStopTargetPolicy.canForceStop(ourPackage, ourPackage) { false })
        assertFalse(ForceStopTargetPolicy.canForceStop("com.android.settings", ourPackage) { false })
        assertFalse(ForceStopTargetPolicy.canForceStop("com.android.incallui", ourPackage) { it in neverBlocked })
        assertFalse(ForceStopTargetPolicy.canForceStop("com.android.systemui", ourPackage) { it in neverBlocked })
        assertFalse(ForceStopTargetPolicy.canForceStop("  ", ourPackage) { false })
        assertFalse(ForceStopTargetPolicy.canForceStop(null, ourPackage) { false })
        assertTrue(ForceStopTargetPolicy.canForceStop("com.example.game", ourPackage) { it in neverBlocked })

        val engine = BlockEnforcementEngine()
        val actions = engine.evaluate(
            snapshot(1_000L, blockedPackage = "com.android.dialer")
        )
        assertNull(actions.startForceStop)
    }

    @Test
    fun debounce_per_package_avoids_loops_and_flicker() {
        val engine = BlockEnforcementEngine(debounceMs = 2_000L)

        val first = engine.evaluate(snapshot(0L, blockedPackage = "com.example.game"))
        assertTrue(first.leaveBlockedApp)

        val sameEntry = engine.evaluate(snapshot(500L, blockedPackage = "com.example.game"))
        assertFalse(sameEntry.hasAny)

        val stillSame = engine.evaluate(snapshot(5_000L, blockedPackage = "com.example.game"))
        assertFalse(stillSame.leaveBlockedApp)

        val cleared = engine.evaluate(snapshot(5_100L, blockedPackage = null))
        assertFalse(cleared.hasAny)

        val reopenedTooSoon = engine.evaluate(snapshot(1_500L, blockedPackage = "com.example.game"))
        assertFalse(reopenedTooSoon.leaveBlockedApp)

        val reopenedLater = engine.evaluate(snapshot(2_000L, blockedPackage = "com.example.game"))
        assertTrue(reopenedLater.leaveBlockedApp)

        val otherPackage = engine.evaluate(snapshot(2_100L, blockedPackage = "com.example.other"))
        assertTrue(otherPackage.leaveBlockedApp)
    }

    @Test
    fun force_stop_is_rate_limited_per_package() {
        val engine = BlockEnforcementEngine(debounceMs = 500L, forceStopCooldownMs = 60_000L)
        val first = engine.evaluate(snapshot(0L, blockedPackage = "com.example.game"))
        assertEquals("com.example.game", first.startForceStop)

        engine.evaluate(snapshot(100L, blockedPackage = null))
        val tooSoon = engine.evaluate(snapshot(1_000L, blockedPackage = "com.example.game"))
        assertTrue(tooSoon.leaveBlockedApp)
        assertNull(tooSoon.startForceStop)

        val other = engine.evaluate(snapshot(1_100L, blockedPackage = "com.example.other"))
        assertEquals("com.example.other", other.startForceStop)

        engine.evaluate(snapshot(1_200L, blockedPackage = null))
        val afterCooldown = engine.evaluate(snapshot(60_000L, blockedPackage = "com.example.game"))
        assertEquals("com.example.game", afterCooldown.startForceStop)
    }

    @Test
    fun full_lock_requests_audio_focus_and_pauses_all_on_transition_only() {
        val engine = BlockEnforcementEngine()
        val fakes = FakeControllers()

        val entering = engine.evaluate(snapshot(1_000L, fullLockVisible = true))
        fakes.apply(1_000L, entering)
        assertTrue(entering.requestAudioFocus)
        assertTrue(entering.pauseAllMedia)
        assertEquals(listOf(1_000L), fakes.focusRequests)
        assertEquals(listOf(1_000L), fakes.pausedAll)

        val staying = engine.evaluate(snapshot(2_000L, fullLockVisible = true))
        assertFalse(staying.requestAudioFocus)
        assertFalse(staying.pauseAllMedia)

        val leaving = engine.evaluate(snapshot(3_000L, fullLockVisible = false))
        assertFalse(leaving.hasAny)

        val again = engine.evaluate(snapshot(4_000L, fullLockVisible = true))
        assertTrue(again.requestAudioFocus)
        assertTrue(again.pauseAllMedia)
    }

    @Test
    fun tamper_page_backs_out_then_goes_home_and_never_backs_on_other_settings_pages() {
        val engine = BlockEnforcementEngine(tamperMaxBacks = 4, tamperBackIntervalMs = 400L)
        val fakes = FakeControllers()

        val first = engine.evaluate(snapshot(0L, tamperScreen = RemovalScreen.APP_INFO))
        fakes.apply(0L, first)
        assertTrue(first.tamperNotification)
        assertTrue(first.tamperBack)
        assertFalse(first.tamperHome)
        assertEquals(listOf(0L), fakes.backs)

        val throttled = engine.evaluate(snapshot(100L, tamperScreen = RemovalScreen.APP_INFO))
        assertFalse(throttled.tamperBack)

        val second = engine.evaluate(snapshot(400L, tamperScreen = RemovalScreen.UNINSTALL))
        fakes.apply(400L, second)
        assertTrue(second.tamperBack)
        assertEquals(2, fakes.backs.size)

        val cleared = engine.evaluate(snapshot(800L, tamperScreen = RemovalScreen.NONE))
        fakes.apply(800L, cleared)
        assertFalse(cleared.tamperBack)
        assertTrue(cleared.tamperHome)
        assertTrue(cleared.tamperBriefOverlay)
        assertFalse(cleared.tamperFallbackOverlay)
        assertEquals(listOf(800L), fakes.homes)

        val otherSettingsPage = engine.evaluate(snapshot(900L, tamperScreen = RemovalScreen.NONE))
        assertFalse(otherSettingsPage.hasAny)
    }

    @Test
    fun tamper_page_falls_back_to_overlay_after_max_backs() {
        val engine = BlockEnforcementEngine(tamperMaxBacks = 2, tamperBackIntervalMs = 100L)
        engine.evaluate(snapshot(0L, tamperScreen = RemovalScreen.APP_INFO))
        engine.evaluate(snapshot(100L, tamperScreen = RemovalScreen.APP_INFO))
        val exhausted = engine.evaluate(snapshot(200L, tamperScreen = RemovalScreen.APP_INFO))
        assertFalse(exhausted.tamperBack)
        assertTrue(exhausted.tamperHome)
        assertTrue(exhausted.tamperFallbackOverlay)

        val stillStuck = engine.evaluate(snapshot(300L, tamperScreen = RemovalScreen.APP_INFO))
        assertTrue(stillStuck.tamperFallbackOverlay)
        assertFalse(stillStuck.tamperHome)

        val cleared = engine.evaluate(snapshot(400L, tamperScreen = RemovalScreen.NONE))
        assertTrue(cleared.tamperHome)
        assertTrue(cleared.tamperBriefOverlay)
        assertFalse(cleared.tamperFallbackOverlay)
    }

    @Test
    fun tamper_page_takes_precedence_over_blocked_app_actions() {
        val engine = BlockEnforcementEngine()
        val actions = engine.evaluate(
            snapshot(
                1_000L,
                blockedPackage = "com.example.game",
                tamperScreen = RemovalScreen.APP_INFO
            )
        )
        assertFalse(actions.leaveBlockedApp)
        assertTrue(actions.tamperBack)
        assertNull(actions.startForceStop)
    }

    @Test
    fun automated_visit_guard_suppresses_tamper_during_window_only() {
        val guard = AutomatedVisitGuard(timeoutMs = 4_000L)
        assertFalse(guard.isActive(1_000L))

        guard.begin("com.example.game", 1_000L)
        assertTrue(guard.isActive(1_000L))
        assertTrue(guard.isActive(4_999L))
        assertEquals("com.example.game", guard.activePackage(2_000L))
        assertFalse(guard.isActive(5_001L))
        assertNull(guard.activePackage(5_001L))

        guard.begin("com.example.game", 10_000L)
        guard.end()
        assertFalse(guard.isActive(10_100L))
    }

    @Test
    fun device_owner_suspends_instead_of_leave_and_force_stop_then_unsuspends() {
        val engine = BlockEnforcementEngine()
        val suspended = engine.evaluate(
            snapshot(1_000L, blockedPackage = "com.example.game", deviceOwner = true)
        )
        assertEquals(setOf("com.example.game"), suspended.suspendPackages)
        assertFalse(suspended.leaveBlockedApp)
        assertNull(suspended.startForceStop)
        assertTrue(suspended.requestAudioFocus)
        assertEquals(setOf("com.example.game"), engine.suspendedPackages())

        val noChange = engine.evaluate(snapshot(2_000L, blockedPackage = "com.example.game", deviceOwner = true))
        assertTrue(noChange.suspendPackages.isEmpty())
        assertTrue(noChange.unsuspendPackages.isEmpty())

        val unblocked = engine.evaluate(
            snapshot(3_000L, blockedPackage = null, deviceOwner = true) { false }
        )
        assertEquals(setOf("com.example.game"), unblocked.unsuspendPackages)
        assertTrue(engine.suspendedPackages().isEmpty())
    }

    @Test
    fun automated_visit_guard_suppresses_job32_tamper_detection_during_force_stop_visit() {
        val guard = AutomatedVisitGuard(timeoutMs = 4_000L)
        guard.begin("com.example.game", 10_000L)
        var tamperReported = false
        if (!guard.isActive(10_500L)) {
            val screen = net.opcontrol.parental.core.TamperGuard.detect(
                "com.android.settings",
                "com.android.settings.applications.installed.AppInfoDashboardFragment",
                listOf("App info", "Parental OpControl"),
                ourPackage,
                listOf("Parental OpControl")
            )
            tamperReported = screen != RemovalScreen.NONE
        }
        assertFalse(tamperReported)
        assertTrue(guard.isActive(10_500L))
    }

    @Test
    fun force_stop_ui_policy_prefers_resource_id_and_accepts_localized_text_fallback() {
        assertTrue(ForceStopUiPolicy.isForceStopButton("com.android.settings:id/force_stop_button", null))
        assertTrue(ForceStopUiPolicy.isForceStopButton("com.android.settings:id/force_stop_button", "Detener"))
        assertTrue(ForceStopUiPolicy.isForceStopButton(null, "Force stop"))
        assertTrue(ForceStopUiPolicy.isForceStopButton(null, "Forzar detención"))
        assertFalse(ForceStopUiPolicy.isForceStopButton("com.android.settings:id/uninstall_button", "Uninstall"))
        assertFalse(ForceStopUiPolicy.isForceStopButton(null, "Cancel"))

        assertTrue(ForceStopUiPolicy.isConfirmButton("android:id/button1", null))
        assertTrue(ForceStopUiPolicy.isConfirmButton("android:id/button1", "Cancel"))
        assertTrue(ForceStopUiPolicy.isConfirmButton(null, "OK"))
        assertTrue(ForceStopUiPolicy.isConfirmButton(null, "Aceptar"))
        assertFalse(ForceStopUiPolicy.isConfirmButton("android:id/button2", "Cancel"))
        assertFalse(ForceStopUiPolicy.isConfirmButton(null, "Settings"))
    }

    @Test
    fun media_pause_policy_pauses_blocked_or_all_but_never_calls_or_dialer() {
        val phonePackages = setOf("org.lineageos.dialer")
        assertTrue(MediaPausePolicy.shouldPause("com.google.android.youtube", "com.google.android.youtube", false))
        assertFalse(MediaPausePolicy.shouldPause("com.example.other", "com.google.android.youtube", false))
        assertTrue(MediaPausePolicy.shouldPause("com.google.android.youtube", null, true))
        assertTrue(MediaPausePolicy.shouldPause("com.example.music", null, true))
        assertFalse(MediaPausePolicy.shouldPause("org.lineageos.dialer", null, true, phonePackages))
        assertFalse(MediaPausePolicy.shouldPause("com.android.incallui", null, true))
        assertFalse(MediaPausePolicy.shouldPause("com.android.server.telecom", null, true))
        assertFalse(MediaPausePolicy.shouldPause("com.android.dialer", "com.android.dialer", false))
        assertFalse(MediaPausePolicy.shouldPause(null, "com.google.android.youtube", true))
        assertFalse(MediaPausePolicy.shouldPause("com.example.music", "com.example.music", false, setOf("com.example.music")))
    }
}
