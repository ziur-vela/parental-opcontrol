// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * Android's Private DNS with a provider name cannot work together with our website filter: the phone
 * ends up without any lookups. When that provider was one that filters adult sites for families, the
 * filter keeps asking the same service after Private DNS is turned off, so no protection is lost.
 * Only family services are remembered: a plain one would let a child choose who answers.
 */
object FamilyDns {
    private val providers = mapOf(
        "family.adguard-dns.com" to listOf("94.140.14.15", "94.140.15.16"),
        "family.adguard.com" to listOf("94.140.14.15", "94.140.15.16"),
        "family.cloudflare-dns.com" to listOf("1.1.1.3", "1.0.0.3"),
        "family-filter-dns.cleanbrowsing.org" to listOf("185.228.168.168", "185.228.169.168")
    )

    fun isFamilyProvider(hostname: String?): Boolean = key(hostname) in providers

    /** The family service first; the network's own servers only answer when it cannot be reached. */
    fun <T> upstreams(remembered: String?, network: List<T>, parse: (String) -> T): List<T> {
        val family = providers[key(remembered)].orEmpty().map(parse)
        return (family + network).distinct()
    }

    private fun key(hostname: String?): String = hostname.orEmpty().trim().trimEnd('.').lowercase()
}
