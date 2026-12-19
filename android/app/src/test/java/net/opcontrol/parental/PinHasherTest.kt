// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.PinHasher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    // Produced by OpControl.Parental.Contracts.PinHasher conventions (PBKDF2-HMAC-SHA256, 210000 iterations).
    private val knownHash = "pbkdf2-sha256\$210000\$AAECAwQFBgcICQoLDA0ODw==\$MfyWfJexqlndtCCLSOIl5XtAuDTY6Y5KOg9JfUuRysM="

    @Test
    fun verifiesKnownServerHash() {
        assertTrue(PinHasher.verify(knownHash, "4821"))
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
