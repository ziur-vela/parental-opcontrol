// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object VersionCode {
    fun fromVersionName(version: String): Int {
        val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(version.trim())
            ?: throw IllegalArgumentException("Version '$version' must start with major.minor.patch")
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].toInt()
        require(patch < 1000 && minor < 1000) { "Version parts must stay below 1000" }
        return major * 1_000_000 + minor * 1_000 + patch
    }
}
