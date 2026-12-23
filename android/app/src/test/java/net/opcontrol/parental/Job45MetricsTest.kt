// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.MetricsPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job45MetricsTest {
    @Test
    fun battery_percent_and_state_match_the_contract() {
        assertEquals(80, MetricsPolicy.batteryPercent(80, 100))
        assertEquals(50, MetricsPolicy.batteryPercent(50, 100))
        assertEquals(null, MetricsPolicy.batteryPercent(-1, 100))
        assertEquals(null, MetricsPolicy.batteryPercent(50, 0))
        assertEquals(MetricsPolicy.BATTERY_STATE_NO_BATTERY, MetricsPolicy.batteryState(null, plugged = false, status = 1))
        assertEquals(MetricsPolicy.BATTERY_STATE_ON_BATTERY, MetricsPolicy.batteryState(50, plugged = false, status = 2))
        assertEquals(MetricsPolicy.BATTERY_STATE_CHARGING,
            MetricsPolicy.batteryState(50, plugged = true, status = MetricsPolicy.BATTERY_STATUS_CHARGING))
        assertEquals(MetricsPolicy.BATTERY_STATE_PLUGGED_IN_FULL, MetricsPolicy.batteryState(100, plugged = true, status = 5))
    }

    @Test
    fun connection_type_reports_wifi_mobile_or_none() {
        assertEquals("none", MetricsPolicy.connectionType(connected = false, wifi = false, mobile = false))
        assertEquals("wifi", MetricsPolicy.connectionType(connected = true, wifi = true, mobile = false))
        assertEquals("mobile", MetricsPolicy.connectionType(connected = true, wifi = false, mobile = true))
        assertEquals("wifi", MetricsPolicy.connectionType(connected = true, wifi = true, mobile = true))
    }

    @Test
    fun fast_interval_only_when_screen_is_on_and_normal_is_five_minutes() {
        assertTrue(MetricsPolicy.isDue(nowMs = 1_000L, lastSentMs = 0L, fastMode = false, screenInteractive = false))
        assertFalse(MetricsPolicy.isDue(nowMs = 129_000L, lastSentMs = 100_000L, fastMode = true, screenInteractive = true))
        assertTrue(MetricsPolicy.isDue(nowMs = 130_000L, lastSentMs = 100_000L, fastMode = true, screenInteractive = true))
        // Screen off ignores the fast mode and keeps the normal low rate.
        assertFalse(MetricsPolicy.isDue(nowMs = 350_000L, lastSentMs = 100_000L, fastMode = true, screenInteractive = false))
        assertTrue(MetricsPolicy.isDue(nowMs = 400_000L, lastSentMs = 100_000L, fastMode = true, screenInteractive = false))
        assertEquals(MetricsPolicy.NORMAL_INTERVAL_MS, MetricsPolicy.intervalMs(fastMode = true, screenInteractive = false))
        assertEquals(MetricsPolicy.FAST_INTERVAL_MS, MetricsPolicy.intervalMs(fastMode = true, screenInteractive = true))
    }

    @Test
    fun android_wiring_reports_metrics_and_handles_mode_changes() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val connection = File(root, "java/net/opcontrol/parental/service/ConnectionService.kt").readText()
        assertTrue(connection.contains("MetricsModeChanged"))
        assertTrue(connection.contains("ReportMetrics"))
        assertTrue(connection.contains("maybeReportMetrics"))
        val reporter = File(root, "java/net/opcontrol/parental/sync/MetricsReporter.kt").readText()
        assertTrue(reporter.contains("cpuAvailable = false"))
        assertTrue(reporter.contains("BATTERY_PROPERTY_CAPACITY"))
        assertTrue(reporter.contains("StatFs"))
        assertTrue(reporter.contains("TRANSPORT_CELLULAR"))
    }
}
