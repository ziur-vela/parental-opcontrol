// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.DnsPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsPacketTest {
    private fun query(name: String, type: Int, id: Int = 0x1234): ByteArray {
        val output = ByteArrayOutputStream()
        output.write((id shr 8) and 0xFF)
        output.write(id and 0xFF)
        output.write(0x01)
        output.write(0x00)
        output.write(0x00)
        output.write(0x01)
        output.write(0x00)
        output.write(0x00)
        output.write(0x00)
        output.write(0x00)
        output.write(0x00)
        output.write(0x00)
        for (label in name.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            output.write(bytes.size)
            output.write(bytes)
        }
        output.write(0)
        output.write((type shr 8) and 0xFF)
        output.write(type and 0xFF)
        output.write(0x00)
        output.write(0x01)
        return output.toByteArray()
    }

    @Test
    fun parses_question_name_type_and_class() {
        val packet = query("www.youtube.com", DnsPacket.TYPE_A)
        val parsed = DnsPacket.tryParseQuestion(packet)
        assertNotNull(parsed)
        assertEquals("www.youtube.com", parsed!!.name)
        assertEquals(DnsPacket.TYPE_A, parsed.type)
        assertEquals(1, parsed.clazz)
        assertEquals(packet.size, parsed.questionEnd)
    }

    @Test
    fun builds_blocked_a_answer_with_zero_address() {
        val packet = query("blocked.example.com", DnsPacket.TYPE_A)
        val parsed = DnsPacket.tryParseQuestion(packet)!!
        val response = DnsPacket.buildBlockedResponse(packet, parsed)
        assertEquals(parsed.questionEnd + 12 + 4, response.size)
        assertEquals(0x8080, DnsPacket.readU16(response, 2))
        assertTrue((response[3].toInt() and 0x0F) == 0)
        assertEquals(1, DnsPacket.readU16(response, 6))
        assertEquals(0xC0, response[parsed.questionEnd].toInt() and 0xFF)
        assertEquals(0x0C, response[parsed.questionEnd + 1].toInt() and 0xFF)
        assertEquals(DnsPacket.TYPE_A, DnsPacket.readU16(response, parsed.questionEnd + 2))
        assertEquals(1, DnsPacket.readU16(response, parsed.questionEnd + 4))
        assertEquals(60L, DnsPacket.readU32(response, parsed.questionEnd + 6))
        assertEquals(4, DnsPacket.readU16(response, parsed.questionEnd + 10))
        for (i in 0 until 4) assertEquals(0, response[parsed.questionEnd + 12 + i].toInt())
    }

    @Test
    fun builds_blocked_aaaa_answer_with_zero_address() {
        val packet = query("blocked.example.com", DnsPacket.TYPE_AAAA)
        val parsed = DnsPacket.tryParseQuestion(packet)!!
        val response = DnsPacket.buildBlockedResponse(packet, parsed)
        assertEquals(parsed.questionEnd + 12 + 16, response.size)
        assertEquals(1, DnsPacket.readU16(response, 6))
        assertEquals(DnsPacket.TYPE_AAAA, DnsPacket.readU16(response, parsed.questionEnd + 2))
        assertEquals(16, DnsPacket.readU16(response, parsed.questionEnd + 10))
        for (i in 0 until 16) assertEquals(0, response[parsed.questionEnd + 12 + i].toInt())
    }

    @Test
    fun non_address_query_gets_nxdomain_without_answers() {
        val packet = query("blocked.example.com", DnsPacket.TYPE_HTTPS)
        val parsed = DnsPacket.tryParseQuestion(packet)!!
        val response = DnsPacket.buildBlockedResponse(packet, parsed)
        assertEquals(parsed.questionEnd, response.size)
        assertEquals(0x81, response[2].toInt() and 0xFF)
        assertEquals(3, response[3].toInt() and 0x0F)
        assertEquals(1, DnsPacket.readU16(response, 4))
        assertEquals(0, DnsPacket.readU16(response, 6))
        assertEquals(3, DnsPacket.rcode(response))
    }

    @Test
    fun nxdomain_and_servfail_builders_set_rcode() {
        val packet = query("use-application-dns.net", DnsPacket.TYPE_A)
        val parsed = DnsPacket.tryParseQuestion(packet)!!
        val nxdomain = DnsPacket.buildNxdomainResponse(packet, parsed)
        assertEquals(parsed.questionEnd, nxdomain.size)
        assertEquals(3, DnsPacket.rcode(nxdomain))
        assertEquals(0, DnsPacket.readU16(nxdomain, 6))

        val servfail = DnsPacket.buildServfailResponse(packet, parsed)
        assertEquals(parsed.questionEnd, servfail.size)
        assertEquals(2, DnsPacket.rcode(servfail))
    }

    @Test
    fun reads_compressed_name_and_rejects_bad_packets() {
        val packet = query("www.example.com", DnsPacket.TYPE_A)
        val parsed = DnsPacket.tryParseQuestion(packet)!!
        val pointer = byteArrayOf(0xC0.toByte(), 0x0C, 0x00, 0x01, 0x00, 0x01)
        val combined = packet + pointer
        val name = DnsPacket.readName(combined, parsed.questionEnd)
        assertNotNull(name)
        assertEquals("www.example.com", name!!.first)
        assertEquals(parsed.questionEnd + 2, name.second)

        assertNull(DnsPacket.tryParseQuestion(byteArrayOf(1, 2, 3)))
        assertFalse(DnsPacket.isTruncated(packet))
    }

    @Test
    fun detects_truncated_flag() {
        val packet = query("example.com", DnsPacket.TYPE_A)
        packet[2] = 0x83.toByte()
        packet[3] = 0x00
        assertTrue(DnsPacket.isTruncated(packet))
    }

    private fun DnsPacket.readU32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
