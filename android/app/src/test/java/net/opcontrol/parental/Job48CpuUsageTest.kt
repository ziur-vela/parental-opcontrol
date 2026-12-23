// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.core.CpuCoreIdle
import net.opcontrol.parental.core.CpuIdleCalculator
import net.opcontrol.parental.storage.DeviceMetricsDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job48CpuUsageTest {
    private val t0 = 1_000_000_000L
    private val window = 30_000_000L

    @Test
    fun busy_core_with_zero_delta_uses_frequency_and_next_sample() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(CpuCoreIdle(0, online = true, idleTotalUs = 5_000, freqKhz = 2_000_000))))
        // First zero delta with an active clock is not trusted yet.
        assertEquals(0, calc.sample(t0 + window, listOf(CpuCoreIdle(0, true, 5_000, 2_000_000))))
        // The next zero delta confirms a fully busy core.
        assertEquals(100, calc.sample(t0 + 2 * window, listOf(CpuCoreIdle(0, true, 5_000, 2_000_000))))
    }

    @Test
    fun sleeping_core_is_idle_and_a_wake_up_jump_is_clamped() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(CpuCoreIdle(0, true, 0, 0))))
        assertEquals(0, calc.sample(t0 + window, listOf(CpuCoreIdle(0, true, 0, 0))))
        // It wakes after sleeping for the whole previous window: delta > elapsed.
        assertEquals(0, calc.sample(t0 + 2 * window, listOf(CpuCoreIdle(0, true, 50_000_000, 1_800_000))))
        assertEquals(0, calc.sample(t0 + 3 * window, listOf(CpuCoreIdle(0, true, 50_000_000, 0))))
    }

    @Test
    fun sleeping_core_with_stale_active_frequency_is_not_counted_busy() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(CpuCoreIdle(0, true, 10_000, 1_200_000))))
        // First zero delta is cautious (idle).
        assertEquals(0, calc.sample(t0 + window, listOf(CpuCoreIdle(0, true, 10_000, 1_200_000))))
        // The big jump next sample proves it was asleep; clamp to the window.
        assertEquals(0, calc.sample(t0 + 2 * window, listOf(CpuCoreIdle(0, true, 40_000_000, 1_200_000))))
    }

    @Test
    fun offline_core_counts_as_idle() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(
            CpuCoreIdle(0, online = true, idleTotalUs = 1_000, freqKhz = 2_000_000),
            CpuCoreIdle(1, online = false, idleTotalUs = null, freqKhz = null)
        )))
        assertEquals(0, calc.sample(t0 + window, listOf(
            CpuCoreIdle(0, true, 1_000, 2_000_000),
            CpuCoreIdle(1, false, null, null)
        )))
        // One core confirmed busy, the offline core is idle: exactly half.
        assertEquals(50, calc.sample(t0 + 2 * window, listOf(
            CpuCoreIdle(0, true, 1_000, 2_000_000),
            CpuCoreIdle(1, false, null, null)
        )))
    }

    @Test
    fun idle_delta_math_matches_the_expected_busy_percentage() {
        val calc = CpuIdleCalculator()
        val baseline = (0..3).map { CpuCoreIdle(it, true, 1_000, 1_500_000) }
        assertNull(calc.sample(t0, baseline))
        // Each core was idle 10 s out of 30 s -> 66.7% busy overall.
        val next = (0..3).map { CpuCoreIdle(it, true, 1_000 + 10_000_000, 1_500_000) }
        assertEquals(67, calc.sample(t0 + window, next))
    }

    @Test
    fun clamp_and_counter_reset_never_exceed_the_window() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(CpuCoreIdle(0, true, 5_000, 1_000_000))))
        // Counter went backwards (core reset): treat as idle, never as negative idle.
        assertEquals(0, calc.sample(t0 + window, listOf(CpuCoreIdle(0, true, 4_000, 1_000_000))))
        // Delta larger than elapsed is clamped to elapsed (idle).
        assertEquals(0, calc.sample(t0 + 2 * window, listOf(CpuCoreIdle(0, true, 4_000 + 90_000_000, 1_000_000))))
    }

    @Test
    fun window_shorter_than_ten_seconds_waits() {
        val calc = CpuIdleCalculator()
        assertNull(calc.sample(t0, listOf(CpuCoreIdle(0, true, 0, 0))))
        assertNull(calc.sample(t0 + 5_000_000, listOf(CpuCoreIdle(0, true, 0, 0))))
        assertEquals(0, calc.sample(t0 + window, listOf(CpuCoreIdle(0, true, 30_000_000, 0))))
    }

    @Test
    fun android_wiring_uses_cpuidle_and_keeps_cpu_unavailable_as_fallback() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val reporter = File(root, "java/net/opcontrol/parental/sync/MetricsReporter.kt").readText()
        assertTrue(reporter.contains("CpuUsageReader.collect()"))
        assertTrue(reporter.contains("cpuAvailable = cpu.percent != null"))
        assertTrue(reporter.contains("cpuSource = cpu.source"))
        val reader = File(root, "java/net/opcontrol/parental/sync/CpuUsageReader.kt").readText()
        assertTrue(reader.contains("cpuidle"))
        assertTrue(reader.contains("SOURCE_UNAVAILABLE"))
        // getCpuHeadroom is documented only for the caller's own TIDs, so it must not be called.
        assertFalse(reader.contains("getCpuHeadroom("))
        assertTrue(reader.contains("SystemHealthManager.getCpuHeadroom"))
    }

    @Test
    fun metrics_contract_keeps_old_payloads_and_adds_cpu_source() {
        val gson = Gson()
        val old = gson.fromJson(
            """{"cpuPercent":0,"ramUsedBytes":10,"ramTotalBytes":20,"diskFreeBytes":5,"diskTotalBytes":10,
               "batteryPercent":80,"batteryState":2,"uptimeSeconds":60,"collectedUtc":"2026-12-23T10:00:00Z"}""",
            DeviceMetricsDto::class.java
        )
        assertEquals(0, old.cpuPercent)
        assertFalse(old.cpuAvailable)
        assertNull(old.connectionType)
        assertNull(old.cpuSource)

        val json = gson.toJson(
            DeviceMetricsDto(
                cpuPercent = 42,
                ramUsedBytes = 10,
                ramTotalBytes = 20,
                diskFreeBytes = 5,
                diskTotalBytes = 10,
                batteryPercent = 80,
                batteryState = 2,
                uptimeSeconds = 60,
                collectedUtc = "2026-12-23T10:00:00Z",
                cpuAvailable = true,
                connectionType = "wifi",
                cpuSource = "cpuidle"
            )
        )
        assertTrue(json.contains("\"cpuAvailable\":true"))
        assertTrue(json.contains("\"cpuSource\":\"cpuidle\""))
    }
}
