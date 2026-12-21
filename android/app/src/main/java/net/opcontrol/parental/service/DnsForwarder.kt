// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.net.VpnService
import android.util.Log
import net.opcontrol.parental.core.DnsPacket
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

class DnsForwarder(
    private val vpn: VpnService,
    private val upstreamsProvider: () -> List<InetAddress>
) {
    fun resolve(query: ByteArray, name: String): ByteArray? {
        val upstreams = upstreamsFor(name, upstreamsProvider())
        val udp = forwardUdp(query, name, upstreams)
        if (udp != null && !DnsPacket.isTruncated(udp)) return udp
        val tcp = forwardTcp(query, name, upstreams)
        if (tcp != null) return tcp
        return udp
    }

    private fun forwardUdp(query: ByteArray, name: String, upstreams: List<InetAddress>): ByteArray? {
        for (server in upstreams) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                vpn.protect(socket)
                socket.soTimeout = UDP_TIMEOUT_MS
                val request = DatagramPacket(query, query.size, InetSocketAddress(server, DNS_PORT))
                socket.send(request)
                val buffer = ByteArray(UDP_BUFFER_SIZE)
                val response = DatagramPacket(buffer, buffer.size)
                socket.receive(response)
                if (response.length >= 12) {
                    return buffer.copyOf(response.length)
                }
            } catch (ex: Exception) {
                Log.d(TAG, "DNS upstream $server failed over UDP for $name: ${ex.message}")
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    private fun forwardTcp(query: ByteArray, name: String, upstreams: List<InetAddress>): ByteArray? {
        for (server in upstreams) {
            var socket: Socket? = null
            try {
                socket = Socket()
                vpn.protect(socket)
                socket.soTimeout = TCP_TIMEOUT_MS
                socket.connect(InetSocketAddress(server, DNS_PORT), TCP_TIMEOUT_MS)
                val output = DataOutputStream(socket.getOutputStream())
                output.writeShort(query.size)
                output.write(query)
                output.flush()
                val input = DataInputStream(socket.getInputStream())
                val length = input.readUnsignedShort()
                if (length in 1..MAX_TCP_RESPONSE) {
                    val response = ByteArray(length)
                    input.readFully(response)
                    return response
                }
            } catch (ex: Exception) {
                Log.d(TAG, "DNS upstream $server failed over TCP for $name: ${ex.message}")
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    companion object {
        private const val TAG = "OpControlDns"
        private const val DNS_PORT = 53
        private const val UDP_TIMEOUT_MS = 3_000
        private const val TCP_TIMEOUT_MS = 4_000
        private const val UDP_BUFFER_SIZE = 16_384
        private const val MAX_TCP_RESPONSE = 8_192
        private val TAILSCALE_DNS = InetAddress.getByName("100.100.100.100")
        private val FALLBACK_DNS = InetAddress.getByName("1.1.1.1")

        fun upstreamsFor(name: String, defaults: List<InetAddress>): List<InetAddress> {
            val value = name.trim().trimEnd('.').lowercase(Locale.ROOT)
            if (value.endsWith(".ts.net") ||
                value.endsWith(".tailscale.com") ||
                value.endsWith(".beta.tailscale.net") ||
                !value.contains('.')
            ) {
                return listOf(TAILSCALE_DNS)
            }
            return if (defaults.isEmpty()) listOf(FALLBACK_DNS) else defaults
        }
    }
}
