// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.DeepLinkParser
import net.opcontrol.parental.core.EnrollLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkParserTest {
    @Test
    fun parsesEncodedServerAndCode() {
        val link = DeepLinkParser.parse(
            "opcontrolparental://enroll?server=https%3A%2F%2Fparental.example.net&code=ABCD-1234"
        )
        assertEquals(EnrollLink("https://parental.example.net", "ABCD-1234"), link)
    }

    @Test
    fun parsesReorderedParamsAndStripsTrailingSlash() {
        val link = DeepLinkParser.parse(
            "opcontrolparental://enroll?code=K9K9&server=https%3A%2F%2Fparental.example.net%2F&extra=1"
        )
        assertEquals(EnrollLink("https://parental.example.net", "K9K9"), link)
    }

    @Test
    fun parsesLocalHttpServer() {
        val link = DeepLinkParser.parse("opcontrolparental://enroll?server=http://192.168.1.10:8080&code=TEST")
        assertEquals(EnrollLink("http://192.168.1.10:8080", "TEST"), link)
    }

    @Test
    fun rejectsWrongScheme() {
        assertNull(DeepLinkParser.parse("https://enroll?server=https%3A%2F%2Fx.test&code=ABC"))
    }

    @Test
    fun rejectsWrongHost() {
        assertNull(DeepLinkParser.parse("opcontrolparental://connect?server=https%3A%2F%2Fx.test&code=ABC"))
    }

    @Test
    fun rejectsMissingCodeOrServer() {
        assertNull(DeepLinkParser.parse("opcontrolparental://enroll?server=https%3A%2F%2Fx.test"))
        assertNull(DeepLinkParser.parse("opcontrolparental://enroll?code=ABC"))
        assertNull(DeepLinkParser.parse("opcontrolparental://enroll?server=https%3A%2F%2Fx.test&code="))
    }

    @Test
    fun rejectsBadServerScheme() {
        assertNull(DeepLinkParser.parse("opcontrolparental://enroll?server=ftp%3A%2F%2Fx.test&code=ABC"))
        assertNull(DeepLinkParser.parse("opcontrolparental://enroll?server=not-a-url&code=ABC"))
    }

    @Test
    fun rejectsNullAndGarbage() {
        assertNull(DeepLinkParser.parse(null))
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse("not a uri"))
    }
}
