// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto

enum class LockScene { BEDTIME, DAILY_LIMIT, FOCUS, PARENT }

object LockSceneResolver {
    const val DEVICE_LOCK_KIND_FOCUS = "focus"

    fun resolve(result: LockEngineResult?, state: DeviceStateDto?): LockScene {
        if (result == null || !result.isLocked) return LockScene.PARENT
        return when (result.reason) {
            LockEngineReason.SCHEDULE -> LockScene.BEDTIME
            LockEngineReason.DAILY_LIMIT -> LockScene.DAILY_LIMIT
            LockEngineReason.LOCK_NOW -> if (isFocus(state)) LockScene.FOCUS else LockScene.PARENT
            LockEngineReason.NONE -> LockScene.PARENT
        }
    }

    fun isFocus(state: DeviceStateDto?): Boolean =
        state?.deviceLockKind?.trim()?.equals(DEVICE_LOCK_KIND_FOCUS, ignoreCase = true) == true
}
