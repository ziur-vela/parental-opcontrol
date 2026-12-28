// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.Identity;
using Microsoft.AspNetCore.Identity.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Data;

public class ParentalDbContext : IdentityDbContext<ParentUser, IdentityRole<Guid>, Guid>
{
    public ParentalDbContext(DbContextOptions<ParentalDbContext> options) : base(options) { }

    public DbSet<Family> Families => Set<Family>();
    public DbSet<Child> Children => Set<Child>();
    public DbSet<Device> Devices => Set<Device>();
    public DbSet<DeviceAccount> DeviceAccounts => Set<DeviceAccount>();
    public DbSet<DeviceWarning> DeviceWarnings => Set<DeviceWarning>();
    public DbSet<DevicePowerCommand> DevicePowerCommands => Set<DevicePowerCommand>();
    public DbSet<Schedule> Schedules => Set<Schedule>();
    public DbSet<WebsiteRule> WebsiteRules => Set<WebsiteRule>();
    public DbSet<AppRule> AppRules => Set<AppRule>();
    public DbSet<ChildBrowserSetting> ChildBrowserSettings => Set<ChildBrowserSetting>();
    public DbSet<BrowserPageRule> BrowserPageRules => Set<BrowserPageRule>();
    public DbSet<RuleHistory> RuleHistory => Set<RuleHistory>();
    public DbSet<LockState> LockStates => Set<LockState>();
    public DbSet<OverrideEvent> OverrideEvents => Set<OverrideEvent>();
    public DbSet<VisitRecord> VisitRecords => Set<VisitRecord>();
    public DbSet<MutedBlockedSite> MutedBlockedSites => Set<MutedBlockedSite>();
    public DbSet<AppUsageRecord> AppUsageRecords => Set<AppUsageRecord>();
    public DbSet<EnrollmentCode> EnrollmentCodes => Set<EnrollmentCode>();
    public DbSet<ItemBonus> ItemBonuses => Set<ItemBonus>();
    public DbSet<BlockEvent> BlockEvents => Set<BlockEvent>();
    public DbSet<ScheduleRuntimeState> ScheduleRuntimeStates => Set<ScheduleRuntimeState>();
    public DbSet<ScheduleZoneRuntimeState> ScheduleZoneRuntimeStates => Set<ScheduleZoneRuntimeState>();
    public DbSet<InstalledApp> InstalledApps => Set<InstalledApp>();
    public DbSet<Category> Categories => Set<Category>();
    public DbSet<CategoryDomain> CategoryDomains => Set<CategoryDomain>();
    public DbSet<CategoryList> CategoryLists => Set<CategoryList>();
    public DbSet<ChildCategory> ChildCategories => Set<ChildCategory>();
    public DbSet<UsageInterval> UsageIntervals => Set<UsageInterval>();
    public DbSet<WebsiteUsage> WebsiteUsages => Set<WebsiteUsage>();
    public DbSet<ScreenTimeLimit> ScreenTimeLimits => Set<ScreenTimeLimit>();
    public DbSet<DeviceDailyLimit> DeviceDailyLimits => Set<DeviceDailyLimit>();
    public DbSet<DeviceTvConfig> DeviceTvConfigs => Set<DeviceTvConfig>();
    public DbSet<TvPicture> TvPictures => Set<TvPicture>();
    public DbSet<TvInstalledApp> TvInstalledApps => Set<TvInstalledApp>();
    public DbSet<Alert> Alerts => Set<Alert>();
    public DbSet<FamilySettings> FamilySettings => Set<FamilySettings>();
    public DbSet<ClientTamperEvent> ClientTamperEvents => Set<ClientTamperEvent>();
    public DbSet<InstallLink> InstallLinks => Set<InstallLink>();
    public DbSet<UnaccountedInterval> UnaccountedIntervals => Set<UnaccountedInterval>();
    public DbSet<DeviceUpdateEvent> DeviceUpdateEvents => Set<DeviceUpdateEvent>();
    public DbSet<Invitation> Invitations => Set<Invitation>();
    public DbSet<ServerSettings> ServerSettings => Set<ServerSettings>();
    public DbSet<AlertPreference> AlertPreferences => Set<AlertPreference>();
    public DbSet<ServerAdminAudit> ServerAdminAudits => Set<ServerAdminAudit>();
    public DbSet<RemoteSession> RemoteSessions => Set<RemoteSession>();
    public DbSet<CameraConsent> CameraConsents => Set<CameraConsent>();
    public DbSet<ChildMessage> ChildMessages => Set<ChildMessage>();
    public DbSet<PushSubscription> PushSubscriptions => Set<PushSubscription>();
    public DbSet<PushPreference> PushPreferences => Set<PushPreference>();
    public DbSet<LunaFamilySettings> LunaFamilySettings => Set<LunaFamilySettings>();
    public DbSet<ChildLunaSettings> ChildLunaSettings => Set<ChildLunaSettings>();
    public DbSet<LunaToken> LunaTokens => Set<LunaToken>();
    public DbSet<LunaChat> LunaChats => Set<LunaChat>();
    public DbSet<LunaMessage> LunaMessages => Set<LunaMessage>();
    public DbSet<LunaLearnerProfile> LunaLearnerProfiles => Set<LunaLearnerProfile>();
    public DbSet<LunaUsageDay> LunaUsageDays => Set<LunaUsageDay>();
    public DbSet<LunaMoreRequest> LunaMoreRequests => Set<LunaMoreRequest>();
    public DbSet<LunaGameResult> LunaGameResults => Set<LunaGameResult>();
    public DbSet<LocationPoint> LocationPoints => Set<LocationPoint>();
    public DbSet<LocationPlace> LocationPlaces => Set<LocationPlace>();
    public DbSet<LocationPlaceEvent> LocationPlaceEvents => Set<LocationPlaceEvent>();
    public DbSet<DeviceLocationSetting> DeviceLocationSettings => Set<DeviceLocationSetting>();
    public DbSet<LocationPlaceState> LocationPlaceStates => Set<LocationPlaceState>();
    public DbSet<LocationCommand> LocationCommands => Set<LocationCommand>();

    protected override void OnModelCreating(ModelBuilder builder)
    {
        base.OnModelCreating(builder);

        builder.Entity<Family>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Name).HasMaxLength(120).IsRequired();
            e.Property(x => x.Status).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.DefaultLanguage).HasMaxLength(16).HasDefaultValue("en");
        });

        builder.Entity<ParentUser>(e =>
        {
            e.Property(x => x.DisplayName).HasMaxLength(120).IsRequired();
            e.Property(x => x.RoleInFamily).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Permissions).HasConversion<int>();
            e.Property(x => x.EnterToSend).HasDefaultValue(true);
            e.Property(x => x.PreferredLanguage).HasMaxLength(16);
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => x.IsServerAdmin);
            e.HasOne(x => x.Family).WithMany(x => x.Parents).HasForeignKey(x => x.FamilyId).OnDelete(DeleteBehavior.Restrict);
        });

        builder.Entity<Child>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Name).HasMaxLength(120).IsRequired();
            e.HasIndex(x => x.FamilyId);
            e.HasOne(x => x.Family).WithMany(x => x.Children).HasForeignKey(x => x.FamilyId).OnDelete(DeleteBehavior.Cascade);
            e.HasOne(x => x.LockState).WithOne(x => x.Child).HasForeignKey<LockState>(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<Device>(e =>
        {
            e.Property(x => x.OwnPinHash).HasMaxLength(256);
            e.HasKey(x => x.Id);
            e.Property(x => x.Name).HasMaxLength(120).IsRequired();
            e.Property(x => x.Platform).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.OsVersion).HasMaxLength(120);
            e.Property(x => x.TimeZoneId).HasMaxLength(80).IsRequired();
            e.Property(x => x.ReportedTimeZoneId).HasMaxLength(80);
            e.Property(x => x.TimeZoneOverrideId).HasMaxLength(80);
            e.Property(x => x.CameraNoticeEnabled).HasDefaultValue(true);
            e.Property(x => x.NotifyOffline).HasDefaultValue(true);
            e.Property(x => x.NotifyOnline).HasDefaultValue(false);
            e.Property(x => x.ForceStopBlockedApps).HasDefaultValue(true);
            e.Property(x => x.TimerPillOnPhones).HasMaxLength(16).HasDefaultValue(TimerPillPolicies.On);
            e.Property(x => x.UsesOwnDailyLimit).HasDefaultValue(false);
            e.Property(x => x.ClientLanguage).HasMaxLength(16);
            e.Property(x => x.CredentialHash).HasMaxLength(64);
            e.Property(x => x.ClientVersion).HasMaxLength(40);
            e.Property(x => x.PreviousClientVersion).HasMaxLength(40);
            e.Property(x => x.UpdateTargetVersion).HasMaxLength(40);
            e.Property(x => x.UpdateStatus).HasMaxLength(40);
            e.Property(x => x.MetricsBatteryState).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.MetricsConnectionType).HasMaxLength(16);
            e.Property(x => x.MetricsCpuSource).HasMaxLength(16);
            e.Property(x => x.MetricsTemperatureSource).HasMaxLength(16);
            e.Property(x => x.AdBlocksDate).HasMaxLength(10);
            e.Property(x => x.DeviceLockKind).HasMaxLength(16);
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
            e.HasIndex(x => new { x.DeviceLockActive, x.DeviceLockUntilUtc });
            e.HasIndex(x => x.CredentialHash).IsUnique();
            e.HasOne(x => x.Child).WithMany(x => x.Devices).HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<DeviceAccount>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.OsAccountName).HasMaxLength(120).IsRequired();
            e.Property(x => x.DisplayName).HasMaxLength(120);
            e.HasIndex(x => new { x.DeviceId, x.OsAccountName }).IsUnique();
            e.HasOne(x => x.Device).WithMany(x => x.Accounts).HasForeignKey(x => x.DeviceId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<DevicePowerCommand>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Action).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Status).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.RequestedByName).HasMaxLength(120).IsRequired();
            e.Property(x => x.CancelledByName).HasMaxLength(120);
            e.Property(x => x.ResultDetail).HasMaxLength(500);
            e.HasIndex(x => new { x.DeviceId, x.CreatedUtc });
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
            e.HasIndex(x => new { x.Status, x.RunAtUtc });
        });

        builder.Entity<DeviceWarning>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasConversion<string>().HasMaxLength(16);
            e.HasIndex(x => new { x.DeviceId, x.StartedUtc });
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.StartedUtc });
            e.HasIndex(x => new { x.DeviceId, x.Kind, x.EndedUtc });
        });

        builder.Entity<Schedule>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Name).HasMaxLength(120).IsRequired();
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => x.ChildId);
            e.HasOne(x => x.Child).WithMany(x => x.Schedules).HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<WebsiteRule>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Domain).HasMaxLength(255).IsRequired();
            e.Property(x => x.Mode).HasConversion<string>().HasMaxLength(16);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.Domain });
            e.HasOne(x => x.Child).WithMany(x => x.WebsiteRules).HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
            e.HasOne(x => x.Schedule).WithMany().HasForeignKey(x => x.ScheduleId).OnDelete(DeleteBehavior.SetNull);
        });

        builder.Entity<AppRule>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.AppIdentity).HasMaxLength(255).IsRequired();
            e.Property(x => x.DisplayName).HasMaxLength(255).IsRequired();
            e.Property(x => x.Publisher).HasMaxLength(255);
            e.Property(x => x.Mode).HasConversion<string>().HasMaxLength(16);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.AppIdentity });
            e.HasOne(x => x.Child).WithMany(x => x.AppRules).HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
            e.HasOne(x => x.Schedule).WithMany().HasForeignKey(x => x.ScheduleId).OnDelete(DeleteBehavior.SetNull);
        });

        builder.Entity<ChildBrowserSetting>(e =>
        {
            e.HasKey(x => x.ChildId);
            e.Property(x => x.BlockYouTubeShorts).HasDefaultValue(false);
            e.HasIndex(x => x.FamilyId);
            e.HasOne<Child>().WithMany().HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<BrowserPageRule>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Host).HasMaxLength(255).IsRequired();
            e.Property(x => x.Path).HasMaxLength(BrowserPolicyRules.MaxRuleLength);
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
            e.HasIndex(x => new { x.ChildId, x.Host, x.Path }).IsUnique();
            e.HasOne<Child>().WithMany().HasForeignKey(x => x.ChildId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<RuleHistory>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.RuleType).HasMaxLength(16).IsRequired();
            e.Property(x => x.Identity).HasMaxLength(255).IsRequired();
            e.Property(x => x.DisplayName).HasMaxLength(255).IsRequired();
            e.Property(x => x.Action).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Mode).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Note).HasMaxLength(500);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.ChangedUtc });
            e.HasIndex(x => new { x.ChildId, x.RuleType, x.Identity, x.ChangedUtc });
        });

        builder.Entity<LockState>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.OverridePinHash).HasMaxLength(256);
            e.HasIndex(x => x.ChildId).IsUnique();
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<OverrideEvent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Option).HasMaxLength(40).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
        });

        builder.Entity<VisitRecord>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Domain).HasMaxLength(255).IsRequired();
            e.Property(x => x.Host).HasMaxLength(255);
            e.Property(x => x.BlockReason).HasMaxLength(120);
            e.Property(x => x.Lookups).HasDefaultValue(1);
            e.Property(x => x.Background).HasDefaultValue(false);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.VisitedUtc });
            e.HasIndex(x => new { x.DeviceId, x.VisitedUtc });
            e.HasIndex(x => new { x.ChildId, x.Blocked, x.VisitedUtc });
        });

        builder.Entity<MutedBlockedSite>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Domain).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.Domain }).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
        });

        builder.Entity<ItemBonus>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.RuleType).HasMaxLength(16).IsRequired();
            e.Property(x => x.Identity).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.UntilUtc });
            e.HasIndex(x => new { x.ChildId, x.RuleType, x.Identity });
        });

        builder.Entity<ScheduleRuntimeState>(e =>
        {
            e.HasKey(x => x.ChildId);
            e.Property(x => x.ActiveScheduleName).HasMaxLength(120);
        });

        builder.Entity<ScheduleZoneRuntimeState>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.TimeZoneId).HasMaxLength(80).IsRequired();
            e.Property(x => x.ActiveScheduleName).HasMaxLength(120);
            e.HasIndex(x => new { x.ChildId, x.TimeZoneId }).IsUnique();
        });

        builder.Entity<BlockEvent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.RuleType).HasMaxLength(16).IsRequired();
            e.Property(x => x.Identity).HasMaxLength(255).IsRequired();
            e.Property(x => x.DisplayName).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.OccurredUtc });
        });

        builder.Entity<InstalledApp>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Identity).HasMaxLength(255).IsRequired();
            e.Property(x => x.DisplayName).HasMaxLength(255).IsRequired();
            e.Property(x => x.Publisher).HasMaxLength(255);
            e.Property(x => x.Path).HasMaxLength(1024);
            e.Property(x => x.Source).HasMaxLength(16).IsRequired();
            e.Property(x => x.Version).HasMaxLength(80);
            e.Property(x => x.IconPngBase64).HasMaxLength(32768);
            e.HasIndex(x => new { x.DeviceId, x.Identity }).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.RemovedUtc });
            e.HasIndex(x => new { x.ChildId, x.IsNew });
        });

        builder.Entity<Category>(e =>
        {
            e.HasKey(x => x.Key);
            e.Property(x => x.Key).HasMaxLength(32);
            e.Property(x => x.Name).HasMaxLength(80).IsRequired();
            e.Property(x => x.SourceUrl).HasMaxLength(512);
            e.Property(x => x.LastError).HasMaxLength(500);
        });

        builder.Entity<CategoryDomain>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.CategoryKey).HasMaxLength(32).IsRequired();
            e.Property(x => x.Domain).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.CategoryKey, x.Domain }).IsUnique();
            e.HasIndex(x => new { x.CategoryKey, x.AddedVersion });
            e.HasIndex(x => new { x.CategoryKey, x.RemovedVersion });
            e.HasOne(x => x.Category).WithMany(x => x.Domains).HasForeignKey(x => x.CategoryKey).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<CategoryList>(e =>
        {
            e.HasKey(x => x.CategoryKey);
            e.Property(x => x.CategoryKey).HasMaxLength(32);
            e.HasOne(x => x.Category).WithOne().HasForeignKey<CategoryList>(x => x.CategoryKey).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<ChildCategory>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.CategoryKey).HasMaxLength(32).IsRequired();
            e.HasIndex(x => new { x.ChildId, x.CategoryKey }).IsUnique();
        });

        builder.Entity<AppUsageRecord>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.AppIdentity).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.StartedUtc });
            e.HasIndex(x => new { x.DeviceId, x.StartedUtc });
        });

        builder.Entity<EnrollmentCode>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.CodeHash).HasMaxLength(64).IsRequired();
            e.HasIndex(x => x.CodeHash).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
        });

        builder.Entity<UsageInterval>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.AppIdentity).HasMaxLength(255).IsRequired();
            e.Property(x => x.AppDisplayName).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.StartUtc });
            e.HasIndex(x => new { x.DeviceId, x.StartUtc });
            e.HasIndex(x => new { x.ChildId, x.Active, x.StartUtc });
        });

        builder.Entity<WebsiteUsage>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Domain).HasMaxLength(255).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.StartUtc });
            e.HasIndex(x => new { x.DeviceId, x.StartUtc });
        });

        builder.Entity<ScreenTimeLimit>(e =>
        {
            e.HasKey(x => x.Id);
            e.HasIndex(x => x.ChildId).IsUnique();
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<DeviceDailyLimit>(e =>
        {
            e.HasKey(x => x.DeviceId);
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
            e.HasOne<Device>().WithOne().HasForeignKey<DeviceDailyLimit>(x => x.DeviceId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<DeviceTvConfig>(e =>
        {
            e.HasKey(x => x.DeviceId);
            e.Property(x => x.ConfigJson).IsRequired();
            e.Property(x => x.UpdatedBy).HasMaxLength(120);
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<TvPicture>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasMaxLength(16);
            e.Property(x => x.Hash).HasMaxLength(64).IsRequired();
            e.HasIndex(x => new { x.DeviceId, x.Hash }).IsUnique();
            e.HasIndex(x => x.FamilyId);
            e.HasOne<Device>().WithMany().HasForeignKey(x => x.DeviceId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<TvInstalledApp>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.PackageName).HasMaxLength(128).IsRequired();
            e.Property(x => x.Label).HasMaxLength(120).IsRequired();
            e.Property(x => x.Version).HasMaxLength(80);
            e.Property(x => x.BannerHash).HasMaxLength(64);
            e.HasIndex(x => new { x.DeviceId, x.PackageName }).IsUnique();
            e.HasIndex(x => x.FamilyId);
            e.HasOne<Device>().WithMany().HasForeignKey(x => x.DeviceId).OnDelete(DeleteBehavior.Cascade);
        });

        builder.Entity<Alert>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Type).HasMaxLength(40).IsRequired();
            e.Property(x => x.Title).HasMaxLength(200).IsRequired();
            e.Property(x => x.Detail).HasMaxLength(500).IsRequired();
            e.Property(x => x.TitleKey).HasMaxLength(80);
            e.Property(x => x.DetailKey).HasMaxLength(80);
            e.Property(x => x.ArgsJson).HasMaxLength(1000);
            e.HasIndex(x => new { x.FamilyId, x.CreatedUtc });
            e.HasIndex(x => new { x.ChildId, x.ReadUtc });
            e.HasIndex(x => new { x.ChildId, x.Type, x.CreatedUtc });
            e.HasIndex(x => x.EmailedUtc);
            e.HasIndex(x => x.NextEmailAttemptUtc);
        });

        builder.Entity<FamilySettings>(e =>
        {
            e.HasKey(x => x.FamilyId);
            e.Property(x => x.SmtpHost).HasMaxLength(255);
            e.Property(x => x.SmtpUsername).HasMaxLength(255);
            e.Property(x => x.SmtpPasswordProtected).HasMaxLength(1024);
            e.Property(x => x.FromAddress).HasMaxLength(255);
            e.Property(x => x.NoticeText).HasMaxLength(80).IsRequired().HasDefaultValue("Parent's watching you");
            e.Property(x => x.TimeZoneId).HasMaxLength(80);
            e.Property(x => x.RepeatedBlockAlertHours).HasDefaultValue(6);
            e.Property(x => x.AlertOnDeviceWarnings).HasDefaultValue(false);
        });

        builder.Entity<ClientTamperEvent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasMaxLength(40).IsRequired();
            e.Property(x => x.Detail).HasMaxLength(500);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.OccurredUtc });
        });

        builder.Entity<InstallLink>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Platform).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.TokenHash).HasMaxLength(64).IsRequired();
            e.Property(x => x.CodeHash).HasMaxLength(64).IsRequired();
            e.Property(x => x.CodeProtected).HasMaxLength(512).IsRequired();
            e.HasIndex(x => x.TokenHash).IsUnique();
            e.HasIndex(x => x.CodeHash);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
        });

        builder.Entity<UnaccountedInterval>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Reason).HasMaxLength(80).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.StartUtc });
            e.HasIndex(x => new { x.DeviceId, x.StartUtc });
        });

        builder.Entity<DeviceUpdateEvent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.FromVersion).HasMaxLength(40).IsRequired();
            e.Property(x => x.ToVersion).HasMaxLength(40).IsRequired();
            e.Property(x => x.Status).HasMaxLength(40).IsRequired();
            e.Property(x => x.Detail).HasMaxLength(500);
            e.HasIndex(x => new { x.DeviceId, x.CreatedUtc });
        });

        builder.Entity<Invitation>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.FamilyName).HasMaxLength(120);
            e.Property(x => x.Email).HasMaxLength(255);
            e.Property(x => x.Permissions).HasConversion<int>();
            e.Property(x => x.TokenHash).HasMaxLength(64).IsRequired();
            e.Property(x => x.TokenProtected).HasMaxLength(1024).IsRequired();
            e.HasIndex(x => x.TokenHash).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.Kind, x.CreatedUtc });
            e.HasIndex(x => new { x.Email, x.UsedUtc });
        });

        builder.Entity<ServerSettings>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.SmtpHost).HasMaxLength(255);
            e.Property(x => x.SmtpUsername).HasMaxLength(255);
            e.Property(x => x.SmtpPasswordProtected).HasMaxLength(1024);
            e.Property(x => x.FromAddress).HasMaxLength(255);
            e.Property(x => x.FromName).HasMaxLength(120);
            e.Property(x => x.PublicBaseUrl).HasMaxLength(500);
            e.Property(x => x.LatestVersion).HasMaxLength(50);
            e.Property(x => x.LatestReleaseUrl).HasMaxLength(500);
            e.Property(x => x.LatestManifestUrl).HasMaxLength(500);
            e.Property(x => x.LastNotifiedVersion).HasMaxLength(50);
            e.Property(x => x.VapidPublicKey).HasMaxLength(200);
            e.Property(x => x.VapidPrivateKeyProtected).HasMaxLength(1024);
        });

        builder.Entity<PushSubscription>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Endpoint).HasMaxLength(1000);
            e.Property(x => x.P256dh).HasMaxLength(200);
            e.Property(x => x.Auth).HasMaxLength(100);
            e.Property(x => x.DeviceLabel).HasMaxLength(200);
            e.Property(x => x.LastError).HasMaxLength(500);
            e.HasIndex(x => x.Endpoint).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.ParentId });
        });

        builder.Entity<PushPreference>(e =>
        {
            e.HasKey(x => x.ParentId);
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<AlertPreference>(e =>
        {
            e.HasKey(x => x.FamilyId);
        });

        builder.Entity<ServerAdminAudit>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.ActorEmail).HasMaxLength(255).IsRequired();
            e.Property(x => x.Action).HasMaxLength(80).IsRequired();
            e.Property(x => x.Detail).HasMaxLength(1000);
            e.HasIndex(x => x.CreatedUtc);
        });

        builder.Entity<CameraConsent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.IpAddress).HasMaxLength(64);
            e.Property(x => x.UserAgent).HasMaxLength(512);
            e.HasIndex(x => new { x.ParentId, x.Version }).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.AcceptedUtc });
        });

        builder.Entity<RemoteSession>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Status).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.EndReason).HasMaxLength(80);
            e.HasIndex(x => new { x.FamilyId, x.CreatedUtc });
            e.HasIndex(x => new { x.DeviceId, x.Status });
            e.HasIndex(x => new { x.ChildId, x.CreatedUtc });
        });

        builder.Entity<ChildMessage>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Direction).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.Text).HasMaxLength(500).IsRequired();
            e.Property(x => x.Preset).HasMaxLength(40);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
            e.HasIndex(x => new { x.ChildId, x.Direction, x.CreatedUtc });
            e.HasIndex(x => new { x.ChildId, x.ParentReadUtc });
            e.HasIndex(x => new { x.DeviceId, x.Direction, x.DeliveredUtc });
            e.HasIndex(x => new { x.DeviceId, x.ClientMessageId }).IsUnique()
                .HasFilter("\"ClientMessageId\" IS NOT NULL");
        });

        builder.Entity<LunaFamilySettings>(e =>
        {
            e.HasKey(x => x.FamilyId);
            e.Property(x => x.Setup).HasConversion<string>().HasMaxLength(8);
            e.Property(x => x.ChatProvider).HasMaxLength(24).IsRequired();
            e.Property(x => x.ChatModel).HasMaxLength(160).IsRequired();
            e.Property(x => x.ChatKeyProtected).HasMaxLength(2048);
            e.Property(x => x.ModerationKeyProtected).HasMaxLength(2048);
            e.Property(x => x.LastTestError).HasMaxLength(500);
            e.Property(x => x.HelplineText).HasMaxLength(500).IsRequired();
            e.Property(x => x.StagingReplyMode).HasMaxLength(16).IsRequired().HasDefaultValue("");
            e.HasIndex(x => x.LastTestOk);
        });

        builder.Entity<ChildLunaSettings>(e =>
        {
            e.HasKey(x => x.ChildId);
            e.Property(x => x.ExtraInstructions).HasMaxLength(1000);
            e.Property(x => x.Theme).HasMaxLength(8).IsRequired();
            e.Property(x => x.AssistantEnabled).HasDefaultValue(false);
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => x.Enabled);
        });

        builder.Entity<LunaToken>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.TokenHash).HasMaxLength(64).IsRequired();
            e.HasIndex(x => x.TokenHash).IsUnique();
            e.HasIndex(x => x.ExpiresUtc);
            e.HasIndex(x => new { x.DeviceId, x.ChildId });
        });

        builder.Entity<LunaChat>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Subject).HasMaxLength(20).IsRequired();
            e.Property(x => x.Title).HasMaxLength(80).IsRequired();
            e.Property(x => x.Summary).HasMaxLength(4000);
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.LastMessageUtc });
            e.HasIndex(x => new { x.ChildId, x.HiddenByChild, x.LastMessageUtc });
            e.HasIndex(x => new { x.DeviceId, x.CreatedUtc });
        });

        builder.Entity<LunaMessage>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Role).HasMaxLength(8).IsRequired();
            e.Property(x => x.Text).HasMaxLength(8000).IsRequired();
            e.Property(x => x.ShownText).HasMaxLength(8000).IsRequired();
            e.Property(x => x.Flag).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.FlagCategories).HasMaxLength(500);
            e.Property(x => x.FlagScores).HasMaxLength(1000);
            e.HasIndex(x => new { x.ChatId, x.CreatedUtc });
            e.HasIndex(x => new { x.ChildId, x.Flag, x.CreatedUtc });
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
        });

        builder.Entity<LunaLearnerProfile>(e =>
        {
            e.HasKey(x => x.ChildId);
            e.Property(x => x.Text).HasMaxLength(4000).IsRequired();
            e.Property(x => x.UpdatedBy).HasMaxLength(80);
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<LunaUsageDay>(e =>
        {
            e.HasKey(x => x.Id);
            e.HasIndex(x => new { x.ChildId, x.Date }).IsUnique();
            e.HasIndex(x => new { x.FamilyId, x.Date });
        });

        builder.Entity<LunaMoreRequest>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Status).HasConversion<string>().HasMaxLength(16);
            e.HasIndex(x => new { x.ChildId, x.Status, x.CreatedUtc });
            e.HasIndex(x => new { x.FamilyId, x.CreatedUtc });
        });

        builder.Entity<LunaGameResult>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Game).HasMaxLength(32).IsRequired();
            e.Property(x => x.Mode).HasMaxLength(24).IsRequired();
            e.Property(x => x.Level).HasMaxLength(16).IsRequired();
            e.Property(x => x.Result).HasMaxLength(16).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.CreatedUtc });
        });

        builder.Entity<FamilySettings>(e =>
        {
            e.Property(x => x.LocationHistoryDays).HasDefaultValue(30);
        });

        builder.Entity<AlertPreference>(e =>
        {
            e.Property(x => x.MutedLocation).HasDefaultValue(false);
        });

        builder.Entity<ServerSettings>(e =>
        {
            e.Property(x => x.LocationMapStyleDarkUrl).HasMaxLength(500);
            e.Property(x => x.LocationMapStyleLightUrl).HasMaxLength(500);
        });

        builder.Entity<PushPreference>(e =>
        {
            e.Property(x => x.Location).HasDefaultValue(true);
        });

        builder.Entity<LocationPoint>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.ClientId).HasMaxLength(80).IsRequired();
            e.Property(x => x.Source).HasMaxLength(16).IsRequired();
            e.HasIndex(x => new { x.DeviceId, x.ClientId }).IsUnique();
            e.HasIndex(x => new { x.DeviceId, x.RecordedUtc });
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.RecordedUtc });
            e.HasIndex(x => new { x.ReceivedUtc });
        });

        builder.Entity<LocationPlace>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Name).HasMaxLength(80).IsRequired();
            e.Property(x => x.Icon).HasMaxLength(24).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId });
        });

        builder.Entity<LocationPlaceEvent>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.PlaceName).HasMaxLength(80).IsRequired();
            e.Property(x => x.Kind).HasMaxLength(16).IsRequired();
            e.HasIndex(x => new { x.FamilyId, x.ChildId, x.OccurredUtc });
            e.HasIndex(x => new { x.DeviceId, x.OccurredUtc });
        });

        builder.Entity<DeviceLocationSetting>(e =>
        {
            e.HasKey(x => x.DeviceId);
            e.Property(x => x.PermissionState).HasMaxLength(24).IsRequired();
            e.Property(x => x.LastSource).HasMaxLength(16);
            e.Property(x => x.LastAlertedIssue).HasMaxLength(24);
            e.HasIndex(x => x.FamilyId);
            e.HasIndex(x => x.ChildId);
        });

        builder.Entity<LocationPlaceState>(e =>
        {
            e.HasKey(x => new { x.DeviceId, x.PlaceId });
            e.Property(x => x.CandidateKind).HasMaxLength(16);
            e.HasIndex(x => x.FamilyId);
        });

        builder.Entity<LocationCommand>(e =>
        {
            e.HasKey(x => x.Id);
            e.Property(x => x.Kind).HasMaxLength(24).IsRequired();
            e.Property(x => x.Status).HasConversion<string>().HasMaxLength(16);
            e.Property(x => x.RequestedByName).HasMaxLength(120);
            e.Property(x => x.ResultDetail).HasMaxLength(300);
            e.HasIndex(x => new { x.DeviceId, x.Status, x.ExpiresUtc });
            e.HasIndex(x => new { x.FamilyId, x.CreatedUtc });
        });
    }
}
