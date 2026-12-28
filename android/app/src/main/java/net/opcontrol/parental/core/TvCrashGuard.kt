// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * Counts TvHomeActivity crashes. Three within two minutes turn the TV home alias off
 * so the original launcher takes over and the parents can be told.
 */
data class TvCrashGuardState(
    val crashesMs: List<Long> = emptyList(),
    val tripped: Boolean = false
)

object TvCrashGuard {
    const val WINDOW_MS = 2 * 60 * 1000L
    const val LIMIT = 3

    fun record(state: TvCrashGuardState, nowMs: Long): TvCrashGuardState {
        if (state.tripped) return state
        val recent = state.crashesMs.filter { it <= nowMs && nowMs - it <= WINDOW_MS }
        val next = recent + nowMs
        if (next.size >= LIMIT) {
            return TvCrashGuardState(crashesMs = emptyList(), tripped = true)
        }
        return TvCrashGuardState(crashesMs = next.sorted(), tripped = false)
    }

    fun reset(): TvCrashGuardState = TvCrashGuardState()
}
