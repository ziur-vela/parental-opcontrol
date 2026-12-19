// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

data class LockoutCheck(
    val lockedOut: Boolean,
    val remainingSeconds: Int,
    val attemptsRemaining: Int
)

/**
 * Ported from the Windows client LockoutStore: 5 failed attempts trigger a 60 second lockout.
 */
class PinLockoutStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun check(nowUtc: Instant = Instant.now()): LockoutCheck {
        val until = readLockoutUntil()
        if (until != null && until.isAfter(nowUtc)) {
            val remaining = ceil(Duration.between(nowUtc, until).toMillis() / 1000.0).toInt().coerceAtLeast(1)
            return LockoutCheck(lockedOut = true, remainingSeconds = remaining, attemptsRemaining = 0)
        }
        return LockoutCheck(
            lockedOut = false,
            remainingSeconds = 0,
            attemptsRemaining = (MAX_ATTEMPTS - readFailedAttempts()).coerceAtLeast(0)
        )
    }

    @Synchronized
    fun registerFailure(nowUtc: Instant = Instant.now()): LockoutCheck {
        var failed = readFailedAttempts() + 1
        if (failed >= MAX_ATTEMPTS) {
            failed = 0
            prefs.edit()
                .putInt(KEY_FAILED, failed)
                .putString(KEY_LOCKOUT_UNTIL, nowUtc.plus(LOCKOUT_DURATION).toString())
                .apply()
        } else {
            prefs.edit().putInt(KEY_FAILED, failed).apply()
        }
        return check(nowUtc)
    }

    @Synchronized
    fun reset() {
        prefs.edit().putInt(KEY_FAILED, 0).remove(KEY_LOCKOUT_UNTIL).apply()
    }

    private fun readFailedAttempts(): Int = prefs.getInt(KEY_FAILED, 0)

    private fun readLockoutUntil(): Instant? =
        prefs.getString(KEY_LOCKOUT_UNTIL, null)?.let {
            try {
                Instant.parse(it)
            } catch (_: Exception) {
                null
            }
        }

    companion object {
        private const val PREFS_NAME = "opcontrol_pin_lockout"
        private const val KEY_FAILED = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until_utc"
        private const val MAX_ATTEMPTS = 5
        private val LOCKOUT_DURATION: Duration = Duration.ofSeconds(60)
    }
}
