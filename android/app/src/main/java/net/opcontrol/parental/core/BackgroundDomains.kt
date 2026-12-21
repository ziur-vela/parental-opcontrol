// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

object BackgroundDomains {
    private val domains = listOf(
        // Our own service and the RMM/remote-support stack.
        "opcontrol.net",
        "tacticalrmm.io",
        "rmm.opcontrol.net",
        "api-rmm.opcontrol.net",
        "mesh-rmm.opcontrol.net",
        "tacticalrmm.com",
        "dwservice.net",
        "dwagent.net",
        "meshcentral.com",
        "meshcentral.opcontrol.net",
        "tailscale.com",
        "tailscale.io",
        "ts.net",
        "beta.tailscale.net",
        "login.tailscale.com",
        "controlplane.tailscale.com",
        // Public IP discovery.
        "icanhazip.com",
        "ipify.org",
        "api.ipify.org",
        "ipinfo.io",
        "ifconfig.me",
        "ifconfig.co",
        "whatismyipaddress.com",
        "myip.com",
        "checkip.amazonaws.com",
        "ident.me"
    )

    fun isBackground(domain: String?): Boolean {
        var value = (domain ?: "").trim().trimEnd('.').lowercase(Locale.ROOT)
        while (value.isNotEmpty()) {
            if (domains.any { value == it || value.endsWith(".$it") }) return true
            val dot = value.indexOf('.')
            if (dot < 0) break
            value = value.substring(dot + 1)
        }
        return false
    }

    val all: List<String> get() = domains
}
