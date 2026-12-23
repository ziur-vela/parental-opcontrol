// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.text.format.DateFormat
import net.opcontrol.parental.R
import net.opcontrol.parental.core.ActiveBonus
import net.opcontrol.parental.core.DurationText
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TimerPresentationRules
import net.opcontrol.parental.core.TimerTitleKind
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.TimerPrefs
import java.time.Instant
import java.util.Date

data class TimerUiContent(
    val hasData: Boolean,
    val theme: String,
    val locked: Boolean,
    val title: String,
    val timeLeftLabel: String,
    val timeLeftText: String,
    val progressPercent: Int?,
    val nextLockText: String,
    val notificationText: String
)

/** Shared text for the foreground notification and the home screen widget. */
object TimerPresentationBuilder {
    fun build(
        context: Context,
        state: DeviceStateDto?,
        result: LockEngineResult?,
        prefs: TimerPrefs,
        nowMs: Long = System.currentTimeMillis()
    ): TimerUiContent {
        val theme = prefs.effectiveTheme()
        if (state == null && result == null) {
            return TimerUiContent(
                hasData = false,
                theme = theme,
                locked = false,
                title = context.getString(R.string.app_name),
                timeLeftLabel = context.getString(R.string.widget_label),
                timeLeftText = "--",
                progressPercent = null,
                nextLockText = "",
                notificationText = context.getString(R.string.notification_text)
            )
        }
        val locked = result?.isLocked == true
        val rules = TimerPresentationRules.compute(state, result, Instant.ofEpochMilli(nowMs))
        val titleKind = TimerPresentationRules.titleKind(rules)
        val unlockedUntil = titleKind == TimerTitleKind.UNLOCKED_UNTIL || titleKind == TimerTitleKind.UNLOCKED
        val unlockHasEnd = titleKind == TimerTitleKind.UNLOCKED_UNTIL
        val bonusActive = titleKind == TimerTitleKind.BONUS_TIME_LEFT
        val unlockEndText = rules.unlockedUntilUtc?.let {
            DateFormat.getTimeFormat(context).format(Date.from(it))
        } ?: context.getString(R.string.kid_status_unlocked)
        val leftText = when {
            unlockedUntil -> unlockEndText
            else -> rules.leftSeconds?.let { DurationText.format(it) }
                ?: context.getString(R.string.kid_no_limit)
        }
        val nextLock = nextLockText(context, state, result, nowMs)
        val title = when {
            unlockedUntil -> if (unlockHasEnd) {
                context.getString(R.string.kid_tray_unlocked_until, unlockEndText)
            } else {
                context.getString(R.string.kid_tray_unlocked)
            }
            bonusActive -> context.getString(R.string.kid_tray_bonus_time, leftText)
            else -> context.getString(R.string.kid_tray_time, leftText)
        }
        val labelRes = when {
            unlockedUntil -> R.string.widget_unlocked_until
            bonusActive -> R.string.widget_label_bonus
            else -> R.string.widget_label
        }
        val notificationText = if (unlockedUntil) {
            context.getString(R.string.kid_parents_unlocked)
        } else {
            nextLock.ifBlank { title }
        }
        return TimerUiContent(
            hasData = true,
            theme = theme,
            locked = locked,
            title = title,
            timeLeftLabel = context.getString(labelRes),
            timeLeftText = leftText,
            progressPercent = rules.progressPercent,
            nextLockText = nextLock,
            notificationText = notificationText
        )
    }

    private fun nextLockText(context: Context, state: DeviceStateDto?, result: LockEngineResult?, nowMs: Long): String {
        if (result == null) return ""
        if (!result.isLocked && result.activeOverride == LockOverrideKind.BONUS) {
            val activeBonus = ActiveBonus.fromState(state, Instant.ofEpochMilli(nowMs))
            val until = activeBonus.untilUtc
            if (until != null && until.toEpochMilli() >= nowMs - 1000L) {
                val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.kid_your_parents)
                val time = DateFormat.getTimeFormat(context).format(Date.from(until))
                return context.getString(R.string.kid_bonus_active, activeBonus.minutes ?: 0, parent, time)
            }
        }
        if (result.isLocked) {
            return when (result.reason) {
                net.opcontrol.parental.core.LockEngineReason.DAILY_LIMIT ->
                    context.getString(R.string.kid_next_lock_daily)
                net.opcontrol.parental.core.LockEngineReason.SCHEDULE -> {
                    val name = result.scheduleName?.takeIf { it.isNotBlank() }
                    if (name != null) context.getString(R.string.kid_reason_schedule, name)
                    else context.getString(R.string.kid_status_locked)
                }
                else -> context.getString(R.string.kid_status_locked)
            }
        }
        val lockAt = result.nextLockAtUtc ?: result.nextScheduleLockUtc
        if (lockAt != null && lockAt.toEpochMilli() >= nowMs - 1000L) {
            val time = DateFormat.getTimeFormat(context).format(Date.from(lockAt))
            val until = context.getString(R.string.kid_next_lock_until, time)
            val name = result.nextScheduleName?.takeIf { it.isNotBlank() }
            val prefix = context.getString(R.string.kid_next_lock)
            return if (name != null) "$prefix · $name · $until" else "$prefix · $until"
        }
        if (result.timeUntilLockSeconds != null && result.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT) {
            return context.getString(R.string.kid_next_lock_daily)
        }
        return context.getString(R.string.kid_no_locks)
    }
}
