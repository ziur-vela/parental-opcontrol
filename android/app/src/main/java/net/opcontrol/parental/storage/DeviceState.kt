// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

data class DailyLimitDto(
    val enabled: Boolean? = null,
    val todayMinutes: Int? = null,
    val usedTodaySeconds: Int? = null,
    val dayStartUtc: String? = null,
    val dayEndUtc: String? = null,
    val tomorrowMinutes: Int? = null
)

data class DeviceStateDto(
    val childId: String? = null,
    val childName: String? = null,
    val parentDisplayName: String? = null,
    val manualLock: Boolean? = null,
    val unlockUntilUtc: String? = null,
    val bonusUntilUtc: String? = null,
    val bonusMinutes: Int? = null,
    val overridePinHash: String? = null,
    val schedules: List<Any?>? = null,
    val websiteRules: List<Any?>? = null,
    val appRules: List<Any?>? = null,
    val itemBonuses: List<Any?>? = null,
    val categories: List<Any?>? = null,
    val serverUtc: String? = null,
    val appUsage: List<Any?>? = null,
    val dailyLimit: DailyLimitDto? = null,
    val language: String? = null,
    val spokenWarnings: Boolean? = null,
    val lunaEnabled: Boolean? = null,
    val theme: String? = null
)

data class EnrollRequest(
    val code: String,
    val deviceName: String,
    val platform: String,
    val osVersion: String?,
    val timeZoneId: String?,
    val osAccountName: String?
)

data class EnrollResponse(
    val deviceId: String? = null,
    val childId: String? = null,
    val deviceName: String? = null,
    val credential: String? = null,
    val credentialExpiresUtc: String? = null,
    val lockState: Any? = null
)

data class DeviceRefreshResponse(
    val credential: String? = null,
    val credentialExpiresUtc: String? = null
)
