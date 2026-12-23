// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockScene
import net.opcontrol.parental.core.LockSceneResolver
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class Job40LockSceneTest {
    private val now = Instant.parse("2026-12-22T20:00:00Z")

    private fun result(
        reason: LockEngineReason,
        locked: Boolean = true,
        scheduleName: String? = null,
        endsUtc: Instant? = null
    ) = LockEngineResult(
        isLocked = locked,
        reason = reason,
        scheduleName = scheduleName,
        endsUtc = endsUtc,
        timeUntilLockKind = LockEngineTimeKind.NONE,
        timeUntilLockSeconds = null,
        timeUntilLockIsUsage = false,
        nextLockAtUtc = null,
        nextScheduleLockUtc = null,
        nextScheduleName = null,
        activeOverride = LockOverrideKind.NONE,
        activeOverrideStartUtc = null,
        activeOverrideEndUtc = null,
        limitRemainingSeconds = null,
        limitMinutes = null,
        unlockedUntilUtc = null,
        hasPill = false
    )

    @Test
    fun schedule_lock_maps_to_bedtime_scene() {
        val scene = LockSceneResolver.resolve(result(LockEngineReason.SCHEDULE, scheduleName = "Bedtime"), null)
        assertEquals(LockScene.BEDTIME, scene)
    }

    @Test
    fun daily_limit_maps_to_daily_limit_scene() {
        val scene = LockSceneResolver.resolve(result(LockEngineReason.DAILY_LIMIT), DeviceStateDto())
        assertEquals(LockScene.DAILY_LIMIT, scene)
    }

    @Test
    fun focus_is_carried_by_device_lock_kind_and_maps_to_focus_scene() {
        val focusState = DeviceStateDto(deviceLockKind = "focus", deviceLockActive = true, deviceLockUntilUtc = now.plusSeconds(3600).toString())
        val focus = LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW, endsUtc = now.plusSeconds(3600)), focusState)
        assertEquals(LockScene.FOCUS, focus)

        val mixedCase = focusState.copy(deviceLockKind = "Focus")
        assertEquals(LockScene.FOCUS, LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW), mixedCase))
    }

    @Test
    fun parent_lock_and_device_lock_map_to_parent_scene() {
        assertEquals(
            LockScene.PARENT,
            LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW), DeviceStateDto(parentDisplayName = "Mom"))
        )
        assertEquals(
            LockScene.PARENT,
            LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW), DeviceStateDto(deviceLockKind = "device"))
        )
        assertEquals(
            LockScene.PARENT,
            LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW), null)
        )
    }

    @Test
    fun reason_takes_precedence_over_device_lock_kind() {
        val focusState = DeviceStateDto(deviceLockKind = "focus")
        assertEquals(
            LockScene.BEDTIME,
            LockSceneResolver.resolve(result(LockEngineReason.SCHEDULE, scheduleName = "School"), focusState)
        )
        assertEquals(
            LockScene.DAILY_LIMIT,
            LockSceneResolver.resolve(result(LockEngineReason.DAILY_LIMIT), focusState)
        )
    }

    @Test
    fun unknown_or_missing_lock_state_falls_back_to_parent_scene() {
        assertEquals(LockScene.PARENT, LockSceneResolver.resolve(null, DeviceStateDto(deviceLockKind = "focus")))
        assertEquals(
            LockScene.PARENT,
            LockSceneResolver.resolve(result(LockEngineReason.NONE, locked = false), DeviceStateDto(deviceLockKind = "focus"))
        )
        assertEquals(LockScene.PARENT, LockSceneResolver.resolve(result(LockEngineReason.LOCK_NOW, locked = false), null))
    }
}
