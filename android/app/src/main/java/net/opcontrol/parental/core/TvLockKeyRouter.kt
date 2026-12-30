// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import android.view.KeyEvent

enum class TvLockMode { LOCKED, PIN, MENU }

enum class TvLockKeyAction { OPEN_PIN, BACK_TO_LOCKED, BACK_TO_MENU, PASS_TO_CHILD, CONSUME }

/** Pure key routing for the TV lock overlay so no key ever reaches the app behind it. */
object TvLockKeyRouter {
    fun isOk(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

    fun action(mode: TvLockMode, keyCode: Int): TvLockKeyAction {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return when (mode) {
                TvLockMode.LOCKED -> TvLockKeyAction.CONSUME
                TvLockMode.PIN -> TvLockKeyAction.BACK_TO_LOCKED
                TvLockMode.MENU -> TvLockKeyAction.BACK_TO_LOCKED
            }
        }
        if (mode == TvLockMode.LOCKED && isOk(keyCode)) return TvLockKeyAction.OPEN_PIN
        return TvLockKeyAction.PASS_TO_CHILD
    }

    /**
     * The next option for an up or down press, or null for other keys. The overlay swallows every key it
     * gets, so Android never moves the highlight for it and the screen has to do that itself.
     */
    fun menuStep(keyCode: Int, index: Int, count: Int): Int? {
        if (count <= 0) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> (index + 1).coerceIn(0, count - 1)
            KeyEvent.KEYCODE_DPAD_UP -> (index - 1).coerceIn(0, count - 1)
            else -> null
        }
    }

    /** Even when a child ignores a key, the overlay root consumes it. */
    fun consumeUnhandled(mode: TvLockMode, keyCode: Int): Boolean = true
}
