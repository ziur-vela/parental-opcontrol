// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.os.SystemClock
import net.opcontrol.parental.core.CpuCoreIdle
import net.opcontrol.parental.core.CpuIdleCalculator
import java.io.File

data class CpuReading(val percent: Int?, val source: String)

/**
 * Reads per-core cpuidle time from sysfs. Fails soft when SELinux or the device
 * does not expose the files. SystemHealthManager.getCpuHeadroom (SDK 36+) is
 * intentionally not used: its public documentation only describes headroom for
 * the calling process' own TIDs (it rejects other processes and returns NaN
 * when that app has no workload), so it cannot derive whole-device CPU use.
 */
object CpuUsageReader {
    private const val CPU_ROOT = "/sys/devices/system/cpu"
    private val CPU_DIR = Regex("^cpu\\d+$")
    private val STATE_DIR = Regex("^state\\d+$")
    private val calculator = CpuIdleCalculator()

    fun collect(nowUs: Long = SystemClock.elapsedRealtimeNanos() / 1000L): CpuReading {
        val cores = readCores()
        if (cores.isEmpty() || cores.none { it.idleTotalUs != null }) {
            return CpuReading(null, SOURCE_UNAVAILABLE)
        }
        val percent = calculator.sample(nowUs, cores)
        return CpuReading(percent, SOURCE_CPUIDLE)
    }

    private fun readCores(): List<CpuCoreIdle> {
        val dirs = try {
            File(CPU_ROOT).listFiles { file -> file.isDirectory && CPU_DIR.matches(file.name) }
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        return dirs.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: Int.MAX_VALUE }
            .map { dir ->
                val index = dir.name.removePrefix("cpu").toIntOrNull() ?: -1
                CpuCoreIdle(
                    index = index,
                    online = readOnline(File(dir, "online")),
                    idleTotalUs = readIdleTotal(File(dir, "cpuidle")),
                    freqKhz = readFrequency(dir)
                )
            }
            .filter { it.index >= 0 }
    }

    private fun readOnline(file: File): Boolean =
        try {
            if (!file.exists()) true else file.readText().trim() != "0"
        } catch (_: Exception) {
            true
        }

    private fun readIdleTotal(cpuidle: File): Long? {
        val states = try {
            cpuidle.listFiles { file -> file.isDirectory && STATE_DIR.matches(file.name) }
        } catch (_: Exception) {
            null
        } ?: return null
        var total = 0L
        var read = false
        for (state in states) {
            val value = readLong(File(state, "time")) ?: continue
            if (value >= 0L) {
                total += value
                read = true
            }
        }
        return if (read) total else null
    }

    private fun readFrequency(dir: File): Int? =
        (readLong(File(dir, "cpufreq/scaling_cur_freq"))
            ?: readLong(File(dir, "cpufreq/cpuinfo_cur_freq")))
            ?.takeIf { it in 0..Int.MAX_VALUE }
            ?.toInt()

    private fun readLong(file: File): Long? =
        try {
            file.readText().trim().toLongOrNull()
        } catch (_: Exception) {
            null
        }

    const val SOURCE_CPUIDLE = "cpuidle"
    const val SOURCE_UNAVAILABLE = "unavailable"
}
