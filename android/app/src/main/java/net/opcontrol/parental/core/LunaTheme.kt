// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** Exact Night and Gray palettes from Windows LunaTheme.cs. */
data class LunaPalette(
    val key: String,
    val bg: Int,
    val border: Int,
    val text: Int,
    val muted: Int,
    val soft: Int,
    val accent: Int,
    val accentInk: Int,
    val surface: Int,
    val surface2: Int,
    val inputBg: Int,
    val lunaBubble: Int,
    val lunaBubbleBorder: Int,
    val childBubble: Int,
    val childBubbleBorder: Int,
    val danger: Int,
    val sunken: Int,
    val success: Int
)

object LunaThemes {
    const val NIGHT = "night"
    const val GRAY = "gray"

    val Night = LunaPalette(
        key = NIGHT,
        bg = 0xFF1B1442.toInt(),
        border = 0xFF3A2F7A.toInt(),
        text = 0xFFF4F1FF.toInt(),
        muted = 0xFFC9C0F5.toInt(),
        soft = 0xFFB3A9EA.toInt(),
        accent = 0xFFF6DC7E.toInt(),
        accentInk = 0xFF15103A.toInt(),
        surface = 0xFF2A2160.toInt(),
        surface2 = 0xFF4A3D94.toInt(),
        inputBg = 0xFF2A2160.toInt(),
        lunaBubble = 0xFF3A2F7A.toInt(),
        lunaBubbleBorder = 0xFF4A3D94.toInt(),
        childBubble = 0xFF4A3D94.toInt(),
        childBubbleBorder = 0xFF6B5FC4.toInt(),
        danger = 0xFFFFB547.toInt(),
        sunken = 0xFF1F1846.toInt(),
        success = 0xFF3DDC97.toInt()
    )

    val Gray = LunaPalette(
        key = GRAY,
        bg = 0xFFECEEF2.toInt(),
        border = 0xFFCFD3DC.toInt(),
        text = 0xFF23273A.toInt(),
        muted = 0xFF565C73.toInt(),
        soft = 0xFF7A8196.toInt(),
        accent = 0xFFF6DC7E.toInt(),
        accentInk = 0xFF23273A.toInt(),
        surface = 0xFFF7F8FA.toInt(),
        surface2 = 0xFFE2E5EB.toInt(),
        inputBg = 0xFFFFFFFF.toInt(),
        lunaBubble = 0xFFFFFFFF.toInt(),
        lunaBubbleBorder = 0xFFD7DBE3.toInt(),
        childBubble = 0xFFE3D6FF.toInt(),
        childBubbleBorder = 0xFFB9A3EF.toInt(),
        danger = 0xFFB5650A.toInt(),
        sunken = 0xFFE2E5EB.toInt(),
        success = 0xFF14845A.toInt()
    )

    fun isNight(key: String): Boolean = key.equals(NIGHT, ignoreCase = true)

    fun isValid(key: String?): Boolean =
        key != null && (key.equals(NIGHT, ignoreCase = true) || key.equals(GRAY, ignoreCase = true))

    fun normalize(key: String?): String = if (key.equals(GRAY, ignoreCase = true)) GRAY else NIGHT

    fun from(key: String?): LunaPalette = if (key.equals(GRAY, ignoreCase = true)) Gray else Night

    fun toggle(key: String?): String = if (normalize(key) == GRAY) NIGHT else GRAY
}

enum class PillVisualPhase { NORMAL, WARN, LAST }

data class PillPalette(
    val bg: Int,
    val border: Int,
    val text: Int,
    val label: Int,
    val shadow: Int,
    val stars: Boolean
)

/** Colors copied from Windows Helper PillArt.Colors. */
object PillColors {
    val WarningNight = 0xFFFFB547.toInt()
    val WarningGray = 0xFFC98A00.toInt()
    val GoodNight = 0xFF3DDC97.toInt()
    val GoodGray = 0xFF14845A.toInt()

    private fun isNightTheme(theme: String?): Boolean = !theme.equals(LunaThemes.GRAY, ignoreCase = true)

    fun colors(theme: String?, phase: PillVisualPhase): PillPalette {
        if (isNightTheme(theme)) {
            return when (phase) {
                PillVisualPhase.WARN -> PillPalette(0xFF1B1442.toInt(), 0xFFFFB547.toInt(), 0xFFFFB547.toInt(), 0xFFC9C0F5.toInt(), 0xFF0E0A26.toInt(), false)
                PillVisualPhase.LAST -> PillPalette(0xFF1B1442.toInt(), 0xFFFF8F80.toInt(), 0xFFFF8F80.toInt(), 0xFFC9C0F5.toInt(), 0xFF0E0A26.toInt(), false)
                PillVisualPhase.NORMAL -> PillPalette(0xFF1B1442.toInt(), 0xFF4A3D94.toInt(), 0xFFFFF6C8.toInt(), 0xFFC9C0F5.toInt(), 0xFF0E0A26.toInt(), false)
            }
        }
        return when (phase) {
            PillVisualPhase.WARN -> PillPalette(0xFFFFFFFF.toInt(), 0xFFC98A00.toInt(), 0xFF8A5600.toInt(), 0xFF565C73.toInt(), 0xFFC98A00.toInt(), false)
            PillVisualPhase.LAST -> PillPalette(0xFFFFFFFF.toInt(), 0xFFB3261E.toInt(), 0xFFB3261E.toInt(), 0xFF565C73.toInt(), 0xFFB3261E.toInt(), false)
            PillVisualPhase.NORMAL -> PillPalette(0xFFFFFFFF.toInt(), 0xFFD6DAE3.toInt(), 0xFF23273A.toInt(), 0xFF565C73.toInt(), 0xFFE2BD52.toInt(), false)
        }
    }

    fun accent(theme: String?, kind: PillMessageKind): Int {
        val night = isNightTheme(theme)
        return when (kind) {
            PillMessageKind.WARNING -> if (night) WarningNight else WarningGray
            PillMessageKind.GOOD -> if (night) GoodNight else GoodGray
            PillMessageKind.NEUTRAL -> if (night) 0xFFF6DC7E.toInt() else 0xFF23273A.toInt()
        }
    }
}

object DurationText {
    /** Mirrors the Windows MyOpControl FormatDuration helper. */
    fun format(seconds: Int): String {
        if (seconds <= 0) return "0m"
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        if (hours >= 1) return "${hours}h ${minutes}m"
        return "${maxOf(1, seconds / 60)}m"
    }
}
