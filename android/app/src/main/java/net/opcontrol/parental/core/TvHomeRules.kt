// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object TvHomeRules {
    fun timeLeftBarPercent(label: TimerLeftLabel, rawPercent: Int?): Int? {
        if (rawPercent == null) return null
        return when (label) {
            TimerLeftLabel.TIME_LEFT_TODAY -> (100 - rawPercent).coerceIn(0, 100)
            else -> rawPercent.coerceIn(0, 100)
        }
    }
}
