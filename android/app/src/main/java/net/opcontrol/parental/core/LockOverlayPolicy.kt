// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto

object LockOverlayPolicy {
    val KNOWN_PHONE_PACKAGES: Set<String> = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "org.lineageos.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.emergency"
    )

    fun isAllowedPackage(
        packageName: String?,
        ourPackage: String,
        mainActivityVisible: Boolean,
        phonePackages: Set<String>,
        state: DeviceStateDto?,
        imePackages: Set<String> = emptySet(),
        lockedChatVisible: Boolean = false
    ): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg.equals(ourPackage, ignoreCase = true)) return mainActivityVisible || lockedChatVisible
        if (phonePackages.any { it.equals(pkg, ignoreCase = true) }) return true
        if (KNOWN_PHONE_PACKAGES.any { it.equals(pkg, ignoreCase = true) }) return true
        if (imePackages.any { it.equals(pkg, ignoreCase = true) }) return true
        return PolicyRules.isAppAlwaysAllowed(state, "android:$pkg")
    }
}
