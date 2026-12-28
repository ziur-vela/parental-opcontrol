// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class TvWheelSide { LEFT, MIDDLE, RIGHT }

/**
 * The parent PIN wheel: only three rows (1 2 3 / 4 5 6 / 7 8 9).
 * Down on the third row enters 0 instead of moving. Up stops at the first row.
 */
class TvPinWheel {
    var row: Int = FIRST_ROW
        private set

    val upDimmed: Boolean get() = row == FIRST_ROW
    val downIsZero: Boolean get() = row == LAST_ROW

    fun up() {
        if (row > FIRST_ROW) row--
    }

    /** Returns "0" when Down entered zero on the third row, otherwise null after moving. */
    fun down(): String? {
        if (row < LAST_ROW) {
            row++
            return null
        }
        return "0"
    }

    fun digitFor(side: TvWheelSide): String = ROW_DIGITS[row][side.ordinal]

    fun digitForNumber(key: Int): String? = if (key in 0..9) key.toString() else null

    companion object {
        const val FIRST_ROW = 0
        const val LAST_ROW = 2
        val ROW_DIGITS: List<List<String>> = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
    }
}

/** PIN length is whatever the family hash accepts, like on the phone. */
object TvPinPolicy {
    const val MAX_LENGTH = 12
    val QUIET_LENGTHS = setOf(4, 5, 6, 8)
    /** Entering a digit with a remote can take a few seconds; only a long pause means "that was all". */
    const val IDLE_SUBMIT_MS = 8_000L
    const val BLINK_MS = 140L

    fun canAppend(current: String, digit: String): Boolean =
        digit.length == 1 && digit[0] in '0'..'9' && current.length < MAX_LENGTH

    fun shouldTryImmediately(input: String, pinHash: String?): Boolean =
        input.length >= 4 && PinHasher.verify(pinHash, input)

    fun shouldSubmitAfterIdle(input: String): Boolean = input.isNotEmpty()

    /** A held key must not repeat: entering numbers or moving rows both ignore repeats. */
    fun acceptsKeyRepeat(repeatCount: Int): Boolean = repeatCount <= 0
}
