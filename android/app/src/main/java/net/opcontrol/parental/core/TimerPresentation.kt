// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

enum class TimerLeftLabel { TIME_LEFT_TODAY, BONUS_TIME_LEFT, UNLOCKED_UNTIL }

enum class TimerTitleKind { TIME_LEFT_TODAY, BONUS_TIME_LEFT, UNLOCKED_UNTIL, UNLOCKED }

data class TimerLeftState(
    val label: TimerLeftLabel,
    val bonusActive: Boolean,
    val leftSeconds: Int?,
    val progressPercent: Int?,
    val bonusMinutes: Int?,
    val bonusUntilUtc: Instant?,
    val unlockedUntilUtc: Instant? = null
)

/** Shared bonus/unlock-aware time-left rules for the notification, Home tab and widget. */
object TimerPresentationRules {
    fun compute(state: DeviceStateDto?, result: LockEngineResult?, now: Instant): TimerLeftState {
        val daily = state?.dailyLimit
        val dailyEnabled = daily?.enabled == true && ((daily.todayMinutes ?: result?.limitMinutes ?: 0) > 0)
        val limitSeconds = (daily?.todayMinutes ?: result?.limitMinutes ?: 0) * 60
        val usedSeconds = daily?.usedTodaySeconds ?: 0
        val locked = result?.isLocked == true

        val overrideEnd = result?.activeOverrideEndUtc
        val unlockActive = !locked && result?.activeOverride == LockOverrideKind.UNLOCK &&
            (overrideEnd == null || overrideEnd.isAfter(now))
        if (unlockActive) {
            return TimerLeftState(
                label = TimerLeftLabel.UNLOCKED_UNTIL,
                bonusActive = false,
                leftSeconds = null,
                progressPercent = if (dailyEnabled && limitSeconds > 0) 100 else null,
                bonusMinutes = null,
                bonusUntilUtc = null,
                unlockedUntilUtc = overrideEnd
            )
        }

        val activeBonus = ActiveBonus.fromState(state, now)
        val bonusUntil = result?.takeIf { !it.isLocked && it.activeOverride == LockOverrideKind.BONUS }
            ?.activeOverrideEndUtc?.takeIf { it.isAfter(now) }
            ?: activeBonus.untilUtc?.takeIf { it.isAfter(now) }
        val bonusActive = !locked && result?.activeOverride == LockOverrideKind.BONUS && bonusUntil != null
        val bonusMinutes = activeBonus.minutes ?: state?.bonusMinutes ?: state?.devicePinBonusMinutes
        val bonusStart = result?.activeOverrideStartUtc ?: activeBonus.startUtc
        val bonusTotal = when {
            bonusMinutes != null && bonusMinutes > 0 -> bonusMinutes * 60
            bonusStart != null && bonusUntil != null ->
                Duration.between(bonusStart, bonusUntil).seconds.toInt().coerceAtLeast(1)
            else -> null
        }

        val leftSeconds = when {
            bonusActive && bonusUntil != null -> ceilSeconds(now, bonusUntil)
            locked -> 0
            dailyEnabled -> result?.limitRemainingSeconds ?: (limitSeconds - usedSeconds).coerceAtLeast(0)
            result?.hasPill == true && result.timeUntilLockSeconds != null ->
                result.timeUntilLockSeconds.coerceAtLeast(0)
            else -> null
        }

        val progress = when {
            bonusActive && bonusTotal != null && bonusTotal > 0 && leftSeconds != null ->
                ((leftSeconds.toFloat() / bonusTotal) * 100f).roundToInt().coerceIn(0, 100)
            dailyEnabled && limitSeconds > 0 ->
                ((usedSeconds.toFloat() / limitSeconds) * 100f).roundToInt().coerceIn(0, 100)
            else -> null
        }

        return TimerLeftState(
            label = if (bonusActive) TimerLeftLabel.BONUS_TIME_LEFT else TimerLeftLabel.TIME_LEFT_TODAY,
            bonusActive = bonusActive,
            leftSeconds = leftSeconds,
            progressPercent = progress,
            bonusMinutes = if (bonusActive) bonusMinutes else null,
            bonusUntilUtc = if (bonusActive) bonusUntil else null,
            unlockedUntilUtc = null
        )
    }

    fun titleKind(state: TimerLeftState): TimerTitleKind = when (state.label) {
        TimerLeftLabel.UNLOCKED_UNTIL ->
            if (state.unlockedUntilUtc != null) TimerTitleKind.UNLOCKED_UNTIL else TimerTitleKind.UNLOCKED
        TimerLeftLabel.BONUS_TIME_LEFT -> TimerTitleKind.BONUS_TIME_LEFT
        TimerLeftLabel.TIME_LEFT_TODAY -> TimerTitleKind.TIME_LEFT_TODAY
    }

    private fun ceilSeconds(from: Instant, to: Instant): Int {
        val millis = Duration.between(from, to).toMillis()
        return kotlin.math.ceil(millis / 1000.0).toInt().coerceAtLeast(0)
    }
}

enum class PillLabelKind { LEFT_TODAY, LOCK_IN, UNLOCKED_UNTIL, UNLOCKED, BONUS_LEFT }

data class PillTextSpec(
    val visible: Boolean,
    val label: PillLabelKind,
    val durationSeconds: Int? = null,
    val endUtc: Instant? = null
)

/** Pill labels/time while an UNLOCK or BONUS override is active (and the normal countdown). */
object PillPresentationRules {
    fun compute(state: DeviceStateDto?, result: LockEngineResult?, now: Instant): PillTextSpec {
        if (result == null || result.isLocked) {
            return PillTextSpec(visible = false, label = PillLabelKind.LEFT_TODAY)
        }
        val rules = TimerPresentationRules.compute(state, result, now)
        if (rules.label == TimerLeftLabel.UNLOCKED_UNTIL) {
            val end = rules.unlockedUntilUtc
            return PillTextSpec(
                visible = true,
                label = if (end != null) PillLabelKind.UNLOCKED_UNTIL else PillLabelKind.UNLOCKED,
                endUtc = end
            )
        }
        if (rules.label == TimerLeftLabel.BONUS_TIME_LEFT && rules.bonusUntilUtc != null) {
            return PillTextSpec(
                visible = true,
                label = PillLabelKind.BONUS_LEFT,
                durationSeconds = rules.leftSeconds ?: 0,
                endUtc = rules.bonusUntilUtc
            )
        }
        val seconds = result.timeUntilLockSeconds ?: 0
        val visible = result.hasPill && seconds > 0
        val label = if (result.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT ||
            result.timeUntilLockIsUsage
        ) PillLabelKind.LEFT_TODAY else PillLabelKind.LOCK_IN
        return PillTextSpec(visible = visible, label = label, durationSeconds = seconds)
    }
}
