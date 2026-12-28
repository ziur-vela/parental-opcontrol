// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

data class PinLockoutState(
    val failedAttempts: Int = 0,
    val lockoutUntil: Instant? = null
)

/** Pure lockout rules: 5 failed attempts trigger a 60 second lockout. */
object PinLockoutRules {
    const val MAX_ATTEMPTS = 5
    val LOCKOUT_DURATION: Duration = Duration.ofSeconds(60)

    fun check(state: PinLockoutState, nowUtc: Instant): LockoutCheck {
        val until = state.lockoutUntil
        if (until != null && until.isAfter(nowUtc)) {
            val remaining = ceil(Duration.between(nowUtc, until).toMillis() / 1000.0).toInt().coerceAtLeast(1)
            return LockoutCheck(lockedOut = true, remainingSeconds = remaining, attemptsRemaining = 0)
        }
        return LockoutCheck(
            lockedOut = false,
            remainingSeconds = 0,
            attemptsRemaining = (MAX_ATTEMPTS - state.failedAttempts).coerceAtLeast(0)
        )
    }

    fun registerFailure(state: PinLockoutState, nowUtc: Instant): PinLockoutState {
        var failed = state.failedAttempts + 1
        return if (failed >= MAX_ATTEMPTS) {
            failed = 0
            PinLockoutState(failedAttempts = failed, lockoutUntil = nowUtc.plus(LOCKOUT_DURATION))
        } else {
            PinLockoutState(failedAttempts = failed, lockoutUntil = state.lockoutUntil)
        }
    }

    fun reset(): PinLockoutState = PinLockoutState()
}
