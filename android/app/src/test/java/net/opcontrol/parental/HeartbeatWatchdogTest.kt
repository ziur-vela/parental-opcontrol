// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.ConnectionTiming
import net.opcontrol.parental.core.HeartbeatWatchdog
import net.opcontrol.parental.core.WatchdogAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class HeartbeatWatchdogTest {
    private val start = Instant.parse("2026-12-19T12:00:00Z")

    @Test
    fun heartbeatIsStaleAfterTwoMinutes() {
        val watchdog = HeartbeatWatchdog(start)
        assertFalse(watchdog.isHeartbeatStale(start.plusSeconds(119)))
        assertFalse(watchdog.isHeartbeatStale(start.plusSeconds(120)))
        assertTrue(watchdog.isHeartbeatStale(start.plusSeconds(121)))
    }

    @Test
    fun heartbeatSuccessResetsStaleWindow() {
        val watchdog = HeartbeatWatchdog(start)
        val beat = start.plusSeconds(115)
        watchdog.onHeartbeatSuccess(beat)
        assertFalse(watchdog.isHeartbeatStale(beat.plusSeconds(119)))
        assertTrue(watchdog.isHeartbeatStale(beat.plusSeconds(121)))
    }

    @Test
    fun watchdogGapGivesFreshWindowAfterSleep() {
        val watchdog = HeartbeatWatchdog(start)
        val afterSleep = start.plusSeconds(130)
        assertEquals(WatchdogAction.FreshWindow, watchdog.onWatchdogTick(afterSleep))
        // Loop tick was refreshed by the watchdog, so the next normal ticks continue.
        assertEquals(WatchdogAction.Continue, watchdog.onWatchdogTick(afterSleep.plusSeconds(60)))
        assertEquals(WatchdogAction.Continue, watchdog.onWatchdogTick(afterSleep.plusSeconds(120)))
    }

    @Test
    fun watchdogDetectsStalledLoop() {
        val watchdog = HeartbeatWatchdog(start)
        var now = start
        for (i in 1..6) {
            now = start.plusSeconds(60L * i)
            assertEquals(WatchdogAction.Continue, watchdog.onWatchdogTick(now))
        }
        now = start.plusSeconds(60L * 7)
        assertEquals(WatchdogAction.Stalled, watchdog.onWatchdogTick(now))
    }

    @Test
    fun loopTickPreventsStallDetection() {
        val watchdog = HeartbeatWatchdog(start)
        var now = start
        for (i in 1..10) {
            now = start.plusSeconds(30L * i)
            watchdog.onLoopTick(now)
            if (i % 2 == 0) {
                assertEquals(WatchdogAction.Continue, watchdog.onWatchdogTick(now))
            }
        }
    }

    @Test
    fun timingConstantsMatchWindowsClient() {
        assertEquals(Duration.ofSeconds(30), ConnectionTiming.StepTimeout)
        assertEquals(Duration.ofSeconds(30), ConnectionTiming.HeartbeatInterval)
        assertEquals(Duration.ofMinutes(2), ConnectionTiming.HeartbeatStaleAfter)
        assertEquals(Duration.ofMinutes(1), ConnectionTiming.WatchdogInterval)
        assertEquals(Duration.ofMinutes(6), ConnectionTiming.LoopStallLimit)
        assertEquals(0L, ConnectionTiming.reconnectDelay(0).toMillis())
        assertEquals(2_000L, ConnectionTiming.reconnectDelay(1).toMillis())
        assertEquals(5_000L, ConnectionTiming.reconnectDelay(2).toMillis())
        assertEquals(10_000L, ConnectionTiming.reconnectDelay(3).toMillis())
        assertEquals(15_000L, ConnectionTiming.reconnectDelay(4).toMillis())
        assertEquals(30_000L, ConnectionTiming.reconnectDelay(5).toMillis())
        assertEquals(30_000L, ConnectionTiming.reconnectDelay(50).toMillis())
    }
}
