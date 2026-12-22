// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

data class LunaSubjectStyle(
    val id: String,
    val tile: Int,
    val ink: Int,
    val shadow: Int,
    val dot: Int
)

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
    val childChatBg: Int = 0xFF3DDC97.toInt(),
    val childChatInk: Int = 0xFF15103A.toInt(),
    val childChatBorder: Int = 0xFF22A46D.toInt(),
    val danger: Int,
    val sunken: Int,
    val success: Int,
    val subjects: Map<String, LunaSubjectStyle> = emptyMap()
) {
    fun subject(id: String): LunaSubjectStyle =
        subjects[id] ?: subjects["curious"] ?: LunaSubjects.DefaultCurious
}

object LunaSubjects {
    const val MATH = "math"
    const val SCIENCE = "science"
    const val HISTORY = "history"
    const val DICTIONARY = "dictionary"
    const val LANGUAGES = "languages"
    const val CURIOUS = "curious"

    val All: List<String> = listOf(MATH, SCIENCE, HISTORY, DICTIONARY, LANGUAGES, CURIOUS)

    val DefaultCurious = LunaSubjectStyle(CURIOUS, 0xFFF6DC7E.toInt(), 0xFF15103A.toInt(), 0xFFCFAE45.toInt(), 0xFFF6DC7E.toInt())

    fun key(id: String?): String = when (id?.trim()?.lowercase()) {
        MATH -> MATH
        SCIENCE -> SCIENCE
        HISTORY -> HISTORY
        DICTIONARY -> DICTIONARY
        LANGUAGES -> LANGUAGES
        else -> CURIOUS
    }
}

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
        childChatBg = 0xFF3DDC97.toInt(),
        childChatInk = 0xFF15103A.toInt(),
        childChatBorder = 0xFF22A46D.toInt(),
        danger = 0xFFFFB547.toInt(),
        sunken = 0xFF1F1846.toInt(),
        success = 0xFF3DDC97.toInt(),
        subjects = mapOf(
            "math" to LunaSubjectStyle("math", 0xFF5B8CFF.toInt(), 0xFF15103A.toInt(), 0xFF3A63C9.toInt(), 0xFF5B8CFF.toInt()),
            "science" to LunaSubjectStyle("science", 0xFF3DDC97.toInt(), 0xFF15103A.toInt(), 0xFF22A46D.toInt(), 0xFF3DDC97.toInt()),
            "history" to LunaSubjectStyle("history", 0xFFFFB547.toInt(), 0xFF15103A.toInt(), 0xFFD18A1F.toInt(), 0xFFFFB547.toInt()),
            "dictionary" to LunaSubjectStyle("dictionary", 0xFFFF8FB1.toInt(), 0xFF15103A.toInt(), 0xFFD9638A.toInt(), 0xFFFF8FB1.toInt()),
            "languages" to LunaSubjectStyle("languages", 0xFFB18CFF.toInt(), 0xFF15103A.toInt(), 0xFF8A62DD.toInt(), 0xFFB18CFF.toInt()),
            "curious" to LunaSubjectStyle("curious", 0xFFF6DC7E.toInt(), 0xFF15103A.toInt(), 0xFFCFAE45.toInt(), 0xFFF6DC7E.toInt())
        )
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
        childChatBg = 0xFF14845A.toInt(),
        childChatInk = 0xFFFFFFFF.toInt(),
        childChatBorder = 0xFF0F6B49.toInt(),
        danger = 0xFFB5650A.toInt(),
        sunken = 0xFFE2E5EB.toInt(),
        success = 0xFF14845A.toInt(),
        subjects = mapOf(
            "math" to LunaSubjectStyle("math", 0xFFCFE0FF.toInt(), 0xFF23273A.toInt(), 0xFF9DB8F0.toInt(), 0xFF2F5BD3.toInt()),
            "science" to LunaSubjectStyle("science", 0xFFC9F2DE.toInt(), 0xFF23273A.toInt(), 0xFF8FD6B3.toInt(), 0xFF14845A.toInt()),
            "history" to LunaSubjectStyle("history", 0xFFFFE2B8.toInt(), 0xFF23273A.toInt(), 0xFFEFB46A.toInt(), 0xFFB5650A.toInt()),
            "dictionary" to LunaSubjectStyle("dictionary", 0xFFFFD6E3.toInt(), 0xFF23273A.toInt(), 0xFFF0A3BB.toInt(), 0xFFC23A6B.toInt()),
            "languages" to LunaSubjectStyle("languages", 0xFFE3D6FF.toInt(), 0xFF23273A.toInt(), 0xFFB9A3EF.toInt(), 0xFF6A3FD6.toInt()),
            "curious" to LunaSubjectStyle("curious", 0xFFFFF0B3.toInt(), 0xFF23273A.toInt(), 0xFFE8CC5C.toInt(), 0xFF8A6500.toInt())
        )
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
