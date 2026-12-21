// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.TunPacketCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress

class TunPacketCodecTest {
    private fun dnsQuery(): ByteArray {
        val output = ByteArrayOutputStream()
        val name = "example.com"
        output.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
        for (label in name.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            output.write(bytes.size)
            output.write(bytes)
        }
        output.write(0)
        output.write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
        return output.toByteArray()
    }

    private fun ipv4UdpPacket(payload: ByteArray, srcPort: Int, dstPort: Int): ByteArray {
        val udpLength = 8 + payload.size
        val total = 20 + udpLength
        val packet = ByteArray(total)
        packet[0] = 0x45
        packet[2] = ((total shr 8) and 0xFF).toByte()
        packet[3] = (total and 0xFF).toByte()
        packet[6] = 0x40
        packet[8] = 64
        packet[9] = 17
        val src = InetAddress.getByName("192.168.1.20").address
        val dst = InetAddress.getByName("10.111.222.2").address
        System.arraycopy(src, 0, packet, 12, 4)
        System.arraycopy(dst, 0, packet, 16, 4)
        val csum = ipv4Checksum(packet)
        packet[10] = ((csum shr 8) and 0xFF).toByte()
        packet[11] = (csum and 0xFF).toByte()
        val udp = 20
        packet[udp] = ((srcPort shr 8) and 0xFF).toByte()
        packet[udp + 1] = (srcPort and 0xFF).toByte()
        packet[udp + 2] = ((dstPort shr 8) and 0xFF).toByte()
        packet[udp + 3] = (dstPort and 0xFF).toByte()
        packet[udp + 4] = ((udpLength shr 8) and 0xFF).toByte()
        packet[udp + 5] = (udpLength and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, udp + 8, payload.size)
        return packet
    }

    private fun ipv6UdpPacket(payload: ByteArray, srcPort: Int, dstPort: Int): ByteArray {
        val udpLength = 8 + payload.size
        val packet = ByteArray(40 + udpLength)
        packet[0] = 0x60
        packet[4] = ((udpLength shr 8) and 0xFF).toByte()
        packet[5] = (udpLength and 0xFF).toByte()
        packet[6] = 17
        packet[7] = 64
        val src = InetAddress.getByName("fd00::20").address
        val dst = InetAddress.getByName("fd00:2:0:1::2").address
        System.arraycopy(src, 0, packet, 8, 16)
        System.arraycopy(dst, 0, packet, 24, 16)
        val udp = 40
        packet[udp] = ((srcPort shr 8) and 0xFF).toByte()
        packet[udp + 1] = (srcPort and 0xFF).toByte()
        packet[udp + 2] = ((dstPort shr 8) and 0xFF).toByte()
        packet[udp + 3] = (dstPort and 0xFF).toByte()
        packet[udp + 4] = ((udpLength shr 8) and 0xFF).toByte()
        packet[udp + 5] = (udpLength and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, udp + 8, payload.size)
        return packet
    }

    private fun ipv4Checksum(header: ByteArray): Int {
        var sum = 0L
        var i = 0
        while (i + 1 < 20) {
            sum += (((header[i].toInt() and 0xFF) shl 8) or (header[i + 1].toInt() and 0xFF)).toLong()
            i += 2
        }
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv().toInt() and 0xFFFF
    }

    private fun verifyIpv4HeaderChecksum(packet: ByteArray) {
        var sum = 0L
        var i = 0
        while (i < 20) {
            sum += (((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)).toLong()
            i += 2
        }
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
        assertEquals(0xFFFFL, sum)
    }

    private fun verifyIpv6UdpChecksum(packet: ByteArray) {
        var sum = 0L
        var i = 8
        while (i < 40) {
            sum += (((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)).toLong()
            i += 2
        }
        val udpLength = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        sum += udpLength.toLong() + 17L
        i = 40
        while (i < 40 + udpLength) {
            val hi = if (i + 1 < 40 + udpLength) (packet[i + 1].toInt() and 0xFF) else 0
            sum += (((packet[i].toInt() and 0xFF) shl 8) or hi).toLong()
            i += 2
        }
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
        assertEquals(0xFFFFL, sum)
    }

    @Test
    fun parses_ipv4_udp_dns_query_and_builds_valid_response() {
        val payload = dnsQuery()
        val queryPacket = ipv4UdpPacket(payload, 51234, 53)
        val parsed = TunPacketCodec.parseDnsQuery(queryPacket)
        assertNotNull(parsed)
        assertEquals(4, parsed!!.ipVersion)
        assertEquals(51234, parsed.sourcePort)
        assertEquals(53, parsed.destinationPort)
        assertArrayEquals(payload, parsed.payload)

        val dnsResponse = payload.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte() }
        val response = TunPacketCodec.buildDnsResponse(parsed, dnsResponse)
        assertEquals(20 + 8 + dnsResponse.size, response.size)
        assertEquals(17, response[9].toInt() and 0xFF)
        verifyIpv4HeaderChecksum(response)
        val parsedResponse = TunPacketCodec.parseUdpPacket(response)
        assertNotNull(parsedResponse)
        assertEquals(53, parsedResponse!!.sourcePort)
        assertEquals(51234, parsedResponse.destinationPort)
        assertArrayEquals(dnsResponse, parsedResponse.payload)
        assertTrue(parsed.sourceAddress.contentEquals(parsedResponse.destinationAddress))
        assertTrue(parsed.destinationAddress.contentEquals(parsedResponse.sourceAddress))
    }

    @Test
    fun parses_ipv6_udp_dns_query_and_builds_valid_response() {
        val payload = dnsQuery()
        val queryPacket = ipv6UdpPacket(payload, 5353, 53)
        val parsed = TunPacketCodec.parseDnsQuery(queryPacket)
        assertNotNull(parsed)
        assertEquals(6, parsed!!.ipVersion)
        assertEquals(5353, parsed.sourcePort)
        assertArrayEquals(payload, parsed.payload)

        val dnsResponse = payload.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte() }
        val response = TunPacketCodec.buildDnsResponse(parsed, dnsResponse)
        assertEquals(40 + 8 + dnsResponse.size, response.size)
        assertEquals(17, response[6].toInt() and 0xFF)
        verifyIpv6UdpChecksum(response)
        val parsedResponse = TunPacketCodec.parseUdpPacket(response)
        assertNotNull(parsedResponse)
        assertEquals(53, parsedResponse!!.sourcePort)
        assertEquals(5353, parsedResponse.destinationPort)
        assertArrayEquals(dnsResponse, parsedResponse.payload)
    }

    @Test
    fun ignores_non_dns_and_malformed_packets() {
        val payload = dnsQuery()
        assertNull(TunPacketCodec.parseDnsQuery(ipv4UdpPacket(payload, 51234, 443)))
        assertNull(TunPacketCodec.parseDnsQuery(byteArrayOf(0x45, 0, 0)))
        val tcp = ipv4UdpPacket(payload, 51234, 53).also { it[9] = 6 }
        assertNull(TunPacketCodec.parseDnsQuery(tcp))
    }
}
