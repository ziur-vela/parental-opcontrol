// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import kotlin.math.floor
import kotlin.math.max

enum class LockTimerPhase { NORMAL, WARN, LAST }

/**
 * Android port of the Windows LockTimerSettings record: the child's own
 * lock-timer display preferences. Cosmetic only; never changes the lock.
 */
data class LockTimerSettings(
    val enabled: Boolean = true,
    val showSeconds: Boolean = false,
    val daysFormat: Boolean = true,
    val look: String = MY_THEME,
    val tuck: Boolean = true,
    val tuckAfterSeconds: Int = DEFAULT_TUCK_SECONDS,
    val lockPosition: Boolean = false
) {
    fun normalize(): LockTimerSettings {
        val normalizedLook = if (look == NIGHT || look == GRAY) look else MY_THEME
        val tuckSeconds = if (tuckAfterSeconds in ALLOWED_TUCK) tuckAfterSeconds else DEFAULT_TUCK_SECONDS
        return copy(look = normalizedLook, tuckAfterSeconds = tuckSeconds)
    }

    /** "My theme" follows the device's My OpControl theme. */
    fun resolveTheme(kidTheme: String?): String = when (look) {
        NIGHT -> NIGHT
        GRAY -> GRAY
        else -> LunaThemes.normalize(kidTheme)
    }

    companion object {
        const val MY_THEME = "my"
        const val NIGHT = "night"
        const val GRAY = "gray"
        const val DEFAULT_TUCK_SECONDS = 10
        val ALLOWED_TUCK = setOf(5, 10, 30)
        val Default = LockTimerSettings()
    }
}

/**
 * Countdown formatting shared by the pill, notification and tests. Exact port
 * of the Windows Contract LockTimerFormat.Format.
 */
object LockTimerFormat {
    fun wholeSeconds(remainingSeconds: Long): Int =
        floor(max(0L, remainingSeconds).toDouble()).toInt()

    fun phase(remainingSeconds: Long): LockTimerPhase {
        val seconds = wholeSeconds(remainingSeconds)
        if (seconds < 60) return LockTimerPhase.LAST
        return if (seconds < 300) LockTimerPhase.WARN else LockTimerPhase.NORMAL
    }

    fun forcesSeconds(remainingSeconds: Long): Boolean = wholeSeconds(remainingSeconds) < 60

    fun format(remainingSeconds: Long, settings: LockTimerSettings, language: String? = null): String {
        val seconds = wholeSeconds(remainingSeconds)
        val spanish = (language ?: "en").trimStart().startsWith("es", ignoreCase = true)
        val showSeconds = settings.showSeconds || seconds < 60

        if (seconds >= 86400 && settings.daysFormat) {
            val days = seconds / 86400
            val hours = seconds % 86400 / 3600
            val minutes = seconds % 3600 / 60
            val rest = seconds % 60
            val text = if (spanish) "$days d $hours h $minutes min" else "${days}d ${hours}h ${minutes}m"
            if (!showSeconds) return text
            return if (spanish) "$text $rest s" else "$text ${rest}s"
        }

        if (seconds >= 3600) {
            val hours = seconds / 3600
            val minutes = seconds % 3600 / 60
            val rest = seconds % 60
            val text = if (spanish) "$hours h $minutes min" else "${hours}h ${minutes}m"
            if (!showSeconds) return text
            return if (spanish) "$text ${pad2(rest)} s" else "$text ${pad2(rest)}s"
        }

        if (seconds >= 60) {
            val minutes = seconds / 60
            val rest = seconds % 60
            val text = if (spanish) "$minutes min" else "${minutes}m"
            if (!showSeconds) return text
            return if (spanish) "$text ${pad2(rest)} s" else "$text ${pad2(rest)}s"
        }

        return "0:${pad2(seconds)}s"
    }

    private fun pad2(value: Int): String = value.toString().padStart(2, '0')
}

object LockTimerPolicy {
    val WARNING_MINUTES: List<Int> = listOf(5, 1)
    val PILL_ALERT_MINUTES: List<Int> = listOf(10, 5, 1)

    fun canTuck(remainingSeconds: Long, settings: LockTimerSettings): Boolean =
        settings.tuck && LockTimerFormat.phase(remainingSeconds) == LockTimerPhase.NORMAL

    fun isWarningDue(totalSeconds: Int, thresholdMinutes: Int): Boolean =
        totalSeconds <= thresholdMinutes * 60 && totalSeconds > (thresholdMinutes - 1) * 60
}
