// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** Order of the pictures in the "Picture show" background. */
object TvPictureShow {
    const val MAX_PICTURES = 120
    const val SECONDS_PER_PICTURE = 60L
    private val SOFADROP = Regex("^Pictures/Sofadrop(/|$)", RegexOption.IGNORE_CASE)

    fun isSofadrop(folder: String): Boolean = SOFADROP.containsMatchIn(folder)

    /** "SmartTube_icon.jpg" reads as "SmartTube icon". */
    fun niceName(fileName: String): String =
        fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().take(40).ifEmpty { fileName }

    /** Sofadrop's folder wins when it has pictures; otherwise everything in the Pictures folder. */
    fun choose(pictures: List<Pair<String, String>>): List<String> {
        val sofadrop = pictures.filter { SOFADROP.containsMatchIn(it.second) }
        return (sofadrop.ifEmpty { pictures }).map { it.first }.distinct().take(MAX_PICTURES)
    }

    /** Next picture; starts over when the current one is gone from the folder. */
    fun next(list: List<String>, current: String?): String? {
        if (list.isEmpty()) return null
        val index = if (current == null) -1 else list.indexOf(current)
        return list[(index + 1) % list.size]
    }
}
