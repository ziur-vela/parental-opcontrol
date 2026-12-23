// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.UpdateInstallResultPolicy
import net.opcontrol.parental.core.UpdateInstallScreenPolicy
import net.opcontrol.parental.core.UpdatePendingPolicy
import net.opcontrol.parental.core.UpdatePendingStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job45UpdateFlowTest {
    @Test
    fun committed_session_notifies_after_a_minute_and_times_out_after_a_few_hours() {
        val start = 1_000_000L
        assertEquals(UpdatePendingStep.NONE, UpdatePendingPolicy.nextStep(0L, start, false))
        assertEquals(UpdatePendingStep.NONE, UpdatePendingPolicy.nextStep(start, start - 5_000L, false))
        assertEquals(UpdatePendingStep.NONE, UpdatePendingPolicy.nextStep(start, start + 59_000L, false))
        assertEquals(UpdatePendingStep.NOTIFY_TAP, UpdatePendingPolicy.nextStep(start, start + 60_000L, false))
        assertEquals(UpdatePendingStep.NONE, UpdatePendingPolicy.nextStep(start, start + 60_000L, true))
        assertEquals(UpdatePendingStep.NONE, UpdatePendingPolicy.nextStep(start, start + UpdatePendingPolicy.SESSION_TIMEOUT_MS - 1L, true))
        assertEquals(UpdatePendingStep.TIMEOUT, UpdatePendingPolicy.nextStep(start, start + UpdatePendingPolicy.SESSION_TIMEOUT_MS, true))
        assertTrue(UpdatePendingPolicy.PLAY_PROTECT_DETAIL.contains("Google Play Protect"))
        assertTrue(UpdatePendingPolicy.PLAY_PROTECT_DETAIL.contains("scan the app"))
        assertEquals("Waiting for a quiet moment", UpdatePendingPolicy.QUIET_WAIT_DETAIL)
    }

    @Test
    fun installer_failures_have_plain_reasons() {
        assertTrue(UpdateInstallResultPolicy.failureReason(UpdateInstallResultPolicy.STATUS_BLOCKED, null).contains("blocked"))
        assertTrue(UpdateInstallResultPolicy.failureReason(UpdateInstallResultPolicy.STATUS_ABORTED, null).contains("declined"))
        assertTrue(UpdateInstallResultPolicy.failureReason(UpdateInstallResultPolicy.STATUS_STORAGE, null).contains("storage"))
        assertTrue(UpdateInstallResultPolicy.failureReason(UpdateInstallResultPolicy.STATUS_INCOMPATIBLE, null).contains("not compatible"))
        assertTrue(UpdateInstallResultPolicy.failureReason(99, "raw detail").contains("raw detail"))
        assertTrue(UpdateInstallResultPolicy.timeoutReason().contains("timed out"))
    }

    @Test
    fun play_protect_dialog_is_allowed_only_while_an_update_waits() {
        val labels = listOf("Parental OpControl")
        val en = listOf("App scan recommended", "Play Protect hasn't seen this app before", "Scan app", "Don't install app")
        assertTrue(UpdateInstallScreenPolicy.isPlayProtectDialog(true, "com.google.android.gms", en))
        assertTrue(UpdateInstallScreenPolicy.isAllowedUpdateScreen(true, "com.google.android.gms", "ScanActivity", en, "net.opcontrol.parental", labels))
        assertFalse(UpdateInstallScreenPolicy.isAllowedUpdateScreen(false, "com.google.android.gms", "ScanActivity", en, "net.opcontrol.parental", labels))
        assertFalse(UpdateInstallScreenPolicy.isAllowedUpdateScreen(true, "com.android.settings", "Settings", en, "net.opcontrol.parental", labels))
        val es = listOf("Se recomienda analizar la aplicación", "Protección de Play", "Analizar app", "No instalar aplicación")
        assertTrue(UpdateInstallScreenPolicy.isPlayProtectDialog(true, "com.android.vending", es))
        assertFalse(UpdateInstallScreenPolicy.isPlayProtectDialog(true, "com.google.android.gms", listOf("Play Store", "Search apps")))
    }

    @Test
    fun android_update_flow_wiring_and_help_strings() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val manager = File(root, "java/net/opcontrol/parental/service/UpdateManager.kt").readText()
        assertTrue(manager.contains("onTick("))
        assertTrue(manager.contains("UpdateStore.setCommitted"))
        assertTrue(manager.contains("showPlayProtectNotification"))
        assertTrue(manager.contains("abandonSession"))
        assertTrue(manager.contains("UpdatePendingPolicy.QUIET_WAIT_DETAIL"))
        assertTrue(manager.contains("UpdatePendingPolicy.PLAY_PROTECT_DETAIL"))
        val connection = File(root, "java/net/opcontrol/parental/service/ConnectionService.kt").readText()
        assertTrue(connection.contains("UpdateManager.onTick"))
        val lock = File(root, "java/net/opcontrol/parental/service/LockAccessibilityService.kt").readText()
        assertTrue(lock.contains("isUpdateAwaitingUser"))
        assertTrue(lock.contains("isAllowedUpdateScreen"))
        for (path in listOf("res/values/strings.xml", "res/values-es/strings.xml")) {
            val text = File(root, path).readText()
            assertTrue(text.contains("update_play_protect_title"))
            assertTrue(text.contains("update_play_protect_body"))
            assertTrue(text.contains("setup_updates_play_protect"))
        }
        val setup = File(root, "java/net/opcontrol/parental/ui/SetupChecklistScreen.kt").readText()
        assertTrue(setup.contains("setup_updates_play_protect"))
    }
}
