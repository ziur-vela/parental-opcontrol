// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * Pure rules for the Android device metrics report (Job 45). Intervals match the
 * Windows client: 30 s while a parent is watching Devices, otherwise 5 min.
 * Fast reporting is ignored while the screen is off so the phone keeps the low rate.
 */
object MetricsPolicy {
    /** Android's own line between phones and tablets: 600 dp on the short side. */
    fun formFactor(smallestWidthDp: Int): String = if (smallestWidthDp >= 600) "tablet" else "phone"

    fun formFactor(smallestWidthDp: Int, tv: Boolean): String =
        if (tv) "tv" else formFactor(smallestWidthDp)

    const val FAST_INTERVAL_MS = 30_000L
    const val NORMAL_INTERVAL_MS = 300_000L

    const val BATTERY_STATE_NO_BATTERY = 0
    const val BATTERY_STATE_ON_BATTERY = 1
    const val BATTERY_STATE_CHARGING = 2
    const val BATTERY_STATE_PLUGGED_IN_FULL = 3

    const val BATTERY_STATUS_CHARGING = 2

    fun batteryPercent(level: Int, scale: Int): Int? {
        if (scale <= 0 || level < 0) return null
        return ((level * 100) / scale).coerceIn(0, 100)
    }

    fun batteryState(percent: Int?, plugged: Boolean, status: Int): Int {
        if (percent == null) return BATTERY_STATE_NO_BATTERY
        if (!plugged) return BATTERY_STATE_ON_BATTERY
        return if (status == BATTERY_STATUS_CHARGING) BATTERY_STATE_CHARGING else BATTERY_STATE_PLUGGED_IN_FULL
    }

    fun connectionType(connected: Boolean, wifi: Boolean, mobile: Boolean): String = when {
        !connected -> "none"
        wifi -> "wifi"
        mobile -> "mobile"
        else -> "wifi"
    }

    fun effectiveFast(fastMode: Boolean, screenInteractive: Boolean): Boolean =
        fastMode && screenInteractive

    fun intervalMs(fastMode: Boolean, screenInteractive: Boolean): Long =
        if (effectiveFast(fastMode, screenInteractive)) FAST_INTERVAL_MS else NORMAL_INTERVAL_MS

    fun isDue(nowMs: Long, lastSentMs: Long, fastMode: Boolean, screenInteractive: Boolean): Boolean {
        if (lastSentMs <= 0L) return true
        val elapsed = nowMs - lastSentMs
        if (elapsed < 0L) return true
        return elapsed >= intervalMs(fastMode, screenInteractive)
    }
}
