// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.PinHasher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PinHasherTest {
    // Produced by OpControl.Parental.Contracts.PinHasher conventions (PBKDF2-HMAC-SHA256, 210000 iterations).
    private val knownHash = "pbkdf2-sha256\$210000\$AAECAwQFBgcICQoLDA0ODw==\$MfyWfJexqlndtCCLSOIl5XtAuDTY6Y5KOg9JfUuRysM="

    @Test
    fun verifiesKnownServerHash() {
        assertTrue(PinHasher.verify(knownHash, "4821"))
    }

    private val sixDigitHash = "pbkdf2-sha256\$4096\$AAECAwQFBgcICQoLDA0ODw==\$vHnizfvo4amHPDZ9EbqSrp7LTFLYdQ6n33TO9gwcs6M="
    private val twelveDigitHash = "pbkdf2-sha256\$4096\$AAECAwQFBgcICQoLDA0ODw==\$o+hg7s4GzR+7AeTxJxWw97IUfEOklSOdQOPsgLbWEkY="
    private val salt = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)

    @Test
    fun verifiesFixedVectorsForFourSixAndTwelveDigits() {
        assertTrue(PinHasher.verify(knownHash, "4821"))
        assertTrue(PinHasher.verify(sixDigitHash, "123456"))
        assertTrue(PinHasher.verify(twelveDigitHash, "123456789012"))
        assertFalse(PinHasher.verify(sixDigitHash, "123457"))
        assertFalse(PinHasher.verify(twelveDigitHash, "123456789013"))
    }

    @Test
    fun nativeAndKotlinPbkdf2MatchForFourSixAndTwelveDigits() {
        val cases = listOf(
            Triple("4821", 4096, 32),
            Triple("123456", 4096, 32),
            Triple("123456789012", 4096, 32)
        )
        for ((pin, iterations, keyLength) in cases) {
            val native = PinHasher.pbkdf2Native(pin, salt, iterations, keyLength)
            assertNotNull("native PBKDF2 missing for $pin", native)
            val kotlin = PinHasher.pbkdf2Kotlin(pin, salt, iterations, keyLength)
            assertArrayEquals("native vs Kotlin for $pin", kotlin, native)
            assertArrayEquals("public derive for $pin", kotlin, PinHasher.pbkdf2(pin, salt, iterations, keyLength))
        }
    }

    @Test
    fun kotlinFallbackMatchesKnownServerHash() {
        val expected = Base64.getDecoder().decode("MfyWfJexqlndtCCLSOIl5XtAuDTY6Y5KOg9JfUuRysM=")
        val actual = PinHasher.pbkdf2Kotlin("4821", salt, 210000, expected.size)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun rejectsWrongPin() {
        assertFalse(PinHasher.verify(knownHash, "4822"))
        assertFalse(PinHasher.verify(knownHash, ""))
    }

    @Test
    fun rejectsMissingOrMalformedHash() {
        assertFalse(PinHasher.verify(null, "4821"))
        assertFalse(PinHasher.verify("", "4821"))
        assertFalse(PinHasher.verify("bogus", "4821"))
        assertFalse(PinHasher.verify("pbkdf2-sha256\$abc\$AAECAwQFBgcICQoLDA0ODw==\$AAAA", "4821"))
        assertFalse(PinHasher.verify("md5\$210000\$AAECAwQFBgcICQoLDA0ODw==\$MfyWfJexqlndtCCLSOIl5XtAuDTY6Y5KOg9JfUuRysM=", "4821"))
    }
}
