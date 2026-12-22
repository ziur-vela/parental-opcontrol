// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job35bMostUsedTests
{
    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static AlertService NewAlerts(ParentalDbContext db)
    {
        var events = new DashboardEventBus();
        var protection = new EphemeralDataProtectionProvider();
        return new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
    }

    [Fact]
    public void Android_launchers_systemui_and_own_app_are_excluded_from_per_app_lists()
    {
        Assert.True(AppUsageExclusions.IsExcluded("android:com.android.launcher3", "Launcher3"));
        Assert.True(AppUsageExclusions.IsExcluded("android:org.lineageos.trebuchet", "Trebuchet"));
        Assert.True(AppUsageExclusions.IsExcluded("android:com.android.systemui", "System UI"));
        Assert.True(AppUsageExclusions.IsExcluded("android:net.opcontrol.parental", "Parental OpControl"));
        Assert.True(AppUsageExclusions.IsExcluded("android:device", "Device"));
        Assert.False(AppUsageExclusions.IsExcluded("android:com.android.settings", "Settings"));
        Assert.False(AppUsageExclusions.IsExcluded("android:org.mozilla.firefox", "Firefox"));
    }

    [Fact]
    public void App_display_names_prefer_rule_then_inventory_then_interval_then_identity()
    {
        var installed = AppDisplayNames.FromInstalled(
        [
            new InstalledApp { Identity = "android:com.google.android.youtube", DisplayName = "YouTube" },
            new InstalledApp { Identity = "android:org.mozilla.firefox", DisplayName = "Firefox", LastSeenUtc = DateTime.UtcNow }
        ]);
        Assert.Equal("YouTube", AppDisplayNames.Resolve("android:com.google.android.youtube", null, installed));
        Assert.Equal("Rule Name", AppDisplayNames.Resolve("android:com.google.android.youtube", "Rule Name", installed));
        Assert.Equal("Interval Name", AppDisplayNames.Resolve("android:com.example.app", null, installed, ["Interval Name"]));
        Assert.Equal("android:com.example.app", AppDisplayNames.Resolve("android:com.example.app", null, installed));
    }

    [Fact]
    public async Task Usage_today_exposes_friendly_display_names_from_installed_apps()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job35b-usage-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        db.Families.Add(family);
        db.Children.Add(child);
        var start = DateTime.UtcNow.Date;
        db.UsageIntervals.AddRange(
            new UsageInterval
            {
                FamilyId = family.Id, ChildId = child.Id, DeviceId = Guid.NewGuid(),
                AppIdentity = "android:com.google.android.youtube", AppDisplayName = "",
                StartUtc = start.AddHours(1), DurationSeconds = 600, Active = true
            },
            new UsageInterval
            {
                FamilyId = family.Id, ChildId = child.Id, DeviceId = Guid.NewGuid(),
                AppIdentity = "android:org.mozilla.firefox", AppDisplayName = "Firefox interval",
                StartUtc = start.AddHours(2), DurationSeconds = 300, Active = true
            },
            new UsageInterval
            {
                FamilyId = family.Id, ChildId = child.Id, DeviceId = Guid.NewGuid(),
                AppIdentity = "android:com.example.school", AppDisplayName = "",
                StartUtc = start.AddHours(3), DurationSeconds = 120, Active = true
            });
        db.InstalledApps.Add(new InstalledApp
        {
            FamilyId = family.Id, ChildId = child.Id, DeviceId = Guid.NewGuid(),
            Identity = "android:com.google.android.youtube", DisplayName = "YouTube"
        });
        db.AppRules.Add(new AppRule
        {
            FamilyId = family.Id, ChildId = child.Id,
            AppIdentity = "android:com.example.school", DisplayName = "School"
        });
        await db.SaveChangesAsync();

        var service = new UsageService(db, NewAlerts(db));
        var rows = await service.AppUsageTodayAsync(family.Id, child.Id, TimeZoneInfo.Utc, start.AddHours(12));
        Assert.Contains(rows, r => r.Identity == "android:com.google.android.youtube" && r.DisplayName == "YouTube");
        Assert.Contains(rows, r => r.Identity == "android:org.mozilla.firefox" && r.DisplayName == "Firefox interval");
        Assert.Contains(rows, r => r.Identity == "android:com.example.school" && r.DisplayName == "School");
    }
}
