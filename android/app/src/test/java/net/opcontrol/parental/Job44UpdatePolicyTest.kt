// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.InstallGateDecision
import net.opcontrol.parental.core.UpdateEvent
import net.opcontrol.parental.core.UpdateFailureReason
import net.opcontrol.parental.core.UpdateInstallGate
import net.opcontrol.parental.core.UpdateInstallScreenPolicy
import net.opcontrol.parental.core.UpdateNetworkPolicy
import net.opcontrol.parental.core.UpdatePhase
import net.opcontrol.parental.core.UpdateStateMachine
import net.opcontrol.parental.core.UpdateVerification
import net.opcontrol.parental.core.UpdateVerificationResult
import net.opcontrol.parental.core.UpdateVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Job44UpdatePolicyTest {
    private val cert = UpdateVerification.EXPECTED_CERT_SHA256
    private val certHex = cert.replace(":", "").lowercase()
    private val hash = "a".repeat(64)

    private fun verify(
        expectedHash: String = hash,
        actualHash: String = hash,
        expectedPackage: String = "net.opcontrol.parental",
        actualPackage: String = "net.opcontrol.parental",
        installedCode: Long = 170_039,
        candidateCode: Long = 170_040,
        installedCert: String = cert,
        candidateCert: String = cert,
        pinned: String? = cert
    ) = UpdateVerification.verify(
        expectedHash, actualHash, expectedPackage, actualPackage,
        installedCode, candidateCode, installedCert, candidateCert, pinned
    )

    @Test
    fun version_comparison_orders_releases_and_prereleases() {
        assertTrue(UpdateVersion.isNewer("0.17.40", "0.17.39"))
        assertTrue(UpdateVersion.isNewer("0.18.0", "0.17.999"))
        assertTrue(UpdateVersion.isNewer("1.0.0", "0.99.99"))
        assertFalse(UpdateVersion.isNewer("0.17.39", "0.17.39"))
        assertFalse(UpdateVersion.isNewer("0.17.38", "0.17.39"))
        assertTrue(UpdateVersion.isNewer("0.17.40", "v0.17.39"))
        assertFalse(UpdateVersion.isNewer("0.17.40-beta.1", "0.17.40"))
        assertTrue(UpdateVersion.isNewer("0.17.40", "0.17.40-beta.1"))
    }

    @Test
    fun valid_update_passes_all_checks() {
        assertEquals(UpdateVerificationResult.Ok, verify())
        assertEquals(UpdateVerificationResult.Ok, verify(installedCert = certHex, candidateCert = certHex))
    }

    @Test
    fun hash_mismatch_fails() {
        val result = verify(actualHash = "b".repeat(64))
        assertEquals(UpdateFailureReason.HashMismatch, (result as UpdateVerificationResult.Failed).reason)
        val emptyExpected = verify(expectedHash = "")
        assertEquals(UpdateFailureReason.HashMismatch, (emptyExpected as UpdateVerificationResult.Failed).reason)
    }

    @Test
    fun package_mismatch_fails() {
        val result = verify(actualPackage = "com.other.app")
        assertEquals(UpdateFailureReason.PackageMismatch, (result as UpdateVerificationResult.Failed).reason)
    }

    @Test
    fun same_or_lower_version_code_is_rejected() {
        val same = verify(candidateCode = 170_039)
        assertEquals(UpdateFailureReason.VersionNotNewer, (same as UpdateVerificationResult.Failed).reason)
        val lower = verify(candidateCode = 170_038)
        assertEquals(UpdateFailureReason.VersionNotNewer, (lower as UpdateVerificationResult.Failed).reason)
    }

    @Test
    fun different_signing_certificate_is_rejected() {
        val result = verify(candidateCert = "AA:BB")
        assertEquals(UpdateFailureReason.CertificateMismatch, (result as UpdateVerificationResult.Failed).reason)
        val missingInstalled = verify(installedCert = "")
        assertEquals(UpdateFailureReason.CertificateMismatch, (missingInstalled as UpdateVerificationResult.Failed).reason)
        val otherPinned = verify(pinned = "11:22")
        assertEquals(UpdateFailureReason.CertificateMismatch, (otherPinned as UpdateVerificationResult.Failed).reason)
    }

    @Test
    fun network_policy_allows_unmetered_and_parent_override() {
        val wifi = UpdateNetworkPolicy.NetworkState(connected = true, unmetered = true)
        val mobile = UpdateNetworkPolicy.NetworkState(connected = true, unmetered = false)
        val offline = UpdateNetworkPolicy.NetworkState(connected = false, unmetered = true)
        assertTrue(UpdateNetworkPolicy.canDownload(wifi, allowMetered = false))
        assertFalse(UpdateNetworkPolicy.canDownload(mobile, allowMetered = false))
        assertTrue(UpdateNetworkPolicy.canDownload(mobile, allowMetered = true))
        assertFalse(UpdateNetworkPolicy.canDownload(offline, allowMetered = true))
    }

    @Test
    fun state_machine_covers_silent_update() {
        var phase = UpdatePhase.IDLE
        val events = listOf(
            UpdateEvent.CHECK_STARTED to UpdatePhase.CHECKING,
            UpdateEvent.DOWNLOAD_STARTED to UpdatePhase.DOWNLOADING,
            UpdateEvent.DOWNLOAD_COMPLETED to UpdatePhase.VERIFYING,
            UpdateEvent.VERIFIED to UpdatePhase.INSTALLING,
            UpdateEvent.INSTALL_SUCCEEDED to UpdatePhase.UPDATED
        )
        for ((event, expected) in events) {
            phase = UpdateStateMachine.transition(phase, event)!!
            assertEquals(expected, phase)
        }
        assertEquals("updated", UpdateStateMachine.serverStatus(phase))
        assertNull(UpdateStateMachine.transition(UpdatePhase.UPDATED, UpdateEvent.DOWNLOAD_STARTED))
    }

    @Test
    fun state_machine_covers_waiting_for_tap_and_failures() {
        val waiting = UpdateStateMachine.transition(
            UpdateStateMachine.transition(UpdatePhase.INSTALLING, UpdateEvent.USER_ACTION_REQUIRED)!!,
            UpdateEvent.INSTALL_SUCCEEDED
        )
        assertEquals(UpdatePhase.WAITING_FOR_USER, UpdateStateMachine.transition(UpdatePhase.INSTALLING, UpdateEvent.USER_ACTION_REQUIRED))
        assertEquals("waiting", UpdateStateMachine.serverStatus(UpdatePhase.WAITING_FOR_USER))
        assertEquals(UpdatePhase.UPDATED, waiting)
        assertEquals(UpdatePhase.IDLE, UpdateStateMachine.transition(UpdatePhase.CHECKING, UpdateEvent.NO_UPDATE))
        assertEquals(UpdatePhase.FAILED, UpdateStateMachine.transition(UpdatePhase.DOWNLOADING, UpdateEvent.DOWNLOAD_FAILED))
        assertEquals(UpdatePhase.FAILED, UpdateStateMachine.transition(UpdatePhase.VERIFYING, UpdateEvent.VERIFICATION_FAILED))
        assertEquals(UpdatePhase.FAILED, UpdateStateMachine.transition(UpdatePhase.WAITING_FOR_USER, UpdateEvent.INSTALL_FAILED))
        assertEquals("failed", UpdateStateMachine.serverStatus(UpdatePhase.FAILED))
        assertNull(UpdateStateMachine.transition(UpdatePhase.IDLE, UpdateEvent.VERIFIED))
    }

    @Test
    fun install_gate_never_runs_during_chat_or_call_and_prefers_quiet_moment() {
        fun context(
            chat: Boolean = false,
            call: Boolean = false,
            interactive: Boolean = true,
            keyguard: Boolean = false,
            overlay: Boolean = false,
            waited: Long = 0
        ) = UpdateInstallGate.InstallGateContext(chat, call, interactive, keyguard, overlay, waited, 60_000)

        assertEquals(InstallGateDecision.WAIT_CHAT_OPEN, UpdateInstallGate.decide(context(chat = true, call = true)))
        assertEquals(InstallGateDecision.WAIT_CALL_ACTIVE, UpdateInstallGate.decide(context(call = true)))
        assertEquals(InstallGateDecision.WAIT_PREFERRED_QUIET, UpdateInstallGate.decide(context()))
        assertEquals(InstallGateDecision.PROCEED, UpdateInstallGate.decide(context(interactive = false)))
        assertEquals(InstallGateDecision.PROCEED, UpdateInstallGate.decide(context(keyguard = true)))
        assertEquals(InstallGateDecision.PROCEED, UpdateInstallGate.decide(context(overlay = true)))
        assertEquals(InstallGateDecision.PROCEED, UpdateInstallGate.decide(context(waited = 60_000)))
    }

    @Test
    fun installer_screen_is_allowed_only_for_our_active_update_prompt() {
        val labels = listOf("Parental OpControl")
        assertTrue(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.android.packageinstaller", "com.android.packageinstaller.InstallStart",
                listOf("Parental OpControl", "Update", "Cancel"), "net.opcontrol.parental", labels
            )
        )
        assertTrue(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.google.android.permissioncontroller",
                "com.android.permissioncontroller.install.InstallPermissionActivity",
                listOf("Actualizar Parental OpControl", "Instalar"), "net.opcontrol.parental", labels
            )
        )
        assertFalse(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                false, "com.android.packageinstaller", "com.android.packageinstaller.InstallStart",
                listOf("Parental OpControl", "Update"), "net.opcontrol.parental", labels
            )
        )
        assertFalse(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.android.packageinstaller", "com.android.packageinstaller.InstallStart",
                listOf("Chrome", "Update", "Cancel"), "net.opcontrol.parental", labels
            )
        )
        assertFalse(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.android.packageinstaller", "com.android.packageinstaller.UninstallerActivity",
                listOf("Uninstall Parental OpControl?"), "net.opcontrol.parental", labels
            )
        )
        assertFalse(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.android.settings", "com.android.settings.applications.installed.AppInfoDashboardFragment",
                listOf("App info", "Parental OpControl"), "net.opcontrol.parental", labels
            )
        )
        assertFalse(
            UpdateInstallScreenPolicy.isAllowedInstallerScreen(
                true, "com.example.notes", "com.example.notes.MainActivity",
                listOf("Parental OpControl", "Install"), "net.opcontrol.parental", labels
            )
        )
    }
}
