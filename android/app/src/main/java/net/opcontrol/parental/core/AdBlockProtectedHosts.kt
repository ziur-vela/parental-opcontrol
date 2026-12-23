// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

/**
 * Hosts that must never be blocked by the ads/tracker list. Mirrors
 * OpControl.Parental.Contracts/AdBlockProtectedHosts.cs (explicit parent rules
 * and the other category lists keep their normal behavior).
 */
object AdBlockProtectedHosts {
    private val patterns = listOf(
        // Our server, Luna, updates and remote support.
        "opcontrol.net",
        "luna.opcontrol.net",
        "tailscale.com",
        "ts.net",
        "beta.tailscale.net",
        "login.tailscale.com",
        "controlplane.tailscale.net",

        // Push delivery.
        "fcm.googleapis.com",
        "mtalk.google.com",
        "alt1-mtalk.google.com",
        "alt2-mtalk.google.com",
        "updates.push.services.mozilla.com",
        "notifications.mozilla.org",
        "*.push.apple.com",
        "web.push.apple.com",
        "*.notify.windows.com",
        "*.wns.windows.com",

        // Location map tiles and styles.
        "openfreemap.org",
        "*.openfreemap.org",
        "tiles.openfreemap.org",
        "tile.openstreetmap.org",
        "*.tile.openstreetmap.org",
        "tile.openstreetmap.de",

        // Connectivity checks and captive portal detection.
        "connectivitycheck.gstatic.com",
        "captive.apple.com",
        "connectivity-check.ubuntu.com",
        "detectportal.firefox.com",
        "connectivitycheck.platform.hicloud.com",
        "clients3.google.com",
        "*.msftconnecttest.com",
        "*.msftncsi.com",
        "dns.msftncsi.com",

        // Google Play, sign-in, system update and shared Google APIs/static hosts.
        "accounts.google.com",
        "accounts.googleusercontent.com",
        "accounts.youtube.com",
        "play.google.com",
        "play.googleapis.com",
        "android.clients.google.com",
        "update.googleapis.com",
        "dl.google.com",
        "*.gvt1.com",
        "*.gvt2.com",
        "*.googleapis.com",
        "*.googleusercontent.com",
        "*.gstatic.com",
        "*.ggpht.com"
    )

    val all: List<String> get() = patterns

    fun isProtected(domain: String?): Boolean {
        var value = (domain ?: "").trim().trimEnd('.').lowercase(Locale.ROOT)
        if (value.isEmpty()) return false
        if (BackgroundDomains.isBackground(value)) return true
        while (value.isNotEmpty()) {
            if (patterns.any { pattern ->
                    if (pattern.startsWith("*.")) {
                        val suffix = pattern.substring(2)
                        value == suffix || value.endsWith(".$suffix")
                    } else {
                        value == pattern || value.endsWith(".$pattern")
                    }
                }
            ) return true
            val dot = value.indexOf('.')
            if (dot < 0) break
            value = value.substring(dot + 1)
        }
        return false
    }
}
