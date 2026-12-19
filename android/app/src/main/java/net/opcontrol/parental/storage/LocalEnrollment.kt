// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

data class LocalEnrollment(
    val serverUrl: String = "",
    val deviceId: String = "",
    val childId: String = "",
    val childName: String? = null,
    val deviceName: String = "",
    val credential: String = "",
    val credentialExpiresUtc: String = "",
    val lastRefreshUtc: String? = null
)
