// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppUsageEntry
import net.opcontrol.parental.core.AppUsageVisibility
import net.opcontrol.parental.storage.AppDailyUsageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Job35bMostUsedTest {
    @Test
    fun per_app_list_excludes_launchers_systemui_own_app_and_device_rows() {
        assertTrue(AppUsageVisibility.isExcluded("android:com.android.launcher3"))
        assertTrue(AppUsageVisibility.isExcluded("android:org.lineageos.trebuchet"))
        assertTrue(AppUsageVisibility.isExcluded("android:com.android.systemui"))
        assertTrue(AppUsageVisibility.isExcluded("android:net.opcontrol.parental"))
        assertTrue(AppUsageVisibility.isExcluded("android:device"))
        assertTrue(AppUsageVisibility.isExcluded("android:automation"))
        assertTrue(AppUsageVisibility.isExcluded("android:com.example.home", launcherPackages = setOf("com.example.home")))
        assertTrue(AppUsageVisibility.isExcluded("android:com.vendor.phone", ownPackage = "com.vendor.phone"))
        // A child manually using Settings is still a real app; automated Settings visits
        // are relabeled to android:device before sampling.
        assertFalse(AppUsageVisibility.isExcluded("android:com.android.settings"))
        assertFalse(AppUsageVisibility.isExcluded("android:org.mozilla.firefox"))
    }

    @Test
    fun labels_prefer_rule_then_server_inventory_then_package_manager() {
        assertEquals(
            "Rule Name",
            AppUsageVisibility.resolveLabel("android:com.google.android.youtube", "YouTube from server", "Rule Name", "PM Label")
        )
        assertEquals(
            "Server Label",
            AppUsageVisibility.resolveLabel("android:com.example.app", "Server Label", null, "PM Label")
        )
        assertEquals(
            "PM Label",
            AppUsageVisibility.resolveLabel("android:com.example.app", null, null, "PM Label")
        )
        assertEquals(
            "com.example.app",
            AppUsageVisibility.resolveLabel("android:com.example.app", null, null, null)
        )
    }

    @Test
    fun visible_usages_drop_excluded_rows_and_show_friendly_labels() {
        val entries = listOf(
            AppUsageEntry("android:com.android.launcher3", "Launcher3", 12360),
            AppUsageEntry("android:com.android.systemui", "System UI", 300),
            AppUsageEntry("android:net.opcontrol.parental", "Parental OpControl", 120),
            AppUsageEntry("android:device", "Device", 60),
            AppUsageEntry("android:com.google.android.youtube", null, 1800, 60, false),
            AppUsageEntry("android:org.mozilla.firefox", "Firefox", 600)
        )
        val visible = AppUsageVisibility.visibleUsages(
            entries = entries,
            launcherPackages = setOf("com.android.launcher3"),
            ownPackage = "net.opcontrol.parental",
            ruleLabels = mapOf("android:com.google.android.youtube" to "YouTube"),
            packageLabel = { pkg -> if (pkg == "org.mozilla.firefox") "Firefox PM" else null }
        )
        assertEquals(2, visible.size)
        assertEquals("YouTube", visible.first { it.identity.contains("youtube") }.displayName)
        assertEquals("Firefox", visible.first { it.identity.contains("firefox") }.displayName)
        assertEquals(1800, visible.first { it.identity.contains("youtube") }.usedTodaySeconds)
        assertEquals(600, visible.first { it.identity.contains("firefox") }.usedTodaySeconds)
    }

    @Test
    fun server_usage_dto_reads_optional_display_name() {
        val dto = AppDailyUsageDto(
            identity = "android:com.google.android.youtube",
            usedTodaySeconds = 600,
            limitMinutes = 60,
            alwaysAllowed = false,
            displayName = "YouTube"
        )
        assertEquals("YouTube", dto.displayName)
        val old = AppDailyUsageDto("android:com.example", 10, null, true)
        assertEquals(null, old.displayName)
    }
}
