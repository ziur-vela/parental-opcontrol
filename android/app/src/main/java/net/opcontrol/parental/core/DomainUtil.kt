// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.io.BufferedReader
import java.util.Locale

class PublicSuffix(
    private val exact: Set<String>,
    private val wildcard: Set<String>,
    private val exception: Set<String>
) {
    fun getRegistrableDomain(host: String): String? {
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size < 2) return host
        var suffixLabels = 1
        for (i in labels.indices) {
            val candidate = labels.subList(i, labels.size).joinToString(".")
            if (exception.any { it.equals(candidate, ignoreCase = true) }) {
                suffixLabels = labels.size - i - 1
                break
            }
            if (exact.any { it.equals(candidate, ignoreCase = true) }) {
                suffixLabels = labels.size - i
                break
            }
            if (i + 1 < labels.size) {
                val parent = labels.subList(i + 1, labels.size).joinToString(".")
                if (wildcard.any { it.equals(parent, ignoreCase = true) }) {
                    suffixLabels = labels.size - i
                    break
                }
            }
        }
        if (labels.size <= suffixLabels) return null
        val registrableLabels = suffixLabels + 1
        return labels.subList(labels.size - registrableLabels, labels.size).joinToString(".")
    }

    companion object {
        val EMPTY = PublicSuffix(emptySet(), emptySet(), emptySet())

        fun parse(lines: Sequence<String>): PublicSuffix {
            val exact = HashSet<String>()
            val wildcard = HashSet<String>()
            val exception = HashSet<String>()
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("//")) continue
                when {
                    line.startsWith("!") -> exception.add(line.substring(1))
                    line.startsWith("*.") -> wildcard.add(line.substring(2))
                    else -> exact.add(line)
                }
            }
            return PublicSuffix(exact, wildcard, exception)
        }
    }
}

object DomainUtil {
    private val ignoreSuffixes = listOf(
        "msftconnecttest.com", "msftncsi.com", "windowsupdate.com", "update.microsoft.com",
        "delivery.mp.microsoft.com", "displaycatalog.mp.microsoft.com", "storeedgefd.dsx.mp.microsoft.com",
        "settings-win.data.microsoft.com", "v10.events.data.microsoft.com", "v20.events.data.microsoft.com",
        "watson.telemetry.microsoft.com", "time.windows.com", "time.nist.gov", "ntp.org",
        "gstatic.com", "googleapis.com", "googletagmanager.com", "google-analytics.com",
        "googlesyndication.com", "googleadservices.com", "doubleclick.net", "2mdn.net",
        "facebook.net", "fbcdn.net", "cdninstagram.com",
        "cdn.jsdelivr.net", "jsdelivr.net", "unpkg.com", "cdnjs.cloudflare.com",
        "cloudfront.net", "amazonaws.com", "azureedge.net", "trafficmanager.net",
        "edgekey.net", "edgesuite.net", "akamaihd.net", "akamaiedge.net", "fastly.net",
        "scorecardresearch.com", "adnxs.com", "criteo.com", "taboola.com", "outbrain.com",
        "sentry.io", "bugsnag.com", "segment.io", "mixpanel.com", "hotjar.com",
        "nr-data.net", "newrelic.com", "optimizely.com", "adsafeprotected.com", "moatads.com",
        "advertising.com", "yieldmo.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "casalemedia.com", "smartadserver.com", "serving-sys.com", "adsrvr.org", "bidswitch.net",
        "app-measurement.com", "firebaseinstallations.googleapis.com", "crashlytics.com",
        "digicert.com", "sectigo.com", "letsencrypt.org", "ocsp.digicert.com",
        "dns.msftncsi.com", "connectivity-check.ubuntu.com", "connectivitycheck.gstatic.com",
        "ts.net", "tailscale.com", "beta.tailscale.net"
    )

    @Volatile
    private var suffixes: PublicSuffix = PublicSuffix.EMPTY

    fun installSuffixList(lines: Sequence<String>) {
        suffixes = PublicSuffix.parse(lines)
    }

    fun loadSuffixList(reader: BufferedReader) {
        reader.use { input ->
            suffixes = PublicSuffix.parse(generateSequence { input.readLine() })
        }
    }

    fun getRegistrableDomain(host: String, suffix: PublicSuffix = suffixes): String? {
        val value = host.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (!isLoggableHost(value)) return null
        return suffix.getRegistrableDomain(value) ?: value
    }

    fun isLoggableHost(host: String): Boolean {
        if (host.length < 4 || host.length > 253) return false
        if (host.startsWith("_") || host.contains('_')) return false
        if (host == "localhost" || host == "wpad" || host == "localhost.localdomain") return false
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal") ||
            host.endsWith(".home") || host.endsWith(".arpa")
        ) return false
        if (!host.contains('.')) return false
        if (looksLikeIpAddress(host)) return false
        return true
    }

    private fun looksLikeIpAddress(host: String): Boolean {
        if (host.contains(':')) {
            return host.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } && part.toInt() in 0..255
        }
    }

    fun isIgnored(registrableDomain: String): Boolean {
        val value = registrableDomain.trim().trimEnd('.').lowercase(Locale.ROOT)
        return ignoreSuffixes.any { suffix ->
            value.equals(suffix, ignoreCase = true) || value.endsWith(".$suffix", ignoreCase = true)
        }
    }

    fun setContainsDomainOrParent(set: Set<String>, domain: String): Boolean {
        var value = domain.trim().trimEnd('.').lowercase(Locale.ROOT)
        while (value.isNotEmpty()) {
            if (set.any { it.equals(value, ignoreCase = true) }) return true
            val dot = value.indexOf('.')
            if (dot < 0) break
            value = value.substring(dot + 1)
        }
        return false
    }
}
