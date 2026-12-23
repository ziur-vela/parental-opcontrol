// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

enum class TimerLeftLabel { TIME_LEFT_TODAY, BONUS_TIME_LEFT }

data class TimerLeftState(
    val label: TimerLeftLabel,
    val bonusActive: Boolean,
    val leftSeconds: Int?,
    val progressPercent: Int?,
    val bonusMinutes: Int?,
    val bonusUntilUtc: Instant?
)

/** Shared bonus-aware time-left rules for the persistent notification and home widget. */
object TimerPresentationRules {
    fun compute(state: DeviceStateDto?, result: LockEngineResult?, now: Instant): TimerLeftState {
        val daily = state?.dailyLimit
        val dailyEnabled = daily?.enabled == true && ((daily.todayMinutes ?: result?.limitMinutes ?: 0) > 0)
        val limitSeconds = (daily?.todayMinutes ?: result?.limitMinutes ?: 0) * 60
        val usedSeconds = daily?.usedTodaySeconds ?: 0
        val locked = result?.isLocked == true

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
            bonusUntilUtc = if (bonusActive) bonusUntil else null
        )
    }

    private fun ceilSeconds(from: Instant, to: Instant): Int {
        val millis = Duration.between(from, to).toMillis()
        return kotlin.math.ceil(millis / 1000.0).toInt().coerceAtLeast(0)
    }
}
