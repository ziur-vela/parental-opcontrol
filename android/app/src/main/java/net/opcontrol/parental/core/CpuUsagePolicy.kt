// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import kotlin.math.roundToInt

/**
 * One per-core cpuidle sample. idleTotalUs is the sum of every cpuidle state
 * time in microseconds. freqKhz is scaling_cur_freq (0 or null when unknown).
 */
data class CpuCoreIdle(
    val index: Int,
    val online: Boolean,
    val idleTotalUs: Long?,
    val freqKhz: Int? = null
)

/**
 * Pure cpuidle math. Android does not let normal apps read /proc/stat, but
 * /sys/devices/system/cpu/cpuN/cpuidle/stateM/time is readable. A core's idle
 * counters only advance when it leaves idle, so a fully busy core and a core
 * that slept through the whole window both show a zero delta. The calculator
 * keeps a >= 10 s window, clamps every core to 0..elapsed, treats offline
 * cores as idle, and tells the two zero-delta cases apart with the current
 * frequency plus the next sample (a sleeping core jumps by more than one
 * window when it wakes; a busy core stays at zero).
 */
class CpuIdleCalculator {
    private var previousAtUs = 0L
    private var previous: Map<Int, CpuCoreIdle> = emptyMap()
    private var hasBaseline = false
    private val pendingZero = mutableSetOf<Int>()

    fun sample(atUs: Long, cores: List<CpuCoreIdle>): Int? {
        if (cores.isEmpty()) return null
        if (!hasBaseline) {
            remember(atUs, cores)
            return null
        }
        val elapsed = atUs - previousAtUs
        if (elapsed < MIN_WINDOW_US) return null
        var idleTotal = 0L
        var counted = 0
        for (core in cores) {
            counted++
            val prev = previous[core.index]
            val cur = core.idleTotalUs
            if (!core.online || cur == null || prev == null || !prev.online || prev.idleTotalUs == null) {
                idleTotal += elapsed
                pendingZero.remove(core.index)
                continue
            }
            val delta = cur - prev.idleTotalUs
            when {
                delta < 0L -> {
                    // Counter reset (hotplug or driver reset): never trust it.
                    idleTotal += elapsed
                    pendingZero.remove(core.index)
                }
                delta == 0L -> {
                    val freqActive = core.freqKhz != null && core.freqKhz > 0
                    if (!freqActive) {
                        // No frequency activity: the core slept the whole window.
                        idleTotal += elapsed
                        pendingZero.remove(core.index)
                    } else if (pendingZero.contains(core.index)) {
                        // Two consecutive zero deltas with an active clock: busy core.
                        idleTotal += 0L
                    } else {
                        // First zero delta: wait for the next sample to confirm.
                        idleTotal += elapsed
                        pendingZero.add(core.index)
                    }
                }
                delta >= elapsed -> {
                    // Wake-up jump from a long sleep; clamp to the window.
                    idleTotal += elapsed
                    pendingZero.remove(core.index)
                }
                else -> {
                    idleTotal += delta
                    pendingZero.remove(core.index)
                }
            }
        }
        remember(atUs, cores)
        if (counted == 0) return null
        val busy = 1.0 - idleTotal.toDouble() / (counted.toDouble() * elapsed.toDouble())
        return (busy * 100.0).roundToInt().coerceIn(0, 100)
    }

    private fun remember(atUs: Long, cores: List<CpuCoreIdle>) {
        previousAtUs = atUs
        previous = cores.associateBy { it.index }
        hasBaseline = true
    }

    companion object {
        const val MIN_WINDOW_US = 10_000_000L
    }
}
