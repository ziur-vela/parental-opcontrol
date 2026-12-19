// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class EnrollLink(val serverUrl: String, val code: String)

object DeepLinkParser {
    const val SCHEME = "opcontrolparental"
    const val HOST = "enroll"

    fun parse(raw: String?): EnrollLink? {
        if (raw.isNullOrBlank()) return null
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            return null
        }
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        val host = uri.host ?: uri.authority?.substringBefore(':')
        if (!HOST.equals(host, ignoreCase = true)) return null
        if (!uri.path.isNullOrEmpty() && uri.path != "/") return null

        val query = parseQuery(uri.rawQuery)
        val server = ServerUrl.normalize(query["server"]) ?: return null
        val code = query["code"]?.trim().orEmpty()
        if (code.isEmpty()) return null
        return EnrollLink(server, code)
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val index = part.indexOf('=')
            val key = if (index >= 0) part.substring(0, index) else part
            val value = if (index >= 0) part.substring(index + 1) else ""
            val decodedKey = decode(key)
            val decodedValue = decode(value)
            if (!result.containsKey(decodedKey)) result[decodedKey] = decodedValue
        }
        return result
    }

    private fun decode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
