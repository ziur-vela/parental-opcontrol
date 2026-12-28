// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import java.time.Instant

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
    fun check(nowUtc: Instant = Instant.now()): LockoutCheck =
        PinLockoutRules.check(readState(), nowUtc)

    @Synchronized
    fun registerFailure(nowUtc: Instant = Instant.now()): LockoutCheck {
        val next = PinLockoutRules.registerFailure(readState(), nowUtc)
        write(next)
        return check(nowUtc)
    }

    @Synchronized
    fun reset() {
        prefs.edit().putInt(KEY_FAILED, 0).remove(KEY_LOCKOUT_UNTIL).apply()
    }

    private fun readState(): PinLockoutState = PinLockoutState(
        failedAttempts = prefs.getInt(KEY_FAILED, 0),
        lockoutUntil = readLockoutUntil()
    )

    private fun write(state: PinLockoutState) {
        val editor = prefs.edit().putInt(KEY_FAILED, state.failedAttempts)
        val until = state.lockoutUntil
        if (until != null) editor.putString(KEY_LOCKOUT_UNTIL, until.toString())
        else editor.remove(KEY_LOCKOUT_UNTIL)
        editor.apply()
    }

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
    }
}
