// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Android 17 blocks traffic to local network addresses for apps targeting API 37 unless the
 * runtime permission ACCESS_LOCAL_NETWORK is granted. Self-hosted servers on a home network need it;
 * internet servers (like parental.opcontrol.net) do not.
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    const val FIRST_SDK = 37

    /** True for private, link-local and unique-local address literals. Never does DNS. */
    fun isLocalLiteral(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h.endsWith(".local")) return true
        val v4 = h.split('.')
        if (v4.size == 4 && v4.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }) {
            val a = v4[0].toInt(); val b = v4[1].toInt()
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (h.contains(':')) {
            return h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb") ||
                h.startsWith("fc") || h.startsWith("fd")
        }
        return false
    }

    fun isLocalAddress(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> address.isSiteLocalAddress || address.isLinkLocalAddress
        is Inet6Address -> address.isLinkLocalAddress || address.isSiteLocalAddress ||
            (address.address[0].toInt() and 0xFE) == 0xFC
        else -> false
    }

    /** Blocking (may resolve DNS): call off the main thread. */
    fun serverNeedsPermission(serverUrl: String): Boolean {
        val host = try { URI(serverUrl.trim()).host } catch (_: Exception) { null } ?: return false
        if (isLocalLiteral(host)) return true
        return try {
            InetAddress.getAllByName(host).any { isLocalAddress(it) }
        } catch (_: Exception) {
            false
        }
    }
}
