// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** Scene behind the home widget's clock, by local hour. */
enum class WidgetSky {
    MORNING, DAY, EVENING, NIGHT;

    companion object {
        fun forHour(hour: Int): WidgetSky = when (hour) {
            in 5..8 -> MORNING
            in 9..16 -> DAY
            in 17..19 -> EVENING
            else -> NIGHT
        }

        /** Info rows that fit under the clock at a given widget height. */
        fun rowsFor(heightDp: Int): Int = when {
            heightDp >= 304 -> 3
            heightDp >= 270 || heightDp <= 0 -> 2
            else -> 1
        }
    }
}
