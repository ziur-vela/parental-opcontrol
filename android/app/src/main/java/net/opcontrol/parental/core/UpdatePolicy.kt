// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

object UpdateVersion {
    private val pattern = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(.*)$")

    private data class Parsed(val major: Int, val minor: Int, val patch: Int, val suffix: String)

    private fun parse(version: String?): Parsed? {
        val text = version?.trim()?.trimStart('v', 'V').orEmpty()
        val match = pattern.find(text) ?: return null
        return Parsed(
            match.groupValues[1].toIntOrNull() ?: return null,
            match.groupValues[2].toIntOrNull() ?: return null,
            match.groupValues[3].toIntOrNull() ?: return null,
            match.groupValues[4].trim()
        )
    }

    fun compare(current: String?, candidate: String?): Int {
        val a = parse(current) ?: return -1
        val b = parse(candidate) ?: return 1
        if (a.major != b.major) return a.major.compareTo(b.major)
        if (a.minor != b.minor) return a.minor.compareTo(b.minor)
        if (a.patch != b.patch) return a.patch.compareTo(b.patch)
        val aPre = a.suffix.startsWith("-")
        val bPre = b.suffix.startsWith("-")
        if (aPre != bPre) return if (aPre) -1 else 1
        if (aPre && bPre) {
            val aBase = a.suffix.split('+')[0]
            val bBase = b.suffix.split('+')[0]
            return aBase.compareTo(bBase)
        }
        return 0
    }

    fun isNewer(candidate: String?, current: String?): Boolean = compare(current, candidate) < 0
}

object UpdateNetworkPolicy {
    data class NetworkState(val connected: Boolean, val unmetered: Boolean)

    fun canDownload(state: NetworkState, allowMetered: Boolean): Boolean =
        state.connected && (state.unmetered || allowMetered)
}

enum class UpdateFailureReason(val code: String) {
    HashMismatch("sha256-mismatch"),
    PackageMismatch("package-mismatch"),
    VersionNotNewer("version-not-newer"),
    CertificateMismatch("certificate-mismatch"),
    InvalidApk("invalid-apk")
}

sealed interface UpdateVerificationResult {
    data object Ok : UpdateVerificationResult
    data class Failed(val reason: UpdateFailureReason, val detail: String) : UpdateVerificationResult
}

object UpdateVerification {
    const val EXPECTED_CERT_SHA256 =
        "3C:47:71:3C:A1:13:70:46:C8:0C:62:93:8D:0A:00:E9:40:37:7B:43:77:F5:7D:F5:7F:C0:14:93:EF:4B:07:71"

    fun normalizeSha256(value: String?): String =
        value.orEmpty().trim().replace(":", "").replace(" ", "").lowercase(Locale.ROOT)

    fun verify(
        expectedSha256: String?,
        actualSha256: String?,
        expectedPackage: String?,
        actualPackage: String?,
        installedVersionCode: Long,
        candidateVersionCode: Long,
        installedCertSha256: String?,
        candidateCertSha256: String?,
        pinnedCertSha256: String? = EXPECTED_CERT_SHA256
    ): UpdateVerificationResult {
        val expected = normalizeSha256(expectedSha256)
        val actual = normalizeSha256(actualSha256)
        if (expected.isEmpty() || expected != actual) {
            return UpdateVerificationResult.Failed(
                UpdateFailureReason.HashMismatch,
                "SHA-256 does not match the catalog"
            )
        }
        if (expectedPackage.isNullOrBlank() || actualPackage != expectedPackage) {
            return UpdateVerificationResult.Failed(
                UpdateFailureReason.PackageMismatch,
                "Package ${actualPackage ?: "unknown"} does not match $expectedPackage"
            )
        }
        if (candidateVersionCode <= installedVersionCode) {
            return UpdateVerificationResult.Failed(
                UpdateFailureReason.VersionNotNewer,
                "Version code $candidateVersionCode is not newer than $installedVersionCode"
            )
        }
        val installedCert = normalizeSha256(installedCertSha256)
        val candidateCert = normalizeSha256(candidateCertSha256)
        if (installedCert.isEmpty() || candidateCert.isEmpty() || installedCert != candidateCert) {
            return UpdateVerificationResult.Failed(
                UpdateFailureReason.CertificateMismatch,
                "Signing certificate does not match the installed app"
            )
        }
        val pinned = pinnedCertSha256?.takeIf { it.isNotBlank() }?.let { normalizeSha256(it) }
        if (pinned != null && candidateCert != pinned) {
            return UpdateVerificationResult.Failed(
                UpdateFailureReason.CertificateMismatch,
                "Signing certificate does not match OpControl"
            )
        }
        return UpdateVerificationResult.Ok
    }
}

enum class UpdatePhase {
    IDLE,
    CHECKING,
    DOWNLOADING,
    VERIFYING,
    INSTALLING,
    WAITING_FOR_USER,
    UPDATED,
    FAILED
}

enum class UpdateEvent {
    CHECK_STARTED,
    NO_UPDATE,
    DOWNLOAD_STARTED,
    DOWNLOAD_COMPLETED,
    DOWNLOAD_FAILED,
    VERIFIED,
    VERIFICATION_FAILED,
    INSTALL_COMMITTED,
    USER_ACTION_REQUIRED,
    INSTALL_SUCCEEDED,
    INSTALL_FAILED,
    RESET
}

object UpdateStateMachine {
    fun transition(current: UpdatePhase, event: UpdateEvent): UpdatePhase? = when (current) {
        UpdatePhase.IDLE, UpdatePhase.FAILED, UpdatePhase.UPDATED ->
            if (event == UpdateEvent.CHECK_STARTED) UpdatePhase.CHECKING
            else if (event == UpdateEvent.RESET) UpdatePhase.IDLE
            else null
        UpdatePhase.CHECKING -> when (event) {
            UpdateEvent.NO_UPDATE, UpdateEvent.RESET -> UpdatePhase.IDLE
            UpdateEvent.DOWNLOAD_STARTED -> UpdatePhase.DOWNLOADING
            else -> null
        }
        UpdatePhase.DOWNLOADING -> when (event) {
            UpdateEvent.DOWNLOAD_COMPLETED -> UpdatePhase.VERIFYING
            UpdateEvent.DOWNLOAD_FAILED, UpdateEvent.RESET -> UpdatePhase.FAILED
            else -> null
        }
        UpdatePhase.VERIFYING -> when (event) {
            UpdateEvent.VERIFIED -> UpdatePhase.INSTALLING
            UpdateEvent.VERIFICATION_FAILED, UpdateEvent.RESET -> UpdatePhase.FAILED
            else -> null
        }
        UpdatePhase.INSTALLING -> when (event) {
            UpdateEvent.INSTALL_COMMITTED -> UpdatePhase.INSTALLING
            UpdateEvent.USER_ACTION_REQUIRED -> UpdatePhase.WAITING_FOR_USER
            UpdateEvent.INSTALL_SUCCEEDED -> UpdatePhase.UPDATED
            UpdateEvent.INSTALL_FAILED, UpdateEvent.RESET -> UpdatePhase.FAILED
            else -> null
        }
        UpdatePhase.WAITING_FOR_USER -> when (event) {
            UpdateEvent.INSTALL_SUCCEEDED -> UpdatePhase.UPDATED
            UpdateEvent.INSTALL_FAILED, UpdateEvent.RESET -> UpdatePhase.FAILED
            else -> null
        }
    }

    fun serverStatus(phase: UpdatePhase): String? = when (phase) {
        UpdatePhase.IDLE -> null
        UpdatePhase.CHECKING -> "checking"
        UpdatePhase.DOWNLOADING -> "downloading"
        UpdatePhase.VERIFYING -> "verifying"
        UpdatePhase.INSTALLING -> "installing"
        UpdatePhase.WAITING_FOR_USER -> "waiting"
        UpdatePhase.UPDATED -> "updated"
        UpdatePhase.FAILED -> "failed"
    }
}

enum class InstallGateDecision {
    PROCEED,
    WAIT_CHAT_OPEN,
    WAIT_CALL_ACTIVE,
    WAIT_PREFERRED_QUIET
}

object UpdateInstallGate {
    data class InstallGateContext(
        val chatOpen: Boolean,
        val callActive: Boolean,
        val screenInteractive: Boolean,
        val keyguardLocked: Boolean,
        val lockOverlayActive: Boolean,
        val waitedMs: Long,
        val preferQuietMs: Long = 60_000L
    )

    fun decide(context: InstallGateContext): InstallGateDecision {
        if (context.chatOpen) return InstallGateDecision.WAIT_CHAT_OPEN
        if (context.callActive) return InstallGateDecision.WAIT_CALL_ACTIVE
        val quiet = !context.screenInteractive || context.keyguardLocked || context.lockOverlayActive
        if (quiet) return InstallGateDecision.PROCEED
        if (context.waitedMs >= context.preferQuietMs) return InstallGateDecision.PROCEED
        return InstallGateDecision.WAIT_PREFERRED_QUIET
    }
}

enum class UpdatePendingStep {
    NONE,
    NOTIFY_TAP,
    TIMEOUT
}

/** Job 45: rules for a committed install session that has not produced a result yet. */
object UpdatePendingPolicy {
    const val PLAY_PROTECT_NOTICE_MS = 60_000L
    const val SESSION_TIMEOUT_MS = 3L * 60L * 60L * 1000L
    const val PLAY_PROTECT_DETAIL = "The phone needs a tap: Google Play Protect is asking to scan the app"
    const val QUIET_WAIT_DETAIL = "Waiting for a quiet moment"

    fun nextStep(committedAtMs: Long, nowMs: Long, tapNotified: Boolean): UpdatePendingStep {
        if (committedAtMs <= 0L) return UpdatePendingStep.NONE
        val elapsed = nowMs - committedAtMs
        if (elapsed < 0L) return UpdatePendingStep.NONE
        if (elapsed >= SESSION_TIMEOUT_MS) return UpdatePendingStep.TIMEOUT
        if (elapsed >= PLAY_PROTECT_NOTICE_MS && !tapNotified) return UpdatePendingStep.NOTIFY_TAP
        return UpdatePendingStep.NONE
    }
}

object UpdateInstallResultPolicy {
    const val STATUS_BLOCKED = 2
    const val STATUS_ABORTED = 3
    const val STATUS_INVALID = 4
    const val STATUS_CONFLICT = 5
    const val STATUS_STORAGE = 6
    const val STATUS_INCOMPATIBLE = 7
    const val STATUS_TIMEOUT = 8

    /** Plain reason shown on the dashboard for an installer failure status. */
    fun failureReason(status: Int, message: String?): String = when (status) {
        STATUS_BLOCKED -> "The install was blocked on the phone (Google Play Protect or the installer declined it)"
        STATUS_ABORTED -> "The install was declined on the phone (Don't install app)"
        STATUS_INVALID -> "The downloaded update file is not valid"
        STATUS_CONFLICT -> "The install could not continue because of a package conflict on the phone"
        STATUS_STORAGE -> "The install failed: not enough storage on the phone"
        STATUS_INCOMPATIBLE -> "The install failed: the update is not compatible with this phone"
        STATUS_TIMEOUT -> "The install timed out on the phone"
        else -> {
            val extra = message?.trim()?.takeIf { it.isNotEmpty() }
            if (extra == null) "The installer failed on the phone (status $status)"
            else "The installer failed on the phone: $extra"
        }
    }

    fun timeoutReason(): String = "The update timed out waiting for the installer or Google Play Protect"
}

object UpdateInstallScreenPolicy {
    val INSTALLER_PACKAGES: Set<String> = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    private val INSTALL_CLASS_MARKERS = listOf(
        "installstart",
        "packageinstalleractivity",
        "installinstalling",
        "installpending",
        "installsuccess",
        "installpermission",
        "installupdate"
    )

    private val INSTALL_TEXT_MARKERS = listOf(
        "install",
        "update",
        "instalar",
        "actualizar"
    )

    val PLAY_PROTECT_PACKAGES: Set<String> = INSTALLER_PACKAGES + setOf(
        "com.google.android.gms",
        "com.android.vending"
    )

    private val PLAY_PROTECT_MARKERS = listOf(
        "app scan recommended",
        "play protect hasn't seen this app",
        "play protect has not seen this app",
        "scan app",
        "don't install app",
        "se recomienda analizar",
        "proteccion de play",
        "analizar aplicacion",
        "no instalar aplicacion"
    )

    private val DENIED_TEXT_MARKERS = listOf(
        "uninstall",
        "desinstalar",
        "remove app",
        "quitar app",
        "app info",
        "application info",
        "informacion de la app",
        "información de la app",
        "informacion de aplicacion",
        "información de aplicación"
    )

    fun isAllowedInstallerScreen(
        promptActive: Boolean,
        packageName: String?,
        className: String?,
        texts: List<String>,
        ourPackage: String,
        appLabels: List<String>
    ): Boolean {
        if (!promptActive) return false
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty() || pkg !in INSTALLER_PACKAGES) return false
        val normalizedClass = normalize(className.orEmpty())
        val normalizedTexts = texts.map { normalize(it) }.filter { it.isNotEmpty() }
        if (normalizedTexts.any { text -> DENIED_TEXT_MARKERS.any { text.contains(it) } }) return false
        if (normalizedClass.contains("uninstall") || normalizedClass.contains("installedappdetails")) return false
        val markers = buildList {
            add(normalize(ourPackage))
            addAll(appLabels.map { normalize(it) })
        }.filter { it.isNotEmpty() }
        val mentionsUs = markers.any { marker ->
            normalizedClass.contains(marker) || normalizedTexts.any { it.contains(marker) }
        }
        if (!mentionsUs) return false
        val classIsInstall = INSTALL_CLASS_MARKERS.any { normalizedClass.contains(it) }
        val textIsInstall = normalizedTexts.any { text -> INSTALL_TEXT_MARKERS.any { text.contains(it) } }
        return classIsInstall || textIsInstall
    }

    fun isPlayProtectDialog(
        promptActive: Boolean,
        packageName: String?,
        texts: List<String>
    ): Boolean {
        if (!promptActive) return false
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty() || pkg !in PLAY_PROTECT_PACKAGES) return false
        val normalizedTexts = texts.map { normalize(it) }.filter { it.isNotEmpty() }
        return normalizedTexts.any { text -> PLAY_PROTECT_MARKERS.any { text.contains(it) } }
    }

    /** Allow either our installer confirmation screen or Google Play Protect's scan question. */
    fun isAllowedUpdateScreen(
        promptActive: Boolean,
        packageName: String?,
        className: String?,
        texts: List<String>,
        ourPackage: String,
        appLabels: List<String>
    ): Boolean =
        isAllowedInstallerScreen(promptActive, packageName, className, texts, ourPackage, appLabels)
        || isPlayProtectDialog(promptActive, packageName, texts)

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT)
            .replace('á', 'a')
            .replace('é', 'e')
            .replace('í', 'i')
            .replace('ó', 'o')
            .replace('ú', 'u')
            .replace('\'', ' ')
}
