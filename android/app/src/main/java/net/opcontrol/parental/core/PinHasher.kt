// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object PinHasher {
    private const val SCHEME = "pbkdf2-sha256"
    private const val MIN_ITERATIONS = 1
    private const val MAX_ITERATIONS = 2_000_000
    private val nativeFactory: SecretKeyFactory? by lazy {
        try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        } catch (_: Exception) {
            null
        }
    }

    fun verify(stored: String?, pin: String): Boolean {
        if (stored.isNullOrBlank()) return false
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != SCHEME) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) return false

        return try {
            val salt = Base64.getDecoder().decode(parts[2])
            val expected = Base64.getDecoder().decode(parts[3])
            if (salt.isEmpty() || expected.isEmpty()) return false
            val actual = pbkdf2(pin, salt, iterations, expected.size)
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    internal fun pbkdf2(pin: String, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray {
        return pbkdf2Native(pin, salt, iterations, keyLength)
            ?: pbkdf2Kotlin(pin, salt, iterations, keyLength)
    }

    internal fun pbkdf2Native(pin: String, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray? {
        val factory = nativeFactory ?: return null
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, keyLength * 8)
        return try {
            factory.generateSecret(spec).encoded
        } catch (_: Exception) {
            null
        } finally {
            spec.clearPassword()
        }
    }

    internal fun pbkdf2Kotlin(pin: String, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray {
        return pbkdf2Sha256(pin.toByteArray(StandardCharsets.UTF_8), salt, iterations, keyLength)
    }

    private fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray {
        val hmac = Mac.getInstance("HmacSHA256")
        hmac.init(SecretKeySpec(password, "HmacSHA256"))
        val blocks = (keyLength + hmac.macLength - 1) / hmac.macLength
        val output = ByteArray(blocks * hmac.macLength)
        val block = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, block, 0, salt.size)
        for (i in 1..blocks) {
            block[salt.size] = (i ushr 24).toByte()
            block[salt.size + 1] = (i ushr 16).toByte()
            block[salt.size + 2] = (i ushr 8).toByte()
            block[salt.size + 3] = i.toByte()
            var u = hmac.doFinal(block)
            val t = u.copyOf()
            for (round in 2..iterations) {
                u = hmac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            System.arraycopy(t, 0, output, (i - 1) * hmac.macLength, hmac.macLength)
        }
        return output.copyOf(keyLength)
    }
}
