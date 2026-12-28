// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

enum class TvTileState { FREE, LIMITED, USED_UP, BLOCKED, SCHEDULED }

data class TvTileInfo(
    val state: TvTileState,
    val minutesLeft: Int? = null,
    val opensAtUtc: Instant? = null,
    val scheduleName: String? = null
) {
    val locked: Boolean get() = state == TvTileState.USED_UP || state == TvTileState.BLOCKED || state == TvTileState.SCHEDULED
}

enum class TvTileTextKind { EMPTY, MINUTES_LEFT, USED_UP, OPENS_AT, BLOCKED }

/** Tile text and lock badge state on the TV home screen. */
object TvTileRules {
    fun textKind(info: TvTileInfo): TvTileTextKind = when (info.state) {
        TvTileState.FREE -> TvTileTextKind.EMPTY
        TvTileState.LIMITED -> TvTileTextKind.MINUTES_LEFT
        TvTileState.USED_UP -> TvTileTextKind.USED_UP
        TvTileState.SCHEDULED -> if (info.opensAtUtc != null) TvTileTextKind.OPENS_AT else TvTileTextKind.BLOCKED
        TvTileState.BLOCKED -> TvTileTextKind.BLOCKED
    }

    fun evaluate(
        state: DeviceStateDto?,
        packageName: String,
        nowUtc: Instant,
        zone: ZoneId
    ): TvTileInfo {
        if (state == null) return TvTileInfo(TvTileState.FREE)
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        if (pkg.isEmpty()) return TvTileInfo(TvTileState.FREE)
        val identity = AppIdentity.forPackage(pkg)
        val usage = state.appUsage.orEmpty().firstOrNull {
            (it.identity ?: "").trim().equals(identity, ignoreCase = true)
        }
        val rule = state.appRules.orEmpty().firstOrNull {
            PolicyRules.matchesApp(it.appIdentity, identity)
        }
        if (usage?.alwaysAllowed == true || rule?.alwaysAllowed == true) {
            return TvTileInfo(TvTileState.FREE)
        }
        val decision = AppBlockRules.evaluate(state, pkg, nowUtc, zone)
        if (decision.blocked) {
            return when (decision.reason) {
                AppBlockReason.TIME_LIMIT -> TvTileInfo(TvTileState.USED_UP, minutesLeft = 0)
                AppBlockReason.RULE -> {
                    if (decision.scheduleName != null) {
                        val active = LockRules.activeSchedule(state.schedules.orEmpty(), zone, nowUtc)
                        val opensAt = active?.let { LockRules.currentScheduleEnd(it, zone, nowUtc) }
                        TvTileInfo(TvTileState.SCHEDULED, opensAtUtc = opensAt, scheduleName = decision.scheduleName)
                    } else {
                        TvTileInfo(TvTileState.BLOCKED)
                    }
                }
                null -> TvTileInfo(TvTileState.BLOCKED)
            }
        }
        val limit = usage?.limitMinutes ?: rule?.dailyLimitMinutes ?: 0
        if (limit > 0) {
            val used = usage?.usedTodaySeconds ?: 0
            val remainingSeconds = (limit * 60 - used).coerceAtLeast(0)
            if (remainingSeconds <= 0) return TvTileInfo(TvTileState.USED_UP, minutesLeft = 0)
            val minutes = ((remainingSeconds + 59) / 60).coerceAtLeast(1)
            return TvTileInfo(TvTileState.LIMITED, minutesLeft = minutes)
        }
        return TvTileInfo(TvTileState.FREE)
    }
}
