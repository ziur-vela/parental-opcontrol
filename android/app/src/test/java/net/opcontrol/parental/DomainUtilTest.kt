// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.DomainUtil
import net.opcontrol.parental.core.PublicSuffix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainUtilTest {
    private val suffix = PublicSuffix.parse(
        listOf("com", "net", "org", "co.uk", "*.ck", "!www.ck").asSequence()
    )

    @Test
    fun registrable_domain_uses_public_suffix_rules() {
        assertEquals("bbc.co.uk", DomainUtil.getRegistrableDomain("www.bbc.co.uk", suffix))
        assertEquals("example.com", DomainUtil.getRegistrableDomain("a.b.example.com", suffix))
        assertEquals("www.ck", DomainUtil.getRegistrableDomain("www.ck", suffix))
        assertEquals("example.com", DomainUtil.getRegistrableDomain("EXAMPLE.COM.", suffix))
        assertNull(DomainUtil.getRegistrableDomain("localhost", suffix))
        assertNull(DomainUtil.getRegistrableDomain("printer.local", suffix))
        assertNull(DomainUtil.getRegistrableDomain("192.168.1.20", suffix))
        assertNull(DomainUtil.getRegistrableDomain("bad_host.com", suffix))
    }

    @Test
    fun ignored_background_domains_match_like_windows() {
        assertTrue(DomainUtil.isIgnored("doubleclick.net"))
        assertTrue(DomainUtil.isIgnored("sub.doubleclick.net"))
        assertTrue(DomainUtil.isIgnored("ts.net"))
        assertFalse(DomainUtil.isIgnored("example.com"))
        assertFalse(DomainUtil.isIgnored("notdoubleclick.net"))
    }

    @Test
    fun set_contains_domain_or_parent_matches_subdomains() {
        val set = setOf("youtube.com", "dns.google")
        assertTrue(DomainUtil.setContainsDomainOrParent(set, "youtube.com"))
        assertTrue(DomainUtil.setContainsDomainOrParent(set, "www.youtube.com"))
        assertTrue(DomainUtil.setContainsDomainOrParent(set, "dns.google."))
        assertFalse(DomainUtil.setContainsDomainOrParent(set, "notyoutube.com"))
        assertFalse(DomainUtil.setContainsDomainOrParent(set, "youtube.com.evil.net"))
    }

    @Test
    fun loggable_host_rejects_local_and_invalid_names() {
        assertTrue(DomainUtil.isLoggableHost("example.com"))
        assertFalse(DomainUtil.isLoggableHost("localhost"))
        assertFalse(DomainUtil.isLoggableHost("wpad"))
        assertFalse(DomainUtil.isLoggableHost("something.local"))
        assertFalse(DomainUtil.isLoggableHost("host.lan"))
        assertFalse(DomainUtil.isLoggableHost("service.internal"))
        assertFalse(DomainUtil.isLoggableHost("1.2.3.4"))
        assertFalse(DomainUtil.isLoggableHost("a_b.com"))
        assertFalse(DomainUtil.isLoggableHost("_dmarc.example.com"))
    }
}
