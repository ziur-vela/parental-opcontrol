// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.content.res.Configuration
import net.opcontrol.parental.core.LanguageResolution
import java.util.Locale

object AppLanguage {
    fun normalize(serverLanguage: String?): String = LanguageResolution.normalize(serverLanguage)

    fun effective(serverLanguage: String?): String = LanguageResolution.effective(serverLanguage)

    fun localeFor(language: String): Locale =
        if (language == "es") Locale.forLanguageTag("es-MX") else Locale.ENGLISH

    fun localeForLanguage(serverLanguage: String?): Locale =
        if (normalize(serverLanguage) == LanguageResolution.SPANISH) Locale.forLanguageTag("es-MX") else Locale.ENGLISH

    fun localizedContext(context: Context, serverLanguage: String?): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocale(localeForLanguage(serverLanguage))
        return context.createConfigurationContext(config)
    }
}
