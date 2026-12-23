// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import net.opcontrol.parental.core.TemperaturePolicy
import net.opcontrol.parental.core.ThermalZoneTracker
import java.io.File

/**
 * Reads CPU thermal zones from /sys/class/thermal. Every read fails soft: some
 * devices or SELinux domains deny the files, and some HALs expose nonsense
 * values. No wake locks and no background timers: the caller only reads when a
 * metrics report is due.
 */
object TemperatureReader {
    private const val THERMAL_ROOT = "/sys/class/thermal"
    private const val GPU_BUSY_PATH = "/sys/class/kgsl/kgsl-3d0/gpubusy"
    private val tracker = ThermalZoneTracker()

    fun cpuCelsius(): Double? = tracker.observe(readCpuZones())

    fun gpuPercent(): Int? = try {
        val file = File(GPU_BUSY_PATH)
        if (file.canRead()) net.opcontrol.parental.core.GpuUsagePolicy.parseGpubusy(file.readText()) else null
    } catch (_: Exception) {
        null
    }

    private fun readCpuZones(): List<Pair<String, Long>> {
        val dirs = try {
            File(THERMAL_ROOT).listFiles { file ->
                file.isDirectory && file.name.startsWith("thermal_zone")
            }
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val readings = mutableListOf<Pair<String, Long>>()
        for (dir in dirs) {
            val type = readText(File(dir, "type")) ?: continue
            if (!TemperaturePolicy.isCpuZoneType(type)) continue
            val raw = readLong(File(dir, "temp")) ?: continue
            readings.add(dir.name to raw)
        }
        return readings
    }

    private fun readText(file: File): String? =
        try {
            if (file.canRead()) file.readText().trim() else null
        } catch (_: Exception) {
            null
        }

    private fun readLong(file: File): Long? = readText(file)?.toLongOrNull()
}
