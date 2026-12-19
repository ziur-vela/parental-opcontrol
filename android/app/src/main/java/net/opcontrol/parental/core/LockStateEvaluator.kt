// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant

sealed interface LockEvaluation {
    data class Locked(val manual: Boolean) : LockEvaluation
    data class Bonus(val untilUtc: Instant, val bonusMinutes: Int?) : LockEvaluation
    data class UnlockedUntil(val untilUtc: Instant) : LockEvaluation
    data object Free : LockEvaluation
}

/**
 * Full schedule and daily-limit evaluation arrives in the next job. The UI depends
 * only on this interface so the real evaluator can replace the skeleton later.
 */
interface LockStateEvaluator {
    fun evaluate(state: DeviceStateDto, nowUtc: Instant): LockEvaluation
}

class SkeletonLockStateEvaluator : LockStateEvaluator {
    override fun evaluate(state: DeviceStateDto, nowUtc: Instant): LockEvaluation {
        if (state.manualLock == true) return LockEvaluation.Locked(manual = true)

        val bonusUntil = TimeUtils.parseServerInstant(state.bonusUntilUtc)
        if (bonusUntil != null && bonusUntil.isAfter(nowUtc)) {
            return LockEvaluation.Bonus(bonusUntil, state.bonusMinutes)
        }

        val unlockUntil = TimeUtils.parseServerInstant(state.unlockUntilUtc)
        if (unlockUntil != null && unlockUntil.isAfter(nowUtc)) {
            return LockEvaluation.UnlockedUntil(unlockUntil)
        }

        return LockEvaluation.Free
    }
}

object DailyLimitCalc {
    fun remainingSeconds(limit: DailyLimitDto?, nowUtc: Instant): Int? {
        if (limit?.enabled != true) return null
        val todayMinutes = limit.todayMinutes ?: return null
        if (todayMinutes <= 0) return null
        val total = todayMinutes * 60
        val dayStart = TimeUtils.parseServerInstant(limit.dayStartUtc)
        val dayEnd = TimeUtils.parseServerInstant(limit.dayEndUtc)
        if (dayEnd != null && !nowUtc.isBefore(dayEnd)) return total
        if (dayStart != null && nowUtc.isBefore(dayStart)) return total
        val used = limit.usedTodaySeconds ?: 0
        return (total - used).coerceAtLeast(0)
    }
}
