// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * Parent session on TV: locks again when leaving, after two minutes without a key,
 * and when the screen turns off.
 */
class TvParentSession(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    var unlocked: Boolean = false
        private set
    private var lastKeyMs: Long = 0L

    fun unlock(nowMs: Long = nowProvider()) {
        unlocked = true
        lastKeyMs = nowMs
    }

    fun lock() {
        unlocked = false
        lastKeyMs = 0L
    }

    fun onKey(nowMs: Long = nowProvider()) {
        if (unlocked) lastKeyMs = nowMs
    }

    /**
     * Back from a screen this one opened, such as the picture picker, where keys are not seen.
     * It still counts as the same visit unless it took too long or the session was locked there.
     */
    fun returnFromChild(nowMs: Long = nowProvider()) {
        if (unlocked && nowMs - lastKeyMs < CHILD_TIMEOUT_MS) lastKeyMs = nowMs
    }

    fun onScreenOff() {
        lock()
    }

    fun shouldLock(nowMs: Long = nowProvider()): Boolean =
        unlocked && nowMs - lastKeyMs >= timeoutMs

    fun check(nowMs: Long = nowProvider()): Boolean {
        if (shouldLock(nowMs)) lock()
        return unlocked
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2 * 60 * 1000L
        const val CHILD_TIMEOUT_MS = 10 * 60 * 1000L

        /** One visit to the parent area, shared by all its screens. */
        val shared: TvParentSession by lazy { TvParentSession() }
    }
}
