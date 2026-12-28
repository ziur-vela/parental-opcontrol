// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.LockoutCheck

enum class TvPinVerifyReason { PREFIX_FOUR, SUBMIT }

data class TvPinVerifyRequest(
    val input: String,
    val version: Long,
    val reason: TvPinVerifyReason
)

sealed interface TvPinEvent {
    data object Verified : TvPinEvent
    data object NoPin : TvPinEvent
    data class Wrong(val attemptsRemaining: Int) : TvPinEvent
    data class TooMany(val remainingSeconds: Int) : TvPinEvent
}

/**
 * Pure PIN entry state machine for the TV PIN screen and the lock overlay.
 * Verifies once at 4 digits, then only on idle/submit; abandons of 4+ digits count
 * as one failed attempt; results for an input that changed are ignored.
 */
class TvPinSession(
    private val hasPin: () -> Boolean,
    private val checkLockout: () -> LockoutCheck,
    private val registerFailure: () -> LockoutCheck,
    private val resetLockout: () -> Unit,
    private val onEvent: (TvPinEvent) -> Unit
) {
    private val input = StringBuilder()
    private var version = 0L
    private var failedFourVersion = -1L
    private var inFlightVersion = -1L
    private var inFlightReason: TvPinVerifyReason? = null
    private var pendingSubmitVersion = -1L

    fun currentInput(): String = input.toString()
    fun currentVersion(): Long = version
    fun hasEntry(): Boolean = input.isNotEmpty()

    fun append(digit: String): TvPinVerifyRequest? {
        if (!TvPinPolicy.canAppend(input.toString(), digit)) return null
        val lock = checkLockout()
        if (lock.lockedOut) {
            onEvent(TvPinEvent.TooMany(lock.remainingSeconds))
            return null
        }
        if (!hasPin()) {
            clearInput()
            onEvent(TvPinEvent.NoPin)
            return null
        }
        input.append(digit)
        version++
        failedFourVersion = -1L
        pendingSubmitVersion = -1L
        if (input.length >= TvPinPolicy.MAX_LENGTH) {
            return startVerify(TvPinVerifyReason.SUBMIT)
        }
        // The TV does not know how long the PIN is, so the usual lengths are tried quietly. Not matching
        // yet is not a wrong attempt; the parent may still be typing. Not every length is tried, or one
        // long entry would give a child nine free guesses.
        if (input.length in TvPinPolicy.QUIET_LENGTHS) {
            return startVerify(TvPinVerifyReason.PREFIX_FOUR)
        }
        return null
    }

    /** Idle or explicit submit without a Continue button. */
    fun idleSubmit(): TvPinVerifyRequest? {
        if (input.isEmpty()) return null
        val lock = checkLockout()
        if (lock.lockedOut) {
            clearInput()
            onEvent(TvPinEvent.TooMany(lock.remainingSeconds))
            return null
        }
        if (!hasPin()) {
            clearInput()
            onEvent(TvPinEvent.NoPin)
            return null
        }
        if (failedFourVersion == version) {
            registerFailureAndClear()
            return null
        }
        if (inFlightVersion == version) {
            pendingSubmitVersion = version
            return null
        }
        return startVerify(TvPinVerifyReason.SUBMIT)
    }

    /** Returns true only when this result verified the current entry. */
    fun onVerifyResult(version: Long, ok: Boolean): Boolean {
        if (version != this.version) return false
        if (inFlightVersion != version) return false
        val reason = inFlightReason
        inFlightVersion = -1L
        inFlightReason = null
        if (ok) {
            resetLockout()
            clearInput()
            onEvent(TvPinEvent.Verified)
            return true
        }
        when (reason) {
            TvPinVerifyReason.PREFIX_FOUR -> {
                failedFourVersion = version
                if (pendingSubmitVersion == version) {
                    pendingSubmitVersion = -1L
                    registerFailureAndClear()
                }
            }
            TvPinVerifyReason.SUBMIT -> registerFailureAndClear()
            null -> Unit
        }
        return false
    }

    /** Leaving the entry counts one failed attempt when 4 or more digits were entered. */
    fun abandonEntry(): Boolean {
        if (input.isEmpty()) return false
        val count = input.length >= 4
        val length = input.length
        version++
        clearInput()
        if (!count) return false
        val failure = registerFailure()
        if (failure.lockedOut) onEvent(TvPinEvent.TooMany(failure.remainingSeconds))
        else onEvent(TvPinEvent.Wrong(failure.attemptsRemaining))
        return true
    }

    private fun startVerify(reason: TvPinVerifyReason): TvPinVerifyRequest {
        inFlightVersion = version
        inFlightReason = reason
        return TvPinVerifyRequest(input.toString(), version, reason)
    }

    private fun registerFailureAndClear() {
        clearInput()
        val failure = registerFailure()
        if (failure.lockedOut) onEvent(TvPinEvent.TooMany(failure.remainingSeconds))
        else onEvent(TvPinEvent.Wrong(failure.attemptsRemaining))
    }

    private fun clearInput() {
        input.setLength(0)
        version++
        failedFourVersion = -1L
        inFlightVersion = -1L
        inFlightReason = null
        pendingSubmitVersion = -1L
    }
}
