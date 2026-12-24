// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.ServerUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerUrlTest {
    @Test
    fun theWholeInstallLinkGivesTheServerAddress() {
        val server = "https://parental.example.com"
        assertEquals(server, ServerUrl.normalize("https://parental.example.com/i/3BGD-D2GG"))
        assertEquals(server, ServerUrl.normalize("  https://parental.example.com/i/3BGD-D2GG/ "))
        assertEquals(server, ServerUrl.normalize("https://parental.example.com/i/3BGD-D2GG?x=1"))
        assertEquals("http://192.168.1.30:8097", ServerUrl.normalize("http://192.168.1.30:8097/i/ABCD-1234"))
    }

    @Test
    fun plainAddressesStayTheSameAndOthersAreRejected() {
        assertEquals("https://parental.example.com", ServerUrl.normalize("https://parental.example.com/"))
        assertEquals("https://example.com/family", ServerUrl.normalize("https://example.com/family"))
        assertNull(ServerUrl.normalize("parental"))
        assertNull(ServerUrl.normalize("https://example.com/?a=b"))
        assertNull(ServerUrl.normalize(""))
    }
}
