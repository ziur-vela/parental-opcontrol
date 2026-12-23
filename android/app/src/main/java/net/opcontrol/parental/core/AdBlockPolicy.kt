// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.CategoryToggleDto
import java.util.Locale

object AdBlockPolicy {
    const val ADS_CATEGORY_KEY = "ads"
    const val SCOPE_ALL = "all"
    const val SCOPE_BROWSER = "browser"

    fun isAdsCategory(key: String?): Boolean =
        key?.trim()?.lowercase(Locale.ROOT) == ADS_CATEGORY_KEY

    fun isAdsReason(reason: String?): Boolean =
        reason?.trim()?.lowercase(Locale.ROOT) == "category:$ADS_CATEGORY_KEY"

    /** Existing blocked notices/visits/alerts only apply outside the silent ads list. */
    fun isSilent(reason: String?): Boolean = isAdsReason(reason)

    /**
     * Build flag: "all" (our own builds) blocks the ads/tracker list device-wide.
     * A future Google Play edition can set "browser" to keep the same code but
     * stop applying the list system-wide until a browser-scoped edition exists.
     */
    fun systemAdsBlockingEnabled(scope: String?): Boolean {
        val normalized = scope?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized.isEmpty() || normalized == SCOPE_ALL
    }

    /** Large categories are never stored in the Gson JSON category set. */
    fun regularCacheCategories(categories: List<CategoryToggleDto>): List<CategoryToggleDto> =
        categories.filter { it.enabled == true && !it.key.isNullOrBlank() && !isAdsCategory(it.key) }

    /**
     * Picks the winning enabled category for a domain: other categories win over
     * ads, and protected infrastructure hosts are never blocked by the ads list.
     */
    fun selectCategory(
        domain: String,
        categories: List<CategoryToggleDto>,
        regularLookup: (String) -> String?,
        adsLookup: (String) -> Boolean
    ): String? {
        regularLookup(domain)?.let { return it }
        val adsEnabled = categories.any { it.enabled == true && isAdsCategory(it.key) }
        if (!adsEnabled) return null
        if (AdBlockProtectedHosts.isProtected(domain)) return null
        return if (adsLookup(domain)) ADS_CATEGORY_KEY else null
    }
}
