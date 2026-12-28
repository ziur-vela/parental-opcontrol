// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * An app a parent puts on the TV's Home has to work, even when the family blocks its website for the
 * child's browsers (blocking youtube.com on the computer must not break the YouTube app on the TV).
 * To stop such an app, the parent blocks the app itself. Browsers always stay behind the filter.
 */
object TvFilterRules {
    fun outsideFilter(homeApps: List<String>, browsers: Set<String>): Set<String> {
        val lower = browsers.map { it.lowercase() }.toSet()
        return homeApps.map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in lower }.toSet()
    }
}
