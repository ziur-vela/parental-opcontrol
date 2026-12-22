// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.NeverBlocked
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeverBlockedTest {
    private val ourPackage = "net.opcontrol.parental"

    @Test
    fun our_app_is_never_blocked() {
        assertTrue(NeverBlocked.isNeverBlocked(ourPackage, ourPackage))
    }

    @Test
    fun dialer_and_in_call_packages_are_never_blocked() {
        assertTrue(NeverBlocked.isNeverBlocked("com.android.dialer", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.google.android.dialer", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.server.telecom", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.incallui", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.emergency", ourPackage))
    }

    @Test
    fun dynamic_default_dialer_and_ime_and_launcher_are_never_blocked() {
        assertTrue(NeverBlocked.isNeverBlocked("com.oem.dialer", ourPackage, dynamicPhonePackages = setOf("com.oem.dialer")))
        assertTrue(NeverBlocked.isNeverBlocked("com.oem.home", ourPackage, homePackages = setOf("com.oem.home")))
        assertTrue(NeverBlocked.isNeverBlocked("com.oem.keyboard", ourPackage, imePackages = setOf("com.oem.keyboard")))
    }

    @Test
    fun system_ui_known_launchers_known_ime_and_setup_dialogs_are_never_blocked() {
        assertTrue(NeverBlocked.isNeverBlocked("com.android.systemui", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.launcher3", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.google.android.apps.nexuslauncher", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.google.android.inputmethod.latin", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.permissioncontroller", ourPackage))
        assertTrue(NeverBlocked.isNeverBlocked("com.android.packageinstaller", ourPackage))
    }

    @Test
    fun regular_apps_are_not_on_the_never_blocked_list() {
        assertFalse(NeverBlocked.isNeverBlocked("com.example.game", ourPackage))
        assertFalse(NeverBlocked.isNeverBlocked("com.android.settings", ourPackage))
        assertFalse(NeverBlocked.isNeverBlocked("com.android.chrome", ourPackage))
        assertFalse(NeverBlocked.isNeverBlocked("", ourPackage))
    }
}
