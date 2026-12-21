// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import net.opcontrol.parental.core.BackgroundDomains
import net.opcontrol.parental.core.DomainUtil
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.BlockEventDto
import net.opcontrol.parental.storage.VisitEventDto
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object DnsEventRecorder {
    private val lastVisit = ConcurrentHashMap<String, Long>()
    private val lastBlockEvent = ConcurrentHashMap<String, Long>()

    fun recordVisit(host: String, registrableDomain: String, blocked: Boolean, reason: String? = null) {
        if (DomainUtil.isIgnored(registrableDomain)) return
        if (BackgroundDomains.isBackground(registrableDomain)) return
        var normalizedHost = if (host.isBlank()) registrableDomain else host
        normalizedHost = normalizedHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (normalizedHost.length > 255) normalizedHost = registrableDomain
        val key = (if (blocked) "B:" else "A:") + normalizedHost
        val now = Instant.now()
        val nowMs = now.toEpochMilli()
        val window = if (blocked) 1_000L else 60_000L
        val last = lastVisit[key]
        if (last != null && nowMs - last < window) return
        lastVisit[key] = nowMs
        if (lastVisit.size > 2_000) prune(lastVisit, nowMs - 300_000L)
        AppRepository.appendVisit(
            VisitEventDto(
                domain = registrableDomain,
                visitedUtc = now.toString(),
                blocked = blocked,
                blockReason = if (blocked) reason else null,
                lookups = 1,
                host = normalizedHost
            )
        )
    }

    fun recordBlockEvent(ruleType: String, identity: String, displayName: String) {
        val key = "$ruleType:$identity"
        val now = Instant.now()
        val nowMs = now.toEpochMilli()
        val last = lastBlockEvent[key]
        if (last != null && nowMs - last < 5_000L) return
        lastBlockEvent[key] = nowMs
        if (lastBlockEvent.size > 500) prune(lastBlockEvent, nowMs - 300_000L)
        AppRepository.appendBlockEvent(
            BlockEventDto(
                ruleType = ruleType,
                identity = identity,
                displayName = displayName,
                occurredUtc = now.toString()
            )
        )
    }

    private fun prune(map: ConcurrentHashMap<String, Long>, cutoff: Long) {
        map.entries.removeIf { it.value < cutoff }
    }
}
