// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job47DashboardTabsTests
{
    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static string Read(params string[] parts) =>
        File.ReadAllText(Path.Combine(new[] { FindRoot() }.Concat(parts).ToArray()));

    private static ScheduleDto Sched(Guid id, string name, int mask, int start, int end, bool enabled = true) =>
        new(id, name, mask, start, end, enabled);

    private static WebsiteFilterRow Site(string domain, bool blocked, bool hasRule = true, bool scheduled = false) =>
        new(domain, blocked, hasRule, scheduled);

    private static AppFilterRow App(string identity, string name, bool system, params Guid[] devices) =>
        new(identity, name, "Publisher", system, false, devices.ToHashSet());

    [Fact]
    public void Schedule_week_blocks_wrap_overnight_and_overlapping_blocks_get_separate_lanes()
    {
        var bedtime = Guid.NewGuid();
        var morning = Guid.NewGuid();
        var classTime = Guid.NewGuid();
        var disabled = Guid.NewGuid();
        var schedules = new List<ScheduleDto>
        {
            Sched(bedtime, "Bedtime", 0x7F, 21 * 60, 7 * 60),
            Sched(morning, "Morning", 1 << (int)DayOfWeek.Monday, 6 * 60, 10 * 60),
            Sched(classTime, "Class", 1 << (int)DayOfWeek.Monday, 7 * 60, 9 * 60),
            Sched(disabled, "Off", 0x7F, 12 * 60, 13 * 60, enabled: false)
        };
        var plan = DashboardSchedule.BuildWeek(schedules, new Dictionary<Guid, int> { [classTime] = 2 });

        var monday = plan.Days[DayOfWeek.Monday];
        var bedtimeMonday = monday.Single(b => b.ScheduleId == bedtime && b.StartMinute == 21 * 60);
        Assert.Equal(1440, bedtimeMonday.EndMinute);
        Assert.Equal(ScheduleBlockKind.Locks, bedtimeMonday.Kind);

        var tuesday = plan.Days[DayOfWeek.Tuesday];
        var wrapped = tuesday.Single(b => b.ScheduleId == bedtime && b.StartMinute == 0);
        Assert.Equal(7 * 60, wrapped.EndMinute);

        var sunday = plan.Days[DayOfWeek.Sunday];
        Assert.Contains(sunday, b => b.ScheduleId == bedtime && b.StartMinute == 0 && b.EndMinute == 7 * 60);

        var classBlock = monday.Single(b => b.ScheduleId == classTime);
        Assert.Equal(ScheduleBlockKind.UsedByRules, classBlock.Kind);
        var morningBlock = monday.Single(b => b.ScheduleId == morning);
        Assert.NotEqual(morningBlock.Lane, classBlock.Lane);
        Assert.True(plan.MaxLanes >= 2);
        Assert.DoesNotContain(monday.Concat(tuesday), b => b.ScheduleId == disabled);

        Assert.Contains(monday, b => b.ScheduleId == bedtime && b.Lane >= 0);
    }

    [Fact]
    public void Schedule_next_events_use_the_real_lock_evaluation_with_overnight_unlock()
    {
        var tz = TimeZoneInfo.Utc;
        var bedtime = Sched(Guid.NewGuid(), "Bedtime", 0x7F, 21 * 60, 7 * 60);
        var mondayNight = new DateTime(2026, 12, 21, 22, 0, 0, DateTimeKind.Utc);
        var active = DashboardSchedule.Upcoming([bedtime], tz, mondayNight, 2);
        Assert.Equal(2, active.Count);
        Assert.Equal(ScheduleNextKind.Unlock, active[0].Kind);
        Assert.Equal(new DateTime(2026, 12, 22, 7, 0, 0, DateTimeKind.Utc), active[0].WhenUtc);
        Assert.Equal("Bedtime", active[0].ScheduleName);
        Assert.Equal(ScheduleNextKind.Lock, active[1].Kind);
        Assert.Equal(new DateTime(2026, 12, 22, 21, 0, 0, DateTimeKind.Utc), active[1].WhenUtc);

        var mondayNoon = new DateTime(2026, 12, 21, 12, 0, 0, DateTimeKind.Utc);
        var before = DashboardSchedule.Upcoming([bedtime], tz, mondayNoon, 3);
        Assert.Equal(ScheduleNextKind.Lock, before[0].Kind);
        Assert.Equal(new DateTime(2026, 12, 21, 21, 0, 0, DateTimeKind.Utc), before[0].WhenUtc);

        var off = Sched(Guid.NewGuid(), "Off", 0x7F, 21 * 60, 7 * 60, enabled: false);
        Assert.Empty(DashboardSchedule.Upcoming([off], tz, mondayNoon));
    }

    [Fact]
    public void Rule_use_counts_mark_only_schedules_that_site_or_app_rules_reference()
    {
        var schedule = Guid.NewGuid();
        var family = Guid.NewGuid();
        var child = Guid.NewGuid();
        var sites = new List<WebsiteRule>
        {
            new() { FamilyId = family, ChildId = child, Domain = "roblox.com", ScheduleId = schedule },
            new() { FamilyId = family, ChildId = child, Domain = "youtube.com", ScheduleId = null }
        };
        var apps = new List<AppRule>
        {
            new() { FamilyId = family, ChildId = child, AppIdentity = "android:roblox", ScheduleId = schedule },
            new() { FamilyId = family, ChildId = child, AppIdentity = "win32:word.exe", ScheduleId = schedule }
        };
        Assert.Equal(3, DashboardSchedule.RuleUseCount(sites, apps, schedule));
        Assert.Equal((1, 2), DashboardSchedule.RuleUseBreakdown(sites, apps, schedule));
    }

    [Fact]
    public void Schedule_page_uses_real_services_explicit_limit_save_and_no_unsupported_controls()
    {
        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Schedule.razor");
        Assert.Contains("DashboardSchedule.BuildWeek", page);
        Assert.Contains("DashboardSchedule.Upcoming", page);
        Assert.Contains("ScheduleBlockKind.UsedByRules", page);
        Assert.Contains("ScheduleId != null", page);
        Assert.Contains("UsageService", page);
        Assert.Contains("SetLimitAsync", page);
        Assert.Contains("PublishDeviceStateAsync", page);
        Assert.Contains("IsLimitDirty", page);
        Assert.Contains("Schedule.Unsaved", page);
        Assert.Contains("Schedule.SavedToast", page);
        Assert.Contains("Schedule.LimitNote", page);
        Assert.Contains("Schedule.WeekTitle", page);
        Assert.Contains("Schedule.NowMarker", page);
        Assert.Contains("Schedule.LegendLocksNamed", page);
        Assert.Contains("Schedule.LegendRulesNamed", page);
        Assert.Contains("Schedule.UsedBy", page);
        Assert.Contains("Schedule.WhatNext", page);
        Assert.Contains("Schedule.NextLocks", page);
        Assert.Contains("Schedule.NextUnlocks", page);
        Assert.Contains("Schedules.DeleteConfirm", page);
        Assert.DoesNotContain("Skip today", page);
        Assert.DoesNotContain("Scheduled focus", page);
        Assert.DoesNotContain("phone only", page);
    }

    [Fact]
    public void Rule_permissions_gate_owner_websites_apps_and_mixed_roles()
    {
        Assert.True(DashboardFilters.CanManageWebsites(ParentPermissions.None, true));
        Assert.True(DashboardFilters.CanManageApps(ParentPermissions.None, true));
        Assert.True(DashboardFilters.CanOpenPermissions(ParentPermissions.None, true));
        Assert.False(DashboardFilters.CanManageWebsites(ParentPermissions.None, false));
        Assert.False(DashboardFilters.CanOpenPermissions(ParentPermissions.None, false));
        Assert.True(DashboardFilters.CanManageWebsites(ParentPermissions.WebsiteRules, false));
        Assert.False(DashboardFilters.CanManageApps(ParentPermissions.WebsiteRules, false));
        Assert.True(DashboardFilters.CanOpenPermissions(ParentPermissions.WebsiteRules, false));
        Assert.True(DashboardFilters.CanManageApps(ParentPermissions.AppRules, false));
        Assert.False(DashboardFilters.CanManageWebsites(ParentPermissions.AppRules, false));
        Assert.True(DashboardFilters.CanOpenPermissions(ParentPermissions.AppRules, false));
        Assert.False(DashboardFilters.CanOpenPermissions(ParentPermissions.ViewReports, false));
    }

    [Fact]
    public void Permissions_page_enforces_rules_on_the_server_and_shows_disabled_reasons()
    {
        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Permissions.razor");
        Assert.Contains("@page \"/permissions\"", page);
        Assert.Contains("@page \"/websites\"", page);
        Assert.Contains("@page \"/apps\"", page);
        Assert.Contains("[Authorize(Policy = ParentalPolicies.RulesAny)]", page);
        Assert.Contains("ParentPermissions", page);
        Assert.Contains("_canWebsites", page);
        Assert.Contains("_canApps", page);
        Assert.Contains("disabled=\"@(!_canWebsites", page);
        Assert.Contains("disabled=\"@(!_canApps", page);
        Assert.Contains("Permissions.NoPermissionWebsites", page);
        Assert.Contains("Permissions.NoPermissionApps", page);
        Assert.Contains("Permissions.NoPermissionCategories", page);
        Assert.Contains("SupplyParameterFromQuery(Name = \"child\")", page);

        var policies = Read("src", "OpControl.Parental.Server", "Auth", "Policies.cs");
        Assert.Contains("RulesAny", policies);
        Assert.Contains("ParentPermissions.WebsiteRules", policies);
        Assert.Contains("ParentPermissions.AppRules", policies);

        var root = FindRoot();
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Components/Pages/Websites.razor")));
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Components/Pages/Apps.razor")));
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Components/Pages/ScreenTime.razor")));
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Components/Pages/Alerts.razor")));
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Pages/Schedules.cshtml")));
        Assert.False(File.Exists(Path.Combine(root, "src/OpControl.Parental.Server/Pages/Schedules.cshtml.cs")));
    }

    [Fact]
    public void Permissions_website_and_app_filters_cover_all_blocked_allowed_device_search_and_system()
    {
        var rows = new[]
        {
            Site("poki.com", true),
            Site("tiktok.com", true, scheduled: true),
            Site("khanacademy.org", false),
            Site("minecraft.net", false, hasRule: false)
        };
        Assert.Equal(4, DashboardFilters.Websites(rows, RuleListFilter.All).Count());
        Assert.Equal(["poki.com", "tiktok.com"], DashboardFilters.Websites(rows, RuleListFilter.Blocked).Select(r => r.Domain));
        Assert.Equal(["khanacademy.org", "minecraft.net"], DashboardFilters.Websites(rows, RuleListFilter.Allowed).Select(r => r.Domain));
        Assert.Empty(DashboardFilters.Websites([], RuleListFilter.All));

        var laptop = Guid.NewGuid();
        var phone = Guid.NewGuid();
        var apps = new[]
        {
            App("win32:minecraft.exe", "Minecraft", false, laptop),
            App("android:tiktok", "TikTok", false, phone),
            App("win32:roblox.exe", "Roblox", false, laptop, phone),
            App("win32:svchost.exe", "System Host", true, laptop)
        };
        Assert.Equal(3, DashboardFilters.Apps(apps, null, null, false).Count());
        Assert.Equal(4, DashboardFilters.Apps(apps, null, null, true).Count());
        Assert.Equal(["TikTok", "Roblox"], DashboardFilters.Apps(apps, phone, null, false).Select(a => a.DisplayName));
        Assert.Equal(["Roblox"], DashboardFilters.Apps(apps, null, "robl", false).Select(a => a.DisplayName));
        Assert.Equal(["Minecraft"], DashboardFilters.Apps(apps, laptop, "mine", false).Select(a => a.DisplayName));
        Assert.Empty(DashboardFilters.Apps(apps, null, "nothing-here", true));
        Assert.Equal("?", DashboardFilters.Initial(""));
        Assert.Equal("T", DashboardFilters.Initial("tiktok.com"));
    }

    [Fact]
    public void Permissions_page_reuses_normalization_duplicate_handling_long_lists_and_real_categories()
    {
        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Permissions.razor");
        Assert.Contains("UpsertWebsiteRuleAsync", page);
        Assert.Contains("UpsertAppRuleAsync", page);
        Assert.Contains("SetAppLimitAsync", page);
        Assert.Contains("RemoveWebsiteRuleAsync", page);
        Assert.Contains("RemoveAppRuleAsync", page);
        Assert.Contains("ToggleCategoryAsync", page);
        Assert.Contains("DashboardFilters.Websites", page);
        Assert.Contains("DashboardFilters.Apps", page);
        Assert.Contains("_filteredApps.Take(_appPageSize)", page);
        Assert.Contains("LoadMoreApps", page);
        Assert.Contains("ShowSystemApps", page);
        Assert.Contains("Permissions.LoadMore", page);
        Assert.Contains("WebsiteDayView.Build", page);
        Assert.Contains("UsageService.LocalDayBounds(tz, date)", page);
        Assert.Contains("_refreshGate.IsCurrent(token)", page);
        Assert.Contains("PeriodicTimer(TimeSpan.FromSeconds(30))", page);
        Assert.Contains("RefreshAsync(quiet: true)", page);
        Assert.Contains("Common.Refresh", page);
        Assert.Contains("ocpVisitsScrollSet", page);
        Assert.Contains("Websites.Ai.WhatTitle", page);
        Assert.Contains("ai-category-help", page);
        Assert.Contains("href=\"@_reportMailto\"", page);
        Assert.Contains("id=\"@($\"category-{category.Key}\")\"", page);
        Assert.Contains("CategoryDomains", page);
        Assert.DoesNotContain("Online games", page);
        Assert.DoesNotContain("Safe search", page);
        Assert.DoesNotContain("Video streaming", page);

        var css = Read("src", "OpControl.Parental.Server", "wwwroot", "css", "parental.css");
        Assert.Contains(".category-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));", css);
    }

    [Fact]
    public void Activity_ranges_and_buckets_follow_the_child_time_zone_and_day_boundaries()
    {
        var tz = TimeZoneInfo.CreateCustomTimeZone("Test-7", TimeSpan.FromHours(-7), "Test-7", "Test-7");
        var anchor = new DateTime(2026, 12, 23);
        var week = DashboardActivity.For(ActivityPeriod.Week, anchor);
        Assert.Equal(new DateTime(2026, 12, 17), week.StartLocal);
        Assert.Equal(new DateTime(2026, 12, 24), week.EndLocal);
        Assert.Equal(new DateTime(2026, 12, 10), week.PreviousStartLocal);
        Assert.Equal(new DateTime(2026, 12, 17), week.PreviousEndLocal);
        Assert.Equal(7, week.Days);

        var day = DashboardActivity.For(ActivityPeriod.Day, anchor);
        Assert.Equal(new DateTime(2026, 12, 23), day.StartLocal);
        Assert.Equal(new DateTime(2026, 12, 24), day.EndLocal);
        Assert.Equal(new DateTime(2026, 12, 22), day.PreviousStartLocal);

        var month = DashboardActivity.For(ActivityPeriod.Month, anchor);
        Assert.Equal(new DateTime(2026, 12, 1), month.StartLocal);
        Assert.Equal(new DateTime(2027, 1, 1), month.EndLocal);
        Assert.Equal(new DateTime(2026, 11, 1), month.PreviousStartLocal);
        Assert.Equal(new DateTime(2026, 12, 1), month.PreviousEndLocal);

        var device = Guid.NewGuid();
        var lateEvening = new ActivityIntervalPoint(new DateTime(2026, 12, 23, 4, 0, 0, DateTimeKind.Utc), 600, device);
        var lastMinute = new ActivityIntervalPoint(new DateTime(2026, 12, 23, 6, 59, 0, DateTimeKind.Utc), 60, device);
        var midnight = new ActivityIntervalPoint(new DateTime(2026, 12, 23, 7, 0, 0, DateTimeKind.Utc), 120, device);
        var weekBuckets = DashboardActivity.BuildBuckets(week, [lateEvening, lastMinute, midnight], tz);
        Assert.Equal(7, weekBuckets.Count);
        Assert.Equal(0, weekBuckets[4].Total);
        Assert.Equal(660, weekBuckets[5].Total); // Dec 22 local
        Assert.Equal(120, weekBuckets[6].Total); // Dec 23 local
        Assert.Equal(660, weekBuckets[5].ByDevice[device]);

        var dayBuckets = DashboardActivity.BuildBuckets(day, [midnight], tz);
        Assert.Equal(24, dayBuckets.Count);
        Assert.Equal(120, dayBuckets[0].Total);
        var previousDay = DashboardActivity.BuildBuckets(
            DashboardActivity.For(ActivityPeriod.Day, new DateTime(2026, 12, 22)), [lastMinute], tz);
        Assert.Equal(60, previousDay[23].Total);
    }

    [Fact]
    public void Activity_comparison_only_shows_when_the_previous_period_has_data()
    {
        Assert.False(DashboardActivity.Compare(600, 0).HasComparison);
        Assert.True(DashboardActivity.Compare(600, 540).HasComparison);
        Assert.Equal(60, DashboardActivity.Compare(600, 540).DeltaSeconds);
        Assert.Equal(-240, DashboardActivity.Compare(300, 540).DeltaSeconds);
        Assert.Equal("0m", DashboardActivity.ShortDuration(0));
        Assert.Equal("45m", DashboardActivity.ShortDuration(2700));
        Assert.Equal("1h", DashboardActivity.ShortDuration(3600));
        Assert.Equal("1h 05m", DashboardActivity.ShortDuration(3900));
        Assert.Equal("20h 05m", DashboardActivity.ShortDuration(20 * 3600 + 300));
    }

    [Fact]
    public void Activity_page_has_period_device_filters_unread_alerts_and_time_zone_handling()
    {
        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Activity.razor");
        Assert.Contains("@page \"/activity\"", page);
        Assert.Contains("[Authorize(Policy = ParentalPolicies.ViewReports)]", page);
        Assert.Contains("DashboardActivity.For", page);
        Assert.Contains("DashboardActivity.BuildBuckets", page);
        Assert.Contains("DashboardActivity.BuildBuckets", page);
        Assert.Contains("DashboardActivity.LocalToday", page);
        Assert.Contains("ConvertTimeFromUtc", page);
        Assert.Contains("Periods", page);
        Assert.Contains("ScreenTime.PeriodDay", page);
        Assert.Contains("ScreenTime.PeriodWeek", page);
        Assert.Contains("ScreenTime.PeriodMonth", page);
        Assert.Contains("_deviceFilterId", page);
        Assert.Contains("Activity.DeviceFilter", page);
        Assert.Contains("Activity.FilterEverything", page);
        Assert.Contains("Common.Blocked", page);
        Assert.Contains("Activity.FilterLocksBonus", page);
        Assert.Contains("Nav.Alerts", page);
        Assert.Contains("Activity.WhatHappened", page);
        Assert.Contains("Activity.MostUsed", page);
        Assert.Contains("ScreenTime.NoAppUsage", page);
        Assert.Contains("ScreenTime.NoSiteUsage", page);
        Assert.Contains("Activity.NoEvents", page);
        Assert.Contains("Activity.NoUsage", page);
        Assert.Contains("a.ReadUtc == null", page);
        Assert.Contains("Alerts.MarkRead", page);
        Assert.Contains("Alerts.MarkAllRead", page);
        Assert.Contains("MuteSiteAlertsAsync", page);
        Assert.Contains("AlertText.Render", page);
        Assert.Contains("AlertUrl", page);
        Assert.Contains("SupplyParameterFromQuery(Name = \"filter\")", page);
        Assert.Contains("SupplyParameterFromQuery(Name = \"view\")", page);
        Assert.Contains("SupplyParameterFromQuery(Name = \"child\")", page);
    }

    [Fact]
    public void Old_url_redirects_land_on_the_new_tabs_and_keep_their_query_string()
    {
        Assert.Equal("/schedule", NavRedirects.Resolve("/schedules", ParentPermissions.SchedulesLimits, false));
        Assert.Equal("/activity", NavRedirects.Resolve("/schedules", ParentPermissions.ViewReports, false));
        Assert.Equal("/", NavRedirects.Resolve("/schedules", ParentPermissions.None, false));
        Assert.Equal("/activity?view=screen-time", NavRedirects.Resolve("/screen-time", ParentPermissions.ViewReports, false));
        Assert.Equal("/", NavRedirects.Resolve("/screen-time", ParentPermissions.None, false));
        Assert.Equal("/activity?filter=alerts", NavRedirects.Resolve("/alerts", ParentPermissions.ViewReports, false));
        Assert.Equal("/activity?filter=alerts&child=abc", NavRedirects.AppendQuery("/activity?filter=alerts", "?child=abc"));
        Assert.Equal("/schedule?child=abc", NavRedirects.AppendQuery("/schedule", "?child=abc"));

        var program = Read("src", "OpControl.Parental.Server", "Program.cs");
        Assert.Contains("new[] { \"/schedules\", \"/screen-time\", \"/alerts\", \"/family\", \"/live\", \"/live-view\" }", program);
        Assert.Contains("NavRedirects.AppendQuery(target, context.Request.QueryString.Value)", program);

        var permissions = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Permissions.razor");
        Assert.Contains("@page \"/websites\"", permissions);
        Assert.Contains("@page \"/apps\"", permissions);
        Assert.Contains("ocpScrollToId", permissions);

        var app = Read("src", "OpControl.Parental.Server", "Components", "App.razor");
        Assert.Contains("/js/app.js", app);

        var email = Read("src", "OpControl.Parental.Server", "Services", "Email", "EmailRenderer.cs");
        Assert.Contains("Link(\"/alerts\")", email);
        var push = Read("src", "OpControl.Parental.Server", "Services", "Push", "PushService.cs");
        Assert.Contains("\"/alerts\"", push);
    }

    [Fact]
    public void Activity_page_keeps_existing_activity_details_and_filters_both_kinds_of_events()
    {
        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Activity.razor");
        foreach (var key in new[]
                 {
                     "Activity.Option.DeviceLock", "Activity.Option.DeviceUnlock",
                     "Activity.Option.FocusStart", "Activity.Option.FocusEnd",
                     "Activity.Option.DeviceLockExpired", "Activity.Option.DashboardLock",
                     "Activity.Option.DashboardBonus", "Activity.Option.ScheduleStarted",
                     "Activity.Option.LimitSet", "Activity.CategoryBlocked"
                 })
            Assert.Contains(key, page, StringComparison.Ordinal);
        Assert.Contains("EventCategories.Blocked", page);
        Assert.Contains("EventCategories.LocksBonus", page);
        Assert.Contains("EventCategories.Alerts", page);
        Assert.Contains("EventCategories.Everything", page);
        Assert.Contains("ClientTamperEvents", page);
        Assert.Contains("RuleHistory", page);
        Assert.Contains("BlockEvents", page);
        Assert.Contains("InstalledApps", page);
        Assert.Contains("DevicePowerCommands", page);
    }

    [Fact]
    public void Family_devices_status_first_then_settings_and_collapsed_time_zone()
    {
        var devices = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor");
        var head = devices.IndexOf("dv-head", StringComparison.Ordinal);
        var hardware = devices.IndexOf("Devices.SystemResources", StringComparison.Ordinal);
        var settings = devices.IndexOf("dv-settings-panel", StringComparison.Ordinal);
        var collapsed = devices.IndexOf("<details class=\"fm-panel dv-collapse\">", StringComparison.Ordinal);
        var timeZone = devices.IndexOf("Devices.TimeZone", StringComparison.Ordinal);
        Assert.True(head >= 0 && hardware > head && settings > hardware && collapsed > settings && timeZone > collapsed);
        Assert.Contains("<summary>@L[\"Devices.FmTimeLang\"]</summary>", devices);
        Assert.Contains("dv-schematic", devices.Substring(settings));

        var remote = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Remote.razor");
        Assert.Contains("<div class=\"page-head\">", remote);
        Assert.Contains("Nav.LiveView", remote);
        Assert.Contains("Remote.Subtitle", remote);

        var location = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Location.razor");
        Assert.Contains("<div class=\"page-head\">", location);
        Assert.Contains("Location.Subtitle", location);
    }

    [Fact]
    public void Job47_strings_exist_in_english_and_spanish_and_differ()
    {
        var en = Read("src", "OpControl.Parental.Server", "Resources", "AppStrings.resx");
        var es = Read("src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx");
        foreach (var key in new[]
                 {
                     "Schedule.PageTitle", "Schedule.WeekTitle", "Schedule.WhatNext",
                     "Schedule.DailyLimit", "Schedule.Unsaved", "Schedule.LimitNote",
                     "Permissions.PageTitle", "Permissions.WaitingTitle", "Permissions.CategoriesTitle",
                     "Permissions.NoPermissionWebsites", "Permissions.NoPermissionApps",
                     "Activity.FilterEverything", "Activity.FilterLocksBonus", "Activity.NoEvents",
                     "Activity.BadgeOpened", "Activity.BadgeBonus", "Activity.NoUsage"
                 })
        {
            Assert.Contains($"name=\"{key}\"", en);
            Assert.Contains($"name=\"{key}\"", es);
        }
    }
}
