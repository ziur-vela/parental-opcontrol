// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object AppLanguage {
    fun effective(serverLanguage: String?): String {
        if (!serverLanguage.isNullOrBlank()) {
            return if (serverLanguage.trim().lowercase(Locale.ROOT).startsWith("es")) "es" else "en"
        }
        return if (Locale.getDefault().language.equals("es", ignoreCase = true)) "es" else "en"
    }

    fun localeFor(language: String): Locale =
        if (language == "es") Locale.forLanguageTag("es-MX") else Locale.ENGLISH

    fun localizedContext(context: Context, serverLanguage: String?): Context {
        val language = effective(serverLanguage)
        val config = Configuration(context.resources.configuration)
        config.setLocale(localeFor(language))
        return context.createConfigurationContext(config)
    }

    fun localizedContext(context: Context, serverLanguage: String?, systemDefaultLanguage: String): Context {
        val language = if (!serverLanguage.isNullOrBlank()) {
            if (serverLanguage.trim().lowercase(Locale.ROOT).startsWith("es")) "es" else "en"
        } else {
            if (systemDefaultLanguage.equals("es", ignoreCase = true)) "es" else "en"
        }
        val config = Configuration(context.resources.configuration)
        config.setLocale(localeFor(language))
        return context.createConfigurationContext(config)
    }
}
