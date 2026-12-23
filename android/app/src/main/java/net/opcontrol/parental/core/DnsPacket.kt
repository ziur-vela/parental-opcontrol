// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

data class DnsQuestion(
    val name: String,
    val type: Int,
    val clazz: Int,
    val questionEnd: Int
)

object DnsPacket {
    const val TYPE_A = 1
    const val TYPE_CNAME = 5
    const val TYPE_AAAA = 28
    const val TYPE_HTTPS = 65
    const val BLOCKED_TTL_SECONDS = 60L

    fun tryParseQuestion(packet: ByteArray): DnsQuestion? {
        if (packet.size < 12) return null
        val qdCount = readU16(packet, 4)
        if (qdCount < 1) return null
        var offset = 12
        val name = readName(packet, offset) ?: return null
        offset = name.second
        if (offset + 4 > packet.size) return null
        val type = readU16(packet, offset)
        val clazz = readU16(packet, offset + 2)
        return DnsQuestion(name.first, type, clazz, offset + 4)
    }

    fun buildBlockedResponse(query: ByteArray, question: DnsQuestion): ByteArray {
        val isAaaa = question.type == TYPE_AAAA
        val answerLength = if (isAaaa) 16 else 4
        val length = question.questionEnd + 12 + answerLength
        val response = ByteArray(length)

        System.arraycopy(query, 0, response, 0, 12)
        var flags = readU16(response, 2)
        flags = flags or 0x8000
        flags = flags or 0x0080
        flags = flags and 0xF8F0
        writeU16(response, 2, flags)
        writeU16(response, 4, 1)
        writeU16(response, 6, 0)
        writeU16(response, 8, 0)
        writeU16(response, 10, 0)

        System.arraycopy(query, 12, response, 12, question.questionEnd - 12)
        if (!isAddressType(question.type)) {
            response[2] = 0x81.toByte()
            response[3] = ((response[3].toInt() and 0xF0) or 3).toByte()
            return response.copyOf(question.questionEnd)
        }

        writeU16(response, 6, 1)
        var offset = question.questionEnd
        response[offset++] = 0xC0.toByte()
        response[offset++] = 0x0C
        writeU16(response, offset, question.type)
        offset += 2
        writeU16(response, offset, 1)
        offset += 2
        writeU32(response, offset, BLOCKED_TTL_SECONDS)
        offset += 4
        writeU16(response, offset, answerLength)
        return response
    }

    fun buildNxdomainResponse(query: ByteArray, question: DnsQuestion): ByteArray =
        buildErrorResponse(query, question, 3)

    fun buildServfailResponse(query: ByteArray, question: DnsQuestion): ByteArray =
        buildErrorResponse(query, question, 2)

    private fun buildErrorResponse(query: ByteArray, question: DnsQuestion, rcode: Int): ByteArray {
        val response = ByteArray(question.questionEnd)
        System.arraycopy(query, 0, response, 0, 12)
        var flags = readU16(response, 2)
        flags = flags or 0x8000
        flags = flags or 0x0080
        flags = flags and 0xF8F0
        writeU16(response, 2, flags)
        writeU16(response, 4, 1)
        writeU16(response, 6, 0)
        writeU16(response, 8, 0)
        writeU16(response, 10, 0)
        System.arraycopy(query, 12, response, 12, question.questionEnd - 12)
        response[2] = 0x81.toByte()
        response[3] = ((response[3].toInt() and 0xF0) or (rcode and 0x0F)).toByte()
        return response
    }

    fun isAddressType(type: Int): Boolean = type == TYPE_A || type == TYPE_AAAA

    fun isTruncated(response: ByteArray): Boolean {
        if (response.size < 4) return false
        return (readU16(response, 2) and 0x0200) != 0
    }

    fun rcode(response: ByteArray): Int {
        if (response.size < 4) return 0
        return response[3].toInt() and 0x0F
    }

    fun readName(packet: ByteArray, startOffset: Int): Pair<String, Int>? {
        val labels = ArrayList<String>()
        var offset = startOffset
        var position = startOffset
        var jumped = false
        var hops = 0

        while (position < packet.size && hops++ < 32) {
            val length = packet[position].toInt() and 0xFF
            if (length == 0) {
                position++
                if (!jumped) offset = position
                return labels.joinToString(".") to offset
            }
            if ((length and 0xC0) == 0xC0) {
                if (position + 1 >= packet.size) return null
                val pointer = ((length and 0x3F) shl 8) or (packet[position + 1].toInt() and 0xFF)
                if (!jumped) offset = position + 2
                jumped = true
                position = pointer
                continue
            }
            if ((length and 0xC0) != 0) return null
            position++
            if (position + length > packet.size) return null
            labels.add(String(packet, position, length, Charsets.US_ASCII))
            position += length
            if (!jumped) offset = position
        }
        return null
    }

    internal fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    internal fun writeU16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 1] = (value and 0xFF).toByte()
    }

    internal fun writeU32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }
}
