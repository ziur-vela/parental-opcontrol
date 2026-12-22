// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.ScheduleDto
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil

enum class LockEngineReason { NONE, SCHEDULE, DAILY_LIMIT, LOCK_NOW }

enum class LockEngineTimeKind { NONE, SCHEDULE, DAILY_LIMIT, LOCK_NOW }

enum class LockOverrideKind { NONE, BONUS, UNLOCK, LOCK_NOW }

data class LockCycle(val utc: Instant, val scheduleName: String?)

data class LockEngineInput(
    val manualLock: Boolean,
    val unlockStartUtc: Instant?,
    val unlockUntilUtc: Instant?,
    val bonusStartUtc: Instant?,
    val bonusUntilUtc: Instant?,
    val bonusMinutes: Int?,
    val schedules: List<ScheduleDto>,
    val dailyLimit: DailyLimitDto?,
    val nowUtc: Instant,
    val zone: ZoneId,
    val deviceLockActive: Boolean = false,
    val deviceLockUntilUtc: Instant? = null,
    val deviceLockSuspendedUntilUtc: Instant? = null,
    val devicePinUnlockStartUtc: Instant? = null,
    val devicePinUnlockUntilUtc: Instant? = null,
    val devicePinBonusStartUtc: Instant? = null,
    val devicePinBonusUntilUtc: Instant? = null,
    val devicePinBonusMinutes: Int? = null
)

data class LockEngineResult(
    val isLocked: Boolean,
    val reason: LockEngineReason,
    val scheduleName: String?,
    val endsUtc: Instant?,
    val timeUntilLockKind: LockEngineTimeKind,
    val timeUntilLockSeconds: Int?,
    val timeUntilLockIsUsage: Boolean,
    val nextLockAtUtc: Instant?,
    val nextScheduleLockUtc: Instant?,
    val nextScheduleName: String?,
    val activeOverride: LockOverrideKind,
    val activeOverrideStartUtc: Instant?,
    val activeOverrideEndUtc: Instant?,
    val limitRemainingSeconds: Int?,
    val limitMinutes: Int?,
    val unlockedUntilUtc: Instant?,
    val hasPill: Boolean
)

object LockEngine {
    private const val MAX_PILL_SECONDS = 24 * 60 * 60

    fun evaluate(input: LockEngineInput): LockEngineResult {
        val now = input.nowUtc
        val schedules = input.schedules
        val daily = input.dailyLimit
        val limitRemaining = limitRemaining(daily, now)
        val limitMinutes = limitMinutes(daily)
        val nextSchedule = LockRules.nextScheduleStartWithName(schedules, input.zone, now)

        val deviceLockRecordActive = input.deviceLockActive &&
            (input.deviceLockUntilUtc == null || input.deviceLockUntilUtc.isAfter(now))
        val deviceSuspendedUntil = if (
            deviceLockRecordActive &&
            input.deviceLockSuspendedUntilUtc != null &&
            input.deviceLockSuspendedUntilUtc.isAfter(now)
        ) input.deviceLockSuspendedUntilUtc else null

        if (deviceLockRecordActive && deviceSuspendedUntil == null) {
            return locked(
                LockEngineReason.LOCK_NOW, LockEngineTimeKind.LOCK_NOW, null, null, null,
                LockOverrideKind.LOCK_NOW, null, null, limitRemaining, limitMinutes, nextSchedule
            )
        }

        val pinBonus = input.devicePinBonusUntilUtc
        if (pinBonus != null && pinBonus.isAfter(now)) {
            val start = input.devicePinBonusStartUtc
                ?: (input.devicePinBonusMinutes?.let { minutes -> pinBonus.minusSeconds(minutes * 60L) } ?: now)
            return free(input, start, pinBonus, LockOverrideKind.BONUS, limitRemaining, limitMinutes, nextSchedule)
        }

        val pinUnlock = input.devicePinUnlockUntilUtc
        if (pinUnlock != null && pinUnlock.isAfter(now)) {
            val start = input.devicePinUnlockStartUtc ?: now
            return free(input, start, pinUnlock, LockOverrideKind.UNLOCK, limitRemaining, limitMinutes, nextSchedule)
        }

        val result = when {
            input.manualLock -> locked(
                LockEngineReason.LOCK_NOW, LockEngineTimeKind.LOCK_NOW, null, null, null,
                LockOverrideKind.LOCK_NOW, null, null, limitRemaining, limitMinutes, nextSchedule
            )
            input.bonusUntilUtc != null && input.bonusUntilUtc.isAfter(now) -> {
                val bonus = input.bonusUntilUtc
                val start = input.bonusStartUtc
                    ?: (input.bonusMinutes?.let { minutes -> bonus.minusSeconds(minutes * 60L) } ?: now)
                free(input, start, bonus, LockOverrideKind.BONUS, limitRemaining, limitMinutes, nextSchedule)
            }
            input.unlockUntilUtc != null && input.unlockUntilUtc.isAfter(now) -> {
                val unlock = input.unlockUntilUtc
                val start = input.unlockStartUtc ?: now
                free(input, start, unlock, LockOverrideKind.UNLOCK, limitRemaining, limitMinutes, nextSchedule)
            }
            else -> normal(input, now, limitRemaining, limitMinutes, nextSchedule)
        }

        if (deviceSuspendedUntil != null && !result.isLocked) {
            val lockUntil = input.deviceLockUntilUtc
            val resumeAt = if (lockUntil != null && !lockUntil.isAfter(deviceSuspendedUntil)) lockUntil else deviceSuspendedUntil
            val seconds = ceilSeconds(now, resumeAt).coerceAtLeast(0)
            val existing = result.timeUntilLockSeconds
            if (existing != null && existing <= seconds) return result
            val overrideEnd = result.activeOverrideEndUtc?.takeIf { it.isBefore(resumeAt) } ?: resumeAt
            return result.copy(
                endsUtc = result.endsUtc ?: resumeAt,
                timeUntilLockKind = LockEngineTimeKind.LOCK_NOW,
                timeUntilLockSeconds = seconds,
                timeUntilLockIsUsage = false,
                nextLockAtUtc = resumeAt,
                activeOverride = if (result.activeOverride == LockOverrideKind.NONE) LockOverrideKind.BONUS else result.activeOverride,
                activeOverrideEndUtc = overrideEnd,
                unlockedUntilUtc = result.unlockedUntilUtc?.takeIf { it.isBefore(resumeAt) } ?: resumeAt,
                hasPill = seconds > 0
            )
        }

        return result
    }

    private fun normal(
        input: LockEngineInput,
        now: Instant,
        limitRemaining: Int?,
        limitMinutes: Int?,
        nextSchedule: LockCycle?
    ): LockEngineResult {
        val active = LockRules.activeSchedule(input.schedules, input.zone, now)
        if (active != null) {
            return locked(
                LockEngineReason.SCHEDULE, LockEngineTimeKind.SCHEDULE, active.name,
                LockRules.currentScheduleEnd(active, input.zone, now), null,
                LockOverrideKind.NONE, null, null, limitRemaining, limitMinutes, nextSchedule
            )
        }

        if (limitRemaining != null && limitRemaining <= 0) {
            return locked(
                LockEngineReason.DAILY_LIMIT, LockEngineTimeKind.DAILY_LIMIT, null,
                TimeUtils.parseServerInstant(input.dailyLimit?.dayEndUtc), null,
                LockOverrideKind.NONE, null, null, limitRemaining, limitMinutes, nextSchedule
            )
        }

        val scheduleSeconds = nextSchedule?.let { next ->
            ceilSeconds(now, next.utc).coerceAtLeast(0)
        }
        val limitSeconds = limitRemaining
        val kind: LockEngineTimeKind
        val time: Int?
        val at: Instant?
        val usage: Boolean

        if (scheduleSeconds != null && (limitSeconds == null || scheduleSeconds <= limitSeconds)) {
            kind = LockEngineTimeKind.SCHEDULE
            time = scheduleSeconds
            at = nextSchedule!!.utc
            usage = false
        } else if (limitSeconds != null) {
            kind = LockEngineTimeKind.DAILY_LIMIT
            time = limitSeconds
            at = null
            usage = true
        } else {
            kind = LockEngineTimeKind.NONE
            time = null
            at = null
            usage = false
        }

        val hasPill = !input.manualLock && time != null && time > 0 && isPillTime(kind, at, now)
        return result(
            false, LockEngineReason.NONE, null, null, kind, time, usage, at,
            nextSchedule, LockOverrideKind.NONE, null, null, limitRemaining, limitMinutes, null, hasPill
        )
    }

    private fun free(
        input: LockEngineInput,
        start: Instant,
        end: Instant,
        kind: LockOverrideKind,
        limitRemaining: Int?,
        limitMinutes: Int?,
        nextSchedule: LockCycle?
    ): LockEngineResult {
        val now = input.nowUtc
        val overrideSeconds = ceilSeconds(now, end).coerceAtLeast(0)
        var post = normalAt(input, end)
        if (input.manualLock) {
            post = post.copy(
                isLocked = true,
                reason = LockEngineReason.LOCK_NOW,
                scheduleName = null,
                endsUtc = end,
                timeUntilLockKind = LockEngineTimeKind.LOCK_NOW,
                timeUntilLockSeconds = 0,
                timeUntilLockIsUsage = false,
                nextLockAtUtc = null,
                activeOverride = LockOverrideKind.NONE,
                activeOverrideStartUtc = null,
                activeOverrideEndUtc = null,
                unlockedUntilUtc = null
            )
        }
        val total = post.timeUntilLockSeconds?.let { after -> overrideSeconds + after }
        val postKind = post.timeUntilLockKind
        val nextLockAt = if (postKind == LockEngineTimeKind.SCHEDULE) post.nextLockAtUtc ?: end else null
        val hasPill = total != null && total > 0 && isPillTime(postKind, nextLockAt, now)
        return result(
            false, LockEngineReason.NONE, null, end, postKind, total, false, nextLockAt, nextSchedule,
            kind, start, end, limitRemaining, limitMinutes, end, hasPill
        )
    }

    private fun normalAt(input: LockEngineInput, atUtc: Instant): LockEngineResult {
        val schedules = input.schedules
        val active = LockRules.activeSchedule(schedules, input.zone, atUtc)
        val limit = limitRemaining(input.dailyLimit, atUtc)
        val next = LockRules.nextScheduleStartWithName(schedules, input.zone, atUtc)
        val limitMinutes = limitMinutes(input.dailyLimit)
        if (active != null) {
            return result(
                true, LockEngineReason.SCHEDULE, active.name,
                LockRules.currentScheduleEnd(active, input.zone, atUtc),
                LockEngineTimeKind.SCHEDULE, 0, false, null, next,
                LockOverrideKind.NONE, null, null, limit, limitMinutes, null, false
            )
        }
        if (limit != null && limit <= 0) {
            return result(
                true, LockEngineReason.DAILY_LIMIT, null, TimeUtils.parseServerInstant(input.dailyLimit?.dayEndUtc),
                LockEngineTimeKind.DAILY_LIMIT, 0, false, null, next,
                LockOverrideKind.NONE, null, null, limit, limitMinutes, null, false
            )
        }

        val scheduleSeconds = next?.let { n -> ceilSeconds(atUtc, n.utc).coerceAtLeast(0) }
        if (scheduleSeconds != null && (limit == null || scheduleSeconds <= limit)) {
            return result(
                false, LockEngineReason.NONE, null, null,
                LockEngineTimeKind.SCHEDULE, scheduleSeconds, false, next!!.utc, next,
                LockOverrideKind.NONE, null, null, limit, limitMinutes, null, false
            )
        }
        if (limit != null) {
            return result(
                false, LockEngineReason.NONE, null, null,
                LockEngineTimeKind.DAILY_LIMIT, limit, true, null, next,
                LockOverrideKind.NONE, null, null, limit, limitMinutes, null, false
            )
        }
        return result(
            false, LockEngineReason.NONE, null, null,
            LockEngineTimeKind.NONE, null, false, null, next,
            LockOverrideKind.NONE, null, null, limit, limitMinutes, null, false
        )
    }

    private fun locked(
        reason: LockEngineReason,
        kind: LockEngineTimeKind,
        scheduleName: String?,
        end: Instant?,
        nextSchedule: LockCycle?,
        activeOverride: LockOverrideKind,
        overrideStart: Instant?,
        overrideEnd: Instant?,
        limitRemaining: Int?,
        limitMinutes: Int?,
        next: LockCycle?
    ): LockEngineResult {
        val nextCycle = next ?: nextSchedule
        return result(
            true, reason, scheduleName, end, kind, 0, false, null, nextCycle,
            activeOverride, overrideStart, overrideEnd, limitRemaining, limitMinutes, null, false
        )
    }

    private fun result(
        locked: Boolean,
        reason: LockEngineReason,
        scheduleName: String?,
        ends: Instant?,
        timeKind: LockEngineTimeKind,
        timeSeconds: Int?,
        usage: Boolean,
        nextLockAt: Instant?,
        nextSchedule: LockCycle?,
        activeOverride: LockOverrideKind,
        overrideStart: Instant?,
        overrideEnd: Instant?,
        limitRemaining: Int?,
        limitMinutes: Int?,
        unlockedUntil: Instant?,
        hasPill: Boolean
    ): LockEngineResult = LockEngineResult(
        locked, reason, scheduleName, ends, timeKind, timeSeconds, usage, nextLockAt,
        nextSchedule?.utc, nextSchedule?.scheduleName, activeOverride, overrideStart,
        overrideEnd, limitRemaining, limitMinutes, unlockedUntil, hasPill
    )

    private fun isPillTime(kind: LockEngineTimeKind, nextLockAt: Instant?, now: Instant): Boolean =
        when (kind) {
            LockEngineTimeKind.DAILY_LIMIT, LockEngineTimeKind.LOCK_NOW -> true
            LockEngineTimeKind.SCHEDULE -> nextLockAt != null &&
                Duration.between(now, nextLockAt) <= Duration.ofSeconds(MAX_PILL_SECONDS.toLong())
            else -> false
        }

    private fun limitMinutes(daily: DailyLimitDto?): Int? =
        if (daily?.enabled == true && (daily.todayMinutes ?: 0) > 0) daily.todayMinutes else null

    private fun limitRemaining(daily: DailyLimitDto?, now: Instant): Int? {
        if (daily?.enabled != true) return null
        val dayStart = TimeUtils.parseServerInstant(daily.dayStartUtc)
        val dayEnd = TimeUtils.parseServerInstant(daily.dayEndUtc)
        val today = daily.todayMinutes ?: 0
        val minutes = if (dayEnd != null && !now.isBefore(dayEnd)) daily.tomorrowMinutes ?: today else today
        if (minutes <= 0) return null
        if (dayEnd == null || dayStart == null) return null
        if (!now.isBefore(dayEnd) || now.isBefore(dayStart)) return minutes * 60
        return (minutes * 60 - (daily.usedTodaySeconds ?: 0)).coerceAtLeast(0)
    }

    private fun ceilSeconds(from: Instant, to: Instant): Int {
        val millis = Duration.between(from, to).toMillis()
        return ceil(millis / 1000.0).toInt()
    }

    fun legacyReason(result: LockEngineResult): String =
        if (result.isLocked) {
            when (result.reason) {
                LockEngineReason.SCHEDULE -> "schedule"
                LockEngineReason.DAILY_LIMIT -> "daily-limit"
                LockEngineReason.LOCK_NOW -> "manual"
                LockEngineReason.NONE -> "unlocked"
            }
        } else {
            when (result.activeOverride) {
                LockOverrideKind.BONUS -> "bonus"
                LockOverrideKind.UNLOCK -> "override"
                LockOverrideKind.LOCK_NOW -> "manual"
                LockOverrideKind.NONE -> "unlocked"
            }
        }

    fun extendBonus(
        currentStartUtc: Instant?,
        currentEndUtc: Instant?,
        nowUtc: Instant,
        minutes: Int
    ): Pair<Instant, Instant> {
        val length = minutes.coerceIn(1, 1440)
        val activeEnd = currentEndUtc?.takeIf { it.isAfter(nowUtc) }
        val start = if (activeEnd != null) currentStartUtc ?: nowUtc else nowUtc
        val from = activeEnd ?: nowUtc
        return start to from.plusSeconds(length * 60L)
    }
}
