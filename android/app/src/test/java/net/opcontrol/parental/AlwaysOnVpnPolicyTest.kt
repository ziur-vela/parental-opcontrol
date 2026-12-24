// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AlwaysOnVpnPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlwaysOnVpnPolicyTest {
    private val ours = "net.opcontrol.parental"

    @Test
    fun alwaysOnWithoutLockdownIsReady() {
        assertTrue(AlwaysOnVpnPolicy.isReady(ours, "0", ours))
        assertTrue(AlwaysOnVpnPolicy.isReady(ours, null, ours))
        assertFalse(AlwaysOnVpnPolicy.cutsInternet(ours, "0", ours))
    }

    @Test
    fun lockdownIsNeverReadyBecauseItCutsTheInternet() {
        assertFalse(AlwaysOnVpnPolicy.isReady(ours, "1", ours))
        assertTrue(AlwaysOnVpnPolicy.cutsInternet(ours, "1", ours))
        assertTrue(AlwaysOnVpnPolicy.cutsInternet(ours, "true", ours))
    }

    @Test
    fun anotherVpnOrNoneIsNotReady() {
        assertFalse(AlwaysOnVpnPolicy.isReady("com.other.vpn", "0", ours))
        assertFalse(AlwaysOnVpnPolicy.isReady(null, null, ours))
        assertFalse(AlwaysOnVpnPolicy.cutsInternet("com.other.vpn", "1", ours))
    }
}
