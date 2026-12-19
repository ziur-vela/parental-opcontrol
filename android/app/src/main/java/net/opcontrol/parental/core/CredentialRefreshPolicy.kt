// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.time.Duration
import java.time.Instant

object CredentialRefreshPolicy {
    private val RefreshWindow = Duration.ofDays(30)
    private val DailyInterval = Duration.ofDays(1)
    private val NearExpiryRetry = Duration.ofHours(1)

    fun shouldRefresh(expiresUtc: Instant?, lastRefreshUtc: Instant?, nowUtc: Instant): Boolean {
        if (lastRefreshUtc == null) return true
        if (!nowUtc.isBefore(lastRefreshUtc.plus(DailyInterval))) return true
        if (expiresUtc != null && !nowUtc.isBefore(expiresUtc.minus(RefreshWindow))) {
            return !nowUtc.isBefore(lastRefreshUtc.plus(NearExpiryRetry))
        }
        return false
    }
}
