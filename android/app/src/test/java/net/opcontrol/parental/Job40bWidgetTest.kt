// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.HomeWidgetBuilder
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.PillLabelKind
import net.opcontrol.parental.core.PillPresentationRules
import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TimerPresentationRules
import net.opcontrol.parental.core.TimerTitleKind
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

class Job40bWidgetTest {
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

    private fun dailyState(
        todayMinutes: Int = 240,
        usedSeconds: Int = 4 * 3600,
        dayEnd: Instant = Instant.parse("2026-12-23T06:00:00Z")
    ) = DeviceStateDto(
        parentDisplayName = "Dad",
        lunaEnabled = true,
        dailyLimit = DailyLimitDto(
            enabled = true,
            todayMinutes = todayMinutes,
            usedTodaySeconds = usedSeconds,
            dayStartUtc = dayEnd.minusSeconds(86400).toString(),
            dayEndUtc = dayEnd.toString()
        )
    )

    private fun build(
        state: DeviceStateDto?,
        result: LockEngineResult?,
        unreadMessage: HomeWidgetBuilder.UnreadMessage? = null,
        latestParentMessage: HomeWidgetBuilder.UnreadMessage? = null,
        mostUsedApp: HomeWidgetBuilder.MostUsedApp? = null,
        unreadCount: Int = if (unreadMessage != null) 1 else 0
    ) = HomeWidgetBuilder.build(
        HomeWidgetBuilder.Input(
            state = state,
            result = result,
            now = now,
            unreadMessage = unreadMessage,
            latestParentMessage = latestParentMessage,
            mostUsedApp = mostUsedApp,
            unreadCount = unreadCount,
            texts = texts,
            timeFormat = { timeFormatter.format(it) }
        )
    )

    @Test
    fun taller_size_is_selected_from_300dp_and_up() {
        assertEquals(WidgetSize.TALL, HomeWidgetBuilder.selectSize(415, 312))
        assertEquals(WidgetSize.TALL, HomeWidgetBuilder.selectSize(358, 300))
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(358, 250))
        assertEquals(WidgetSize.LARGE, HomeWidgetBuilder.selectSize(0, 0))
        assertEquals(WidgetSize.ROW, HomeWidgetBuilder.selectSize(358, 112))
        assertEquals(WidgetSize.SMALL, HomeWidgetBuilder.selectSize(166, 166))
    }

    @Test
    fun unlock_override_shows_unlocked_until_end_time_not_zero_minutes() {
        val end = Instant.parse("2026-12-22T18:30:00Z")
        val state = dailyState()
        val lock = result(
            limitRemainingSeconds = 0,
            limitMinutes = 240,
            hasPill = true,
            activeOverride = LockOverrideKind.UNLOCK,
            activeOverrideStartUtc = now,
            activeOverrideEndUtc = end
        )
        val content = build(state, lock)
        assertEquals(WidgetState.UNLOCKED, content.state)
        assertEquals("Unlocked until", content.label)
        assertEquals("18:30", content.timeText)
        assertEquals("Unlocked", content.chipText)
        assertEquals("Your parents unlocked this phone", content.subText)
        assertEquals(100, content.progressPercent)
        assertEquals(WidgetProgressColor.GREEN, content.progressColor)
        assertTrue(content.showLuna)
        assertEquals(WidgetRowKind.USAGE, content.rows[0].kind)
        assertEquals("Used 4h of 4h", content.rows[0].text)
        assertEquals(WidgetRowKind.DAILY_RESET, content.rows[1].kind)

        val rules = TimerPresentationRules.compute(state, lock, now)
        assertEquals(TimerLeftLabel.UNLOCKED_UNTIL, rules.label)
        assertEquals(TimerTitleKind.UNLOCKED_UNTIL, TimerPresentationRules.titleKind(rules))
        assertEquals(end, rules.unlockedUntilUtc)
        assertEquals(100, rules.progressPercent)
        assertFalse(rules.bonusActive)

        val pill = PillPresentationRules.compute(state, lock, now)
        assertTrue(pill.visible)
        assertEquals(PillLabelKind.UNLOCKED_UNTIL, pill.label)
        assertEquals(end, pill.endUtc)
        assertNull(pill.durationSeconds)
    }

    @Test
    fun unlock_override_with_unknown_end_and_no_daily_limit_shows_unlocked_without_bar() {
        val state = DeviceStateDto(dailyLimit = DailyLimitDto(enabled = false))
        val lock = result(
            activeOverride = LockOverrideKind.UNLOCK,
            activeOverrideEndUtc = null
        )
        val content = build(state, lock)
        assertEquals(WidgetState.UNLOCKED, content.state)
        assertEquals("Unlocked until", content.label)
        assertEquals("Unlocked", content.timeText)
        assertEquals("Your parents unlocked this phone", content.subText)
        assertNull(content.progressPercent)
        assertTrue(content.rows.none { it.kind == WidgetRowKind.USAGE })

        val rules = TimerPresentationRules.compute(state, lock, now)
        assertEquals(TimerLeftLabel.UNLOCKED_UNTIL, rules.label)
        assertEquals(TimerTitleKind.UNLOCKED, TimerPresentationRules.titleKind(rules))
        assertNull(rules.unlockedUntilUtc)
        assertNull(rules.progressPercent)

        val pill = PillPresentationRules.compute(state, lock, now)
        assertTrue(pill.visible)
        assertEquals(PillLabelKind.UNLOCKED, pill.label)
        assertNull(pill.endUtc)
    }

    @Test
    fun bonus_pill_and_timer_rules_use_bonus_remaining_not_total_until_lock() {
        val start = now.minusSeconds(18 * 60)
        val bonusEnd = now.plusSeconds(42 * 60)
        val state = dailyState().copy(
            bonusStartUtc = start.toString(),
            bonusUntilUtc = bonusEnd.toString(),
            bonusMinutes = 60
        )
        val lock = result(
            limitRemainingSeconds = 0,
            limitMinutes = 240,
            hasPill = true,
            timeUntilLockSeconds = 42 * 60 + 30,
            activeOverride = LockOverrideKind.BONUS,
            activeOverrideStartUtc = start,
            activeOverrideEndUtc = bonusEnd
        )
        val rules = TimerPresentationRules.compute(state, lock, now)
        assertEquals(TimerLeftLabel.BONUS_TIME_LEFT, rules.label)
        assertEquals(TimerTitleKind.BONUS_TIME_LEFT, TimerPresentationRules.titleKind(rules))
        assertEquals(42 * 60, rules.leftSeconds)
        assertEquals(70, rules.progressPercent)

        val pill = PillPresentationRules.compute(state, lock, now)
        assertTrue(pill.visible)
        assertEquals(PillLabelKind.BONUS_LEFT, pill.label)
        assertEquals(42 * 60, pill.durationSeconds)
        assertEquals(bonusEnd, pill.endUtc)
    }

    @Test
    fun three_row_selection_keeps_priority_order_and_never_exceeds_three() {
        val state = dailyState(usedSeconds = 3 * 3600).copy(
            appUsage = listOf(
                AppDailyUsageDto(identity = "android:youtube", usedTodaySeconds = 180, limitMinutes = 15, displayName = "YouTube")
            )
        )
        val lock = result(
            limitRemainingSeconds = 3600,
            limitMinutes = 240,
            nextLockAtUtc = Instant.parse("2026-12-22T21:00:00Z"),
            nextScheduleName = "Bedtime",
            hasPill = true
        )
        val content = build(
            state,
            lock,
            unreadMessage = HomeWidgetBuilder.UnreadMessage("Mom", "Dinner's ready!", now.minusSeconds(60).toString(), "m-unread"),
            latestParentMessage = HomeWidgetBuilder.UnreadMessage("Dad", "Great job today", now.minusSeconds(3600).toString(), "m-latest"),
            mostUsedApp = HomeWidgetBuilder.MostUsedApp("YouTube", 45 * 60)
        )
        assertEquals(WidgetState.NORMAL, content.state)
        assertEquals(3, content.rows.size)
        assertEquals(listOf(WidgetRowKind.MESSAGE, WidgetRowKind.APP_LIMIT, WidgetRowKind.NEXT_LOCK), content.rows.map { it.kind })
        assertTrue(content.rows.none { it.kind == WidgetRowKind.LATEST_MESSAGE })
    }

    @Test
    fun filler_rows_show_latest_parent_message_most_used_app_and_daily_reset() {
        val state = dailyState()
        val lock = result(limitRemainingSeconds = 0, limitMinutes = 240)
        val content = build(
            state,
            lock,
            latestParentMessage = HomeWidgetBuilder.UnreadMessage("Mom", "Great job today", now.minusSeconds(600).toString(), "m-1"),
            mostUsedApp = HomeWidgetBuilder.MostUsedApp("YouTube", 45 * 60)
        )
        assertEquals(WidgetState.NORMAL, content.state)
        assertEquals(3, content.rows.size)
        assertEquals(WidgetRowKind.LATEST_MESSAGE, content.rows[0].kind)
        assertEquals("Mom: Great job today", content.rows[0].text)
        assertEquals(WidgetRowKind.MOST_USED, content.rows[1].kind)
        assertEquals("Most used: YouTube", content.rows[1].text)
        assertEquals("45m", content.rows[1].value)
        assertEquals(WidgetRowKind.DAILY_RESET, content.rows[2].kind)
        assertEquals("Daily limit resets at", content.rows[2].text)
        assertEquals("06:00", content.rows[2].value)
    }

    @Test
    fun rows_do_not_repeat_the_same_message_or_the_same_lock_time() {
        val state = dailyState(usedSeconds = 0)
        val lock = result(
            limitRemainingSeconds = 240 * 60,
            limitMinutes = 240,
            nextLockAtUtc = Instant.parse("2026-12-22T21:00:00Z"),
            nextScheduleName = "Bedtime"
        )
        val unread = HomeWidgetBuilder.UnreadMessage("Mom", "Hello", now.minusSeconds(60).toString(), "m-1")
        val duplicateLatest = HomeWidgetBuilder.UnreadMessage("Mom", "Hello", now.minusSeconds(60).toString(), "m-1")
        val content = build(state, lock, unreadMessage = unread, latestParentMessage = duplicateLatest)
        assertEquals(1, content.rows.count { it.kind == WidgetRowKind.MESSAGE || it.kind == WidgetRowKind.LATEST_MESSAGE })
        assertEquals(WidgetRowKind.MESSAGE, content.rows[0].kind)
        assertEquals(WidgetRowKind.NEXT_LOCK, content.rows[1].kind)

        val until = Instant.parse("2026-12-22T21:00:00Z")
        val locked = result(
            locked = true,
            reason = LockEngineReason.SCHEDULE,
            scheduleName = "Bedtime",
            endsUtc = until,
            nextLockAtUtc = until,
            nextScheduleName = "Bedtime"
        )
        val lockedContent = build(DeviceStateDto(), locked)
        assertEquals(WidgetRowKind.ALERT, lockedContent.rows[0].kind)
        assertTrue(lockedContent.rows.none { it.kind == WidgetRowKind.NEXT_LOCK })
        assertEquals(1, lockedContent.rows.size)
    }
}
