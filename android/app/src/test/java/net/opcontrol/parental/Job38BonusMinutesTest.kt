// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.ActiveBonus
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockTimerChangeKind
import net.opcontrol.parental.core.LockTimerSnapshot
import net.opcontrol.parental.core.LockTimerStatus
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class Job38BonusMinutesTest {
    private val now = Instant.parse("2026-12-22T18:00:00Z")

    private fun Instant.plusMinutes(minutes: Long): Instant = plusSeconds(minutes * 60L)
    private fun Instant.minusMinutes(minutes: Long): Instant = minusSeconds(minutes * 60L)

    @Test
    fun stale_child_bonus_and_active_device_bonus_uses_device_minutes() {
        val bonus = ActiveBonus.select(
            now.minusSeconds(3600), now.minusMinutes(45), 15,
            now.minusMinutes(1), now.plusMinutes(59), 60,
            now
        )
        assertTrue(bonus.isActive)
        assertEquals(60, bonus.minutes)
        assertEquals(now.plusMinutes(59), bonus.untilUtc)
    }

    @Test
    fun active_child_bonus_without_device_bonus_uses_child_minutes() {
        val bonus = ActiveBonus.select(
            now.minusMinutes(5), now.plusMinutes(10), 15,
            null, null, null,
            now
        )
        assertTrue(bonus.isActive)
        assertEquals(15, bonus.minutes)
        assertEquals(now.plusMinutes(10), bonus.untilUtc)
    }

    @Test
    fun both_active_uses_the_later_start() {
        val deviceLater = ActiveBonus.select(
            now.minusMinutes(20), now.plusMinutes(10), 30,
            now.minusMinutes(5), now.plusMinutes(55), 60,
            now
        )
        assertEquals(60, deviceLater.minutes)
        assertEquals(now.plusMinutes(55), deviceLater.untilUtc)

        val childLater = ActiveBonus.select(
            now.minusMinutes(2), now.plusMinutes(28), 30,
            now.minusMinutes(10), now.plusMinutes(50), 60,
            now
        )
        assertEquals(30, childLater.minutes)
        assertEquals(now.plusMinutes(28), childLater.untilUtc)
    }

    @Test
    fun both_expired_has_no_active_bonus() {
        val bonus = ActiveBonus.select(
            now.minusSeconds(3600), now.minusMinutes(45), 15,
            now.minusSeconds(1800), now.minusMinutes(10), 60,
            now
        )
        assertFalse(bonus.isActive)
        assertNull(bonus.minutes)
        assertNull(bonus.untilUtc)
    }

    @Test
    fun from_state_uses_device_pin_bonus_over_expired_child_bonus() {
        val state = DeviceStateDto(
            bonusStartUtc = now.minusSeconds(3600).toString(),
            bonusUntilUtc = now.minusMinutes(45).toString(),
            bonusMinutes = 15,
            devicePinBonusStartUtc = now.minusMinutes(1).toString(),
            devicePinBonusUntilUtc = now.plusMinutes(59).toString(),
            devicePinBonusMinutes = 60
        )
        val bonus = ActiveBonus.fromState(state, now)
        assertEquals(60, bonus.minutes)
        assertEquals(now.plusMinutes(59), bonus.untilUtc)
    }

    @Test
    fun lock_timer_status_detects_new_60_min_bonus_even_with_stale_15() {
        val previous = LockTimerSnapshot(
            activeOverride = LockOverrideKind.NONE,
            bonusMinutes = 15,
            timeUntilLockSeconds = 600,
            nextLockAtUtc = now.plusSeconds(600)
        )
        val current = LockTimerSnapshot(
            activeOverride = LockOverrideKind.BONUS,
            activeOverrideEndUtc = now.plusMinutes(60),
            bonusMinutes = 60,
            timeUntilLockSeconds = 3600,
            nextLockAtUtc = now.plusMinutes(60)
        )
        val change = LockTimerStatus.detect(previous, current, now)
        assertEquals(LockTimerChangeKind.BONUS_ADDED, change.kind)
        assertEquals(60, change.minutes)
    }

    @Test
    fun both_expired_produces_no_bonus_message() {
        val state = DeviceStateDto(
            bonusStartUtc = now.minusSeconds(3600).toString(),
            bonusUntilUtc = now.minusMinutes(45).toString(),
            bonusMinutes = 15,
            devicePinBonusStartUtc = now.minusSeconds(1800).toString(),
            devicePinBonusUntilUtc = now.minusMinutes(10).toString(),
            devicePinBonusMinutes = 60
        )
        val bonus = ActiveBonus.fromState(state, now)
        assertFalse(bonus.isActive)
        val current = LockTimerSnapshot(
            activeOverride = LockOverrideKind.NONE,
            bonusMinutes = bonus.minutes,
            timeUntilLockSeconds = 900,
            nextLockAtUtc = now.plusSeconds(900)
        )
        val change = LockTimerStatus.detect(LockTimerSnapshot(isLocked = true), current, now)
        assertEquals(LockTimerChangeKind.NONE, change.kind)
    }
}
