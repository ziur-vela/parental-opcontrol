// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant
import java.time.ZoneId

data class TvAppBlockResult(
    val blocked: Boolean,
    val tile: TvTileInfo? = null,
    val reason: AppBlockReason? = null,
    val scheduleName: String? = null
)

/**
 * TV app block evaluation. Reuses the phone AppBlockRules but never blocks our own app,
 * system UI, keyboards, permission dialogs, Google sign-in or Cast screens.
 */
object TvRunningAppPolicy {
    fun neverBlocked(
        packageName: String?,
        ourPackage: String,
        imePackages: Set<String> = emptySet(),
        homePackages: Set<String> = emptySet()
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase() ?: return false
        if (pkg.isEmpty()) return true
        if (pkg == ourPackage.trim().lowercase()) return true
        if (TvSettingsGuard.isAlwaysAllowed(pkg, imePackages)) return true
        return NeverBlocked.isNeverBlocked(pkg, ourPackage, emptySet(), homePackages, imePackages)
    }

    fun evaluate(
        state: DeviceStateDto?,
        packageName: String,
        nowUtc: Instant,
        zone: ZoneId,
        ourPackage: String,
        imePackages: Set<String> = emptySet(),
        homePackages: Set<String> = emptySet()
    ): TvAppBlockResult {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty() || state == null) return TvAppBlockResult(false)
        val never = { candidate: String -> neverBlocked(candidate, ourPackage, imePackages, homePackages) }
        val decision = AppBlockRules.evaluate(state, pkg, nowUtc, zone, never)
        if (!decision.blocked) return TvAppBlockResult(false)
        val tile = TvTileRules.evaluate(state, pkg, nowUtc, zone)
        return TvAppBlockResult(
            blocked = true,
            tile = tile,
            reason = decision.reason,
            scheduleName = decision.scheduleName
        )
    }
}
