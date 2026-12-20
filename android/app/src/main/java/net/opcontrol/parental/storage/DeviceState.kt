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

data class ScheduleDto(
    val id: String? = null,
    val name: String? = null,
    val daysMask: Int? = null,
    val startMinutes: Int? = null,
    val endMinutes: Int? = null,
    val isEnabled: Boolean? = null
)

data class AppRuleDto(
    val id: String? = null,
    val appIdentity: String? = null,
    val displayName: String? = null,
    val publisher: String? = null,
    val isBlocked: Boolean? = null,
    val mode: Int? = null,
    val scheduleId: String? = null,
    val updatedUtc: String? = null,
    val dailyLimitMinutes: Int? = null,
    val alwaysAllowed: Boolean? = null
)

data class AppDailyUsageDto(
    val identity: String? = null,
    val usedTodaySeconds: Int? = null,
    val limitMinutes: Int? = null,
    val alwaysAllowed: Boolean? = null
)

data class DeviceStateDto(
    val childId: String? = null,
    val childName: String? = null,
    val parentDisplayName: String? = null,
    val manualLock: Boolean? = null,
    val unlockStartUtc: String? = null,
    val unlockUntilUtc: String? = null,
    val bonusStartUtc: String? = null,
    val bonusUntilUtc: String? = null,
    val bonusMinutes: Int? = null,
    val overridePinHash: String? = null,
    val schedules: List<ScheduleDto>? = null,
    val websiteRules: List<Any?>? = null,
    val appRules: List<AppRuleDto>? = null,
    val itemBonuses: List<Any?>? = null,
    val categories: List<Any?>? = null,
    val serverUtc: String? = null,
    val appUsage: List<AppDailyUsageDto>? = null,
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

data class UsageIntervalDto(
    val id: String,
    val appIdentity: String,
    val appDisplayName: String,
    val startUtc: String,
    val durationSeconds: Int,
    val active: Boolean,
    val countsTowardLimit: Boolean = true
)

data class UsageBatchRequest(
    val intervals: List<UsageIntervalDto>,
    val sites: List<Any?>? = null
)

data class TamperEventDto(
    val kind: String,
    val detail: String? = null,
    val occurredUtc: String
)

data class TamperEventRequest(
    val events: List<TamperEventDto>
)

data class DeviceOverrideRequest(
    val option: String,
    val minutes: Int? = null,
    val appliedUtc: String? = null
)
