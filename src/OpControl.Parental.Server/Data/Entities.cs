// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.Identity;
using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Data;

public class Family
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string Name { get; set; } = "";
    public FamilyStatus Status { get; set; } = FamilyStatus.Active;
    public DateTime? SuspendedUtc { get; set; }
    public string DefaultLanguage { get; set; } = "en";
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public List<ParentUser> Parents { get; set; } = [];
    public List<Child> Children { get; set; } = [];
}

public class ParentUser : IdentityUser<Guid>
{
    public Guid FamilyId { get; set; }
    public string DisplayName { get; set; } = "";
    public FamilyRole RoleInFamily { get; set; } = FamilyRole.Parent;
    public ParentPermissions Permissions { get; set; } = ParentPermissions.None;
    public bool IsServerAdmin { get; set; }
    public bool EnterToSend { get; set; } = true;
    public bool LunaWelcomeDismissed { get; set; }
    public string? PreferredLanguage { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public Family? Family { get; set; }
}

public class Child
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public string Name { get; set; } = "";
    public DateOnly? DateOfBirth { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public Family? Family { get; set; }
    public List<Device> Devices { get; set; } = [];
    public LockState? LockState { get; set; }
    public List<WebsiteRule> WebsiteRules { get; set; } = [];
    public List<AppRule> AppRules { get; set; } = [];
    public List<Schedule> Schedules { get; set; } = [];
}

public class Device
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Name { get; set; } = "";
    public DevicePlatform Platform { get; set; } = DevicePlatform.Windows;
    /// <summary>The parent's choice; Auto until someone picks one.</summary>
    public DeviceFormFactor FormFactor { get; set; }
    /// <summary>What the client reported about itself.</summary>
    public DeviceFormFactor DetectedFormFactor { get; set; }
    public string? OsVersion { get; set; }
    public string TimeZoneId { get; set; } = "UTC";
    public string? ReportedTimeZoneId { get; set; }
    public string? TimeZoneOverrideId { get; set; }
    public DateTime EnrolledUtc { get; set; } = DateTime.UtcNow;
    public DateTime? LastSeenUtc { get; set; }
    public string? CredentialHash { get; set; }
    public DateTime? CredentialIssuedUtc { get; set; }
    public DateTime? CredentialExpiresUtc { get; set; }
    public bool IsRevoked { get; set; }
    public string? ClientVersion { get; set; }
    public bool ScreenNoticeEnabled { get; set; }
    public bool CameraNoticeEnabled { get; set; } = true;
    public bool NotifyOffline { get; set; } = true;
    public bool NotifyOnline { get; set; }
    public bool ReduceMicrosoftBackgroundConnections { get; set; }
    public bool ForceStopBlockedApps { get; set; } = true;
    public string TimerPillOnPhones { get; set; } = TimerPillPolicies.On;
    /// <summary>TVs have their own daily limit instead of the shared one. True by default on a TV only.</summary>
    public bool UsesOwnDailyLimit { get; set; }
    /// <summary>A TV can have a shorter PIN of its own; empty means the child's normal parent PIN.</summary>
    public string? OwnPinHash { get; set; }
    public bool HasCameraLightOrShutter { get; set; }
    public bool DeviceLockActive { get; set; }
    public DateTime? DeviceLockUntilUtc { get; set; }
    public Guid? DeviceLockSetByParentId { get; set; }
    public DateTime? DeviceLockSetUtc { get; set; }
    public string? DeviceLockKind { get; set; }
    public DateTime? DeviceLockSuspendedUntilUtc { get; set; }
    public DateTime? PinUnlockStartUtc { get; set; }
    public DateTime? PinUnlockUntilUtc { get; set; }
    public DateTime? PinBonusStartUtc { get; set; }
    public DateTime? PinBonusUntilUtc { get; set; }
    public int? PinBonusMinutes { get; set; }
    public string? ClientLanguage { get; set; }
    public string? PreviousClientVersion { get; set; }
    public DateTime? UpdateRequestedUtc { get; set; }
    public string? UpdateTargetVersion { get; set; }
    public string? UpdateStatus { get; set; }
    public DateTime? UpdateStatusUtc { get; set; }
    public DateTime? LastUpdateCheckUtc { get; set; }
    public int? MetricsCpuPercent { get; set; }
    public long? MetricsRamUsedBytes { get; set; }
    public long? MetricsRamTotalBytes { get; set; }
    public long? MetricsDiskFreeBytes { get; set; }
    public long? MetricsDiskTotalBytes { get; set; }
    public int? MetricsBatteryPercent { get; set; }
    public BatteryPowerState? MetricsBatteryState { get; set; }
    public long? MetricsUptimeSeconds { get; set; }
    public string? MetricsConnectionType { get; set; }
    public string? MetricsCpuSource { get; set; }
    public double? MetricsTemperatureCelsius { get; set; }
    public string? MetricsTemperatureSource { get; set; }
    public int? MetricsThermalStatus { get; set; }
    public int? MetricsGpuPercent { get; set; }
    public int? AdBlocksCount { get; set; }
    public string? AdBlocksDate { get; set; }
    public DateTime? MetricsUpdatedUtc { get; set; }
    public Child? Child { get; set; }
    public List<DeviceAccount> Accounts { get; set; } = [];
}

/// <summary>A parent-requested power action and its result (activity history).</summary>
public class DevicePowerCommand
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public DevicePowerAction Action { get; set; }
    public DateTime RunAtUtc { get; set; }
    public int NoticeSeconds { get; set; }
    public Guid RequestedByParentId { get; set; }
    public string RequestedByName { get; set; } = "";
    public DevicePowerStatus Status { get; set; } = DevicePowerStatus.Pending;
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime? AcceptedUtc { get; set; }
    public DateTime? CompletedUtc { get; set; }
    public string? ResultDetail { get; set; }
    public Guid? CancelledByParentId { get; set; }
    public string? CancelledByName { get; set; }
}

/// <summary>A single peak-warning episode for a device resource.</summary>
public class DeviceWarning
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public DeviceWarningKind Kind { get; set; }
    public DateTime StartedUtc { get; set; }
    public DateTime? EndedUtc { get; set; }
    public double PeakValue { get; set; }
    public double Threshold { get; set; }
    public int? DurationSeconds { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class DeviceAccount
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid DeviceId { get; set; }
    public string OsAccountName { get; set; } = "";
    public string? DisplayName { get; set; }
    public bool IsMonitored { get; set; } = true;
    public Device? Device { get; set; }
}

public class Schedule
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Name { get; set; } = "";
    public bool IsEnabled { get; set; } = true;
    public int DaysMask { get; set; }
    public int StartMinutes { get; set; }
    public int EndMinutes { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public Child? Child { get; set; }
}

public class WebsiteRule
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Domain { get; set; } = "";
    public bool IsBlocked { get; set; } = true;
    public RuleMode Mode { get; set; } = RuleMode.Always;
    public Guid? ScheduleId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
    public Child? Child { get; set; }
    public Schedule? Schedule { get; set; }
}

/// <summary>Per-child switch for the browser policy layer (YouTube Shorts).</summary>
public class ChildBrowserSetting
{
    public Guid ChildId { get; set; }
    public Guid FamilyId { get; set; }
    public bool BlockYouTubeShorts { get; set; }
    public Guid? UpdatedByParentId { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>A custom page blocked by browser policy (host plus optional path).</summary>
public class BrowserPageRule
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Host { get; set; } = "";
    public string? Path { get; set; }
    public Guid? CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class AppRule
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string AppIdentity { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string? Publisher { get; set; }
    public bool IsBlocked { get; set; } = true;
    public RuleMode Mode { get; set; } = RuleMode.Always;
    public Guid? ScheduleId { get; set; }
    public bool AlwaysAllowed { get; set; }
    public int? DailyLimitMinutes { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
    public Child? Child { get; set; }
    public Schedule? Schedule { get; set; }
}

public class RuleHistory
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string RuleType { get; set; } = "";
    public Guid RuleId { get; set; }
    public string Identity { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public RuleAction Action { get; set; }
    public RuleMode Mode { get; set; }
    public Guid? ScheduleId { get; set; }
    public Guid? ChangedByParentId { get; set; }
    public string? Note { get; set; }
    public DateTime ChangedUtc { get; set; } = DateTime.UtcNow;
}

public class LockState
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public bool ManualLock { get; set; }
    public DateTime? UnlockStartUtc { get; set; }
    public DateTime? UnlockUntilUtc { get; set; }
    public DateTime? BonusStartUtc { get; set; }
    public DateTime? BonusUntilUtc { get; set; }
    public int? BonusMinutes { get; set; }
    public string? OverridePinHash { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
    public Child? Child { get; set; }
}

public class OverrideEvent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid? DeviceId { get; set; }
    public string Option { get; set; } = "";
    public string? Detail { get; set; }
    public int? Minutes { get; set; }
    public Guid? CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class VisitRecord
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Domain { get; set; } = "";
    public string? Host { get; set; }
    public bool Blocked { get; set; }
    public string? BlockReason { get; set; }
    public int Lookups { get; set; } = 1;
    public int BlockedLookups { get; set; }
    public bool Background { get; set; }
    public DateTime VisitedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>A site the parent muted for repeated-block alerts (child + domain).</summary>
public class MutedBlockedSite
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Domain { get; set; } = "";
    public Guid? CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class ItemBonus
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string RuleType { get; set; } = "";
    public string Identity { get; set; } = "";
    public int Minutes { get; set; }
    public DateTime UntilUtc { get; set; }
    public Guid? CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class InstalledApp
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Identity { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string? Publisher { get; set; }
    public string? Path { get; set; }
    public string Source { get; set; } = "win32";
    public string? Version { get; set; }
    public bool IsSystem { get; set; }
    public DateTime? InstalledUtc { get; set; }
    public string? IconPngBase64 { get; set; }
    public bool IsNew { get; set; } = true;
    public DateTime FirstSeenUtc { get; set; } = DateTime.UtcNow;
    public DateTime LastSeenUtc { get; set; } = DateTime.UtcNow;
    public DateTime? RemovedUtc { get; set; }
    public DateTime? ReviewedUtc { get; set; }
}

public class ScheduleRuntimeState
{
    public Guid ChildId { get; set; }
    public Guid? ActiveScheduleId { get; set; }
    public string? ActiveScheduleName { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class ScheduleZoneRuntimeState
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string TimeZoneId { get; set; } = "UTC";
    public Guid? ActiveScheduleId { get; set; }
    public string? ActiveScheduleName { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class BlockEvent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string RuleType { get; set; } = "";
    public string Identity { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public DateTime OccurredUtc { get; set; } = DateTime.UtcNow;
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class Category
{
    public string Key { get; set; } = "";
    public string Name { get; set; } = "";
    public int Version { get; set; }
    public DateTime FetchedUtc { get; set; } = DateTime.UtcNow;
    public string? SourceUrl { get; set; }
    public DateTime? LastAttemptUtc { get; set; }
    public DateTime? LastErrorUtc { get; set; }
    public string? LastError { get; set; }
    public List<CategoryDomain> Domains { get; set; } = [];
}

public class CategoryDomain
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string CategoryKey { get; set; } = "";
    public string Domain { get; set; } = "";
    public int AddedVersion { get; set; }
    public int? RemovedVersion { get; set; }
    public Category? Category { get; set; }
}

public class CategoryList
{
    public string CategoryKey { get; set; } = "";
    public int Version { get; set; }
    public int DomainCount { get; set; }
    public byte[] Content { get; set; } = [];
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
    public Category? Category { get; set; }
}

public class ChildCategory
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string CategoryKey { get; set; } = "";
    public bool Enabled { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class AppUsageRecord
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string AppIdentity { get; set; } = "";
    public DateTime StartedUtc { get; set; } = DateTime.UtcNow;
    public int DurationSeconds { get; set; }
}

public class UsageInterval
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string AppIdentity { get; set; } = "";
    public string AppDisplayName { get; set; } = "";
    public DateTime StartUtc { get; set; }
    public int DurationSeconds { get; set; }
    public bool Active { get; set; } = true;
    public bool CountsTowardLimit { get; set; } = true;
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class WebsiteUsage
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Domain { get; set; } = "";
    public DateTime StartUtc { get; set; }
    public int DurationSeconds { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class ScreenTimeLimit
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public bool Enabled { get; set; }
    public bool SpokenWarnings { get; set; }
    public int MondayMinutes { get; set; } = 120;
    public int TuesdayMinutes { get; set; } = 120;
    public int WednesdayMinutes { get; set; } = 120;
    public int ThursdayMinutes { get; set; } = 120;
    public int FridayMinutes { get; set; } = 120;
    public int SaturdayMinutes { get; set; } = 240;
    public int SundayMinutes { get; set; } = 240;
    public Guid? UpdatedByParentId { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>Daily limit for one TV device, separate from the shared child limit.</summary>
public class DeviceDailyLimit
{
    public Guid DeviceId { get; set; }
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public bool Enabled { get; set; }
    public int MondayMinutes { get; set; } = 120;
    public int TuesdayMinutes { get; set; } = 120;
    public int WednesdayMinutes { get; set; } = 120;
    public int ThursdayMinutes { get; set; } = 120;
    public int FridayMinutes { get; set; } = 120;
    public int SaturdayMinutes { get; set; } = 240;
    public int SundayMinutes { get; set; } = 240;
    public Guid? UpdatedByParentId { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>The TV home layout per device, with its revision and who changed it.</summary>
public class DeviceTvConfig
{
    public Guid DeviceId { get; set; }
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public int Revision { get; set; }
    public string ConfigJson { get; set; } = "";
    public string UpdatedBy { get; set; } = "";
    public Guid? UpdatedByParentId { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>One processed picture owned by a TV (app tile or background), stored by content hash.</summary>
public class TvPicture
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Kind { get; set; } = "app";
    public string Hash { get; set; } = "";
    public int Width { get; set; }
    public int Height { get; set; }
    public int Bytes { get; set; }
    public Guid? UploadedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>Apps a TV reported as openable there, with an optional banner per app version.</summary>
public class TvInstalledApp
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string PackageName { get; set; } = "";
    public string Label { get; set; } = "";
    public string? Version { get; set; }
    public byte[]? BannerWebp { get; set; }
    public string? BannerHash { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class Alert
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid? DeviceId { get; set; }
    public string Type { get; set; } = "";
    public string Title { get; set; } = "";
    public string Detail { get; set; } = "";
    public string? TitleKey { get; set; }
    public string? DetailKey { get; set; }
    public string? ArgsJson { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime? ReadUtc { get; set; }
    public DateTime? EmailedUtc { get; set; }
    public int EmailAttempts { get; set; }
    public DateTime? NextEmailAttemptUtc { get; set; }
    public string? EmailLastError { get; set; }
}

public class FamilySettings
{
    public Guid FamilyId { get; set; }
    public bool AlertEmailsEnabled { get; set; }
    public string? SmtpHost { get; set; }
    public int SmtpPort { get; set; } = 587;
    public bool SmtpUseSsl { get; set; } = true;
    public string? SmtpUsername { get; set; }
    public string? SmtpPasswordProtected { get; set; }
    public string? FromAddress { get; set; }
    public int OfflineAlertMinutes { get; set; } = 120;
    public int InstallLinkMinutes { get; set; } = 1440;
    public int RepeatedBlockAlertHours { get; set; } = 6;
    public string NoticeText { get; set; } = "Parent's watching you";
    public bool AlertOnDeviceWarnings { get; set; }
    public string? TimeZoneId { get; set; }
    public int LocationHistoryDays { get; set; } = 30;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class ClientTamperEvent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Kind { get; set; } = "";
    public string? Detail { get; set; }
    public DateTime OccurredUtc { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class EnrollmentCode
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string CodeHash { get; set; } = "";
    public Guid CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime ExpiresUtc { get; set; }
    public DateTime? UsedUtc { get; set; }
}


public class InstallLink
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public DevicePlatform Platform { get; set; } = DevicePlatform.Windows;
    public DeviceFormFactor FormFactor { get; set; }
    public string TokenHash { get; set; } = "";
    public string CodeHash { get; set; } = "";
    public string CodeProtected { get; set; } = "";
    public Guid CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime ExpiresUtc { get; set; }
    public DateTime? UsedUtc { get; set; }
    public DateTime? RevokedUtc { get; set; }
    public Guid? UsedDeviceId { get; set; }
}

public class UnaccountedInterval
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public DateTime StartUtc { get; set; }
    public int DurationSeconds { get; set; }
    public string Reason { get; set; } = "";
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

public class DeviceUpdateEvent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string FromVersion { get; set; } = "";
    public string ToVersion { get; set; } = "";
    public string Status { get; set; } = "";
    public string? Detail { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}


public class Invitation
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public InvitationKind Kind { get; set; } = InvitationKind.CoParent;
    public Guid? FamilyId { get; set; }
    public string? FamilyName { get; set; }
    public string? Email { get; set; }
    public ParentPermissions Permissions { get; set; } = ParentPermissions.All;
    public string TokenHash { get; set; } = "";
    public string TokenProtected { get; set; } = "";
    public Guid CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime ExpiresUtc { get; set; }
    public DateTime? UsedUtc { get; set; }
    public DateTime? RevokedUtc { get; set; }
    public Guid? CreatedFamilyId { get; set; }
}

public class ServerSettings
{
    public int Id { get; set; } = 1;
    public string? SmtpHost { get; set; }
    public int SmtpPort { get; set; } = 587;
    public bool SmtpUseSsl { get; set; } = true;
    public string? SmtpUsername { get; set; }
    public string? SmtpPasswordProtected { get; set; }
    public string? FromAddress { get; set; }
    public string? FromName { get; set; } = "Parental OpControl";
    public string? PublicBaseUrl { get; set; }
    public bool GitHubCheckEnabled { get; set; } = true;
    public bool NotifyNewVersion { get; set; }
    public DateTime? LastUpdateCheckUtc { get; set; }
    public string? LatestVersion { get; set; }
    public string? LatestReleaseUrl { get; set; }
    public string? LatestManifestUrl { get; set; }
    public string? LatestNotesEn { get; set; }
    public string? LatestNotesEs { get; set; }
    public DateTime? LatestPublishedUtc { get; set; }
    public string? LastNotifiedVersion { get; set; }
    public DateTime? SetupCompletedUtc { get; set; }
    public string? VapidPublicKey { get; set; }
    public string? VapidPrivateKeyProtected { get; set; }
    public string? LocationMapStyleDarkUrl { get; set; }
    public string? LocationMapStyleLightUrl { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>One browser or installed app of a parent that receives Web Push notifications.</summary>
public class PushSubscription
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ParentId { get; set; }
    public string Endpoint { get; set; } = "";
    public string P256dh { get; set; } = "";
    public string Auth { get; set; } = "";
    public string? DeviceLabel { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime? LastSuccessUtc { get; set; }
    public DateTime? LastErrorUtc { get; set; }
    public string? LastError { get; set; }
    public int FailureCount { get; set; }
}

/// <summary>What a parent wants as push notifications (applies to all of their devices).</summary>
public class PushPreference
{
    public Guid ParentId { get; set; }
    public Guid FamilyId { get; set; }
    public bool Messages { get; set; } = true;
    public bool Tampering { get; set; } = true;
    public bool Limits { get; set; } = true;
    public bool PinOverride { get; set; } = true;
    public bool Offline { get; set; } = true;
    public bool RepeatedBlock { get; set; } = true;
    public bool NewApp { get; set; }
    public bool Luna { get; set; } = true;
    public bool Other { get; set; } = true;
    public bool Location { get; set; } = true;
    public bool RespectQuietHours { get; set; } = true;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class AlertPreference
{
    public Guid FamilyId { get; set; }
    public bool MutedNewApp { get; set; }
    public bool MutedRepeatedBlock { get; set; }
    public bool MutedPinOverride { get; set; }
    public bool MutedLimit { get; set; }
    public bool MutedOffline { get; set; }
    public bool MutedTampering { get; set; }
    public bool MutedChildMessage { get; set; }
    public bool MutedLocation { get; set; }
    public int QuietStartMinutes { get; set; }
    public int QuietEndMinutes { get; set; }
    public bool DailyDigest { get; set; }
    public int DigestHour { get; set; } = 18;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class ServerAdminAudit
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid? ActorParentId { get; set; }
    public string ActorEmail { get; set; } = "";
    public string Action { get; set; } = "";
    public Guid? FamilyId { get; set; }
    public string? Detail { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}


public class RemoteSession
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public Guid? RequestedByParentId { get; set; }
    public RemoteSessionKind Kind { get; set; }
    public RemoteSessionStatus Status { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime? StartedUtc { get; set; }
    public DateTime? EndedUtc { get; set; }
    public string? EndReason { get; set; }
    public bool NoticeShown { get; set; }
}


public class ChildMessage
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid? DeviceId { get; set; }
    public MessageDirection Direction { get; set; }
    public Guid? SenderParentId { get; set; }
    public string Text { get; set; } = "";
    public Guid? ClientMessageId { get; set; }
    public string? Preset { get; set; }
    public bool SpeakAloud { get; set; }
    public bool RequireAck { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime? DeliveredUtc { get; set; }
    public Guid? DeliveredByDeviceId { get; set; }
    public DateTime? SeenUtc { get; set; }
    public Guid? SeenByDeviceId { get; set; }
    public DateTime? AcknowledgedUtc { get; set; }
    public Guid? AcknowledgedByDeviceId { get; set; }
    public DateTime? ParentReadUtc { get; set; }
    public Guid? ParentDeliveredByParentId { get; set; }
    public Guid? ParentReadByParentId { get; set; }
    public DateTime? DeletedUtc { get; set; }
}

public class CameraConsent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ParentId { get; set; }
    public int Version { get; set; }
    public DateTime AcceptedUtc { get; set; } = DateTime.UtcNow;
    public string? IpAddress { get; set; }
    public string? UserAgent { get; set; }
}

public class LunaFamilySettings
{
    public Guid FamilyId { get; set; }
    public LunaSetup Setup { get; set; } = LunaSetup.A;
    public string ChatProvider { get; set; } = LunaChatProviders.OpenRouter;
    public string ChatModel { get; set; } = "";
    public string? ChatKeyProtected { get; set; }
    public string? ModerationKeyProtected { get; set; }
    public DateTime? LastTestUtc { get; set; }
    public bool? LastTestOk { get; set; }
    public string? LastTestError { get; set; }
    public int? MonthlyTokenCap { get; set; }
    public string HelplineText { get; set; } = "";
    public string StagingReplyMode { get; set; } = "";
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class ChildLunaSettings
{
    public Guid ChildId { get; set; }
    public Guid FamilyId { get; set; }
    public bool Enabled { get; set; }
    public Guid? EnabledByParentId { get; set; }
    public DateTime? EnabledUtc { get; set; }
    public DateTime? UnderThirteenAcknowledgedUtc { get; set; }
    public int DailyMessageLimit { get; set; } = 60;
    public string? ExtraInstructions { get; set; }
    public string Theme { get; set; } = LunaThemes.Night;
    public bool WebSearchEnabled { get; set; }
    public bool GamesEnabled { get; set; } = true;
    public bool AssistantEnabled { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class LunaToken
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid DeviceId { get; set; }
    public Guid ChildId { get; set; }
    public string TokenHash { get; set; } = "";
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime ExpiresUtc { get; set; }
}

public class LunaChat
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Subject { get; set; } = LunaSubjects.Curious;
    public string Title { get; set; } = "";
    public bool TitleSetByChild { get; set; }
    public bool HiddenByChild { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime LastMessageUtc { get; set; } = DateTime.UtcNow;
    public string? Summary { get; set; }
    public Guid? SummaryUpToMessageId { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class LunaMessage
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid ChatId { get; set; }
    public string Role { get; set; } = LunaChatRoles.Child;
    public string Text { get; set; } = "";
    public string ShownText { get; set; } = "";
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public LunaMessageFlag Flag { get; set; } = LunaMessageFlag.None;
    public string? FlagCategories { get; set; }
    public string? FlagScores { get; set; }
    public DateTime? ReviewedUtc { get; set; }
    public Guid? ReviewedByParentId { get; set; }
    public bool MarkedFine { get; set; }
    public int PromptTokens { get; set; }
    public int CompletionTokens { get; set; }
    public string? WebQuery { get; set; }
    public string? WebSources { get; set; }
    public int WebSearchRequests { get; set; }
}

public class LunaLearnerProfile
{
    public Guid ChildId { get; set; }
    public Guid FamilyId { get; set; }
    public string Text { get; set; } = "";
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
    public string? UpdatedBy { get; set; }
}

public class LunaUsageDay
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public DateOnly Date { get; set; }
    public int Messages { get; set; }
    public int ExtraAllowed { get; set; }
    public int PromptTokens { get; set; }
    public int CompletionTokens { get; set; }
    public int WebSearches { get; set; }
    public DateTime? CooldownUntilUtc { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

public class LunaMoreRequest
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public LunaMoreRequestStatus Status { get; set; } = LunaMoreRequestStatus.Pending;
    public int? GrantedAmount { get; set; }
    public Guid? HandledBy { get; set; }
    public DateTime? HandledUtc { get; set; }
}

public class LunaGameResult
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Game { get; set; } = "";
    public string Mode { get; set; } = "";
    public string Level { get; set; } = "";
    public string Result { get; set; } = "";
    public int Score { get; set; }
    public int DurationSeconds { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>One location fix uploaded by a phone. Coordinates are never logged.</summary>
public class LocationPoint
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string ClientId { get; set; } = "";
    public double Latitude { get; set; }
    public double Longitude { get; set; }
    public double AccuracyMeters { get; set; }
    public double? SpeedMps { get; set; }
    public int? BatteryPercent { get; set; }
    public bool? Charging { get; set; }
    public string Source { get; set; } = "unknown";
    public bool IsMock { get; set; }
    public DateTime RecordedUtc { get; set; }
    public DateTime ReceivedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>A named place for a child (Home, School...). Places are per child.</summary>
public class LocationPlace
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public string Name { get; set; } = "";
    public string Icon { get; set; } = "home";
    public double CenterLatitude { get; set; }
    public double CenterLongitude { get; set; }
    public int RadiusMeters { get; set; } = 150;
    public bool IsEnabled { get; set; } = true;
    public bool AlertOnArrive { get; set; } = true;
    public bool AlertOnLeave { get; set; } = true;
    public Guid? CreatedByParentId { get; set; }
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>An arrival or departure produced by the hysteresis detector.</summary>
public class LocationPlaceEvent
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public Guid PlaceId { get; set; }
    public string PlaceName { get; set; } = "";
    public string Kind { get; set; } = "arrived";
    public DateTime OccurredUtc { get; set; }
    public DateTime ReceivedUtc { get; set; } = DateTime.UtcNow;
    public bool AlertSent { get; set; }
}

/// <summary>Per-device location settings plus the last known point/status.</summary>
public class DeviceLocationSetting
{
    public Guid DeviceId { get; set; }
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public bool Enabled { get; set; } = true;
    public string PermissionState { get; set; } = "unknown";
    public bool LocationServiceEnabled { get; set; } = true;
    public bool IsMock { get; set; }
    public double? LastLatitude { get; set; }
    public double? LastLongitude { get; set; }
    public double? LastAccuracyMeters { get; set; }
    public double? LastSpeedMps { get; set; }
    public int? LastBatteryPercent { get; set; }
    public bool? LastCharging { get; set; }
    public string? LastSource { get; set; }
    public bool? LastIsMock { get; set; }
    public DateTime? LastRecordedUtc { get; set; }
    public DateTime? LastReceivedUtc { get; set; }
    public DateTime? StatusUtc { get; set; }
    public bool LowBatteryAlerted { get; set; }
    public string? LastAlertedIssue { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>Hysteresis memory for a device/place pair.</summary>
public class LocationPlaceState
{
    public Guid DeviceId { get; set; }
    public Guid PlaceId { get; set; }
    public Guid FamilyId { get; set; }
    public bool Inside { get; set; }
    public string? CandidateKind { get; set; }
    public int CandidateCount { get; set; }
    public DateTime? LastPointRecordedUtc { get; set; }
    public DateTime UpdatedUtc { get; set; } = DateTime.UtcNow;
}

/// <summary>A parent command to a phone (locate, live, ring) with an expiry.</summary>
public class LocationCommand
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid FamilyId { get; set; }
    public Guid ChildId { get; set; }
    public Guid DeviceId { get; set; }
    public string Kind { get; set; } = "";
    public LocationCommandStatus Status { get; set; } = LocationCommandStatus.Pending;
    public Guid? RequestedByParentId { get; set; }
    public string RequestedByName { get; set; } = "";
    public DateTime CreatedUtc { get; set; } = DateTime.UtcNow;
    public DateTime ExpiresUtc { get; set; }
    public DateTime? SentUtc { get; set; }
    public DateTime? AcceptedUtc { get; set; }
    public DateTime? CompletedUtc { get; set; }
    public string? ResultDetail { get; set; }
    public DateTime? LiveUntilUtc { get; set; }
}
