// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LockCycle
import net.opcontrol.parental.core.LockEngine
import net.opcontrol.parental.core.LockEngineInput
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockRules
import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.ScheduleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class LockEnginePortedTest {
    private val utc: ZoneId = ZoneOffset.UTC

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Instant =
        java.time.LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.UTC)

    private fun atLocal(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int): Instant =
        java.time.LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()

    private fun daily(nowUtc: Instant, zone: ZoneId, minutes: Int, usedSeconds: Int): DailyLimitDto {
        val localDate = nowUtc.atZone(zone).toLocalDate()
        val start = localDate.atStartOfDay(zone).toInstant()
        val end = localDate.plusDays(1).atStartOfDay(zone).toInstant()
        return DailyLimitDto(true, minutes, usedSeconds, start.toString(), end.toString())
    }

    private fun scheduleOn(nowUtc: Instant, zone: ZoneId, start: Int, end: Int, name: String = "Bedtime"): ScheduleDto {
        val local = nowUtc.atZone(zone)
        val dotNetDay = local.dayOfWeek.value % 7
        return ScheduleDto(UUID.randomUUID().toString(), name, 1 shl dotNetDay, start, end, true)
    }

    private fun schedule(mask: Int, start: Int, end: Int, name: String = "Bedtime"): ScheduleDto =
        ScheduleDto(UUID.randomUUID().toString(), name, mask, start, end, true)

    private fun evaluate(
        now: Instant,
        schedules: List<ScheduleDto>,
        daily: DailyLimitDto?,
        bonusStart: Instant? = null,
        bonusEnd: Instant? = null,
        unlockStart: Instant? = null,
        unlockEnd: Instant? = null,
        manualLock: Boolean = false,
        zone: ZoneId = utc
    ): LockEngineResult = LockEngine.evaluate(
        LockEngineInput(
            manualLock,
            unlockStart,
            unlockEnd,
            bonusStart,
            bonusEnd,
            if (bonusEnd != null && bonusStart != null) {
                java.time.Duration.between(bonusStart, bonusEnd).toMinutes().toInt()
            } else {
                null
            },
            schedules,
            daily,
            now,
            zone
        )
    )

    @Test
    fun rule_1_schedule_first_when_it_is_sooner_than_the_limit() {
        val now = at(2026, 10, 19, 16, 33)
        val schedule = scheduleOn(now, utc, 17 * 60, 19 * 60)
        val result = evaluate(now, listOf(schedule), daily(now, utc, 120, 92 * 60))
        assertFalse(result.isLocked)
        assertEquals(LockEngineTimeKind.SCHEDULE, result.timeUntilLockKind)
        assertEquals(27 * 60, result.timeUntilLockSeconds)
        assertEquals(28 * 60, result.limitRemainingSeconds)
    }

    @Test
    fun rule_2_daily_limit_first_when_it_is_sooner_than_the_schedule() {
        val now = at(2026, 10, 19, 16, 33)
        val schedule = scheduleOn(now, utc, 17 * 60, 19 * 60)
        val result = evaluate(now, listOf(schedule), daily(now, utc, 120, 100 * 60))
        assertFalse(result.isLocked)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, result.timeUntilLockKind)
        assertEquals(20 * 60, result.timeUntilLockSeconds)
        assertTrue(result.timeUntilLockIsUsage)
    }

    @Test
    fun rule_3_bonus_is_free_then_the_schedule_locks_and_the_limit_is_kept() {
        val now = at(2026, 10, 19, 17, 0)
        val schedule = scheduleOn(now, utc, 17 * 60, 19 * 60)
        val daily = daily(now, utc, 120, 92 * 60)
        val during = evaluate(now, listOf(schedule), daily, bonusStart = now, bonusEnd = now.plusSeconds(30 * 60))
        assertFalse(during.isLocked)
        assertEquals(LockOverrideKind.BONUS, during.activeOverride)
        assertEquals(30 * 60, during.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.SCHEDULE, during.timeUntilLockKind)

        val after = evaluate(now.plusSeconds(30 * 60), listOf(schedule), daily, bonusStart = now, bonusEnd = now.plusSeconds(30 * 60))
        assertTrue(after.isLocked)
        assertEquals(LockEngineReason.SCHEDULE, after.reason)
        assertEquals(28 * 60, after.limitRemainingSeconds)
    }

    @Test
    fun rule_4_after_a_schedule_window_the_remaining_limit_can_be_used() {
        val schedule = scheduleOn(at(2026, 10, 19, 17, 0), utc, 17 * 60, 19 * 60)
        val atEnd = at(2026, 10, 19, 19, 0)
        val daily = daily(atEnd, utc, 120, 92 * 60)
        val next = evaluate(atEnd, listOf(schedule), daily)
        assertFalse(next.isLocked)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, next.timeUntilLockKind)
        assertEquals(28 * 60, next.timeUntilLockSeconds)

        val outOfLimitNow = at(2026, 10, 19, 19, 28)
        val outOfLimit = evaluate(outOfLimitNow, listOf(schedule), daily(outOfLimitNow, utc, 120, 120 * 60))
        assertTrue(outOfLimit.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, outOfLimit.reason)
    }

    @Test
    fun rule_5_bonus_after_the_limit_ran_out_locks_again_at_the_bonus_end() {
        val now = at(2026, 10, 19, 14, 0)
        val schedule = scheduleOn(now, utc, 17 * 60, 19 * 60)
        val daily = daily(now, utc, 120, 120 * 60)
        assertTrue(evaluate(now, listOf(schedule), daily).isLocked)
        val during = evaluate(now, listOf(schedule), daily, bonusStart = now, bonusEnd = now.plusSeconds(30 * 60))
        assertFalse(during.isLocked)
        assertEquals(30 * 60, during.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, during.timeUntilLockKind)
        val after = evaluate(now.plusSeconds(30 * 60), listOf(schedule), daily, bonusStart = now, bonusEnd = now.plusSeconds(30 * 60))
        assertTrue(after.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, after.reason)
        assertEquals(0, after.limitRemainingSeconds)
    }

    @Test
    fun rule_6_unlock_before_an_overnight_schedule_skips_it_until_the_override_ends() {
        val now = at(2026, 10, 19, 20, 25)
        val schedule = scheduleOn(now, utc, 20 * 60 + 30, 7 * 60)
        val until = at(2026, 10, 20, 0, 0)
        val during = evaluate(now, listOf(schedule), null, unlockStart = now, unlockEnd = until)
        assertFalse(during.isLocked)
        assertEquals(LockOverrideKind.UNLOCK, during.activeOverride)
        assertEquals(LockEngineTimeKind.SCHEDULE, during.timeUntilLockKind)
        assertEquals((until.epochSecond - now.epochSecond).toInt(), during.timeUntilLockSeconds)

        val atScheduleStart = evaluate(at(2026, 10, 19, 20, 30), listOf(schedule), null, unlockStart = now, unlockEnd = until)
        assertFalse(atScheduleStart.isLocked)

        val atMidnight = evaluate(until, listOf(schedule), null, unlockStart = now, unlockEnd = until)
        assertTrue(atMidnight.isLocked)
        assertEquals(LockEngineReason.SCHEDULE, atMidnight.reason)
    }

    @Test
    fun rule_7_unlock_while_daily_locked_is_free_then_locks_at_the_end() {
        val now = at(2026, 10, 19, 14, 0)
        val daily = daily(now, utc, 120, 120 * 60)
        val until = now.plusSeconds(3600)
        val during = evaluate(now, emptyList(), daily, unlockStart = now, unlockEnd = until)
        assertFalse(during.isLocked)
        assertEquals(3600, during.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, during.timeUntilLockKind)
        val after = evaluate(until, emptyList(), daily, unlockStart = now, unlockEnd = until)
        assertTrue(after.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, after.reason)
    }

    @Test
    fun device_lock_bonus_suspends_only_until_the_suspension_end_and_relocks_offline() {
        val now = at(2026, 12, 22, 17, 0)
        val suspendedUntil = now.plusSeconds(15 * 60)
        val during = LockEngine.evaluate(
            LockEngineInput(
                false, null, null, null, null, null, emptyList(), null, now, utc,
                deviceLockActive = true,
                deviceLockSuspendedUntilUtc = suspendedUntil
            )
        )
        assertFalse(during.isLocked)
        assertEquals(LockOverrideKind.BONUS, during.activeOverride)
        assertEquals(15 * 60, during.timeUntilLockSeconds)
        assertEquals(suspendedUntil, during.unlockedUntilUtc)

        val after = LockEngine.evaluate(
            LockEngineInput(
                false, null, null, null, null, null, emptyList(), null, suspendedUntil.plusSeconds(1), utc,
                deviceLockActive = true,
                deviceLockSuspendedUntilUtc = suspendedUntil
            )
        )
        assertTrue(after.isLocked)
        assertEquals(LockEngineReason.LOCK_NOW, after.reason)
    }

    @Test
    fun per_device_pin_bonus_overrides_manual_lock_and_manual_lock_returns_at_expiry() {
        val now = at(2026, 12, 22, 17, 0)
        val bonusEnd = now.plusSeconds(20 * 60)
        val during = LockEngine.evaluate(
            LockEngineInput(
                true, null, null, null, null, null, emptyList(), null, now, utc,
                devicePinBonusStartUtc = now,
                devicePinBonusUntilUtc = bonusEnd,
                devicePinBonusMinutes = 20
            )
        )
        assertFalse(during.isLocked)
        assertEquals(LockOverrideKind.BONUS, during.activeOverride)
        assertEquals(20 * 60, during.timeUntilLockSeconds)

        val after = LockEngine.evaluate(
            LockEngineInput(
                true, null, null, null, null, null, emptyList(), null, bonusEnd.plusSeconds(1), utc,
                devicePinBonusStartUtc = now,
                devicePinBonusUntilUtc = bonusEnd,
                devicePinBonusMinutes = 20
            )
        )
        assertTrue(after.isLocked)
        assertEquals(LockEngineReason.LOCK_NOW, after.reason)
    }

    @Test
    fun rule_8_a_new_bonus_extends_from_the_current_bonus_end() {
        val now = at(2026, 10, 19, 14, 0)
        val currentStart = now.minusSeconds(10 * 60)
        val currentEnd = now.plusSeconds(20 * 60)
        val (start, end) = LockEngine.extendBonus(currentStart, currentEnd, now, 30)
        assertEquals(currentStart, start)
        assertEquals(currentEnd.plusSeconds(30 * 60), end)
    }

    @Test
    fun rule_9_lock_now_cancels_bonus_and_unlock() {
        val now = at(2026, 10, 19, 14, 0)
        val result = evaluate(
            now, emptyList(), null,
            bonusStart = now.minusSeconds(5 * 60), bonusEnd = now.plusSeconds(25 * 60),
            unlockStart = now.minusSeconds(5 * 60), unlockEnd = now.plusSeconds(3600),
            manualLock = true
        )
        assertTrue(result.isLocked)
        assertEquals(LockEngineReason.LOCK_NOW, result.reason)
        assertEquals(LockOverrideKind.LOCK_NOW, result.activeOverride)
        assertEquals(0, result.timeUntilLockSeconds)
        assertFalse(result.hasPill)
    }

    @Test
    fun rule_10_overnight_schedule_and_midnight_reset() {
        val start = at(2026, 10, 19, 21, 0)
        val schedule = scheduleOn(start, utc, 21 * 60, 7 * 60)
        val beforeMidnight = daily(start, utc, 120, 120 * 60)
        assertTrue(evaluate(at(2026, 10, 19, 23, 0), listOf(schedule), beforeMidnight).isLocked)

        val afterMidnight = at(2026, 10, 20, 0, 30)
        val freshDay = daily(afterMidnight, utc, 120, 0)
        val atMidnight = evaluate(afterMidnight, listOf(schedule), freshDay)
        assertTrue(atMidnight.isLocked)
        assertEquals(LockEngineReason.SCHEDULE, atMidnight.reason)

        val morning = evaluate(at(2026, 10, 20, 7, 0), listOf(schedule), freshDay)
        assertFalse(morning.isLocked)
        assertEquals(120 * 60, morning.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, morning.timeUntilLockKind)
    }

    @Test
    fun rule_11_idle_time_does_not_change_the_daily_limit_countdown() {
        val now = at(2026, 10, 19, 14, 0)
        val daily = daily(now, utc, 120, 60 * 60)
        val before = evaluate(now, emptyList(), daily)
        val afterIdle = evaluate(now.plusSeconds(20 * 60), emptyList(), daily)
        assertEquals(60 * 60, before.timeUntilLockSeconds)
        assertEquals(before.timeUntilLockSeconds, afterIdle.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.DAILY_LIMIT, afterIdle.timeUntilLockKind)
    }

    @Test
    fun rule_12_offline_engine_uses_the_saved_rules_and_local_count() {
        val now = at(2026, 10, 19, 14, 0)
        val daily = daily(now, utc, 120, 90 * 60)
        val result = evaluate(now, emptyList(), daily)
        assertEquals(30 * 60, result.timeUntilLockSeconds)
        val offlineAfterUse = evaluate(now, emptyList(), daily(now, utc, 120, 120 * 60))
        assertTrue(offlineAfterUse.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, offlineAfterUse.reason)
    }

    @Test
    fun rule_13_phoenix_and_a_dst_zone_use_the_device_day() {
        val phoenix = ZoneId.of("America/Phoenix")
        val pacific = ZoneId.of("America/Los_Angeles")
        for (zone in listOf(phoenix, pacific)) {
            val now = atLocal(zone, 2026, 7, 15, 18, 0)
            val schedule = scheduleOn(now, zone, 19 * 60, 20 * 60)
            val daily = daily(now, zone, 120, 60 * 60)
            val result = evaluate(now, listOf(schedule), daily, zone = zone)
            assertEquals(60 * 60, result.timeUntilLockSeconds)
            assertEquals(LockEngineTimeKind.SCHEDULE, result.timeUntilLockKind)
        }
    }

    @Test
    fun rule_14_no_rules_never_locks_and_has_no_pill() {
        val now = at(2026, 10, 19, 14, 0)
        val result = evaluate(now, emptyList(), null)
        assertFalse(result.isLocked)
        assertEquals(LockEngineReason.NONE, result.reason)
        assertNull(result.timeUntilLockSeconds)
        assertFalse(result.hasPill)
        assertNull(result.nextScheduleLockUtc)
    }

    @Test
    fun multiple_schedule_windows_use_the_active_or_earliest_upcoming_window() {
        val dayMask = 1 shl (at(2026, 10, 19, 0, 0).atZone(utc).dayOfWeek.value % 7)
        val schedules = listOf(
            schedule(dayMask, 10 * 60, 12 * 60, "School"),
            schedule(dayMask, 15 * 60, 17 * 60, "Homework")
        )
        val active = at(2026, 10, 19, 11, 0)
        val activeEval = evaluate(active, schedules, null)
        assertTrue(activeEval.isLocked)
        assertEquals(LockEngineReason.SCHEDULE, activeEval.reason)
        assertEquals("School", activeEval.scheduleName)
        assertEquals(at(2026, 10, 19, 12, 0), activeEval.endsUtc)
        assertEquals(LockCycle(at(2026, 10, 19, 12, 0), "School"), LockRules.nextLockCycle(schedules, utc, active))

        val upcoming = at(2026, 10, 19, 13, 0)
        val upcomingEval = evaluate(upcoming, schedules, null)
        assertFalse(upcomingEval.isLocked)
        assertEquals(LockEngineTimeKind.SCHEDULE, upcomingEval.timeUntilLockKind)
        assertEquals(2 * 3600, upcomingEval.timeUntilLockSeconds)
        assertEquals("Homework", upcomingEval.nextScheduleName)
        assertEquals(LockCycle(at(2026, 10, 19, 17, 0), "Homework"), LockRules.nextLockCycle(schedules, utc, upcoming))
    }

    @Test
    fun foundation_countdown_uses_the_shared_engine_when_bonus_is_active() {
        val now = at(2026, 10, 19, 16, 30)
        val schedule = scheduleOn(now, utc, 17 * 60, 19 * 60)
        val result = evaluate(
            now, listOf(schedule), null,
            bonusStart = now, bonusEnd = now.plusSeconds(30 * 60)
        )
        assertFalse(result.isLocked)
        assertEquals(LockOverrideKind.BONUS, result.activeOverride)
        assertEquals(30 * 60, result.timeUntilLockSeconds)
        assertEquals(LockEngineTimeKind.SCHEDULE, result.timeUntilLockKind)
    }

    @Test
    fun foundation_bonus_is_free_time_then_normal_rules_apply_again() {
        val now = at(2026, 10, 19, 12, 0)
        val bonusUntil = now.plusSeconds(15 * 60)
        val schedules = listOf(schedule(1 shl 1, 12 * 60 + 15, 13 * 60))
        val during = LockRules.evaluate(false, null, bonusUntil, schedules, utc, now.plusSeconds(5 * 60))
        assertFalse(during.isLocked)
        assertEquals("bonus", during.reason)
        val after = LockRules.evaluate(false, null, bonusUntil, schedules, utc, now.plusSeconds(16 * 60))
        assertTrue(after.isLocked)
        assertEquals("schedule", after.reason)
    }

    @Test
    fun foundation_lock_now_wins_and_unlock_overrides_normal_rules() {
        val now = at(2026, 10, 18, 12, 0)
        assertTrue(LockRules.evaluate(true, now.plusSeconds(600), null, emptyList(), utc, now).isLocked)
        assertFalse(LockRules.evaluate(false, now.plusSeconds(600), null, emptyList(), utc, now).isLocked)
        assertFalse(LockRules.evaluate(false, null, null, emptyList(), utc, now).isLocked)
    }

    @Test
    fun foundation_overnight_schedule_spans_midnight() {
        val monday = at(2026, 10, 19, 23, 0)
        val schedules = listOf(schedule(1 shl 1, 22 * 60, 6 * 60))
        assertNotNull(LockRules.activeSchedule(schedules, utc, monday))
        assertNotNull(LockRules.activeSchedule(schedules, utc, monday.plusSeconds(6 * 3600)))
        assertNull(LockRules.activeSchedule(schedules, utc, monday.plusSeconds(13 * 3600)))
    }

    @Test
    fun foundation_next_lock_cycle_uses_current_or_upcoming_window_end() {
        val mondayNight = at(2026, 10, 19, 23, 0)
        val schedules = listOf(schedule(1 shl 1, 22 * 60, 6 * 60))
        assertEquals(at(2026, 10, 20, 6, 0), LockRules.nextLockCycleUtc(schedules, utc, mondayNight))
        val mondayNoon = at(2026, 10, 19, 12, 0)
        assertEquals(at(2026, 10, 20, 6, 0), LockRules.nextLockCycleUtc(schedules, utc, mondayNoon))
    }

    @Test
    fun foundation_unlock_until_next_without_schedules_uses_daily_limit_or_midnight() {
        val now = at(2026, 10, 19, 21, 0)
        val dayEnd = at(2026, 10, 20, 0, 0)
        val daily = DailyLimitDto(true, 300, 18000, now.toString(), dayEnd.toString())
        assertEquals(dayEnd, LockRules.nextLockCycleUtc(emptyList(), utc, now, daily))
        assertEquals(dayEnd, LockRules.nextLockCycleUtc(emptyList(), utc, now))
        val overrideState = LockRules.evaluate(false, dayEnd, null, emptyList(), utc, now, daily)
        assertFalse(overrideState.isLocked)
        assertEquals("override", overrideState.reason)
        assertEquals(dayEnd, overrideState.endsUtc)
    }

    @Test
    fun foundation_unlock_until_next_skips_the_upcoming_schedule_window() {
        val mondayNoon = at(2026, 10, 19, 12, 0)
        val schedules = listOf(schedule(1 shl 1, 20 * 60 + 30, 22 * 60, "Bedtime"))
        val cycle = LockRules.nextLockCycle(schedules, utc, mondayNoon)
        assertEquals(at(2026, 10, 19, 22, 0), cycle.utc)
        assertEquals("Bedtime", cycle.scheduleName)
        assertFalse(
            LockRules.evaluate(
                false, cycle.utc, null, schedules, utc,
                at(2026, 10, 19, 20, 30)
            ).isLocked
        )
    }

    @Test
    fun foundation_unlock_until_next_ends_at_the_active_schedule_end() {
        val mondayNight = at(2026, 10, 19, 23, 0)
        val schedules = listOf(schedule(1 shl 1, 22 * 60, 6 * 60, "Bedtime"))
        val cycle = LockRules.nextLockCycle(schedules, utc, mondayNight)
        assertEquals(at(2026, 10, 20, 6, 0), cycle.utc)
        assertEquals("Bedtime", cycle.scheduleName)
    }

    @Test
    fun foundation_unlock_until_next_prefers_an_earlier_daily_limit_day_end() {
        val mondayNight = at(2026, 10, 19, 23, 0)
        val dayEnd = at(2026, 10, 20, 0, 0)
        val daily = DailyLimitDto(true, 300, 18000, mondayNight.toString(), dayEnd.toString())
        val schedules = listOf(schedule(1 shl 1, 22 * 60, 6 * 60, "Bedtime"))
        assertEquals(dayEnd, LockRules.nextLockCycleUtc(schedules, utc, mondayNight, daily))
    }

    @Test
    fun foundation_daily_limit_applies_again_after_the_unlock_day_ends() {
        val now = at(2026, 10, 19, 21, 0)
        val dayEnd = at(2026, 10, 20, 0, 0)
        val daily = DailyLimitDto(true, 300, 18000, now.toString(), dayEnd.toString())
        val after = dayEnd.plusSeconds(60)
        assertFalse(LockRules.evaluate(false, dayEnd, null, emptyList(), utc, after, daily).isLocked)
        val afterDate = after.atZone(utc).toLocalDate()
        val sameDay = DailyLimitDto(
            true, 300, 18000,
            afterDate.atStartOfDay(utc).toInstant().toString(),
            afterDate.plusDays(1).atStartOfDay(utc).toInstant().toString()
        )
        val relocked = LockRules.evaluate(false, dayEnd, null, emptyList(), utc, after.plusSeconds(300), sameDay)
        assertTrue(relocked.isLocked)
        assertEquals("daily-limit", relocked.reason)
    }

    @Test
    fun foundation_daily_limit_locks_at_zero_and_bonus_still_overrides() {
        val now = at(2026, 10, 18, 12, 0)
        val dayStart = at(2026, 10, 18, 0, 0)
        val dayEnd = dayStart.plusSeconds(86_400)
        val daily = DailyLimitDto(true, 120, 120 * 60, dayStart.toString(), dayEnd.toString())
        val evaluation = LockRules.evaluate(false, null, null, emptyList(), utc, now, daily)
        assertTrue(evaluation.isLocked)
        assertEquals("daily-limit", evaluation.reason)
        assertEquals(dayEnd, evaluation.endsUtc)
        val withBonus = LockRules.evaluate(false, null, now.plusSeconds(15 * 60), emptyList(), utc, now, daily)
        assertFalse(withBonus.isLocked)
        assertEquals("bonus", withBonus.reason)
        assertEquals(0, LockRules.dailyLimitRemainingSeconds(daily, now))
    }

    @Test
    fun foundation_daily_limit_is_not_reached_after_midnight() {
        val dayStart = at(2026, 10, 18, 0, 0)
        val daily = DailyLimitDto(true, 120, 120 * 60, dayStart.toString(), dayStart.plusSeconds(86_400).toString())
        val afterMidnight = dayStart.plusSeconds(86_400 + 60)
        assertFalse(LockRules.dailyLimitReached(daily, afterMidnight))
        assertEquals(120 * 60, LockRules.dailyLimitRemainingSeconds(daily, afterMidnight))
    }

    @Test
    fun job20g_unlock_five_minutes_before_upcoming_schedule_skips_it_until_daily_window_ends() {
        val now = at(2026, 10, 19, 20, 25)
        val dayEnd = at(2026, 10, 20, 0, 0)
        val daily = DailyLimitDto(true, 300, 0, now.toString(), dayEnd.toString())
        val schedules = listOf(schedule(dayMask(now), 20 * 60 + 30, 7 * 60, "Bedtime"))
        val unlockUntil = LockRules.nextLockCycleUtc(schedules, utc, now, daily)
        assertEquals(dayEnd, unlockUntil)
        assertFalse(LockRules.evaluate(false, unlockUntil, null, schedules, utc, at(2026, 10, 19, 20, 30), daily).isLocked)
        assertFalse(LockRules.evaluate(false, unlockUntil, null, schedules, utc, at(2026, 10, 19, 23, 59), daily).isLocked)
        val relocked = LockRules.evaluate(false, unlockUntil, null, schedules, utc, dayEnd, daily)
        assertTrue(relocked.isLocked)
        assertEquals("schedule", relocked.reason)
        val nextDay = LockRules.evaluate(false, unlockUntil, null, schedules, utc, dayEnd.plusSeconds(8 * 3600), daily)
        assertFalse(nextDay.isLocked)
    }

    @Test
    fun job20g_unlock_while_locked_ends_at_the_active_window_end() {
        val now = at(2026, 10, 19, 23, 0)
        val schedules = listOf(schedule(dayMask(now), 22 * 60, 6 * 60, "Bedtime"))
        val end = LockRules.nextLockCycleUtc(schedules, utc, now)
        assertEquals(at(2026, 10, 20, 6, 0), end)
        assertFalse(LockRules.evaluate(false, end, null, schedules, utc, now).isLocked)
    }

    @Test
    fun job20g_unlock_with_nothing_scheduled_ends_at_midnight() {
        val now = at(2026, 10, 19, 21, 0)
        val end = LockRules.nextLockCycleUtc(emptyList(), utc, now)
        assertEquals(at(2026, 10, 20, 0, 0), end)
        assertEquals("override", LockRules.evaluate(false, end, null, emptyList(), utc, now).reason)
    }

    @Test
    fun job20g_upcoming_schedule_window_end_is_used_when_no_daily_limit_is_set() {
        val now = at(2026, 10, 19, 20, 25)
        val schedules = listOf(schedule(dayMask(now), 20 * 60 + 30, 22 * 60, "Bedtime"))
        val end = LockRules.nextLockCycleUtc(schedules, utc, now)
        assertEquals(at(2026, 10, 19, 22, 0), end)
        assertFalse(
            LockRules.evaluate(
                false, end, null, schedules, utc,
                at(2026, 10, 19, 20, 30)
            ).isLocked
        )
    }

    private fun dayMask(instant: Instant): Int = 1 shl (instant.atZone(utc).dayOfWeek.value % 7)
}
