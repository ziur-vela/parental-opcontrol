// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Time a parent gives to one blocked app from the TV itself. */
object TvAppUnlock {
    /** When the block ends by itself: the end of its schedule, otherwise midnight. */
    fun endsUtc(info: TvTileInfo, nowUtc: Instant, zone: ZoneId): Instant {
        val opens = info.opensAtUtc
        if (info.state == TvTileState.SCHEDULED && opens != null && opens.isAfter(nowUtc)) return opens
        return LockRules.nextLocalMidnightUtc(zone, nowUtc)
    }

    fun minutesUntil(endsUtc: Instant, nowUtc: Instant): Int =
        ((Duration.between(nowUtc, endsUtc).seconds + 59) / 60).toInt().coerceIn(1, 1440)
}
