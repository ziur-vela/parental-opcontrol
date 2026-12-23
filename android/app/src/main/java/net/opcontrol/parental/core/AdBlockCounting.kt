// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentLinkedDeque

data class AdBlockDayState(val date: String = "", val count: Int = 0)

/** Daily ad/tracker count that rolls over at midnight in the child's time zone. */
object AdBlockDailyCounter {
    fun localDate(zone: ZoneId, nowUtc: Instant): String =
        LocalDate.from(nowUtc.atZone(zone)).toString()

    fun record(state: AdBlockDayState, zone: ZoneId, nowUtc: Instant): AdBlockDayState {
        val today = localDate(zone, nowUtc)
        return if (state.date == today) {
            AdBlockDayState(today, state.count + 1)
        } else {
            AdBlockDayState(today, 1)
        }
    }

    fun countOn(state: AdBlockDayState, zone: ZoneId, nowUtc: Instant): Int =
        if (state.date == localDate(zone, nowUtc)) state.count else 0
}

/**
 * In-memory recent ad blocks for the on-demand parent view on the phone. It is
 * never written to disk and never sent to the server.
 */
class RecentAdBlocks(
    private val windowMs: Long = 10 * 60_000L,
    private val maxEntries: Int = 200
) {
    private val entries = ConcurrentLinkedDeque<Entry>()

    data class Entry(val domain: String, val atMs: Long)

    fun record(domain: String, nowMs: Long) {
        val normalized = DomainHasher.normalize(domain)
        if (normalized.isEmpty()) return
        entries.addFirst(Entry(normalized, nowMs))
        prune(nowMs)
    }

    fun recent(nowMs: Long, limit: Int = 20): List<Entry> {
        prune(nowMs)
        return entries.take(limit)
    }

    fun size(): Int = entries.size

    fun clear() = entries.clear()

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - windowMs
        while (true) {
            val tail = entries.peekLast() ?: break
            if (tail.atMs < cutoff || entries.size > maxEntries) entries.pollLast() else break
        }
    }
}
