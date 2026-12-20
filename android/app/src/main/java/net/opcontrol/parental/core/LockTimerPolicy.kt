// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object LockTimerPolicy {
    val WARNING_MINUTES: List<Int> = listOf(5, 1)

    fun isWarningDue(totalSeconds: Int, thresholdMinutes: Int): Boolean =
        totalSeconds <= thresholdMinutes * 60 && totalSeconds > (thresholdMinutes - 1) * 60
}
