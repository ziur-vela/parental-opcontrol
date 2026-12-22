// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class CallStatus {
    IDLE,
    RINGING,
    OFFHOOK
}

fun interface CallStateSource {
    fun read(): CallStatus
}

/** Testable holder for the current call state; fed by a real or fake call-state source. */
class CallStateTracker(private val source: CallStateSource) {
    private var status: CallStatus = CallStatus.IDLE

    @Synchronized
    fun refresh(): CallStatus {
        status = try { source.read() } catch (_: Exception) { CallStatus.IDLE }
        return status
    }

    @Synchronized
    fun update(newStatus: CallStatus) {
        status = newStatus
    }

    @Synchronized
    fun status(): CallStatus = status

    @Synchronized
    fun hasActiveCall(): Boolean = status != CallStatus.IDLE
}

object CallLockPolicy {
    val DIALER_AND_IN_CALL_PACKAGES: Set<String> = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "org.lineageos.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.emergency",
        "com.google.android.emergency",
        "com.google.android.dialer.support"
    )

    fun isDialerOrInCallUi(foregroundPackage: String?, dynamicPhonePackages: Set<String> = emptySet()): Boolean {
        val pkg = foregroundPackage?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        return DIALER_AND_IN_CALL_PACKAGES.any { it.equals(pkg, ignoreCase = true) } ||
            dynamicPhonePackages.any { it.equals(pkg, ignoreCase = true) }
    }

    fun shouldStepAside(
        callStatus: CallStatus,
        foregroundPackage: String?,
        dynamicPhonePackages: Set<String> = emptySet()
    ): Boolean = callStatus != CallStatus.IDLE || isDialerOrInCallUi(foregroundPackage, dynamicPhonePackages)
}
