// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.core.DeviceNamePolicy
import net.opcontrol.parental.core.GpuUsagePolicy
import net.opcontrol.parental.core.TemperaturePolicy
import net.opcontrol.parental.core.ThermalZoneTracker
import net.opcontrol.parental.storage.DeviceMetricsDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job48TemperatureTest {
    @Test
    fun only_zone_types_that_name_a_cpu_sensor_are_accepted() {
        assertTrue(TemperaturePolicy.isCpuZoneType("cpu"))
        assertTrue(TemperaturePolicy.isCpuZoneType("cpu0"))
        assertTrue(TemperaturePolicy.isCpuZoneType("CPU-0-0"))
        assertTrue(TemperaturePolicy.isCpuZoneType("cpu_therm"))
        assertTrue(TemperaturePolicy.isCpuZoneType("mtktscpu"))
        assertTrue(TemperaturePolicy.isCpuZoneType("soc_cpu"))
        assertFalse(TemperaturePolicy.isCpuZoneType("gpu"))
        assertFalse(TemperaturePolicy.isCpuZoneType("soc"))
        assertFalse(TemperaturePolicy.isCpuZoneType("battery"))
        assertFalse(TemperaturePolicy.isCpuZoneType("charger"))
        assertFalse(TemperaturePolicy.isCpuZoneType("wifi"))
        assertFalse(TemperaturePolicy.isCpuZoneType("skin"))
        assertFalse(TemperaturePolicy.isCpuZoneType(""))
    }

    @Test
    fun thermal_zone_values_are_parsed_and_range_checked() {
        assertEquals(45.0, TemperaturePolicy.parseThermalZoneTemp(45_000)!!, 0.001)
        assertEquals(100.0, TemperaturePolicy.parseThermalZoneTemp(100_000)!!, 0.001)
        assertEquals(10.0, TemperaturePolicy.parseThermalZoneTemp(10_000)!!, 0.001)
        assertEquals(110.0, TemperaturePolicy.parseThermalZoneTemp(110_000)!!, 0.001)
        assertNull(TemperaturePolicy.parseThermalZoneTemp(0))
        assertNull(TemperaturePolicy.parseThermalZoneTemp(-5000))
        assertNull(TemperaturePolicy.parseThermalZoneTemp(5_000))
        assertNull(TemperaturePolicy.parseThermalZoneTemp(150_000))
    }

    @Test
    fun battery_tenths_are_converted_and_range_checked() {
        assertEquals(31.5, TemperaturePolicy.batteryCelsius(315)!!, 0.001)
        assertEquals(0.0, TemperaturePolicy.batteryCelsius(0)!!, 0.001)
        assertEquals(-5.0, TemperaturePolicy.batteryCelsius(-50)!!, 0.001)
        assertNull(TemperaturePolicy.batteryCelsius(Int.MIN_VALUE))
        assertNull(TemperaturePolicy.batteryCelsius(900))
        assertNull(TemperaturePolicy.batteryCelsius(-300))
    }

    @Test
    fun median_is_used_instead_of_the_hottest_spike() {
        val tracker = ThermalZoneTracker()
        assertNull(tracker.observe(listOf(
            "thermal_zone1" to 40_000L,
            "thermal_zone2" to 42_000L,
            "thermal_zone3" to 50_000L
        )))
        // Unchanged values are not trusted yet.
        assertNull(tracker.observe(listOf(
            "thermal_zone1" to 40_000L,
            "thermal_zone2" to 42_000L,
            "thermal_zone3" to 50_000L
        )))
        // All zones change, one has a hot spike: median is 43, not 80.
        val median = tracker.observe(listOf(
            "thermal_zone1" to 41_000L,
            "thermal_zone2" to 43_000L,
            "thermal_zone3" to 80_000L
        ))
        assertEquals(43.0, median!!, 0.001)
        assertEquals(43.0, TemperaturePolicy.median(listOf(41.0, 43.0, 80.0))!!, 0.001)
        assertEquals(42.5, TemperaturePolicy.median(listOf(40.0, 42.0, 43.0, 50.0))!!, 0.001)
    }

    @Test
    fun fixed_placeholder_values_are_rejected() {
        val hundred = ThermalZoneTracker()
        repeat(3) {
            assertNull(hundred.observe(listOf("thermal_zone0" to 100_000L)))
        }
        val twentyFive = ThermalZoneTracker()
        repeat(3) {
            assertNull(twentyFive.observe(listOf("thermal_zone0" to 25_000L)))
        }
        // Out of range zones never reach the tracker.
        val bogus = ThermalZoneTracker()
        assertNull(bogus.observe(listOf("thermal_zone0" to 5_000L, "thermal_zone1" to 150_000L)))
    }

    @Test
    fun changing_cpu_zone_is_reported() {
        val tracker = ThermalZoneTracker()
        val first = tracker.observe(listOf("thermal_zone1" to 40_000L, "thermal_zone2" to 100_000L))
        assertNull(first)
        val second = tracker.observe(listOf("thermal_zone1" to 42_000L, "thermal_zone2" to 100_000L))
        // Only the zone that changed is trusted; the fixed 100.0 zone is ignored.
        assertEquals(42.0, second!!, 0.001)
    }

    @Test
    fun gpubusy_counters_are_parsed_safely() {
        assertEquals(50, GpuUsagePolicy.parseGpubusy("500 1000"))
        assertEquals(0, GpuUsagePolicy.parseGpubusy("0 1000"))
        assertEquals(100, GpuUsagePolicy.parseGpubusy("1001 1000"))
        assertEquals(25, GpuUsagePolicy.parseGpubusy("  250   1000 \n"))
        assertNull(GpuUsagePolicy.parseGpubusy("abc"))
        assertNull(GpuUsagePolicy.parseGpubusy("100"))
        assertNull(GpuUsagePolicy.parseGpubusy("0 0"))
        assertNull(GpuUsagePolicy.parseGpubusy(""))
        assertNull(GpuUsagePolicy.parseGpubusy(null))
    }

    @Test
    fun android_wiring_uses_battery_and_thermal_zone_sources_without_wakelocks() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val reporter = File(root, "java/net/opcontrol/parental/sync/MetricsReporter.kt").readText()
        assertTrue(reporter.contains("EXTRA_TEMPERATURE"))
        assertTrue(reporter.contains("currentThermalStatus"))
        assertTrue(reporter.contains("TemperatureReader.cpuCelsius()"))
        assertTrue(reporter.contains("TemperaturePolicy.SOURCE_BATTERY"))
        assertTrue(reporter.contains("TemperatureReader.gpuPercent()"))
        assertFalse(reporter.contains("WakeLock"))
        val reader = File(root, "java/net/opcontrol/parental/sync/TemperatureReader.kt").readText()
        assertTrue(reader.contains("/sys/class/thermal"))
        assertTrue(reader.contains("gpubusy"))
        assertTrue(reader.contains("isCpuZoneType"))
    }

    @Test
    fun default_device_name_does_not_repeat_the_maker_already_in_the_model() {
        assertEquals("Motorola edge 20 pro", DeviceNamePolicy.defaultName("Motorola", "motorola edge 20 pro"))
        assertEquals("Motorola moto g05", DeviceNamePolicy.defaultName("motorola", "moto g05"))
        assertEquals("Samsung SM-S921B", DeviceNamePolicy.defaultName("samsung", "SM-S921B"))
        assertEquals("Motorola", DeviceNamePolicy.defaultName(" motorola ", ""))
        assertEquals("Pixel 9", DeviceNamePolicy.defaultName("", "Pixel 9"))
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val app = File(root, "java/net/opcontrol/parental/ui/ParentalApp.kt").readText()
        assertTrue(app.contains("DeviceNamePolicy.defaultName"))
    }

    @Test
    fun temperature_contract_is_additive_in_both_directions() {
        val gson = Gson()
        val old = gson.fromJson(
            """{"cpuPercent":10,"ramUsedBytes":10,"ramTotalBytes":20,"diskFreeBytes":5,"diskTotalBytes":10,
               "batteryPercent":80,"batteryState":2,"uptimeSeconds":60,"collectedUtc":"2026-12-23T10:00:00Z"}""",
            DeviceMetricsDto::class.java
        )
        assertNull(old.temperatureCelsius)
        assertNull(old.temperatureSource)
        assertNull(old.thermalStatus)
        assertNull(old.gpuPercent)

        val json = gson.toJson(
            DeviceMetricsDto(
                cpuPercent = 10,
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
                cpuSource = "cpuidle",
                temperatureCelsius = 45.5,
                temperatureSource = "cpu",
                thermalStatus = 2,
                gpuPercent = 12
            )
        )
        assertTrue(json.contains("\"temperatureCelsius\":45.5"))
        assertTrue(json.contains("\"temperatureSource\":\"cpu\""))
        assertTrue(json.contains("\"thermalStatus\":2"))
        assertTrue(json.contains("\"gpuPercent\":12"))
        val back = gson.fromJson(json, DeviceMetricsDto::class.java)
        assertEquals(45.5, back.temperatureCelsius!!, 0.001)
        assertEquals("cpu", back.temperatureSource)
        assertEquals(2, back.thermalStatus)
        assertEquals(12, back.gpuPercent)
    }
}
