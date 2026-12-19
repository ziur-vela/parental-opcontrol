// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LocalNetwork
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {
    @Test
    fun private_and_link_local_literals_are_local() {
        listOf("192.168.1.30", "10.0.0.5", "172.16.4.2", "172.31.255.1", "169.254.10.1", "nas.local", "[fd12::1]", "fe80::1")
            .forEach { assertTrue(it, LocalNetwork.isLocalLiteral(it)) }
    }

    @Test
    fun public_and_tailscale_literals_are_not_local() {
        listOf("8.8.8.8", "100.116.211.100", "172.32.0.1", "parental.opcontrol.net", "2001:db8::1")
            .forEach { assertFalse(it, LocalNetwork.isLocalLiteral(it)) }
    }
}
