// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.VersionCode
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionCodeTest {
    @Test
    fun derivesVersionCodeFromRepoVersion() {
        assertEquals(17038, VersionCode.fromVersionName("0.17.38"))
    }

    @Test
    fun handlesMajorMinorPatch() {
        assertEquals(1_000_000, VersionCode.fromVersionName("1.0.0"))
        assertEquals(2_003_004, VersionCode.fromVersionName("2.3.4"))
        assertEquals(12_345_678, VersionCode.fromVersionName("12.345.678"))
    }

    @Test
    fun ignoresPrereleaseSuffixAndWhitespace() {
        assertEquals(17038, VersionCode.fromVersionName(" 0.17.38-beta.1 "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedVersion() {
        VersionCode.fromVersionName("17.38")
    }
}
