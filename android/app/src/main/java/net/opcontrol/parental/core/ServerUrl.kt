// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.net.URI

object ServerUrl {
    /** The install page link from the dashboard, such as https://server/i/3BGD-D2GG. */
    private val installLink = Regex("/i/[A-Za-z0-9-]+/?(?:[?#].*)?$")

    fun normalize(raw: String?): String? {
        // Parents often paste the whole install link here, so the address is taken from it.
        val trimmed = raw?.trim().orEmpty().replace(installLink, "")
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.query != null || uri.fragment != null) return null
        return trimmed.trimEnd('/')
    }
}
