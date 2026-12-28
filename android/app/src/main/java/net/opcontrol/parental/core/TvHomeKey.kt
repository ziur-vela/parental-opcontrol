// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class TvHomeKeyAction { PASS, CONSUME, SHOW_HOME }

/**
 * Some TVs always open the maker's launcher on Home, whatever the parent chose. Only while our
 * screen is the chosen main screen, the Home key of the remote opens it directly.
 */
object TvHomeKey {
    const val KEYCODE_HOME = 3

    fun decide(keyCode: Int, isUp: Boolean, mainScreenActive: Boolean, crashGuardTripped: Boolean): TvHomeKeyAction = when {
        keyCode != KEYCODE_HOME -> TvHomeKeyAction.PASS
        !mainScreenActive || crashGuardTripped -> TvHomeKeyAction.PASS
        isUp -> TvHomeKeyAction.SHOW_HOME
        else -> TvHomeKeyAction.CONSUME
    }
}
