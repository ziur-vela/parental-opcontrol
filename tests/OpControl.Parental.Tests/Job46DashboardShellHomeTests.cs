// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Globalization;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job46DashboardShellHomeTests
{
    private static readonly DateTime Now = new(2026, 12, 23, 14, 0, 0, DateTimeKind.Utc);

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static string Read(params string[] parts) =>
        File.ReadAllText(Path.Combine(new[] { FindRoot() }.Concat(parts).ToArray()));

    private static HomeStatusResult Describe(HomeStatusInput input, string language = "en") =>
        DashboardHomeText.Describe(input,
            (key, args) => AppText.Get(key, language, args),
            dt => dt.ToString("h:mm tt", CultureInfo.InvariantCulture));

    private static HomeStatusInput Input() => new(
        false, null, null, null, null, null, null, null, [], false,
        true, 240, 4800, 9600, "Minecraft", "Hendry", null, null, Now);

    private static HomeDeviceLock Device(bool active = false, string? kind = null, DateTime? until = null,
        bool suspended = false, DateTime? suspendedUntil = null, DateTime? pinBonus = null, DateTime? pinUnlock = null,
        Guid? id = null, string name = "Laptop") =>
        new(id ?? Guid.NewGuid(), name, active, kind, until, suspended, suspendedUntil, pinBonus, pinUnlock);

    [Fact]
    public void Status_wording_covers_locked_by_schedule_with_until_time()
    {
        var input = Input() with
        {
            ChildLocked = true, ChildReason = "schedule", ScheduleName = "Bedtime",
            ChildEndsUtc = Now.Date.AddHours(7), ActiveApp = null
        };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.LockedSchedule, result.State);
        Assert.Equal("Locked by Bedtime until 7:00 AM", result.Big);
        Assert.Equal(HomeStatusTone.Locked, result.Tone);
    }

    [Fact]
    public void Status_wording_covers_locked_by_daily_limit()
    {
        var input = Input() with
        {
            ChildLocked = true, ChildReason = "daily-limit", ChildEndsUtc = Now.Date.AddDays(1), ActiveApp = null
        };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.LockedDailyLimit, result.State);
        Assert.Equal("Locked by daily limit until 12:00 AM", result.Big);
    }

    [Fact]
    public void Status_wording_covers_manual_lock()
    {
        var input = Input() with { ChildLocked = true, ChildReason = "manual", ActiveApp = null };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.LockedManual, result.State);
        Assert.Equal("Locked by Hendry", result.Big);
    }

    [Fact]
    public void Status_wording_covers_device_focus_lock()
    {
        var device = Device(active: true, kind: "focus", until: Now.Date.AddDays(1).AddHours(7));
        var input = Input() with { Device = device, AllSelected = false, Devices = [device] };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.LockedFocus, result.State);
        Assert.Equal("Focus lock until 7:00 AM", result.Big);
    }

    [Fact]
    public void Status_wording_covers_device_lock_with_parent_and_time()
    {
        var device = Device(active: true, kind: "device", until: Now.Date.AddHours(21).AddMinutes(42));
        var input = Input() with { Device = device, AllSelected = false, Devices = [device] };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.LockedDevice, result.State);
        Assert.Equal("Locked by Hendry until 9:42 PM", result.Big);
    }

    [Fact]
    public void Status_wording_covers_bonus_time_left()
    {
        var input = Input() with { BonusUntilUtc = Now.AddMinutes(42) };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.Bonus, result.State);
        Assert.Equal("Bonus: 42m left", result.Big);
        Assert.Equal("Bonus · Using Minecraft", result.Subtitle);
        Assert.Equal(HomeStatusTone.Bonus, result.Tone);
    }

    [Fact]
    public void Status_wording_covers_unlocked_until_time()
    {
        var input = Input() with { UnlockedUntilUtc = Now.AddHours(2) };
        var result = Describe(input with { UnlockedUntilUtc = Now.Date.AddHours(21).AddMinutes(42) });
        Assert.Equal(HomeStatusState.UnlockedUntil, result.State);
        Assert.Equal("Unlocked until 9:42 PM", result.Big);
        Assert.Equal("Unlocked · Using Minecraft", result.Subtitle);
    }

    [Fact]
    public void Status_wording_covers_free_time_with_shared_limit_and_using_app()
    {
        var result = Describe(Input());
        Assert.Equal(HomeStatusState.FreeTime, result.State);
        Assert.Equal("2h 40m", result.Big);
        Assert.Equal("Unlocked · Using Minecraft", result.Subtitle);
        Assert.Equal(HomeStatusTone.Unlocked, result.Tone);
    }

    [Fact]
    public void Status_wording_covers_no_daily_limit()
    {
        var input = Input() with { LimitEnabled = false, LimitMinutes = 0, LimitRemainingSeconds = null };
        var result = Describe(input);
        Assert.Equal(HomeStatusState.NoLimit, result.State);
        Assert.Equal("No limit", result.Big);
        Assert.Equal(HomeStatusTone.NoLimit, result.Tone);
    }

    [Fact]
    public void Status_wording_covers_device_pin_bonus_and_unlocked_override()
    {
        var bonus = Device(pinBonus: Now.AddMinutes(42));
        var bonusResult = Describe(Input() with { Device = bonus, AllSelected = false, Devices = [bonus] });
        Assert.Equal(HomeStatusState.Bonus, bonusResult.State);
        Assert.Equal("Bonus: 42m left", bonusResult.Big);

        var unlocked = Device(pinUnlock: Now.Date.AddHours(21).AddMinutes(42));
        var unlockResult = Describe(Input() with { Device = unlocked, AllSelected = false, Devices = [unlocked] });
        Assert.Equal(HomeStatusState.UnlockedUntil, unlockResult.State);
        Assert.Equal("Unlocked until 9:42 PM", unlockResult.Big);
    }

    [Fact]
    public void Status_wording_covers_suspended_device_lock_and_all_or_some_devices_locked()
    {
        var suspended = Device(active: true, kind: "device", until: Now.AddHours(1), suspended: true, suspendedUntil: Now.AddMinutes(30));
        var suspendedResult = Describe(Input() with { Device = suspended, AllSelected = false, Devices = [suspended] });
        Assert.Equal(HomeStatusState.Bonus, suspendedResult.State);
        Assert.Equal("Bonus: 30m left", suspendedResult.Big);

        var one = Device(active: true, id: Guid.NewGuid(), name: "Laptop");
        var two = Device(active: true, id: Guid.NewGuid(), name: "Phone");
        var all = Describe(Input() with { AllSelected = true, Devices = [one, two] });
        Assert.Equal(HomeStatusState.AllLocked, all.State);
        Assert.Equal("All devices are locked", all.Big);

        var some = Describe(Input() with { AllSelected = true, Devices = [one, Device(name: "Phone")] });
        Assert.Equal(HomeStatusState.SomeLocked, some.State);
        Assert.Equal("Some devices are locked", some.Big);
    }

    [Fact]
    public void Status_wording_includes_the_next_lock_and_uses_daily_limit_when_remaining_is_zero()
    {
        var nextAt = Now.AddHours(3);
        var withNext = Describe(Input() with { NextScheduleLockUtc = nextAt, NextScheduleName = "Bedtime" });
        Assert.Equal(nextAt, withNext.NextLockUtc);
        Assert.Equal("Bedtime", withNext.NextLockName);

        var exhausted = Input() with { LimitRemainingSeconds = 0, ChildEndsUtc = Now.Date.AddDays(1) };
        Assert.Equal(HomeStatusState.LockedDailyLimit, Describe(exhausted).State);
    }

    [Fact]
    public void Status_wording_is_translated_to_spanish()
    {
        var input = Input() with
        {
            ChildLocked = true, ChildReason = "schedule", ScheduleName = "Bedtime",
            ChildEndsUtc = Now.Date.AddHours(7)
        };
        var result = Describe(input, "es-MX");
        Assert.Equal("Bloqueado por Bedtime hasta 7:00 AM", result.Big);
    }

    [Fact]
    public void Custom_bonus_minutes_are_validated_1_to_1440()
    {
        Assert.Equal(1, HomeActionRules.ParseCustomBonus("1"));
        Assert.Equal(15, HomeActionRules.ParseCustomBonus(" 15 "));
        Assert.Equal(1440, HomeActionRules.ParseCustomBonus("1440"));
        Assert.Null(HomeActionRules.ParseCustomBonus("0"));
        Assert.Null(HomeActionRules.ParseCustomBonus("1441"));
        Assert.Null(HomeActionRules.ParseCustomBonus("-5"));
        Assert.Null(HomeActionRules.ParseCustomBonus("abc"));
        Assert.Null(HomeActionRules.ParseCustomBonus(""));
        Assert.Null(HomeActionRules.ParseCustomBonus(null));
    }

    [Fact]
    public void Selection_values_and_focus_scope_rules_cover_device_vs_all()
    {
        var phone = Guid.NewGuid();
        var laptop = Guid.NewGuid();
        Assert.Equal("all", HomeActionRules.SelectionValue(true, phone));
        Assert.Equal(phone.ToString(), HomeActionRules.SelectionValue(false, phone));
        Assert.Equal(phone, HomeActionRules.ResolveSelection("all", [phone, laptop], phone, out var all));
        Assert.True(all);
        Assert.Equal(laptop, HomeActionRules.ResolveSelection(laptop.ToString(), [phone, laptop], phone, out var singleAll));
        Assert.False(singleAll);
        Assert.Equal(phone, HomeActionRules.ResolveSelection("not-a-guid", [phone, laptop], phone, out var fallbackAll));
        Assert.False(fallbackAll);
        Assert.True(HomeActionRules.FocusAvailable(true, true, null));
        Assert.True(HomeActionRules.FocusAvailable(true, false, DevicePlatform.Android));
        Assert.False(HomeActionRules.FocusAvailable(true, false, DevicePlatform.Windows));
        Assert.False(HomeActionRules.FocusAvailable(false, true, null));
    }

    [Fact]
    public void Home_routes_single_device_actions_to_device_services_and_all_to_child_services()
    {
        var home = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor");
        Assert.Contains("if (_targetAll)", home);
        Assert.Contains("ApplyAsync(_familyId, _childId, _parentId, LockAction.Lock)", home);
        Assert.Contains("LockDeviceAsync(_familyId, device.Id", home);
        Assert.Contains("ApplyAsync(_familyId, _childId, _parentId, LockAction.Unlock)", home);
        Assert.Contains("UnlockDeviceAsync(_familyId, device.Id", home);
        Assert.Contains("ApplyAsync(_familyId, _childId, _parentId, LockAction.Bonus", home);
        Assert.Contains("ApplyDashboardDeviceBonusAsync(row, _parentId", home);
        Assert.Contains("FocusScopeHint", home);
        Assert.Contains("FocusNeedsPhone", home);
        Assert.Contains("HomeActionRules.FocusAvailable", home);
        Assert.Contains("HomeActionRules.ParseCustomBonus", home);
        Assert.Contains("DevicePowerService", home);
        Assert.Contains("Home.PowerOneDevice", home);
    }

    [Fact]
    public void Old_urls_redirect_by_permission_and_old_routes_stay_available()
    {
        Assert.Equal("/schedule", NavRedirects.Resolve("/schedule", ParentPermissions.SchedulesLimits, false));
        Assert.Equal("/schedule", NavRedirects.Resolve("/schedules", ParentPermissions.SchedulesLimits, false));
        Assert.Equal("/activity", NavRedirects.Resolve("/schedule", ParentPermissions.ViewReports, false));
        Assert.Equal("/", NavRedirects.Resolve("/schedule", ParentPermissions.None, false));
        Assert.Equal("/activity?view=screen-time", NavRedirects.Resolve("/screen-time", ParentPermissions.ViewReports, false));
        Assert.Equal("/activity?filter=alerts", NavRedirects.Resolve("/alerts", ParentPermissions.ViewReports, false));
        Assert.Equal("/permissions", NavRedirects.Resolve("/permissions", ParentPermissions.WebsiteRules, false));
        Assert.Equal("/permissions", NavRedirects.Resolve("/permissions", ParentPermissions.AppRules, false));
        Assert.Equal("/", NavRedirects.Resolve("/permissions", ParentPermissions.None, false));
        Assert.Equal("/children", NavRedirects.Resolve("/family", ParentPermissions.Luna, false));
        Assert.Equal("/devices", NavRedirects.Resolve("/family", ParentPermissions.ManageDevices, false));
        Assert.Equal("/remote", NavRedirects.Resolve("/live", ParentPermissions.RemoteView, false));
        Assert.Equal("/remote", NavRedirects.Resolve("/live-view", ParentPermissions.RemoteView, false));
        Assert.Equal("/", NavRedirects.Resolve("/live", ParentPermissions.None, false));
        Assert.Equal("/activity?filter=alerts&child=1", NavRedirects.AppendQuery("/activity?filter=alerts", "?child=1"));
        Assert.Equal("/activity?view=screen-time&child=1", NavRedirects.AppendQuery("/activity?view=screen-time", "?child=1"));

        var program = Read("src", "OpControl.Parental.Server", "Program.cs");
        Assert.Contains("new[] { \"/schedules\", \"/screen-time\", \"/alerts\", \"/family\", \"/live\", \"/live-view\" }", program);
        var roots = new (string File, string Route)[]
        {
            ("src/OpControl.Parental.Server/Components/Pages/Schedule.razor", "@page \"/schedule\""),
            ("src/OpControl.Parental.Server/Components/Pages/Permissions.razor", "@page \"/permissions\""),
            ("src/OpControl.Parental.Server/Components/Pages/Activity.razor", "@page \"/activity\""),
            ("src/OpControl.Parental.Server/Components/Pages/Remote.razor", "@page \"/remote\""),
            ("src/OpControl.Parental.Server/Components/Pages/Location.razor", "@page \"/location\""),
            ("src/OpControl.Parental.Server/Components/Pages/Messages.razor", "@page \"/messages\""),
            ("src/OpControl.Parental.Server/Components/Pages/LunaChild.razor", "@page \"/luna\""),
            ("src/OpControl.Parental.Server/Components/Pages/Children.razor", "@page \"/children\""),
            ("src/OpControl.Parental.Server/Components/Pages/Devices.razor", "@page \"/devices\""),
            ("src/OpControl.Parental.Server/Components/Pages/Team.razor", "@page \"/team\""),
            ("src/OpControl.Parental.Server/Components/Pages/Downloads.razor", "@page \"/downloads\""),
            ("src/OpControl.Parental.Server/Components/Pages/Settings.razor", "@page \"/settings\""),
            ("src/OpControl.Parental.Server/Components/Pages/ServerAdmin.razor", "@page \"/server-admin\""),
            ("src/OpControl.Parental.Server/Components/Pages/About.razor", "@page \"/about\"")
        };
        foreach (var (file, route) in roots)
            Assert.Contains(route, Read(file.Split('/')), StringComparison.Ordinal);
    }

    [Fact]
    public void School_nav_has_the_nine_feature_tabs_permission_guards_and_unread_badges()
    {
        var nav = Read("src", "OpControl.Parental.Server", "Components", "Shared", "SchoolNav.razor");
        foreach (var key in new[]
                 {
                     "Nav.Home", "Nav.Schedule", "Nav.Permissions", "Nav.Activity", "Nav.LiveView",
                     "Nav.Location", "Nav.Messages", "Nav.Luna", "Nav.Family"
                 })
            Assert.Contains(key, nav, StringComparison.Ordinal);
        foreach (var permission in new[]
                 {
                     "ParentPermissions.SchedulesLimits", "ParentPermissions.ViewReports",
                     "ParentPermissions.WebsiteRules", "ParentPermissions.AppRules",
                     "ParentPermissions.RemoteView", "ParentPermissions.Location",
                     "ParentPermissions.Messaging", "ParentPermissions.Luna",
                     "ParentPermissions.ManageDevices"
                 })
            Assert.Contains(permission, nav, StringComparison.Ordinal);
        Assert.Contains("Make(\"/activity\", \"Nav.Activity\", Alerts)", nav, StringComparison.Ordinal);
        Assert.Contains("Make(\"/messages\", \"Nav.Messages\", Messages)", nav, StringComparison.Ordinal);
        Assert.Contains("Make(\"/luna\", \"Nav.Luna\", Luna)", nav, StringComparison.Ordinal);
        Assert.Contains("Nav.UnreadCount", nav, StringComparison.Ordinal);
    }

    [Fact]
    public async Task Child_choice_is_remembered_per_parent_and_resolves_requested_then_saved_then_first()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job46-child-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var first = new Child { FamilyId = family.Id, Name = "Ana", CreatedUtc = DateTime.UtcNow.AddMinutes(-2) };
        var second = new Child { FamilyId = family.Id, Name = "Leo", CreatedUtc = DateTime.UtcNow.AddMinutes(-1) };
        db.Families.Add(family);
        db.Children.AddRange(first, second);
        await db.SaveChangesAsync();
        var parentA = Guid.NewGuid();
        var parentB = Guid.NewGuid();
        var store = new ChildSelectionStore();
        Assert.Equal(first.Id, await ChildSelection.ResolveAsync(db, family.Id, parentA, store));
        store.Set(family.Id, parentA, second.Id);
        Assert.Equal(second.Id, await ChildSelection.ResolveAsync(db, family.Id, parentA, store));
        Assert.Equal(first.Id, await ChildSelection.ResolveAsync(db, family.Id, parentB, store));
        Assert.Equal(first.Id, await ChildSelection.ResolveAsync(db, family.Id, parentA, store, first.Id));
        store.Set(family.Id, parentA, Guid.NewGuid());
        Assert.Equal(first.Id, await ChildSelection.ResolveAsync(db, family.Id, parentA, store));
        Assert.Contains("action=\"/child\"", Read("src", "OpControl.Parental.Server", "Components", "Layout", "MainLayout.razor"));
        Assert.Contains("ocpHomeGetSelection", Read("src", "OpControl.Parental.Server", "wwwroot", "js", "app.js"));
    }

    [Fact]
    public void Home_is_live_fast_and_uses_one_status_card_without_the_old_blocks()
    {
        var home = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor");
        Assert.Contains("DashboardHomeText.Describe", home);
        Assert.Contains("_ticks % 15 == 0", home);
        Assert.Contains("Timer", home);
        Assert.Contains("Events.DeviceStatusChanged", home);
        Assert.Contains("Events.LockStateChanged", home);
        Assert.Contains("Events.DeviceLockChanged", home);
        Assert.Contains("Events.DeviceMetricsChanged", home);
        Assert.Contains("Events.MessageChanged", home);
        Assert.Contains("Events.LocationChanged", home);
        Assert.Contains("MoreTimeRules.FindRequest", home);
        Assert.Contains("AnswerMoreTimeAsync", home);
        Assert.Contains("MostUsed", home);
        Assert.Contains("StatusSegments", home);
        Assert.Contains("Home.DailyLimitAll", home);
        Assert.Contains("DeviceStateLine", home);
        Assert.Contains("OfflineLine", home);
        Assert.Contains("LastReported", home);
        Assert.Contains("UpdateDetail", home);
        Assert.Contains("Home.LogOpened", home);
        Assert.DoesNotContain("schedule-bar", home);
        Assert.DoesNotContain("fm-strip", home);
        Assert.DoesNotContain("fm-detail", home);
        Assert.DoesNotContain("fm-counts", home);
        Assert.DoesNotContain("fm-pop", home);
    }

    [Fact]
    public void Lesson_fonts_manifest_and_offline_use_the_school_themes()
    {
        var root = FindRoot();
        var fonts = Path.Combine(root, "src", "OpControl.Parental.Server", "wwwroot", "fonts");
        Assert.True(File.Exists(Path.Combine(fonts, "bricolage-grotesque-latin-wght-normal.woff2")));
        Assert.True(File.Exists(Path.Combine(fonts, "atkinson-hyperlegible-latin-400-normal.woff2")));
        Assert.True(File.Exists(Path.Combine(fonts, "atkinson-hyperlegible-latin-700-normal.woff2")));
        Assert.True(File.Exists(Path.Combine(fonts, "OFL-Bricolage-Grotesque.txt")));
        Assert.True(File.Exists(Path.Combine(fonts, "OFL-Atkinson-Hyperlegible.txt")));
        Assert.False(File.Exists(Path.Combine(fonts, "manrope-latin-500-normal.woff2")));
        Assert.False(File.Exists(Path.Combine(fonts, "ibm-plex-mono-latin-400-normal.woff2")));
        Assert.False(File.Exists(Path.Combine(fonts, "big-shoulders-display-latin-wght-normal.woff2")));

        var css = Read("src", "OpControl.Parental.Server", "wwwroot", "css", "parental.css");
        Assert.Contains("--bg: #16201c;", css);
        Assert.Contains("--bg: #f3efe3;", css);
        Assert.Contains("--accent: #f5c518;", css);
        Assert.Contains("--accent: #f2b705;", css);
        Assert.Contains("Bricolage Grotesque", css);
        Assert.Contains("Atkinson Hyperlegible", css);
        Assert.DoesNotContain("s-field", css);
        Assert.DoesNotContain("Field Manual", css);
        Assert.DoesNotContain("IBM Plex Mono", css);
        Assert.Contains("outline: 3px solid var(--blue)", css);
        Assert.Contains("min-height: 44px", css);
        Assert.Contains("prefers-reduced-motion", css);
        Assert.Contains(".home-status-card", css);
        Assert.Contains(".home-device", css);
        Assert.Contains(".fm-tabs", css);

        var manifest = Read("src", "OpControl.Parental.Server", "wwwroot", "manifest.webmanifest");
        Assert.Contains("#16201c", manifest);
        Assert.DoesNotContain("#0b1714", manifest);
        var offline = Read("src", "OpControl.Parental.Server", "wwwroot", "offline.html");
        Assert.Contains("#16201c", offline);
        Assert.Contains("#f5c518", offline);
        var app = Read("src", "OpControl.Parental.Server", "Components", "App.razor");
        Assert.DoesNotContain("s-field", app);
        Assert.Contains("#f3efe3", app);
        Assert.DoesNotContain("fonts.googleapis", app);
    }

    [Fact]
    public async Task Dashboard_device_bonus_and_lock_scope_do_not_touch_other_devices()
    {
        await using var h = await Harness.CreateAsync();
        var parent = Guid.NewGuid();
        await h.Locks.ApplyDashboardDeviceBonusAsync(await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id), parent, 30);
        var phone = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pc = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.NotNull(phone.PinBonusUntilUtc);
        Assert.Null(pc.PinBonusUntilUtc);
        Assert.Null((await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id)).BonusUntilUtc);

        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, parent, LockAction.Bonus, 15);
        Assert.NotNull((await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id)).BonusUntilUtc);

        await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, parent, null, null);
        var lockedChild = await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id);
        Assert.False(lockedChild.ManualLock);
        Assert.True((await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id)).DeviceLockActive == false);
        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, parent, LockAction.Lock);
        Assert.True((await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id)).ManualLock);
    }

    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required Device Pc { get; init; }
        public required LockService Locks { get; init; }

        public ValueTask DisposeAsync() => Db.DisposeAsync();

        public static async Task<Harness> CreateAsync()
        {
            var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
                .UseInMemoryDatabase("job46-" + Guid.NewGuid()).Options);
            var family = new Family { Name = "Ruiz" };
            var child = new Child { FamilyId = family.Id, Name = "Emma" };
            var phone = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android, TimeZoneId = "UTC" };
            var pc = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Laptop", Platform = DevicePlatform.Windows, TimeZoneId = "UTC" };
            db.Families.Add(family);
            db.Children.Add(child);
            db.Devices.AddRange(phone, pc);
            db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
            await db.SaveChangesAsync();
            var events = new DashboardEventBus();
            var protection = new EphemeralDataProtectionProvider();
            var options = Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" });
            var renderer = new EmailRenderer(options, new ConfigurationBuilder().AddInMemoryCollection(
                new Dictionary<string, string?> { ["PublicBaseUrl"] = "https://parental.opcontrol.net" }).Build());
            var alerts = new AlertService(db, events, protection,
                new EmailSender(db, protection, renderer, Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
                renderer, NullLogger<AlertService>.Instance);
            var locks = new LockService(db, new RecordingHub(), events, new RuleService(db, alerts),
                new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
            return new Harness { Db = db, Family = family, Child = child, Phone = phone, Pc = pc, Locks = locks };
        }
    }

    private sealed class RecordingHub : IHubContext<ParentalHub>
    {
        public IHubClients Clients { get; } = new NoopClients();
        public IGroupManager Groups { get; } = new NoopGroups();
    }

    private sealed class NoopClients : IHubClients
    {
        private readonly IClientProxy _proxy = new NoopProxy();
        public IClientProxy All => _proxy;
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => _proxy;
        public IClientProxy Client(string connectionId) => _proxy;
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => _proxy;
        public IClientProxy Group(string groupName) => _proxy;
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => _proxy;
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => _proxy;
        public IClientProxy User(string userId) => _proxy;
        public IClientProxy Users(IReadOnlyList<string> userIds) => _proxy;
    }

    private sealed class NoopProxy : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }

    private sealed class NoopGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }

    [Fact]
    public void Device_tile_follows_pin_unlock_and_pin_bonus()
    {
        var now = new DateTime(2026, 12, 23, 22, 0, 0, DateTimeKind.Utc);
        Assert.True(HomeActionRules.DeviceBlocked(true, false, null, null, now));
        Assert.False(HomeActionRules.DeviceBlocked(true, false, now.AddHours(1), null, now));
        Assert.False(HomeActionRules.DeviceBlocked(true, false, null, now.AddMinutes(5), now));
        Assert.True(HomeActionRules.DeviceBlocked(true, false, now.AddHours(-1), null, now));
        Assert.True(HomeActionRules.DeviceBlocked(false, true, now.AddHours(1), null, now));
        Assert.False(HomeActionRules.DeviceBlocked(false, false, null, null, now));
    }
}
