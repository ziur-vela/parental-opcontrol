// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.GZIPInputStream

/** 64-bit FNV-1a hash of the normalized domain. */
object DomainHasher {
    private const val OFFSET = -3750763034362895579L // 0xcbf29ce484222325
    private const val PRIME = 1099511628211L // 0x100000001b3

    fun hash64(domain: String): Long {
        var hash = OFFSET
        for (ch in normalize(domain)) {
            hash = hash xor (ch.code.toLong() and 0xFF)
            hash *= PRIME
        }
        return hash
    }

    fun normalize(domain: String): String =
        domain.trim().trimEnd('.').lowercase(Locale.ROOT)
}

/**
 * Memory-light lookup for large categories: a sorted primitive LongArray of
 * 64-bit domain hashes (8 bytes per entry, about 1.58 MB for 197,167 entries).
 * Parent-domain matching checks the domain and each parent suffix.
 *
 * False-positive probability for a random domain against n entries is
 * n / 2^64 (about 1.07e-14 for 197,167 entries; practically zero). No blocked
 * domain text is kept in memory or in the JSON category cache.
 */
class LargeDomainIndex private constructor(
    private val hashes: LongArray,
    val version: Int
) {
    val count: Int get() = hashes.size
    val memoryBytes: Int get() = hashes.size * 8

    fun containsDomain(domain: String?): Boolean {
        var value = DomainHasher.normalize(domain ?: return false)
        if (value.isEmpty()) return false
        while (value.isNotEmpty()) {
            if (binarySearch(DomainHasher.hash64(value)) >= 0) return true
            val dot = value.indexOf('.')
            if (dot < 0) break
            value = value.substring(dot + 1)
        }
        return false
    }

    fun falsePositiveProbability(): Double =
        hashes.size.toDouble() / TWO_TO_64

    private fun binarySearch(target: Long): Int {
        var low = 0
        var high = hashes.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val value = hashes[mid]
            when {
                value < target -> low = mid + 1
                value > target -> high = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    fun writeTo(file: File) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        val size = HEADER_BYTES + hashes.size * 8
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(MAGIC)
        buffer.putInt(version)
        buffer.putInt(hashes.size)
        buffer.putInt(0)
        for (hash in hashes) buffer.putLong(hash)
        val bytes = buffer.array()
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!temp.renameTo(file)) {
            FileOutputStream(file).use { out -> out.write(bytes) }
            temp.delete()
        }
    }

    companion object {
        const val MAGIC = 0x4F43414C
        const val HEADER_BYTES = 16
        private const val TWO_TO_64 = 18446744073709551616.0

        fun fileSizeBytes(count: Int): Long = HEADER_BYTES.toLong() + count.toLong() * 8L

        fun empty(version: Int = 0) = LargeDomainIndex(LongArray(0), version)

        fun build(domains: Sequence<String>, version: Int): LargeDomainIndex {
            var hashes = LongArray(1024)
            var count = 0
            for (domain in domains) {
                var normalized = DomainHasher.normalize(domain)
                val comment = normalized.indexOf('#')
                if (comment >= 0) normalized = normalized.substring(0, comment).trim()
                if (!isValidDomain(normalized)) continue
                if (count == hashes.size) hashes = hashes.copyOf(hashes.size * 2)
                hashes[count++] = DomainHasher.hash64(normalized)
            }
            if (count == 0) return LargeDomainIndex(LongArray(0), version)
            if (count != hashes.size) hashes = hashes.copyOf(count)
            hashes.sort()
            var unique = 1
            for (i in 1 until hashes.size) {
                if (hashes[i] != hashes[unique - 1]) hashes[unique++] = hashes[i]
            }
            if (unique != hashes.size) hashes = hashes.copyOf(unique)
            return LargeDomainIndex(hashes, version)
        }

        fun isValidDomain(domain: String): Boolean {
            if (domain.length !in 3..253 || !domain.contains('.')) return false
            if (domain.any { it == '/' || it == ':' || it.isWhitespace() }) return false
            return domain.split('.').all { it.isNotEmpty() && it.length <= 63 }
        }

        fun fromGzipStream(input: InputStream, version: Int): LargeDomainIndex {
            val domains = sequence {
                GZIPInputStream(input.buffered()).use { gzip ->
                    InputStreamReader(gzip, Charsets.UTF_8).buffered().use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            yield(line)
                        }
                    }
                }
            }
            return build(domains, version)
        }

        fun readFrom(file: File): LargeDomainIndex? {
            if (!file.exists()) return null
            return try {
                val bytes = file.readBytes()
                if (bytes.size < HEADER_BYTES) return null
                val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val magic = buffer.getInt()
                if (magic != MAGIC) return null
                val version = buffer.getInt()
                val count = buffer.getInt()
                buffer.getInt()
                if (count < 0 || bytes.size != HEADER_BYTES + count * 8) return null
                val hashes = LongArray(count)
                for (i in 0 until count) hashes[i] = buffer.getLong()
                LargeDomainIndex(hashes, version)
            } catch (_: Exception) {
                null
            }
        }
    }
}
