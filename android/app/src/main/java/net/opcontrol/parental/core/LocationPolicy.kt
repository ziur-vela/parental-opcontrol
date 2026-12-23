// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Instant

data class LocationPermissionReport(
    val permissionState: String,
    val foreground: Boolean,
    val precise: Boolean,
    val background: Boolean,
    val locationEnabled: Boolean,
    val usable: Boolean
) {
    val setupComplete: Boolean
        get() = precise && background && locationEnabled
}

object LocationPermissionPolicy {
    const val GRANTED = "granted"
    const val APPROXIMATE = "approximate"
    const val BACKGROUND_MISSING = "background-missing"
    const val DENIED = "denied"

    fun classify(
        fineGranted: Boolean,
        coarseGranted: Boolean,
        backgroundGranted: Boolean,
        sdkInt: Int,
        locationEnabled: Boolean
    ): LocationPermissionReport {
        val foreground = fineGranted || coarseGranted
        val sufficientBackground = if (sdkInt >= 29) backgroundGranted else true
        val state = when {
            !foreground -> DENIED
            !fineGranted -> APPROXIMATE
            sdkInt >= 29 && !sufficientBackground -> BACKGROUND_MISSING
            else -> GRANTED
        }
        return LocationPermissionReport(
            permissionState = state,
            foreground = foreground,
            precise = fineGranted,
            background = sufficientBackground,
            locationEnabled = locationEnabled,
            usable = foreground && sufficientBackground && locationEnabled
        )
    }

    fun statusKey(report: LocationPermissionReport, mock: Boolean): String =
        "${report.permissionState}|${report.locationEnabled}|$mock"

    fun shouldReport(previousKey: String?, currentKey: String): Boolean = previousKey != currentKey
}

object LocationSamplingPolicy {
    const val MOVING_INTERVAL_MS = 5 * 60_000L
    const val STILL_INTERVAL_MS = 30 * 60_000L
    const val LIVE_INTERVAL_MS = 7_000L
    const val LIVE_MAX_MS = 10 * 60_000L
    const val LOCATE_TIMEOUT_MS = 30_000L
    const val RING_MAX_MS = 2 * 60_000L
    const val MAX_OFFLINE_POINTS = 500
    const val BATCH_SIZE = 200

    fun isMoving(speedMps: Float?): Boolean = speedMps != null && speedMps >= 1.0f

    fun sampleIntervalMs(moving: Boolean, live: Boolean): Long = when {
        live -> LIVE_INTERVAL_MS
        moving -> MOVING_INTERVAL_MS
        else -> STILL_INTERVAL_MS
    }

    fun liveUntilMs(startedAtMs: Long): Long = startedAtMs + LIVE_MAX_MS

    fun liveRemainingMs(liveUntilMs: Long, nowMs: Long): Long = (liveUntilMs - nowMs).coerceAtLeast(0)

    fun isLiveActive(liveUntilMs: Long, nowMs: Long): Boolean = liveUntilMs > nowMs

    fun ringRemainingMs(startedAtMs: Long, nowMs: Long): Long =
        (RING_MAX_MS - (nowMs - startedAtMs)).coerceAtLeast(0)

    fun ringActive(startedAtMs: Long, nowMs: Long): Boolean = ringRemainingMs(startedAtMs, nowMs) > 0

    fun isCommandExpired(expiresUtc: String?, now: Instant): Boolean {
        val expires = TimeUtils.parseServerInstant(expiresUtc) ?: return true
        return !expires.isAfter(now)
    }

    fun commandExpiresAt(expiresUtc: String?): Instant? = TimeUtils.parseServerInstant(expiresUtc)

    fun isMock(isMockProvider: Boolean, legacyMock: Boolean): Boolean = isMockProvider || legacyMock
}

object OfflineQueuePolicy {
    /** Keeps the newest entries and drops the oldest ones when the queue is over the cap. */
    fun <T> thinOldestFirst(items: List<T>, max: Int): List<T> {
        if (max <= 0) return emptyList()
        if (items.size <= max) return items
        return items.takeLast(max)
    }

    /** How many oldest lines to remove before appending one more item at the cap. */
    fun overflowBeforeAppend(size: Int, max: Int, incoming: Int = 1): Int =
        (size + incoming - max).coerceAtLeast(0)
}
