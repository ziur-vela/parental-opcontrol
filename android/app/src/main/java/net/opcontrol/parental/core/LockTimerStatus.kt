// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Instant

enum class LockTimerChangeKind {
    NONE,
    UNLOCKED,
    BONUS_ADDED,
    LOCK_TIME_CHANGED,
    NO_LOCK_SCHEDULED
}

data class LockTimerChange(
    val kind: LockTimerChangeKind,
    val atUtc: Instant? = null,
    val minutes: Int? = null,
    val makesLockEarlier: Boolean = false,
    val hideAfter: Boolean = false
) {
    val hasMessage: Boolean get() = kind != LockTimerChangeKind.NONE

    companion object {
        val None = LockTimerChange(LockTimerChangeKind.NONE)
    }
}

data class LockTimerSnapshot(
    val isLocked: Boolean = false,
    val activeOverride: LockOverrideKind = LockOverrideKind.NONE,
    val activeOverrideEndUtc: Instant? = null,
    val bonusMinutes: Int? = null,
    val timeUntilLockSeconds: Int? = null,
    val nextScheduleLockUtc: Instant? = null,
    val nextLockAtUtc: Instant? = null
)

/** Android port of Contracts LockTimerStatus.Detect. */
object LockTimerStatus {
    fun detect(previous: LockTimerSnapshot?, current: LockTimerSnapshot, nowUtc: Instant): LockTimerChange {
        if (previous == null || current.isLocked) return LockTimerChange.None

        if (current.activeOverride == LockOverrideKind.UNLOCK &&
            current.activeOverrideEndUtc != null &&
            current.activeOverrideEndUtc.isAfter(nowUtc)
        ) {
            if (previous.activeOverride != LockOverrideKind.UNLOCK ||
                previous.activeOverrideEndUtc != current.activeOverrideEndUtc
            ) {
                return LockTimerChange(LockTimerChangeKind.UNLOCKED, atUtc = current.activeOverrideEndUtc)
            }
            return LockTimerChange.None
        }

        if (current.activeOverride == LockOverrideKind.BONUS &&
            current.activeOverrideEndUtc != null &&
            current.activeOverrideEndUtc.isAfter(nowUtc)
        ) {
            val minutes = current.bonusMinutes ?: 0
            if (previous.activeOverride != LockOverrideKind.BONUS ||
                previous.activeOverrideEndUtc != current.activeOverrideEndUtc ||
                previous.bonusMinutes != current.bonusMinutes
            ) {
                return LockTimerChange(
                    LockTimerChangeKind.BONUS_ADDED,
                    atUtc = current.activeOverrideEndUtc,
                    minutes = minutes
                )
            }
            return LockTimerChange.None
        }

        if (current.timeUntilLockSeconds == null && current.nextScheduleLockUtc == null &&
            current.activeOverride == LockOverrideKind.NONE
        ) {
            if (!previous.isLocked &&
                (previous.activeOverride == LockOverrideKind.UNLOCK ||
                    previous.activeOverride == LockOverrideKind.BONUS ||
                    previous.timeUntilLockSeconds != null ||
                    previous.nextScheduleLockUtc != null)
            ) {
                return LockTimerChange(LockTimerChangeKind.NO_LOCK_SCHEDULED, hideAfter = true)
            }
            return LockTimerChange.None
        }

        if (current.nextLockAtUtc != null &&
            current.nextLockAtUtc.isAfter(nowUtc) &&
            !previous.isLocked &&
            previous.activeOverride == LockOverrideKind.NONE &&
            current.activeOverride == LockOverrideKind.NONE &&
            previous.nextLockAtUtc != current.nextLockAtUtc
        ) {
            val earlier = previous.nextLockAtUtc == null || current.nextLockAtUtc.isBefore(previous.nextLockAtUtc)
            return LockTimerChange(
                LockTimerChangeKind.LOCK_TIME_CHANGED,
                atUtc = current.nextLockAtUtc,
                makesLockEarlier = earlier
            )
        }

        return LockTimerChange.None
    }
}
