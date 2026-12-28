// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object TvPermissionPolicy {
    /** VPN counts as on only when consent exists and the filter is actually running. */
    fun vpnRunning(consent: Boolean, active: Boolean): Boolean = consent && active
}
