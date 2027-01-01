// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** When to start the connection service again and when to ask the server directly. */
object ConnectionGuardRules {
    const val CHECK_MS = 15_000L
    const val RESTART_GAP_MS = 30_000L
    const val QUIET_MS = 75_000L
    const val FETCH_GAP_MS = 30_000L

    fun shouldStart(enrolled: Boolean, running: Boolean, sinceLastStartMs: Long): Boolean =
        enrolled && !running && sinceLastStartMs >= RESTART_GAP_MS

    /** No heartbeat for a while: fetch the current rules and locks so a parent's unlock still arrives. */
    fun shouldFetch(enrolled: Boolean, sinceHeartbeatMs: Long?, sinceLastFetchMs: Long): Boolean =
        enrolled && (sinceHeartbeatMs == null || sinceHeartbeatMs >= QUIET_MS) && sinceLastFetchMs >= FETCH_GAP_MS
}
