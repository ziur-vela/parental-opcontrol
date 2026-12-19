// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Duration
import java.time.Instant

object ConnectionTiming {
    val StepTimeout: Duration = Duration.ofSeconds(30)
    val HeartbeatInterval: Duration = Duration.ofSeconds(30)
    val HeartbeatStaleAfter: Duration = Duration.ofMinutes(2)
    val WatchdogInterval: Duration = Duration.ofMinutes(1)
    val WatchdogGapLimit: Duration = Duration.ofMinutes(2)
    val LoopStallLimit: Duration = Duration.ofMinutes(6)
    val ReconnectDelays: List<Duration> = listOf(
        Duration.ZERO,
        Duration.ofSeconds(2),
        Duration.ofSeconds(5),
        Duration.ofSeconds(10),
        Duration.ofSeconds(15),
        Duration.ofSeconds(30)
    )

    fun reconnectDelay(attempt: Int): Duration =
        ReconnectDelays[attempt.coerceIn(0, ReconnectDelays.lastIndex)]
}

enum class WatchdogAction {
    Continue,
    FreshWindow,
    Stalled
}

/**
 * Mirrors the Windows client worker watchdog: every loop step is time-boxed,
 * the connection is cycled after 2 minutes without a successful heartbeat,
 * and a watchdog gap (device asleep) gives the loop a fresh window.
 */
class HeartbeatWatchdog(startUtc: Instant) {
    private val lock = Any()
    private var lastLoopTickUtc: Instant = startUtc
    private var lastWatchdogTickUtc: Instant = startUtc
    private var lastHeartbeatOkUtc: Instant = startUtc

    fun onLoopTick(nowUtc: Instant) {
        synchronized(lock) { lastLoopTickUtc = nowUtc }
    }

    fun onConnected(nowUtc: Instant) {
        synchronized(lock) {
            lastLoopTickUtc = nowUtc
            lastHeartbeatOkUtc = nowUtc
        }
    }

    fun onHeartbeatSuccess(nowUtc: Instant) {
        synchronized(lock) {
            lastLoopTickUtc = nowUtc
            lastHeartbeatOkUtc = nowUtc
        }
    }

    fun isHeartbeatStale(nowUtc: Instant): Boolean {
        synchronized(lock) {
            return Duration.between(lastHeartbeatOkUtc, nowUtc) > ConnectionTiming.HeartbeatStaleAfter
        }
    }

    fun onWatchdogTick(nowUtc: Instant): WatchdogAction {
        synchronized(lock) {
            val gap = Duration.between(lastWatchdogTickUtc, nowUtc)
            lastWatchdogTickUtc = nowUtc
            if (gap > ConnectionTiming.WatchdogGapLimit) {
                lastLoopTickUtc = nowUtc
                return WatchdogAction.FreshWindow
            }
            val stalled = Duration.between(lastLoopTickUtc, nowUtc) > ConnectionTiming.LoopStallLimit
            return if (stalled) WatchdogAction.Stalled else WatchdogAction.Continue
        }
    }
}
