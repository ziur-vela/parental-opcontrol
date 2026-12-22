// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

enum class EnforcementMode {
    BLOCKED_APP,
    TIME_LIMIT,
    TAMPER_PAGE,
    FULL_LOCK
}

data class EnforcementSnapshot(
    val nowMs: Long,
    val fullLockVisible: Boolean = false,
    val foregroundPackage: String? = null,
    val blockedPackage: String? = null,
    val blockedReason: AppBlockReason? = null,
    val tamperScreen: RemovalScreen = RemovalScreen.NONE,
    val forceStopEnabled: Boolean = true,
    val deviceOwner: Boolean = false,
    val mediaControlAvailable: Boolean = false,
    val ourPackage: String = "net.opcontrol.parental",
    val neverBlocked: (String) -> Boolean = { false },
    val stillBlocked: (String) -> Boolean = { false }
)

data class EnforcementActions(
    val blockedMode: EnforcementMode? = null,
    val blockedPackage: String? = null,
    val leaveBlockedApp: Boolean = false,
    val requestAudioFocus: Boolean = false,
    val pauseBlockedMedia: String? = null,
    val pauseAllMedia: Boolean = false,
    val showBlockedNotification: Boolean = false,
    val showBriefOverlay: Boolean = false,
    val startForceStop: String? = null,
    val suspendPackages: Set<String> = emptySet(),
    val unsuspendPackages: Set<String> = emptySet(),
    val tamperBack: Boolean = false,
    val tamperHome: Boolean = false,
    val tamperNotification: Boolean = false,
    val tamperBriefOverlay: Boolean = false,
    val tamperFallbackOverlay: Boolean = false
) {
    val hasAny: Boolean
        get() = leaveBlockedApp || requestAudioFocus || pauseBlockedMedia != null || pauseAllMedia ||
            showBlockedNotification || showBriefOverlay || startForceStop != null ||
            suspendPackages.isNotEmpty() || unsuspendPackages.isNotEmpty() || tamperBack ||
            tamperHome || tamperNotification || tamperBriefOverlay || tamperFallbackOverlay
}

/**
 * Pure decision engine that turns the current device state into enforcement
 * actions. The Android service executes the returned actions with real
 * accessibility, audio and media controllers; unit tests use fakes.
 */
class BlockEnforcementEngine(
    private val debounceMs: Long = 2_000L,
    private val forceStopCooldownMs: Long = 60_000L,
    private val tamperMaxBacks: Int = 4,
    private val tamperBackIntervalMs: Long = 400L
) {
    private val lastTriggerByPackage = HashMap<String, Long>()
    private val lastForceStopByPackage = HashMap<String, Long>()
    private val suspendedPackages = LinkedHashSet<String>()
    private var activeBlockedPackage: String? = null
    private var fullLockAnnounced = false
    private var tamperActive = false
    private var tamperBacks = 0
    private var lastTamperBackMs = Long.MIN_VALUE
    private var tamperFallback = false

    fun evaluate(snapshot: EnforcementSnapshot): EnforcementActions {
        var actions = EnforcementActions()

        if (snapshot.fullLockVisible && !fullLockAnnounced) {
            fullLockAnnounced = true
            actions = actions.copy(
                requestAudioFocus = true,
                pauseAllMedia = snapshot.mediaControlAvailable
            )
        } else if (!snapshot.fullLockVisible) {
            fullLockAnnounced = false
        }

        actions = reconcileSuspension(snapshot, actions)

        if (snapshot.tamperScreen != RemovalScreen.NONE) {
            return evaluateTamper(snapshot, actions)
        }
        if (tamperActive) {
            tamperActive = false
            tamperBacks = 0
            tamperFallback = false
            actions = actions.copy(tamperHome = true, tamperBriefOverlay = true)
        } else {
            tamperFallback = false
        }

        val blocked = snapshot.blockedPackage?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (blocked == null) {
            activeBlockedPackage = null
            return actions
        }

        val mode = if (snapshot.blockedReason == AppBlockReason.TIME_LIMIT) {
            EnforcementMode.TIME_LIMIT
        } else {
            EnforcementMode.BLOCKED_APP
        }
        val previousTrigger = lastTriggerByPackage[blocked]
        val debounced = previousTrigger != null && snapshot.nowMs - previousTrigger < debounceMs
        val newEntry = activeBlockedPackage != blocked
        if (!newEntry || debounced) return actions

        activeBlockedPackage = blocked
        lastTriggerByPackage[blocked] = snapshot.nowMs
        var forceStop: String? = null
        if (!snapshot.deviceOwner && snapshot.forceStopEnabled &&
            ForceStopTargetPolicy.canForceStop(blocked, snapshot.ourPackage, snapshot.neverBlocked)
        ) {
            val lastForce = lastForceStopByPackage[blocked]
            if (lastForce == null || snapshot.nowMs - lastForce >= forceStopCooldownMs) {
                lastForceStopByPackage[blocked] = snapshot.nowMs
                forceStop = blocked
            }
        }
        return actions.copy(
            blockedMode = mode,
            blockedPackage = blocked,
            leaveBlockedApp = !snapshot.deviceOwner,
            requestAudioFocus = true,
            pauseBlockedMedia = if (snapshot.mediaControlAvailable) blocked else null,
            showBlockedNotification = true,
            showBriefOverlay = true,
            startForceStop = forceStop
        )
    }

    private fun reconcileSuspension(snapshot: EnforcementSnapshot, actions: EnforcementActions): EnforcementActions {
        if (!snapshot.deviceOwner) {
            if (suspendedPackages.isEmpty()) return actions
            val unsuspend = suspendedPackages.toSet()
            suspendedPackages.clear()
            return actions.copy(unsuspendPackages = unsuspend)
        }
        val blocked = snapshot.blockedPackage?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val suspend = LinkedHashSet<String>()
        if (blocked != null && ForceStopTargetPolicy.canForceStop(blocked, snapshot.ourPackage, snapshot.neverBlocked)) {
            if (suspendedPackages.add(blocked)) suspend.add(blocked)
        }
        val unsuspend = suspendedPackages.filter { pkg ->
            pkg != blocked && !snapshot.stillBlocked(pkg)
        }.toSet()
        suspendedPackages.removeAll(unsuspend)
        return actions.copy(suspendPackages = suspend, unsuspendPackages = unsuspend)
    }

    private fun evaluateTamper(snapshot: EnforcementSnapshot, actions: EnforcementActions): EnforcementActions {
        var result = actions
        if (!tamperActive) {
            tamperActive = true
            tamperBacks = 0
            lastTamperBackMs = Long.MIN_VALUE
            tamperFallback = false
            result = result.copy(tamperNotification = true)
        }
        if (!tamperFallback) {
            if (tamperBacks < tamperMaxBacks) {
                if (lastTamperBackMs == Long.MIN_VALUE ||
                    snapshot.nowMs - lastTamperBackMs >= tamperBackIntervalMs
                ) {
                    lastTamperBackMs = snapshot.nowMs
                    tamperBacks++
                    result = result.copy(tamperBack = true)
                }
            } else {
                tamperFallback = true
                result = result.copy(tamperHome = true, tamperFallbackOverlay = true)
            }
        } else {
            result = result.copy(tamperFallbackOverlay = true)
        }
        return result
    }

    fun isBlockedActive(packageName: String): Boolean =
        activeBlockedPackage == packageName.trim().lowercase(Locale.ROOT)

    fun tamperActive(): Boolean = tamperActive

    fun suspendedPackages(): Set<String> = suspendedPackages.toSet()

    fun reset() {
        lastTriggerByPackage.clear()
        lastForceStopByPackage.clear()
        activeBlockedPackage = null
        fullLockAnnounced = false
        tamperActive = false
        tamperBacks = 0
        lastTamperBackMs = Long.MIN_VALUE
        tamperFallback = false
    }

    fun resetDebounce() {
        lastTriggerByPackage.clear()
        activeBlockedPackage = null
    }
}

object ForceStopTargetPolicy {
    val SETTINGS_PACKAGES: Set<String> = setOf(
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

    fun canForceStop(
        packageName: String?,
        ourPackage: String,
        neverBlocked: (String) -> Boolean = { false }
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (pkg.isEmpty()) return false
        if (pkg == ourPackage.trim().lowercase(Locale.ROOT)) return false
        if (pkg in SETTINGS_PACKAGES) return false
        if (neverBlocked(pkg)) return false
        return true
    }
}

object ForceStopUiPolicy {
    const val FORCE_STOP_RESOURCE_ID = "com.android.settings:id/force_stop_button"
    const val CONFIRM_RESOURCE_ID = "android:id/button1"

    private val FORCE_STOP_TEXTS = setOf(
        "force stop",
        "force stop app",
        "forzar detencion",
        "forzar cierre",
        "detener",
        "finalizar"
    )

    private val CONFIRM_TEXTS = setOf(
        "ok",
        "accept",
        "force stop",
        "aceptar",
        "forzar detencion",
        "forzar cierre",
        "detener",
        "finalizar"
    )

    fun isForceStopButton(resourceIdName: String?, text: String?): Boolean {
        val id = resourceIdName?.trim().orEmpty()
        if (id.equals(FORCE_STOP_RESOURCE_ID, ignoreCase = true) ||
            id.endsWith(":id/force_stop_button", ignoreCase = true)
        ) {
            return true
        }
        val normalized = normalize(text)
        return normalized.isNotEmpty() && normalized in FORCE_STOP_TEXTS
    }

    fun isConfirmButton(resourceIdName: String?, text: String?): Boolean {
        val id = resourceIdName?.trim().orEmpty()
        if (id.equals(CONFIRM_RESOURCE_ID, ignoreCase = true)) return true
        val normalized = normalize(text)
        return normalized.isNotEmpty() && normalized in CONFIRM_TEXTS
    }

    private fun normalize(value: String?): String =
        value.orEmpty().trim().lowercase(Locale.ROOT)
            .replace('á', 'a')
            .replace('é', 'e')
            .replace('í', 'i')
            .replace('ó', 'o')
            .replace('ú', 'u')
            .replace(Regex("\\s+"), " ")
}

object MediaPausePolicy {
    private val CALL_PACKAGES: Set<String> = buildSet {
        NeverBlocked.KNOWN_PHONE_PACKAGES.forEach { add(it.lowercase(Locale.ROOT)) }
        LockOverlayPolicy.KNOWN_PHONE_PACKAGES.forEach { add(it.lowercase(Locale.ROOT)) }
        add("com.android.server.telecom")
        add("com.android.incallui")
    }

    fun shouldPause(
        sessionPackage: String?,
        blockedPackage: String?,
        lockActive: Boolean,
        phonePackages: Set<String> = emptySet()
    ): Boolean {
        val pkg = sessionPackage?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        if (isCallPackage(pkg, phonePackages)) return false
        if (lockActive) return true
        val target = blockedPackage?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return target.isNotEmpty() && pkg == target
    }

    fun isCallPackage(packageName: String, phonePackages: Set<String> = emptySet()): Boolean {
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        if (pkg in CALL_PACKAGES) return true
        return phonePackages.any { it.trim().equals(pkg, ignoreCase = true) }
    }
}

/**
 * Tracks the short window while the app automates the Settings App info page
 * so the tamper guard and the blocking engine do not treat that visit as a
 * real tamper attempt or a blocked app launch.
 */
class AutomatedVisitGuard(private val timeoutMs: Long = 5_000L) {
    private var activePackage: String? = null
    private var untilMs: Long = Long.MIN_VALUE

    fun begin(packageName: String, nowMs: Long) {
        activePackage = packageName
        untilMs = nowMs + timeoutMs
    }

    fun end() {
        activePackage = null
        untilMs = Long.MIN_VALUE
    }

    fun isActive(nowMs: Long): Boolean {
        if (activePackage == null) return false
        if (nowMs > untilMs) {
            end()
            return false
        }
        return true
    }

    fun activePackage(nowMs: Long): String? =
        if (isActive(nowMs)) activePackage else null
}
