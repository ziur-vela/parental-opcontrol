// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.PowerCommandPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job45PowerTest {
    @Test
    fun android_only_supports_screen_off_and_answers_other_actions() {
        assertNull(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_SCREEN_OFF))
        assertNotNull(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_RESTART))
        assertNotNull(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_SLEEP))
        assertNotNull(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_POWER_OFF))
        assertNotNull(PowerCommandPolicy.unsupportedReason(99))
        assertTrue(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_RESTART)!!.contains("Restart"))
        assertTrue(PowerCommandPolicy.unsupportedReason(PowerCommandPolicy.ACTION_POWER_OFF)!!.contains("Shutting down"))
    }

    @Test
    fun android_power_wiring_and_device_admin_force_lock() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val connection = File(root, "java/net/opcontrol/parental/service/ConnectionService.kt").readText()
        assertTrue(connection.contains("DeviceHubMethods.PowerCommand"))
        assertTrue(connection.contains("DeviceHubMethods.PowerCancel"))
        assertTrue(connection.contains("ReportPowerResult"))
        assertTrue(connection.contains("lockNow()"))
        assertTrue(connection.contains("GLOBAL_ACTION_LOCK_SCREEN"))
        val xml = File(root, "res/xml/device_admin.xml").readText()
        assertTrue(xml.contains("force-lock"))
        val methods = File(root, "java/net/opcontrol/parental/storage/DeviceHubMethods.kt").readText()
        assertTrue(methods.contains("PowerCommand"))
        assertTrue(methods.contains("PowerCancel"))
        assertTrue(methods.contains("ReportPowerResult"))
    }
}
