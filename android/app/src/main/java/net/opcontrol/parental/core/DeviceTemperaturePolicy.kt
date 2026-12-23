// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import kotlin.math.abs
import kotlin.math.round

/**
 * Pure rules for Android temperature reporting. Battery temperature from
 * ACTION_BATTERY_CHANGED is the official base and always the fallback. CPU
 * temperature comes only from thermal zones whose type clearly names a CPU
 * sensor, with a plausible Celsius value, and only after the zone has been
 * seen changing over time. The median of the changing CPU zones is reported,
 * never the hottest single-core spike.
 */
object TemperaturePolicy {
    const val SOURCE_CPU = "cpu"
    const val SOURCE_BATTERY = "battery"

    const val MIN_CPU_CELSIUS = 10.0
    const val MAX_CPU_CELSIUS = 110.0
    const val MIN_BATTERY_CELSIUS = -20.0
    const val MAX_BATTERY_CELSIUS = 80.0
    const val CHANGE_THRESHOLD_CELSIUS = 0.1

    private val NON_CPU_MARKERS = listOf(
        "gpu", "battery", "charger", "usb", "modem", "wifi", "backlight", "ambient", "skin"
    )

    fun isCpuZoneType(type: String): Boolean {
        val normalized = type.trim().lowercase()
        if (normalized.isEmpty()) return false
        if (NON_CPU_MARKERS.any { normalized.contains(it) }) return false
        return normalized.contains("cpu")
    }

    /** sysfs thermal_zone temp is millidegrees on Android; some kernels report whole degrees. */
    fun parseThermalZoneTemp(raw: Long): Double? {
        if (raw <= 0L) return null
        val celsius = if (raw >= 1000L) raw / 1000.0 else raw.toDouble()
        return celsius.takeIf { it in MIN_CPU_CELSIUS..MAX_CPU_CELSIUS }
    }

    /** ACTION_BATTERY_CHANGED EXTRA_TEMPERATURE is in tenths of a degree Celsius. */
    fun batteryCelsius(tenths: Int): Double? {
        if (tenths == Int.MIN_VALUE) return null
        val celsius = tenths / 10.0
        return celsius.takeIf { it in MIN_BATTERY_CELSIUS..MAX_BATTERY_CELSIUS }?.let(::round1)
    }

    fun round1(value: Double): Double = round(value * 10.0) / 10.0

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else (sorted[middle - 1] + sorted[middle]) / 2.0
    }
}

/**
 * Remembers each CPU thermal zone across samples. A zone is only trusted once
 * its value has changed by at least 0.1 C since a previous sample, which
 * ignores constant HAL/placeholder readings such as a fixed 100.0 C.
 */
class ThermalZoneTracker {
    private val previous = mutableMapOf<String, Double>()
    private val changed = mutableSetOf<String>()

    fun observe(readings: List<Pair<String, Long>>): Double? {
        val current = mutableMapOf<String, Double>()
        for ((name, raw) in readings) {
            val value = TemperaturePolicy.parseThermalZoneTemp(raw) ?: continue
            current[name] = value
            val old = previous[name]
            if (old != null && abs(value - old) >= TemperaturePolicy.CHANGE_THRESHOLD_CELSIUS) {
                changed.add(name)
            }
        }
        changed.retainAll(current.keys)
        previous.clear()
        previous.putAll(current)
        val trusted = current.filterKeys { it in changed }.values.toList()
        return TemperaturePolicy.median(trusted)
    }
}

object GpuUsagePolicy {
    /** /sys/class/kgsl/kgsl-3d0/gpubusy contains "busy total" counters. */
    fun parseGpubusy(text: String?): Int? {
        val parts = text?.trim()?.split(Regex("\\s+")) ?: return null
        if (parts.size < 2) return null
        val busy = parts[0].toLongOrNull() ?: return null
        val total = parts[1].toLongOrNull() ?: return null
        if (busy < 0L || total <= 0L) return null
        return ((busy.toDouble() * 100.0 / total.toDouble()).let { round(it) }.toInt()).coerceIn(0, 100)
    }
}
