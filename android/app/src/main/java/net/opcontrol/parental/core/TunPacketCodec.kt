// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

data class TunDnsQuery(
    val ipVersion: Int,
    val sourceAddress: ByteArray,
    val destinationAddress: ByteArray,
    val sourcePort: Int,
    val destinationPort: Int,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TunDnsQuery) return false
        return ipVersion == other.ipVersion &&
            sourceAddress.contentEquals(other.sourceAddress) &&
            destinationAddress.contentEquals(other.destinationAddress) &&
            sourcePort == other.sourcePort &&
            destinationPort == other.destinationPort &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = ipVersion
        result = 31 * result + sourceAddress.contentHashCode()
        result = 31 * result + destinationAddress.contentHashCode()
        result = 31 * result + sourcePort
        result = 31 * result + destinationPort
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

object TunPacketCodec {
    const val DNS_PORT = 53
    const val PROTOCOL_UDP = 17

    fun parseDnsQuery(packet: ByteArray, length: Int = packet.size): TunDnsQuery? {
        val parsed = parseUdpPacket(packet, length) ?: return null
        return if (parsed.destinationPort == DNS_PORT) parsed else null
    }

    fun parseUdpPacket(packet: ByteArray, length: Int = packet.size): TunDnsQuery? {
        if (length < 20 || length > packet.size) return null
        return when ((packet[0].toInt() ushr 4) and 0x0F) {
            4 -> parseIpv4(packet, length)
            6 -> parseIpv6(packet, length)
            else -> null
        }
    }

    private fun parseIpv4(packet: ByteArray, length: Int): TunDnsQuery? {
        val headerLength = (packet[0].toInt() and 0x0F) * 4
        if (headerLength < 20 || length < headerLength + 8) return null
        val totalLength = DnsPacket.readU16(packet, 2)
        val effective = if (totalLength in 1..length) totalLength else length
        if (effective < headerLength + 8) return null
        if ((packet[9].toInt() and 0xFF) != PROTOCOL_UDP) return null
        val fragment = DnsPacket.readU16(packet, 6)
        if ((fragment and 0x3FFF) != 0) return null

        val udp = headerLength
        val sourcePort = DnsPacket.readU16(packet, udp)
        val destinationPort = DnsPacket.readU16(packet, udp + 2)
        val udpLength = DnsPacket.readU16(packet, udp + 4)
        if (udpLength < 8 || udp + udpLength > effective) return null
        val payload = packet.copyOfRange(udp + 8, udp + udpLength)
        return TunDnsQuery(
            ipVersion = 4,
            sourceAddress = packet.copyOfRange(12, 16),
            destinationAddress = packet.copyOfRange(16, 20),
            sourcePort = sourcePort,
            destinationPort = destinationPort,
            payload = payload
        )
    }

    private fun parseIpv6(packet: ByteArray, length: Int): TunDnsQuery? {
        if (length < 48) return null
        if ((packet[6].toInt() and 0xFF) != PROTOCOL_UDP) return null
        val payloadLength = DnsPacket.readU16(packet, 4)
        val effective = if (payloadLength > 0) minOf(length, 40 + payloadLength) else length
        if (effective < 48) return null
        val udp = 40
        val sourcePort = DnsPacket.readU16(packet, udp)
        val destinationPort = DnsPacket.readU16(packet, udp + 2)
        val udpLength = DnsPacket.readU16(packet, udp + 4)
        if (udpLength < 8 || udp + udpLength > effective) return null
        val payload = packet.copyOfRange(udp + 8, udp + udpLength)
        return TunDnsQuery(
            ipVersion = 6,
            sourceAddress = packet.copyOfRange(8, 24),
            destinationAddress = packet.copyOfRange(24, 40),
            sourcePort = sourcePort,
            destinationPort = destinationPort,
            payload = payload
        )
    }

    fun buildDnsResponse(query: TunDnsQuery, dnsResponse: ByteArray): ByteArray =
        if (query.ipVersion == 4) buildIpv4Response(query, dnsResponse)
        else buildIpv6Response(query, dnsResponse)

    private fun buildIpv4Response(query: TunDnsQuery, dnsResponse: ByteArray): ByteArray {
        val udpLength = 8 + dnsResponse.size
        val totalLength = 20 + udpLength
        val packet = ByteArray(totalLength)
        packet[0] = 0x45
        packet[1] = 0
        DnsPacket.writeU16(packet, 2, totalLength)
        DnsPacket.writeU16(packet, 4, 0)
        DnsPacket.writeU16(packet, 6, 0x4000)
        packet[8] = 64
        packet[9] = PROTOCOL_UDP.toByte()
        System.arraycopy(query.destinationAddress, 0, packet, 12, 4)
        System.arraycopy(query.sourceAddress, 0, packet, 16, 4)
        DnsPacket.writeU16(packet, 10, ipv4HeaderChecksum(packet, 0, 20))

        val udp = 20
        DnsPacket.writeU16(packet, udp, DNS_PORT)
        DnsPacket.writeU16(packet, udp + 2, query.sourcePort)
        DnsPacket.writeU16(packet, udp + 4, udpLength)
        DnsPacket.writeU16(packet, udp + 6, 0)
        System.arraycopy(dnsResponse, 0, packet, udp + 8, dnsResponse.size)
        val checksum = udpChecksum(
            4,
            query.destinationAddress,
            query.sourceAddress,
            packet,
            udp,
            udpLength
        )
        DnsPacket.writeU16(packet, udp + 6, checksum)
        return packet
    }

    private fun buildIpv6Response(query: TunDnsQuery, dnsResponse: ByteArray): ByteArray {
        val udpLength = 8 + dnsResponse.size
        val packet = ByteArray(40 + udpLength)
        packet[0] = 0x60
        packet[1] = 0
        packet[2] = 0
        packet[3] = 0
        DnsPacket.writeU16(packet, 4, udpLength)
        packet[6] = PROTOCOL_UDP.toByte()
        packet[7] = 64
        System.arraycopy(query.destinationAddress, 0, packet, 8, 16)
        System.arraycopy(query.sourceAddress, 0, packet, 24, 16)

        val udp = 40
        DnsPacket.writeU16(packet, udp, DNS_PORT)
        DnsPacket.writeU16(packet, udp + 2, query.sourcePort)
        DnsPacket.writeU16(packet, udp + 4, udpLength)
        DnsPacket.writeU16(packet, udp + 6, 0)
        System.arraycopy(dnsResponse, 0, packet, udp + 8, dnsResponse.size)
        val checksum = udpChecksum(
            6,
            query.destinationAddress,
            query.sourceAddress,
            packet,
            udp,
            udpLength
        )
        DnsPacket.writeU16(packet, udp + 6, checksum)
        return packet
    }

    private fun ipv4HeaderChecksum(packet: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = 0
        while (i + 1 < length) {
            sum += ((packet[offset + i].toInt() and 0xFF) shl 8) or (packet[offset + i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < length) sum += (packet[offset + i].toInt() and 0xFF) shl 8
        return finishChecksum(sum)
    }

    private fun udpChecksum(
        version: Int,
        sourceAddress: ByteArray,
        destinationAddress: ByteArray,
        packet: ByteArray,
        udpOffset: Int,
        udpLength: Int
    ): Int {
        var sum = 0L
        sum += sumWords(sourceAddress, 0, sourceAddress.size)
        sum += sumWords(destinationAddress, 0, destinationAddress.size)
        if (version == 4) {
            sum += PROTOCOL_UDP.toLong()
            sum += udpLength.toLong()
        } else {
            sum += ((udpLength ushr 16) and 0xFFFF).toLong()
            sum += (udpLength and 0xFFFF).toLong()
            sum += PROTOCOL_UDP.toLong()
        }
        sum += sumWords(packet, udpOffset, udpLength)
        val value = finishChecksum(sum)
        return if (value == 0) 0xFFFF else value
    }

    private fun sumWords(bytes: ByteArray, offset: Int, length: Int): Long {
        var sum = 0L
        var i = 0
        while (i + 1 < length) {
            sum += ((bytes[offset + i].toInt() and 0xFF) shl 8) or (bytes[offset + i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < length) sum += (bytes[offset + i].toInt() and 0xFF) shl 8
        return sum
    }

    private fun finishChecksum(sum: Long): Int {
        var value = sum
        while ((value ushr 16) != 0L) {
            value = (value and 0xFFFF) + (value ushr 16)
        }
        return value.inv().toInt() and 0xFFFF
    }
}
