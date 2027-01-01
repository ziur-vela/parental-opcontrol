// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

data class TvGuardDecision(
    val closeAndShowHome: Boolean,
    val reason: String,
    /** Google's Home covered the settings screens the parent is using: bring those back instead. */
    val returnToSettings: Boolean = false
)

data class TvGuardInput(
    val packageName: String?,
    val ourPackage: String,
    val tvMode: Boolean,
    val enrolled: Boolean,
    val crashGuardActive: Boolean,
    val mainScreenActive: Boolean = false,
    val settingsPermitUntilMs: Long,
    val nowMs: Long,
    val homeApps: Set<String> = emptySet(),
    val imePackages: Set<String> = emptySet(),
    val homeLauncherPackages: Set<String> = emptySet(),
    /** Class of the window on screen, when known. */
    val windowClass: String? = null,
    /** The parent was in the TV settings (or a Google PIN window) a moment ago. */
    val cameFromSettings: Boolean = false
)

/**
 * TV settings guard. While the TV is under a family and the parent area has not granted a
 * settings permit, settings, installers, uninstallers, the Play Store and foreign launchers
 * are closed and Home is shown. The keyboard, system UI, permission dialogs, Google sign-in
 * and Cast stay available so allowed apps keep working.
 */
object TvSettingsGuard {
    const val SETTINGS_PERMIT_MS = 10 * 60 * 1000L

    val SETTINGS_PACKAGES = setOf(
        "com.android.tv.settings",
        "com.android.settings",
        "com.google.android.tv.settings",
        "com.android.settings.intelligence",
        "com.android.tv.settings.partnercustomizer"
    )

    val INSTALLER_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.managedprovisioning",
        "com.google.android.apps.nbu.files"
    )

    val PLAY_STORE_PACKAGES = setOf(
        "com.android.vending",
        "com.google.android.finsky"
    )

    val KNOWN_TV_LAUNCHERS = setOf(
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.android.tv.launcher",
        "com.google.android.leanbacklauncher",
        "com.google.android.leanbacklauncher.recommendations",
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher"
    )

    /**
     * Google TV shows its account and profile PIN windows from its own launcher app. With a parent's
     * settings permit those stay open; only the launcher's Home screens are still closed.
     */
    const val GOOGLE_TV_LAUNCHER = "com.google.android.apps.tv.launcherx"

    fun isGoogleHomeScreen(windowClass: String?): Boolean {
        val name = windowClass?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return name.startsWith("$GOOGLE_TV_LAUNCHER.home.") || name.startsWith("$GOOGLE_TV_LAUNCHER.dashboard.")
    }

    /**
     * A Google window that can be opened by itself. The profile chooser is not one: it also shows up alone,
     * for example after this app updates, and then the TV must go back to Home.
     */
    private fun isGoogleParentWindow(windowClass: String?): Boolean {
        val name = windowClass?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return name.isNotEmpty() && !isGoogleHomeScreen(name) && !name.startsWith("$GOOGLE_TV_LAUNCHER.profile.chooser.")
    }

    /** Packages that must keep working: system UI, permission dialogs, sign-in and Cast. */
    val ALWAYS_ALLOWED_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.apps.mediashell",
        "com.google.android.apps.cast",
        "com.google.android.backdrop",
        "com.google.android.tv.remote.service",
        "com.google.android.inputmethod.latin",
        "com.google.android.inputmethod.leanback",
        "com.android.inputmethod.latin"
    )

    val METHOD_FALLBACK_IMES = setOf(
        "com.google.android.inputmethod.latin",
        "com.google.android.inputmethod.leanback",
        "com.android.inputmethod.latin"
    )

    private val ALWAYS_ALLOWED_PREFIXES = listOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.apps.mediashell",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    fun decide(input: TvGuardInput): TvGuardDecision {
        val pkg = input.packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (!input.tvMode) return allow("not-tv")
        if (pkg.isEmpty()) return allow("no-package")
        if (pkg == input.ourPackage.trim().lowercase(Locale.ROOT)) return allow("our-package")
        if (!input.enrolled) return allow("not-connected")
        if (input.crashGuardActive) return allow("crash-guard")
        if (!input.mainScreenActive) return allow("not-main-screen")
        if (pkg in input.homeApps.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }) return allow("app-on-home")
        if (isAlwaysAllowed(pkg, input.imePackages)) return allow("system-keeps-working")

        val permitActive = input.settingsPermitUntilMs > input.nowMs
        if (pkg in SETTINGS_PACKAGES) {
            return if (permitActive) allow("settings-permit") else close("settings")
        }
        if (permitActive && pkg in INSTALLER_PACKAGES) return allow("settings-permit-installer")
        if (pkg in INSTALLER_PACKAGES) return close("installer")
        if (pkg in PLAY_STORE_PACKAGES) return close("play-store")
        if (permitActive && pkg == GOOGLE_TV_LAUNCHER) {
            if (input.cameFromSettings || isGoogleParentWindow(input.windowClass)) {
                if (!isGoogleHomeScreen(input.windowClass)) return allow("settings-permit-google-window")
            }
            if (input.cameFromSettings) return TvGuardDecision(true, "google-home-over-settings", returnToSettings = true)
        }
        if (isLauncher(pkg, input.homeLauncherPackages)) {
            return if (pkg == input.ourPackage.trim().lowercase(Locale.ROOT)) allow("our-launcher") else close("other-launcher")
        }
        return allow("not-guarded")
    }

    fun isAlwaysAllowed(pkg: String, imePackages: Set<String>): Boolean {
        if (pkg in ALWAYS_ALLOWED_PACKAGES) return true
        if (imePackages.any { it.equals(pkg, ignoreCase = true) }) return true
        return ALWAYS_ALLOWED_PREFIXES.any { pkg == it || pkg.startsWith("$it.") }
    }

    fun isLauncher(pkg: String, homeLauncherPackages: Set<String>): Boolean =
        pkg in KNOWN_TV_LAUNCHERS || homeLauncherPackages.any { it.equals(pkg, ignoreCase = true) }

    private fun allow(reason: String) = TvGuardDecision(false, reason)
    private fun close(reason: String) = TvGuardDecision(true, reason)
}
