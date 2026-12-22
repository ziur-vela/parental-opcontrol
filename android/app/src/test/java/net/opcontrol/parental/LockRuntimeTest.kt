// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockRuntime
import net.opcontrol.parental.core.PolicyRules
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ScheduleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class LockRuntimeTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val now = Instant.parse("2026-10-19T14:00:00Z")
    private val dayStart = Instant.parse("2026-10-19T00:00:00Z")
    private val dayEnd = Instant.parse("2026-10-20T00:00:00Z")

    private fun state(
        daily: DailyLimitDto? = null,
        schedules: List<ScheduleDto> = emptyList(),
        appRules: List<AppRuleDto> = emptyList()
    ) = DeviceStateDto(
        childId = UUID.randomUUID().toString(),
        childName = "Emma",
        manualLock = false,
        schedules = schedules,
        appRules = appRules,
        dailyLimit = daily
    )

    private fun runtime() = LockRuntime({ now }, { utc })

    @Test
    fun localUsage_is_added_to_daily_limit_and_is_idempotent() {
        val rt = runtime()
        rt.initialize(state(DailyLimitDto(true, 120, 90 * 60, dayStart.toString(), dayEnd.toString())))
        assertEquals(30 * 60, rt.compute(now)!!.timeUntilLockSeconds)

        rt.addLocalUsage("u1", "android:game", 600, false, true)
        rt.addLocalUsage("u1", "android:game", 600, false, true)
        val result = rt.compute(now)!!
        assertEquals(20 * 60, result.timeUntilLockSeconds)
        assertEquals(20 * 60, result.limitRemainingSeconds)

        rt.addLocalUsage("u2", "android:game", 20 * 60, false, true)
        val locked = rt.compute(now)!!
        assertTrue(locked.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, locked.reason)
        assertEquals(0, locked.limitRemainingSeconds)
    }

    @Test
    fun usage_during_override_does_not_consume_the_limit_when_not_counted() {
        val rt = runtime()
        rt.initialize(state(DailyLimitDto(true, 120, 90 * 60, dayStart.toString(), dayEnd.toString())))
        rt.addLocalUsage("u1", "android:video", 600, false, false)
        assertEquals(30 * 60, rt.compute(now)!!.timeUntilLockSeconds)
    }

    @Test
    fun server_state_preserves_local_delta_like_windows_lock_runtime() {
        val rt = runtime()
        rt.initialize(state(DailyLimitDto(true, 120, 90 * 60, dayStart.toString(), dayEnd.toString())))
        rt.addLocalUsage("u1", "android:game", 300, false, true)

        // Server now reports the 300 seconds local usage plus 60 seconds more.
        rt.applyServerState(state(DailyLimitDto(true, 120, 90 * 60 + 360, dayStart.toString(), dayEnd.toString())))
        // Local delta should be zero because the server used count already includes it.
        assertEquals(24 * 60, rt.compute(now)!!.limitRemainingSeconds)

        rt.applyServerState(state(DailyLimitDto(true, 120, 90 * 60, dayStart.toString(), dayEnd.toString())))
        // Server state lost 360 seconds (e.g. stale publish); the local delta keeps that 360 seconds.
        assertEquals((120 * 60 - 90 * 60 - 360), rt.compute(now)!!.limitRemainingSeconds)
    }

    @Test
    fun local_override_bonus_and_unlock_apply_immediately() {
        val rt = runtime()
        val schedule = ScheduleDto(UUID.randomUUID().toString(), "Bedtime", 1 shl 1, 15 * 60, 17 * 60, true)
        rt.initialize(
            state(
                daily = DailyLimitDto(true, 120, 120 * 60, dayStart.toString(), dayEnd.toString()),
                schedules = listOf(schedule)
            )
        )
        assertTrue(rt.compute(now)!!.isLocked)
        assertEquals(LockEngineReason.DAILY_LIMIT, rt.compute(now)!!.reason)

        val bonusState = rt.applyLocalOverride("bonus", 30, now)!!
        val duringBonus = rt.compute(now)!!
        assertFalse(duringBonus.isLocked)
        assertEquals(LockOverrideKind.BONUS, duringBonus.activeOverride)
        assertEquals(now.plusSeconds(30 * 60), bonusState.devicePinBonusUntilUtc?.let(Instant::parse))
        assertEquals(30, bonusState.devicePinBonusMinutes)
        assertEquals(30 * 60, duringBonus.timeUntilLockSeconds)
        assertEquals("DAILY_LIMIT", duringBonus.timeUntilLockKind.name)

        // A second bonus extends from the current bonus end.
        val extended = rt.applyLocalOverride("bonus", 15, now)!!
        assertEquals(now.plusSeconds(45 * 60), extended.devicePinBonusUntilUtc?.let(Instant::parse))

        val unlockState = rt.applyLocalOverride("unlock-until-next", null, now)!!
        assertEquals(now.toString(), unlockState.devicePinUnlockStartUtc)
        assertEquals(Instant.parse("2026-10-19T17:00:00Z").toString(), unlockState.devicePinUnlockUntilUtc)
        assertFalse(rt.compute(now)!!.isLocked)
        assertEquals(LockOverrideKind.UNLOCK, rt.compute(now)!!.activeOverride)
    }

    @Test
    fun per_device_pin_override_only_applies_here_and_relocks_at_expiry() {
        val rt = runtime()
        val manual = state().copy(baseManualLock = true, manualLock = true)
        rt.initialize(manual)
        assertTrue(rt.compute(now)!!.isLocked)

        val bonusState = rt.applyLocalOverride("bonus", 15, now)!!
        assertEquals(manual.manualLock, bonusState.manualLock)
        assertEquals(true, bonusState.baseManualLock)
        assertNull(bonusState.bonusUntilUtc)
        assertEquals(now.plusSeconds(15 * 60), bonusState.devicePinBonusUntilUtc?.let(Instant::parse))
        assertFalse(rt.compute(now)!!.isLocked)
        assertEquals(LockOverrideKind.BONUS, rt.compute(now)!!.activeOverride)
        assertTrue(rt.compute(now.plusSeconds(15 * 60 + 1))!!.isLocked)
        assertEquals(LockEngineReason.LOCK_NOW, rt.compute(now.plusSeconds(15 * 60 + 1))!!.reason)
    }

    @Test
    fun device_lock_bonus_suspends_then_relocks_offline_and_unlock_until_next_clears_it() {
        val rt = runtime()
        val deviceLocked = state().copy(
            deviceLockActive = true,
            deviceLockKind = "focus",
            deviceLockUntilUtc = null
        )
        rt.initialize(deviceLocked)
        assertTrue(rt.compute(now)!!.isLocked)

        val suspended = rt.applyLocalOverride("bonus", 15, now)!!
        assertTrue(suspended.deviceLockActive)
        assertEquals("focus", suspended.deviceLockKind)
        assertEquals(now.plusSeconds(15 * 60), suspended.deviceLockSuspendedUntilUtc?.let(Instant::parse))
        assertFalse(rt.compute(now.plusSeconds(60))!!.isLocked)
        assertEquals(LockOverrideKind.BONUS, rt.compute(now.plusSeconds(60))!!.activeOverride)
        assertEquals(14 * 60, rt.compute(now.plusSeconds(60))!!.timeUntilLockSeconds)
        assertTrue(rt.compute(now.plusSeconds(15 * 60 + 1))!!.isLocked)
        assertEquals(LockEngineReason.LOCK_NOW, rt.compute(now.plusSeconds(15 * 60 + 1))!!.reason)

        val cleared = rt.applyLocalOverride("unlock-until-next", null, now.plusSeconds(60))!!
        assertFalse(cleared.deviceLockActive)
        assertNull(cleared.deviceLockKind)
        assertNull(cleared.deviceLockSuspendedUntilUtc)
        assertFalse(rt.compute(now.plusSeconds(120))!!.isLocked)
    }

    @Test
    fun day_rollover_uses_tomorrow_minutes_and_resets_usage() {
        val rt = LockRuntime({ dayEnd.plusSeconds(60) }, { utc })
        rt.initialize(
            state(DailyLimitDto(true, 120, 120 * 60, dayStart.toString(), dayEnd.toString(), tomorrowMinutes = 90))
        )
        assertTrue(rt.compute(dayEnd.minusSeconds(1))!!.isLocked)
        val afterMidnight = rt.compute(dayEnd.plusSeconds(60))!!
        assertFalse(afterMidnight.isLocked)
        assertEquals(90 * 60, afterMidnight.limitRemainingSeconds)
        assertEquals(90 * 60, afterMidnight.timeUntilLockSeconds)

        rt.addLocalUsage("next-day", "android:game", 300, false, true)
        val afterUse = rt.compute(dayEnd.plusSeconds(120))!!
        assertEquals(90 * 60 - 300, afterUse.limitRemainingSeconds)
    }

    @Test
    fun always_allowed_rule_matches_android_package_identity() {
        val rules = listOf(
            AppRuleDto(
                id = UUID.randomUUID().toString(),
                appIdentity = "android:com.example.school",
                displayName = "School",
                alwaysAllowed = true
            )
        )
        val state = state(appRules = rules)
        assertTrue(PolicyRules.isAppAlwaysAllowed(state, "android:com.example.school"))
        assertTrue(PolicyRules.isAppAlwaysAllowed(state, "ANDROID:COM.EXAMPLE.SCHOOL"))
        assertFalse(PolicyRules.isAppAlwaysAllowed(state, "android:com.example.game"))
    }
}
