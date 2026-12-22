// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

object AppIdentity {
    const val PREFIX = "android:"

    fun forPackage(packageName: String?): String {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return ""
        val bare = if (pkg.startsWith(PREFIX, ignoreCase = true)) pkg.substring(PREFIX.length) else pkg
        val clean = bare.trim().lowercase(Locale.ROOT)
        return if (clean.isEmpty()) "" else PREFIX + clean
    }

    fun packageOf(identity: String?): String {
        val value = identity?.trim().orEmpty()
        if (value.isEmpty()) return ""
        return if (value.startsWith(PREFIX, ignoreCase = true)) value.substring(PREFIX.length).lowercase(Locale.ROOT)
        else value.lowercase(Locale.ROOT)
    }
}
