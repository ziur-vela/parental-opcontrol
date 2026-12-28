// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** TV clocks match Home and the drawings: hour and minutes, never AM/PM. */
object TvClockText {
    fun pattern(is24Hour: Boolean): String = if (is24Hour) "H:mm" else "h:mm"

    fun format(epochMillis: Long, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat(pattern(is24Hour), locale).format(Date(epochMillis))
}
