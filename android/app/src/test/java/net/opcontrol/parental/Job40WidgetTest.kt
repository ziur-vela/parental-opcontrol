// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.HomeWidgetBuilder
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TimerPresentationRules
import net.opcontrol.parental.core.WidgetProgressColor
import net.opcontrol.parental.core.WidgetRowKind
import net.opcontrol.parental.core.WidgetSize
import net.opcontrol.parental.core.WidgetState
import net.opcontrol.parental.core.WidgetTextKey
import net.opcontrol.parental.core.WidgetTexts
import net.opcontrol.parental.storage.AppDailyUsageDto
import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class Job40WidgetTest {
    private val now = Instant.parse("2026-12-22T18:00:00Z")
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)

    private class FakeTexts : WidgetTexts {
        private val templates = mapOf(
            WidgetTextKey.TIME_LEFT_TODAY to "Time left today",
            WidgetTextKey.BONUS_TIME_LEFT to "Bonus time left",
            WidgetTextKey.LOCKS_IN to "Locks in",
            WidgetTextKey.NO_LIMIT to "No limit",
            WidgetTextKey.NO_DATA to "No data",
            WidgetTextKey.UNLOCKED to "Unlocked",
            WidgetTextKey.UNLOCKED_UNTIL to "Unlocked until",
            WidgetTextKey.PARENTS_UNLOCKED to "Your parents unlocked this phone",
            WidgetTextKey.LOCKED to "Locked",
            WidgetTextKey.ALMOST_OUT to "Almost out",
            WidgetTextKey.BONUS_CHIP to "Bonus +%1\$d",
            WidgetTextKey.USED_OF to "Used %1\$s of %2\$s",
            WidgetTextKey.USED_NO_LIMIT to "Used %1\$s",
            WidgetTextKey.SAVE_WORK_SUFFIX to " · save your work",
            WidgetTextKey.FROM_PARENT_UNTIL to "From %1\$s, until %2\$s",
            WidgetTextKey.FROM_PARENT_UNTIL_USED_UP to "From %1\$s, until %2\$s · daily limit used up",
            WidgetTextKey.LOCKS_WHEN_BONUS_ENDS to "Locks when the bonus ends",
            WidgetTextKey.NEXT_LOCK_NAME to "Next lock: %1\$s",
            WidgetTextKey.NEXT_LOCK to "Next lock",
            WidgetTextKey.DAILY_LIMIT to "Daily limit",
            WidgetTextKey.DAILY_LIMIT_AT to "at %1\$s",
            WidgetTextKey.DAILY_LIMIT_RESETS to "Daily limit resets at",
            WidgetTextKey.UNLOCKS_AGAIN to "Unlocks again",
            WidgetTextKey.UNLOCK_TIME to "Unlocks at %1\$s",
            WidgetTextKey.UNTIL to "until %1\$s",
            WidgetTextKey.MESSAGE_ROW to "%1\$s: %2\$s",
            WidgetTextKey.APP_LIMIT to "%1\$s limit",
            WidgetTextKey.MOST_USED to "Most used: %1\$s",
            WidgetTextKey.MINUTES_LEFT to "%1\$s left",
            WidgetTextKey.LOCKED_BY to "Locked by %1\$s",
            WidgetTextKey.LOCKED_GENERIC to "Locked",
            WidgetTextKey.DAILY_LIMIT_REACHED to "Daily limit reached",
            WidgetTextKey.YOUR_PARENTS to "your parents",
            WidgetTextKey.LEFT_TODAY_SHORT to "left today",
            WidgetTextKey.MESSAGE_PARENTS to "Message parents",
            WidgetTextKey.LUNA_CHAT to "Luna Chat"
        )

        override fun get(key: WidgetTextKey, vararg args: Any): String {
            val template = templates[key] ?: ""
            return if (args.isEmpty()) template else String.format(Locale.US, template, *args)
        }
    }

    private val texts = FakeTexts()

    private fun result(
        locked: Boolean = false,
        reason: LockEngineReason = LockEngineReason.NONE,
        timeKind: LockEngineTimeKind = LockEngineTimeKind.NONE,
        timeUntilLockSeconds: Int? = null,
        limitRemainingSeconds: Int? = null,
        limitMinutes: Int? = null,
        endsUtc: Instant? = null,
        scheduleName: String? = null,
        nextLockAtUtc: Instant? = null,
        nextScheduleName: String? = null,
        hasPill: Boolean = false,
        activeOverride: LockOverrideKind = LockOverrideKind.NONE,
        activeOverrideStartUtc: Instant? = null,
        activeOverrideEndUtc: Instant? = null
    ) = LockEngineResult(
        isLocked = locked,
        reason = reason,
        scheduleName = scheduleName,
        endsUtc = endsUtc,
        timeUntilLockKind = timeKind,
        timeUntilLockSeconds = timeUntilLockSeconds,
        timeUntilLockIsUsage = timeKind == LockEngineTimeKind.DAILY_LIMIT,
        nextLockAtUtc = nextLockAtUtc,
        nextScheduleLockUtc = nextScheduleName?.let { nextLockAtUtc },
        nextScheduleName = nextScheduleName,
        activeOverride = activeOverride,
        activeOverrideStartUtc = activeOverrideStartUtc,
        activeOverrideEndUtc = activeOverrideEndUtc,
        limitRemainingSeconds = limitRemainingSeconds,
        limitMinutes = limitMinutes,
        unlockedUntilUtc = null,
        hasPill = hasPill
    )

    private fun build(
        state: DeviceStateDto?,
        result: LockEngineResult?,
        unreadMessage: HomeWidgetBuilder.UnreadMessage? = null,
        unreadCount: Int = 0
    ) = HomeWidgetBuilder.build(
        HomeWidgetBuilder.Input(
            state = state,
            result = result,
            now = now,
            unreadMessage = unreadMessage,
            unreadCount = unreadCount,
            texts = texts,
            timeFormat = { timeFormatter.format(it) }
        )
    )

    private fun dailyState(
        todayMinutes: Int = 240,
        usedSeconds: Int = 9600,
        dayEnd: Instant = Instant.parse("2026-12-23T06:00:00Z")
    ) = DeviceStateDto(
        parentDisplayName = "Dad",
        dailyLimit = DailyLimitDto(
            enabled = true,
            todayMinutes = todayMinutes,
            usedTodaySeconds = usedSeconds,
            dayStartUtc = dayEnd.minusSeconds(86400).toString(),
            dayEndUtc = dayEnd.toString()
        )
    )

    @Test
    fun size_selection_matches_large_row_small_and_defaults_to_large() {
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(0, 0))
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(358, 250))
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(240, 220))
        assertEquals(WidgetSize.ROW, HomeWidgetBuilder.selectSize(358, 112))
        assertEquals(WidgetSize.ROW, HomeWidgetBuilder.selectSize(358, 170))
        assertEquals(WidgetSize.SMALL, HomeWidgetBuilder.selectSize(166, 166))
        assertEquals(WidgetSize.SMALL, HomeWidgetBuilder.selectSize(110, 110))
        assertEquals(WidgetSize.TALL, HomeWidgetBuilder.selectSize(415, 312))
        assertEquals(WidgetSize.TALL, HomeWidgetBuilder.selectSize(358, 300))
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(358, 290))
    }

    @Test
    fun normal_state_shows_time_left_progress_and_priority_rows() {
        val state = dailyState().copy(
            lunaEnabled = true,
            appUsage = listOf(
                AppDailyUsageDto(identity = "android:youtube", usedTodaySeconds = 180, limitMinutes = 15, displayName = "YouTube")
            )
        )
        val lock = result(
            limitRemainingSeconds = 4800,
            limitMinutes = 240,
            nextLockAtUtc = Instant.parse("2026-12-22T21:00:00Z"),
            nextScheduleName = "Bedtime",
            hasPill = true
        )
        val content = build(
            state,
            lock,
            unreadMessage = HomeWidgetBuilder.UnreadMessage("Mom", "Dinner's ready!", now.minusSeconds(60).toString()),
            unreadCount = 1
        )
        assertEquals(WidgetState.NORMAL, content.state)
        assertEquals("Time left today", content.label)
        assertEquals("1h 20m", content.timeText)
        assertEquals("Unlocked", content.chipText)
        assertEquals(67, content.progressPercent)
        assertEquals(WidgetProgressColor.GOLD, content.progressColor)
        assertEquals("Used 2h 40m of 4h", content.subText)
        assertEquals(3, content.rows.size)
        assertEquals(WidgetRowKind.MESSAGE, content.rows[0].kind)
        assertEquals("Mom: Dinner's ready!", content.rows[0].text)
        assertEquals(WidgetRowKind.APP_LIMIT, content.rows[1].kind)
        assertEquals("YouTube limit", content.rows[1].text)
        assertEquals("12m left", content.rows[1].value)
        assertEquals(WidgetRowKind.NEXT_LOCK, content.rows[2].kind)
        assertEquals("Next lock: Bedtime", content.rows[2].text)
        assertEquals("21:00", content.rows[2].value)
        assertTrue(content.showLuna)
        assertEquals(1, content.unreadCount)
    }

    @Test
    fun normal_state_rows_fall_back_to_next_lock_when_no_message_or_app_limit() {
        val state = dailyState().copy(
            appUsage = listOf(
                AppDailyUsageDto(identity = "android:youtube", usedTodaySeconds = 600, limitMinutes = 60, displayName = "YouTube")
            )
        )
        val lock = result(
            limitRemainingSeconds = 4800,
            limitMinutes = 240,
            nextLockAtUtc = Instant.parse("2026-12-22T21:00:00Z"),
            nextScheduleName = "Bedtime",
            hasPill = true
        )
        val content = build(state, lock)
        assertEquals(2, content.rows.size)
        assertEquals(WidgetRowKind.NEXT_LOCK, content.rows[0].kind)
        assertEquals("Next lock: Bedtime", content.rows[0].text)
        assertEquals("21:00", content.rows[0].value)
        assertEquals(WidgetRowKind.DAILY_RESET, content.rows[1].kind)
        assertEquals("Daily limit resets at", content.rows[1].text)
    }

    @Test
    fun bonus_time_shows_bonus_left_in_widget_and_timer_rules_not_used_daily_limit() {
        val start = now.minusSeconds(18 * 60)
        val until = now.plusSeconds(42 * 60)
        val state = dailyState(usedSeconds = 4 * 3600).copy(
            bonusStartUtc = start.toString(),
            bonusUntilUtc = until.toString(),
            bonusMinutes = 60
        )
        val lock = result(
            limitRemainingSeconds = 0,
            limitMinutes = 240,
            hasPill = true,
            activeOverride = LockOverrideKind.BONUS,
            activeOverrideStartUtc = start,
            activeOverrideEndUtc = until
        )
        val content = build(
            state,
            lock,
            unreadMessage = HomeWidgetBuilder.UnreadMessage("Mom", "Dinner's ready!", now.minusSeconds(60).toString()),
            unreadCount = 1
        )
        assertEquals(WidgetState.BONUS, content.state)
        assertEquals("Bonus time left", content.label)
        assertEquals("42m", content.timeText)
        assertEquals("Bonus +60", content.chipText)
        assertEquals(70, content.progressPercent)
        assertEquals(WidgetProgressColor.GREEN, content.progressColor)
        assertTrue(content.subText.contains("From Dad, until 18:42"))
        assertTrue(content.subText.contains("daily limit used up"))
        assertEquals(WidgetRowKind.ALERT, content.rows[0].kind)
        assertEquals("Locks when the bonus ends", content.rows[0].text)
        assertEquals("18:42", content.rows[0].value)
        assertEquals(WidgetRowKind.MESSAGE, content.rows[1].kind)

        val rules = TimerPresentationRules.compute(state, lock, now)
        assertTrue(rules.bonusActive)
        assertEquals(TimerLeftLabel.BONUS_TIME_LEFT, rules.label)
        assertEquals(42 * 60, rules.leftSeconds)
        assertEquals(70, rules.progressPercent)
        assertEquals(60, rules.bonusMinutes)
    }

    @Test
    fun timer_rules_keep_daily_limit_time_left_when_no_bonus() {
        val state = dailyState()
        val lock = result(limitRemainingSeconds = 4800, limitMinutes = 240)
        val rules = TimerPresentationRules.compute(state, lock, now)
        assertFalse(rules.bonusActive)
        assertEquals(TimerLeftLabel.TIME_LEFT_TODAY, rules.label)
        assertEquals(4800, rules.leftSeconds)
        assertEquals(67, rules.progressPercent)
    }

    @Test
    fun about_to_lock_state_uses_15_minute_threshold_and_save_work_hint() {
        val state = dailyState(usedSeconds = 3 * 3600 + 52 * 60)
        val lock = result(
            timeKind = LockEngineTimeKind.DAILY_LIMIT,
            timeUntilLockSeconds = 480,
            limitRemainingSeconds = 480,
            limitMinutes = 240,
            hasPill = true,
            nextLockAtUtc = Instant.parse("2026-12-22T21:00:00Z"),
            nextScheduleName = "Bedtime"
        )
        val content = build(state, lock)
        assertEquals(WidgetState.ABOUT_TO_LOCK, content.state)
        assertEquals("Locks in", content.label)
        assertEquals("8m", content.timeText)
        assertEquals("Almost out", content.chipText)
        assertEquals(3, content.progressPercent)
        assertEquals(WidgetProgressColor.ORANGE, content.progressColor)
        assertEquals("Used 3h 52m of 4h · save your work", content.subText)
        assertEquals(WidgetRowKind.ALERT, content.rows[0].kind)
        assertEquals("Daily limit", content.rows[0].text)
        assertEquals("at 18:08", content.rows[0].value)

        val later = result(
            timeKind = LockEngineTimeKind.SCHEDULE,
            timeUntilLockSeconds = 901,
            limitRemainingSeconds = 3600,
            limitMinutes = 240,
            nextLockAtUtc = now.plusSeconds(901),
            nextScheduleName = "Bedtime",
            hasPill = true
        )
        assertEquals(WidgetState.NORMAL, build(state, later).state)
    }

    @Test
    fun locked_state_shows_reason_unlock_time_and_hides_luna() {
        val state = DeviceStateDto(parentDisplayName = "Mom", lunaEnabled = true)
        val until = Instant.parse("2026-12-23T02:00:00Z")
        val lock = result(
            locked = true,
            reason = LockEngineReason.SCHEDULE,
            scheduleName = "Bedtime",
            endsUtc = until
        )
        val content = build(state, lock, unreadCount = 0)
        assertEquals(WidgetState.LOCKED, content.state)
        assertEquals("Locked", content.chipText)
        assertEquals("0m", content.timeText)
        assertEquals("Locked by Bedtime", content.subText)
        assertEquals(WidgetRowKind.ALERT, content.rows[0].kind)
        assertEquals("Unlocks again", content.rows[0].text)
        assertEquals("02:00", content.rows[0].value)
        assertFalse(content.showLuna)

        val daily = build(state, lock.copy(reason = LockEngineReason.DAILY_LIMIT, scheduleName = null))
        assertEquals("Daily limit reached", daily.subText)
        val parent = build(state, lock.copy(reason = LockEngineReason.LOCK_NOW, scheduleName = null, endsUtc = null))
        assertEquals("Locked by Mom", parent.subText)
    }

    @Test
    fun no_limit_and_no_data_states() {
        val noLimitState = DeviceStateDto(dailyLimit = DailyLimitDto(enabled = false))
        val noLimit = build(noLimitState, result(limitRemainingSeconds = null, limitMinutes = null))
        assertEquals(WidgetState.NO_LIMIT, noLimit.state)
        assertEquals("No limit", noLimit.timeText)
        assertEquals("Unlocked", noLimit.chipText)
        assertNull(noLimit.progressPercent)

        val noData = build(null, null)
        assertEquals(WidgetState.NO_DATA, noData.state)
        assertEquals("--", noData.timeText)
        assertEquals("No data", noData.chipText)
        assertTrue(noData.rows.isEmpty())
        assertFalse(noData.showLuna)
    }

    @Test
    fun app_limit_row_only_for_15_minutes_or_less_and_picks_most_urgent() {
        val state = dailyState().copy(
            appUsage = listOf(
                AppDailyUsageDto(identity = "android:a", usedTodaySeconds = 0, limitMinutes = 20, displayName = "LongApp"),
                AppDailyUsageDto(identity = "android:b", usedTodaySeconds = 60, limitMinutes = 10, displayName = "ShortApp"),
                AppDailyUsageDto(identity = "android:c", usedTodaySeconds = 0, limitMinutes = 15, displayName = "MidApp")
            )
        )
        val lock = result(limitRemainingSeconds = 4800, limitMinutes = 240, hasPill = true)
        val content = build(state, lock)
        assertEquals(2, content.rows.size)
        assertEquals(WidgetRowKind.APP_LIMIT, content.rows[0].kind)
        assertEquals("ShortApp limit", content.rows[0].text)
        assertEquals("9m left", content.rows[0].value)
        assertEquals(WidgetRowKind.DAILY_RESET, content.rows[1].kind)

        val onlyLong = state.copy(
            appUsage = listOf(
                AppDailyUsageDto(identity = "android:a", usedTodaySeconds = 0, limitMinutes = 20, displayName = "LongApp")
            )
        )
        val none = build(onlyLong, lock)
        assertTrue(none.rows.none { it.kind == WidgetRowKind.APP_LIMIT })
    }
}
