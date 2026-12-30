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
    val alwaysAllowed: Boolean? = null,
    val displayName: String? = null
)

data class WebsiteRuleDto(
    val id: String? = null,
    val domain: String? = null,
    val isBlocked: Boolean? = null,
    val mode: Int? = null,
    val scheduleId: String? = null,
    val updatedUtc: String? = null
)

data class ItemBonusDto(
    val ruleType: String? = null,
    val identity: String? = null,
    val untilUtc: String? = null,
    val minutes: Int? = null
)

data class CategoryToggleDto(
    val key: String? = null,
    val name: String? = null,
    val enabled: Boolean? = null,
    val version: Int? = null
)

data class CategoryDeltaDto(
    val key: String? = null,
    val name: String? = null,
    val version: Int? = null,
    val previousVersion: Int? = null,
    val added: List<String>? = null,
    val removed: List<String>? = null,
    val reset: Boolean? = null
)


data class ChildMessageDto(
    val id: String? = null,
    val childId: String? = null,
    val deviceId: String? = null,
    val direction: Int? = null,
    val senderParentId: String? = null,
    val senderName: String? = null,
    val text: String? = null,
    val preset: String? = null,
    val speakAloud: Boolean? = null,
    val requireAck: Boolean? = null,
    val createdUtc: String? = null,
    val deliveredUtc: String? = null,
    val seenUtc: String? = null,
    val acknowledgedUtc: String? = null,
    val parentReadUtc: String? = null,
    val status: Int? = null,
    val deleted: Boolean? = null,
    val deliveredBy: String? = null,
    val seenBy: String? = null,
    val acknowledgedBy: String? = null,
    val parentDeliveredBy: String? = null,
    val parentReadBy: String? = null,
    val clientMessageId: String? = null
)

data class DeviceMessageRequest(
    val text: String,
    val preset: String? = null,
    val clientMessageId: String? = null
)

data class MessageResponses(
    val messages: List<ChildMessageDto>? = null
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
    val websiteRules: List<WebsiteRuleDto>? = null,
    val appRules: List<AppRuleDto>? = null,
    val itemBonuses: List<ItemBonusDto>? = null,
    val categories: List<CategoryToggleDto>? = null,
    val serverUtc: String? = null,
    val appUsage: List<AppDailyUsageDto>? = null,
    val dailyLimit: DailyLimitDto? = null,
    val language: String? = null,
    val spokenWarnings: Boolean? = null,
    val lunaEnabled: Boolean? = null,
    val theme: String? = null,
    val reduceMicrosoftBackground: Boolean? = null,
    val deviceLockUntilUtc: String? = null,
    val deviceLockKind: String? = null,
    val baseManualLock: Boolean? = null,
    val deviceLockActive: Boolean = false,
    val deviceLockSuspendedUntilUtc: String? = null,
    val devicePinUnlockStartUtc: String? = null,
    val devicePinUnlockUntilUtc: String? = null,
    val devicePinBonusStartUtc: String? = null,
    val devicePinBonusUntilUtc: String? = null,
    val devicePinBonusMinutes: Int? = null,
    val forceStopBlockedApps: Boolean? = null,
    val timerPillOnPhones: String? = null,
    val lunaAssistantEnabled: Boolean? = null
)

data class LunaThemeRequest(val theme: String)

data class TvConfigEnvelopeDto(
    val deviceId: String? = null,
    val revision: Int? = null,
    val configJson: String? = null,
    val updatedBy: String? = null,
    val updatedUtc: String? = null
)

data class TvConfigSaveRequest(
    val baseRevision: Int,
    val configJson: String
)

data class TvAppReportItem(
    val packageName: String,
    val label: String,
    val version: String? = null,
    val bannerWebpBase64: String? = null
)

data class TvAppsReportRequest(
    val apps: List<TvAppReportItem>,
    val collectedUtc: String? = null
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

data class UpdateInfoDto(
    val version: String? = null,
    val currentVersion: String? = null,
    val sha256: String? = null,
    val sizeBytes: Long? = null,
    val downloadPath: String? = null,
    val publishedUtc: String? = null,
    val previousVersion: String? = null,
    val requested: Boolean? = null
)

data class DeviceUpdateHealthRequest(
    val version: String,
    val previousVersion: String? = null,
    val status: String,
    val detail: String? = null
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
    val appliedUtc: String? = null,
    /** Only for "app-bonus": the app that gets the time. */
    val identity: String? = null
)

data class VisitEventDto(
    val domain: String,
    val visitedUtc: String,
    val blocked: Boolean,
    val blockReason: String? = null,
    val lookups: Int = 1,
    val host: String? = null
)

data class VisitBatchRequest(
    val visits: List<VisitEventDto>
)

data class BlockEventDto(
    val ruleType: String,
    val identity: String,
    val displayName: String,
    val occurredUtc: String
)

data class BlockEventRequest(
    val events: List<BlockEventDto>
)

data class AppInventoryItemDto(
    val identity: String,
    val displayName: String,
    val publisher: String? = null,
    val path: String? = null,
    val source: String = "android",
    val version: String? = null,
    val isSystem: Boolean = false,
    val installedUtc: String? = null,
    val iconPngBase64: String? = null
)

data class AppInventoryRequest(
    val apps: List<AppInventoryItemDto>,
    val collectedUtc: String
)

data class LocationPointDto(
    val clientId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val recordedUtc: String,
    val speedMps: Double? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val source: String? = null,
    val isMock: Boolean = false
)

data class LocationBatchRequest(
    val points: List<LocationPointDto>
)

data class LocationStatusRequest(
    val permissionState: String,
    val locationEnabled: Boolean,
    val isMock: Boolean = false,
    val occurredUtc: String? = null
)

data class LocationCommandDto(
    val id: String? = null,
    val kind: String? = null,
    val expiresUtc: String? = null,
    val durationSeconds: Int? = null
)

data class LocationCommandResultDto(
    val id: String,
    val kind: String,
    val status: String,
    val detail: String? = null,
    val completedUtc: String
)

data class DevicePowerCommandDto(
    val id: String? = null,
    val action: Int? = null,
    val runAtUtc: String? = null,
    val noticeSeconds: Int? = null
)

data class DevicePowerResultDto(
    val id: String,
    val action: Int,
    val status: Int,
    val detail: String? = null,
    val utc: String
)

data class DeviceMetricsDto(
    val cpuPercent: Int = 0,
    val ramUsedBytes: Long = 0,
    val ramTotalBytes: Long = 0,
    val diskFreeBytes: Long = 0,
    val diskTotalBytes: Long = 0,
    val batteryPercent: Int? = null,
    val batteryState: Int = 0,
    val uptimeSeconds: Long = 0,
    val collectedUtc: String? = null,
    val cpuAvailable: Boolean = false,
    val connectionType: String? = null,
    val cpuSource: String? = null,
    val temperatureCelsius: Double? = null,
    val temperatureSource: String? = null,
    val thermalStatus: Int? = null,
    val gpuPercent: Int? = null,
    val adBlocksToday: Int? = null,
    val adBlocksDate: String? = null,
    val formFactor: String? = null
)
