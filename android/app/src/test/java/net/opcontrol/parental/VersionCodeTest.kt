// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.VersionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCodeTest {
    @Test
    fun derivesVersionCodeFromRepoVersion() {
        assertEquals(170_038, VersionCode.fromVersionName("0.17.38"))
        assertEquals(170_039, VersionCode.fromVersionName("0.17.39"))
        assertEquals(170_040, VersionCode.fromVersionName("0.17.40"))
    }

    @Test
    fun handlesMajorMinorPatch() {
        assertEquals(100_000_000, VersionCode.fromVersionName("1.0.0"))
        assertEquals(200_030_004, VersionCode.fromVersionName("2.3.4"))
        assertEquals(1_203_450_678, VersionCode.fromVersionName("12.345.678"))
    }

    @Test
    fun ignoresPrereleaseSuffixAndWhitespace() {
        assertEquals(170_038, VersionCode.fromVersionName(" 0.17.38-beta.1 "))
    }

    @Test
    fun neverGoesBackwardsOrCollidesForOrderedVersions() {
        val ordered = listOf(
            "0.17.39", "0.17.40", "0.17.999", "0.17.1000", "0.17.9999",
            "0.18.0", "0.999.999", "1.0.0", "1.0.1", "1.9999.9999", "20.9999.9999"
        )
        val codes = ordered.map { VersionCode.fromVersionName(it) }
        for (i in 1 until codes.size) {
            assertTrue("${ordered[i]} must sort after ${ordered[i - 1]}", codes[i] > codes[i - 1])
        }
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(codes.last() <= 2_100_000_000)
        assertTrue(VersionCode.fromVersionName("0.17.39") > 17_039)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsVersionPartOutOfRange() {
        VersionCode.fromVersionName("0.10000.0")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPatchOutOfRange() {
        VersionCode.fromVersionName("0.17.10000")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedVersion() {
        VersionCode.fromVersionName("17.38")
    }
}
