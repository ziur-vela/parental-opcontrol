// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ScheduleDto
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class LockRulesEvaluation(
    val isLocked: Boolean,
    val reason: String,
    val scheduleName: String?,
    val endsUtc: Instant?
)

object LockRules {
    fun evaluate(state: DeviceStateDto, zone: ZoneId, nowUtc: Instant): LockRulesEvaluation =
        evaluate(
            state.manualLock == true,
            TimeUtils.parseServerInstant(state.unlockUntilUtc),
            TimeUtils.parseServerInstant(state.bonusUntilUtc),
            state.schedules.orEmpty(),
            zone,
            nowUtc,
            state.dailyLimit
        )

    fun evaluate(
        manualLock: Boolean,
        unlockUntilUtc: Instant?,
        bonusUntilUtc: Instant?,
        schedules: List<ScheduleDto>,
        zone: ZoneId,
        nowUtc: Instant,
        dailyLimit: DailyLimitDto? = null
    ): LockRulesEvaluation {
        val result = LockEngine.evaluate(
            LockEngineInput(
                manualLock, null, unlockUntilUtc, null, bonusUntilUtc, null,
                schedules, dailyLimit, nowUtc, zone
            )
        )
        return LockRulesEvaluation(
            result.isLocked,
            LockEngine.legacyReason(result),
            result.scheduleName,
            result.endsUtc
        )
    }

    fun dailyLimitReached(dailyLimit: DailyLimitDto?, nowUtc: Instant): Boolean {
        if (dailyLimit?.enabled != true) return false
        val today = dailyLimit.todayMinutes ?: 0
        if (today <= 0) return false
        val dayStart = TimeUtils.parseServerInstant(dailyLimit.dayStartUtc) ?: return false
        val dayEnd = TimeUtils.parseServerInstant(dailyLimit.dayEndUtc) ?: return false
        return !nowUtc.isBefore(dayStart) && nowUtc.isBefore(dayEnd) &&
            (dailyLimit.usedTodaySeconds ?: 0) >= today * 60
    }

    fun dailyLimitRemainingSeconds(dailyLimit: DailyLimitDto?, nowUtc: Instant): Int? {
        if (dailyLimit?.enabled != true) return null
        val today = dailyLimit.todayMinutes ?: 0
        if (today <= 0) return null
        val dayStart = TimeUtils.parseServerInstant(dailyLimit.dayStartUtc) ?: return today * 60
        val dayEnd = TimeUtils.parseServerInstant(dailyLimit.dayEndUtc) ?: return today * 60
        if (!nowUtc.isBefore(dayEnd)) return today * 60
        if (nowUtc.isBefore(dayStart)) return today * 60
        return (today * 60 - (dailyLimit.usedTodaySeconds ?: 0)).coerceAtLeast(0)
    }

    fun nextLockCycleUtc(
        schedules: List<ScheduleDto>,
        zone: ZoneId,
        nowUtc: Instant,
        dailyLimit: DailyLimitDto? = null
    ): Instant = nextLockCycle(schedules, zone, nowUtc, dailyLimit).utc

    fun nextLockCycle(
        schedules: List<ScheduleDto>,
        zone: ZoneId,
        nowUtc: Instant,
        dailyLimit: DailyLimitDto? = null
    ): LockCycle {
        val active = activeSchedule(schedules, zone, nowUtc)
        var best: LockCycle? = null
        if (active != null) {
            val end = currentScheduleEnd(active, zone, nowUtc)
            if (end != null && end.isAfter(nowUtc)) best = LockCycle(end, active.name)
        }
        val next = nextScheduleStartWithSchedule(schedules, zone, nowUtc)
        if (next != null) {
            val end = scheduleWindowEndUtc(next.schedule, zone, next.utc)
            if (end.isAfter(nowUtc) && (best == null || end.isBefore(best.utc))) {
                best = LockCycle(end, next.schedule.name)
            }
        }
        if (dailyLimit?.enabled == true) {
            val dayEnd = TimeUtils.parseServerInstant(dailyLimit.dayEndUtc)
            if (dayEnd != null && dayEnd.isAfter(nowUtc) && (best == null || dayEnd.isBefore(best.utc))) {
                best = LockCycle(dayEnd, null)
            }
        }
        return best ?: LockCycle(nextLocalMidnightUtc(zone, nowUtc), null)
    }

    fun scheduleWindowEndUtc(schedule: ScheduleDto, zone: ZoneId, startUtc: Instant): Instant {
        val localStart = localDateTime(zone, startUtc)
        val start = schedule.startMinutes ?: 0
        val end = schedule.endMinutes ?: 0
        val endLocal = if (start <= end) {
            localStart.toLocalDate().atStartOfDay().plusMinutes(end.toLong())
        } else {
            localStart.toLocalDate().plusDays(1).atStartOfDay().plusMinutes(end.toLong())
        }
        return toUtc(endLocal, zone)
    }

    fun nextLocalMidnightUtc(zone: ZoneId, nowUtc: Instant): Instant {
        val local = localDateTime(zone, nowUtc)
        var utc = toUtc(local.toLocalDate().plusDays(1).atStartOfDay(), zone)
        if (!utc.isAfter(nowUtc)) {
            utc = toUtc(local.toLocalDate().plusDays(2).atStartOfDay(), zone)
        }
        return utc
    }

    fun activeSchedule(schedules: List<ScheduleDto>, zone: ZoneId, nowUtc: Instant): ScheduleDto? {
        val local = localDateTime(zone, nowUtc)
        val minute = local.hour * 60 + local.minute
        val day = dotNetDay(local.dayOfWeek)
        val previousDay = (day + 6) % 7
        for (schedule in schedules) {
            if (schedule.isEnabled != true) continue
            val start = schedule.startMinutes ?: 0
            val end = schedule.endMinutes ?: 0
            val mask = schedule.daysMask ?: 0
            if (start <= end) {
                if ((mask and (1 shl day)) != 0 && minute >= start && minute < end) return schedule
            } else {
                if ((mask and (1 shl day)) != 0 && minute >= start) return schedule
                if ((mask and (1 shl previousDay)) != 0 && minute < end) return schedule
            }
        }
        return null
    }

    fun currentScheduleEnd(schedule: ScheduleDto, zone: ZoneId, nowUtc: Instant): Instant? {
        val local = localDateTime(zone, nowUtc)
        val minute = local.hour * 60 + local.minute
        val day = dotNetDay(local.dayOfWeek)
        val previousDay = (day + 6) % 7
        val start = schedule.startMinutes ?: 0
        val end = schedule.endMinutes ?: 0
        val mask = schedule.daysMask ?: 0
        var endLocal: java.time.LocalDateTime? = null
        if (start <= end) {
            if ((mask and (1 shl day)) != 0 && minute >= start && minute < end) {
                endLocal = local.toLocalDate().atStartOfDay().plusMinutes(end.toLong())
            }
        } else {
            if ((mask and (1 shl day)) != 0 && minute >= start) {
                endLocal = local.toLocalDate().plusDays(1).atStartOfDay().plusMinutes(end.toLong())
            } else if ((mask and (1 shl previousDay)) != 0 && minute < end) {
                endLocal = local.toLocalDate().atStartOfDay().plusMinutes(end.toLong())
            }
        }
        return endLocal?.let { toUtc(it, zone) }
    }

    fun nextScheduleStart(schedules: List<ScheduleDto>, zone: ZoneId, nowUtc: Instant): Instant? =
        nextScheduleStartWithName(schedules, zone, nowUtc)?.utc

    fun nextScheduleStartWithName(schedules: List<ScheduleDto>, zone: ZoneId, nowUtc: Instant): LockCycle? =
        nextScheduleStartWithSchedule(schedules, zone, nowUtc)?.let { LockCycle(it.utc, it.schedule.name) }

    private data class NextSchedule(val utc: Instant, val schedule: ScheduleDto)

    private fun nextScheduleStartWithSchedule(
        schedules: List<ScheduleDto>,
        zone: ZoneId,
        nowUtc: Instant
    ): NextSchedule? {
        val localNow = localDateTime(zone, nowUtc)
        var best: NextSchedule? = null
        for (candidate in schedules) {
            if (candidate.isEnabled != true) continue
            val mask = candidate.daysMask ?: 0
            val startMinutes = candidate.startMinutes ?: 0
            for (offset in 0..8) {
                val date = localNow.toLocalDate().plusDays(offset.toLong())
                if ((mask and (1 shl dotNetDay(date.dayOfWeek))) == 0) continue
                val candidateLocal = date.atStartOfDay().plusMinutes(startMinutes.toLong())
                val candidateUtc = toUtc(candidateLocal, zone)
                if (!candidateUtc.isAfter(nowUtc)) continue
                if (best == null || candidateUtc.isBefore(best.utc)) {
                    best = NextSchedule(candidateUtc, candidate)
                }
                break
            }
        }
        return best
    }

    private fun localDateTime(zone: ZoneId, utc: Instant) =
        utc.atZone(zone).toLocalDateTime()

    private fun toUtc(local: java.time.LocalDateTime, zone: ZoneId): Instant =
        local.atZone(zone).toInstant()

    private fun dotNetDay(day: DayOfWeek): Int = day.value % 7
}
