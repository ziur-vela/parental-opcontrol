// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.CredentialRefreshPolicy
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
