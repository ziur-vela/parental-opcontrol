// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.core.LockTimerPolicy
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class LockOverlayPolicyTest {
    private val phonePackages = setOf("org.lineageos.dialer", "com.android.incallui")
    private val state = DeviceStateDto(
        appRules = listOf(
            AppRuleDto(
                id = UUID.randomUUID().toString(),
                appIdentity = "android:com.example.school",
                displayName = "School",
                alwaysAllowed = true
            )
        )
    )

    @Test
    fun phone_packages_are_always_allowed() {
        assertTrue(LockOverlayPolicy.isAllowedPackage("org.lineageos.dialer", "net.opcontrol.parental", false, phonePackages, state))
        assertTrue(LockOverlayPolicy.isAllowedPackage("com.android.incallui", "net.opcontrol.parental", false, phonePackages, state))
        assertTrue(LockOverlayPolicy.isAllowedPackage("com.android.emergency", "net.opcontrol.parental", false, phonePackages, state))
    }

    @Test
    fun own_app_is_allowed_only_when_its_activity_is_visible() {
        assertTrue(LockOverlayPolicy.isAllowedPackage("net.opcontrol.parental", "net.opcontrol.parental", true, phonePackages, state))
        assertFalse(LockOverlayPolicy.isAllowedPackage("net.opcontrol.parental", "net.opcontrol.parental", false, phonePackages, state))
    }

    @Test
    fun always_allowed_app_rule_is_respected_and_other_apps_are_blocked() {
        assertTrue(LockOverlayPolicy.isAllowedPackage("com.example.school", "net.opcontrol.parental", false, phonePackages, state))
        assertFalse(LockOverlayPolicy.isAllowedPackage("com.example.game", "net.opcontrol.parental", false, phonePackages, state))
        assertFalse(LockOverlayPolicy.isAllowedPackage("com.example.school", "net.opcontrol.parental", false, phonePackages, null))
    }

    @Test
    fun warning_windows_match_windows_timer_policy() {
        assertTrue(LockTimerPolicy.isWarningDue(5 * 60, 5))
        assertTrue(LockTimerPolicy.isWarningDue(4 * 60 + 1, 5))
        assertFalse(LockTimerPolicy.isWarningDue(4 * 60, 5))
        assertTrue(LockTimerPolicy.isWarningDue(60, 1))
        assertTrue(LockTimerPolicy.isWarningDue(1, 1))
        assertFalse(LockTimerPolicy.isWarningDue(0, 1))
        assertFalse(LockTimerPolicy.isWarningDue(6 * 60, 5))
    }
}
