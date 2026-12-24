// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.RemovalScreen
import net.opcontrol.parental.core.TamperGuard
import org.junit.Assert.assertEquals
import org.junit.Test

class TamperGuardTest {
    private val ourPackage = "net.opcontrol.parental"
    private val labels = listOf("Parental OpControl")

    @Test
    fun settings_app_info_page_for_our_app_is_detected() {
        val screen = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.applications.installed.AppInfoDashboardFragment",
            listOf("App info", "Parental OpControl"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.APP_INFO, screen)
    }

    @Test
    fun package_installer_uninstall_dialog_for_our_app_is_detected() {
        val screen = TamperGuard.detect(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller.UninstallerActivity",
            listOf("Uninstall Parental OpControl?", "Do you want to uninstall this app?"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.UNINSTALL, screen)
    }

    @Test
    fun settings_uninstall_text_with_our_app_is_detected() {
        val screen = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.SubSettings",
            listOf("Parental OpControl", "Uninstall"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.UNINSTALL, screen)
    }

    @Test
    fun settings_app_list_mentioning_our_app_is_not_blocked() {
        val screen = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.Settings\$ManageApplicationsActivity",
            listOf("Apps", "Parental OpControl", "Chrome", "Camera"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.NONE, screen)
    }

    @Test
    fun settings_page_for_another_app_is_not_blocked() {
        val screen = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.applications.installed.AppInfoDashboardFragment",
            listOf("App info", "Chrome"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.NONE, screen)
    }

    @Test
    fun non_settings_package_with_our_name_is_not_blocked() {
        val screen = TamperGuard.detect(
            "com.example.notes",
            "com.example.notes.MainActivity",
            listOf("Parental OpControl", "Uninstall app"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.NONE, screen)
    }

    @Test
    fun spanish_app_info_and_uninstall_are_detected() {
        val info = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.SubSettings",
            listOf("Información de la app", "Parental OpControl"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.APP_INFO, info)
        val uninstall = TamperGuard.detect(
            "com.android.packageinstaller",
            "com.android.packageinstaller.UninstallerActivity",
            listOf("¿Desinstalar Parental OpControl?"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.UNINSTALL, uninstall)
    }

    @Test
    fun the_app_info_page_with_its_uninstall_button_stays_open_only_during_setup() {
        val page = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.spa.SpaActivity",
            listOf("App info", "Parental OpControl", "Open", "Uninstall", "Force stop", "Permissions", "Location"),
            ourPackage,
            labels
        )
        assertEquals(RemovalScreen.UNINSTALL, page)
        assertEquals(RemovalScreen.NONE, TamperGuard.effective(page, "com.android.settings", false))
        assertEquals(RemovalScreen.UNINSTALL, TamperGuard.effective(page, "com.android.settings", true))
        assertEquals(
            RemovalScreen.NONE,
            TamperGuard.effective(RemovalScreen.LOCATION_PERMISSION, "com.google.android.permissioncontroller", false)
        )
    }

    @Test
    fun the_real_uninstall_dialog_is_guarded_even_during_setup() {
        assertEquals(
            RemovalScreen.UNINSTALL,
            TamperGuard.effective(RemovalScreen.UNINSTALL, "com.google.android.packageinstaller", false)
        )
    }
}
