// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.CredentialRefreshPolicy
import net.opcontrol.parental.core.DailyLimitCalc
import net.opcontrol.parental.core.LockEvaluation
import net.opcontrol.parental.core.SkeletonLockStateEvaluator
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class CoreLogicTest {
    private val now = Instant.parse("2026-12-19T12:00:00Z")

    @Test
    fun manualLockWins() {
        val state = DeviceStateDto(
            manualLock = true,
            bonusUntilUtc = now.plusSeconds(600).toString()
        )
        val result = SkeletonLockStateEvaluator().evaluate(state, now)
        assertEquals(LockEvaluation.Locked(manual = true), result)
    }

    @Test
    fun activeBonusAndUnlockUseCountdownTargets() {
        val bonusUntil = now.plusSeconds(300)
        val bonus = SkeletonLockStateEvaluator().evaluate(
            DeviceStateDto(bonusUntilUtc = bonusUntil.toString(), bonusMinutes = 15),
            now
        )
        assertEquals(LockEvaluation.Bonus(bonusUntil, 15), bonus)

        val unlockUntil = now.plusSeconds(120)
        val unlock = SkeletonLockStateEvaluator().evaluate(
            DeviceStateDto(unlockUntilUtc = unlockUntil.toString()),
            now
        )
        assertEquals(LockEvaluation.UnlockedUntil(unlockUntil), unlock)
    }

    @Test
    fun expiredBonusFallsBackToFree() {
        val result = SkeletonLockStateEvaluator().evaluate(
            DeviceStateDto(bonusUntilUtc = now.minusSeconds(1).toString()),
            now
        )
        assertEquals(LockEvaluation.Free, result)
    }

    @Test
    fun dailyLimitRemainingMatchesServerRules() {
        val limit = DailyLimitDto(
            enabled = true,
            todayMinutes = 60,
            usedTodaySeconds = 1500,
            dayStartUtc = now.minusSeconds(3600).toString(),
            dayEndUtc = now.plusSeconds(3600).toString()
        )
        assertEquals(2100, DailyLimitCalc.remainingSeconds(limit, now))
        assertEquals(3600, DailyLimitCalc.remainingSeconds(limit, now.plusSeconds(7200)))
        assertNull(DailyLimitCalc.remainingSeconds(limit.copy(enabled = false), now))
        assertNull(DailyLimitCalc.remainingSeconds(null, now))
    }

    @Test
    fun credentialRefreshPolicy() {
        assertTrue(CredentialRefreshPolicy.shouldRefresh(now.plusSeconds(86400 * 300), null, now))
        assertFalse(
            CredentialRefreshPolicy.shouldRefresh(
                now.plus(Duration.ofDays(300)),
                now.minus(Duration.ofHours(2)),
                now
            )
        )
        assertTrue(
            CredentialRefreshPolicy.shouldRefresh(
                now.plus(Duration.ofDays(300)),
                now.minus(Duration.ofDays(1)),
                now
            )
        )
        // Inside the 30 day expiry window: retry hourly, not on every heartbeat.
        assertTrue(
            CredentialRefreshPolicy.shouldRefresh(
                now.plus(Duration.ofDays(10)),
                now.minus(Duration.ofHours(2)),
                now
            )
        )
        assertFalse(
            CredentialRefreshPolicy.shouldRefresh(
                now.plus(Duration.ofDays(10)),
                now.minus(Duration.ofMinutes(30)),
                now
            )
        )
    }

    @Test
    fun parsesDotNetTimestamps() {
        val parsed = TimeUtils.parseServerInstant("2026-12-19T12:00:00.1234567Z")
        assertEquals(Instant.parse("2026-12-19T12:00:00.1234567Z"), parsed)
        assertNull(TimeUtils.parseServerInstant(""))
        assertNull(TimeUtils.parseServerInstant("nope"))
    }

    @Test
    fun formatsCountdown() {
        assertEquals("0:00", TimeUtils.formatCountdown(-5))
        assertEquals("0:09", TimeUtils.formatCountdown(9))
        assertEquals("15:00", TimeUtils.formatCountdown(900))
        assertEquals("1:01:01", TimeUtils.formatCountdown(3661))
    }
}
