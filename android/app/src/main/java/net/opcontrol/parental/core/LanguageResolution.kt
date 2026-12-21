// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

object LanguageResolution {
    const val ENGLISH = "en"
    const val SPANISH = "es-MX"

    fun normalize(serverLanguage: String?): String {
        if (serverLanguage.isNullOrBlank()) return ENGLISH
        val value = serverLanguage.trim()
        if (value.startsWith("es", ignoreCase = true)) return SPANISH
        if (value.startsWith("en", ignoreCase = true)) return ENGLISH
        return ENGLISH
    }

    fun effective(serverLanguage: String?): String =
        if (normalize(serverLanguage) == SPANISH) "es" else "en"

    fun localeTag(serverLanguage: String?): String = normalize(serverLanguage)
}
