// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object VersionCode {
    const val MINOR_STRIDE = 10_000
    const val MAJOR_STRIDE = 100_000_000
    const val MAX_MAJOR = 20

    fun fromVersionName(version: String): Int {
        val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(version.trim())
            ?: throw IllegalArgumentException("Version '$version' must start with major.minor.patch")
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].toInt()
        require(major in 0..MAX_MAJOR) { "Major version must stay between 0 and $MAX_MAJOR" }
        require(minor in 0 until MINOR_STRIDE) { "Minor version must stay below $MINOR_STRIDE" }
        require(patch in 0 until MINOR_STRIDE) { "Patch version must stay below $MINOR_STRIDE" }
        return major * MAJOR_STRIDE + minor * MINOR_STRIDE + patch
    }
}
