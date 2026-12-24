// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * The website filter only carries DNS, so everything else has to go out next to it.
 * With "Block connections without VPN" on, Android refuses all of that and the phone has no internet.
 */
object AlwaysOnVpnPolicy {
    fun isLockdown(value: String?): Boolean = value == "1" || value.equals("true", ignoreCase = true)

    fun isReady(alwaysOnPackage: String?, lockdown: String?, ourPackage: String): Boolean =
        alwaysOnPackage == ourPackage && !isLockdown(lockdown)

    /** Our filter is the always-on VPN and the switch that cuts the internet is on. */
    fun cutsInternet(alwaysOnPackage: String?, lockdown: String?, ourPackage: String): Boolean =
        alwaysOnPackage == ourPackage && isLockdown(lockdown)
}
