// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

object NeverBlocked {
    val KNOWN_PHONE_PACKAGES: Set<String> = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "org.lineageos.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.emergency",
        "com.google.android.emergency"
    )

    val SYSTEM_UI_PACKAGES: Set<String> = setOf(
        "com.android.systemui"
    )

    val KNOWN_HOME_PACKAGES: Set<String> = setOf(
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.apps.pixel.launcher",
        "org.lineageos.trebuchet",
        "com.android.launcher3.uioverrides"
    )

    val KNOWN_IME_PACKAGES: Set<String> = setOf(
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin"
    )

    val SETUP_PACKAGES: Set<String> = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

    fun isNeverBlocked(
        packageName: String?,
        ourPackage: String,
        dynamicPhonePackages: Set<String> = emptySet(),
        homePackages: Set<String> = emptySet(),
        imePackages: Set<String> = emptySet()
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg == ourPackage.trim().lowercase(Locale.ROOT)) return true
        return pkg in KNOWN_PHONE_PACKAGES
            || pkg in dynamicPhonePackages.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            || pkg in SYSTEM_UI_PACKAGES
            || pkg in KNOWN_HOME_PACKAGES
            || pkg in homePackages.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            || pkg in KNOWN_IME_PACKAGES
            || pkg in imePackages.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            || pkg in SETUP_PACKAGES
    }
}
