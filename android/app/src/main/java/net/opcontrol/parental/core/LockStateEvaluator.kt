// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant
import java.time.ZoneId

/** The lock state UI depends on this interface; the real engine is LockEngine/LockRuntime. */
interface LockStateEvaluator {
    fun evaluate(state: DeviceStateDto, nowUtc: Instant): LockEngineResult
}

class EngineLockStateEvaluator(
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() }
) : LockStateEvaluator {
    override fun evaluate(state: DeviceStateDto, nowUtc: Instant): LockEngineResult =
        LockEngine.evaluate(
            LockEngineInput(
                state.manualLock == true,
                TimeUtils.parseServerInstant(state.unlockStartUtc),
                TimeUtils.parseServerInstant(state.unlockUntilUtc),
                TimeUtils.parseServerInstant(state.bonusStartUtc),
                TimeUtils.parseServerInstant(state.bonusUntilUtc),
                state.bonusMinutes,
                state.schedules.orEmpty(),
                state.dailyLimit,
                nowUtc,
                zoneProvider(),
                deviceLockActive = state.deviceLockActive,
                deviceLockUntilUtc = TimeUtils.parseServerInstant(state.deviceLockUntilUtc),
                deviceLockSuspendedUntilUtc = TimeUtils.parseServerInstant(state.deviceLockSuspendedUntilUtc),
                devicePinUnlockStartUtc = TimeUtils.parseServerInstant(state.devicePinUnlockStartUtc),
                devicePinUnlockUntilUtc = TimeUtils.parseServerInstant(state.devicePinUnlockUntilUtc),
                devicePinBonusStartUtc = TimeUtils.parseServerInstant(state.devicePinBonusStartUtc),
                devicePinBonusUntilUtc = TimeUtils.parseServerInstant(state.devicePinBonusUntilUtc),
                devicePinBonusMinutes = state.devicePinBonusMinutes
            )
        )
}

object DailyLimitCalc {
    fun remainingSeconds(limit: DailyLimitDto?, nowUtc: Instant): Int? =
        LockRules.dailyLimitRemainingSeconds(limit, nowUtc)
}
