// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LanguageResolution
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageResolutionTest {
    @Test
    fun server_language_is_normalized_like_dotnet() {
        assertEquals("es-MX", LanguageResolution.normalize("es-MX"))
        assertEquals("es-MX", LanguageResolution.normalize("es"))
        assertEquals("es-MX", LanguageResolution.normalize("ES-mx"))
        assertEquals("es-MX", LanguageResolution.normalize(" es-MX "))
        assertEquals("en", LanguageResolution.normalize("en"))
        assertEquals("en", LanguageResolution.normalize("en-US"))
        assertEquals("en", LanguageResolution.normalize("fr-FR"))
        assertEquals("en", LanguageResolution.normalize(null))
        assertEquals("en", LanguageResolution.normalize(""))
        assertEquals("en", LanguageResolution.normalize("   "))
    }

    @Test
    fun english_is_the_fallback_when_nothing_is_set() {
        assertEquals("en", LanguageResolution.effective(null))
        assertEquals("en", LanguageResolution.effective(""))
        assertEquals("en", LanguageResolution.effective(" "))
        assertEquals("en", LanguageResolution.effective("fr"))
    }

    @Test
    fun spanish_language_selects_spanish_locale() {
        assertEquals("es", LanguageResolution.effective("es-MX"))
        assertEquals("es", LanguageResolution.effective("es"))
        assertEquals("es-MX", LanguageResolution.localeTag("es-MX"))
        assertEquals("en", LanguageResolution.localeTag("en"))
    }
}
