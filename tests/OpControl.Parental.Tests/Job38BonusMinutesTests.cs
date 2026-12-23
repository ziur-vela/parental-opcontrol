// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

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

public sealed class Job38BonusMinutesTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required LockService Locks { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private sealed class RecordingHub : IHubContext<ParentalHub>
    {
        public List<(string Group, string Method, object?[] Args)> Sent { get; } = [];
        public IHubClients Clients { get; } = new RecordingClients();
        public IGroupManager Groups { get; } = new RecordingGroups();
    }

    private sealed class RecordingClients : IHubClients
    {
        public IClientProxy All => new RecordingProxy();
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => new RecordingProxy();
        public IClientProxy Client(string connectionId) => new RecordingProxy();
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => new RecordingProxy();
        public IClientProxy Group(string groupName) => new RecordingProxy();
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => new RecordingProxy();
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => new RecordingProxy();
        public IClientProxy User(string userId) => new RecordingProxy();
        public IClientProxy Users(IReadOnlyList<string> userIds) => new RecordingProxy();
    }

    private sealed class RecordingProxy : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
    }

    private sealed class RecordingGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job38-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Motorola motorola edge 20 pro",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(phone);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var protection = new EphemeralDataProtectionProvider();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var locks = new LockService(db, new RecordingHub(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        return new Harness { Db = db, Family = family, Child = child, Phone = phone, Locks = locks };
    }

    private static RuntimeLockStateDto RuntimeState(
        DateTime now, LockOverrideKind activeOverride, DateTime? activeOverrideEnd, int? bonusMinutes,
        bool isLocked = false)
    {
        var child = Guid.NewGuid();
        return new RuntimeLockStateDto(
            child, "Emma", "Hendry", isLocked, "unlocked", null, null, activeOverrideEnd,
            activeOverrideEnd, bonusMinutes, now,
            TimeUntilLockSeconds: 900,
            NextLockAtUtc: now.AddSeconds(900),
            ActiveOverride: activeOverride,
            ActiveOverrideEndUtc: activeOverrideEnd);
    }

    [Fact]
    public void Stale_child_bonus_and_active_device_bonus_uses_device_minutes()
    {
        var now = DateTime.UtcNow;
        var bonus = ActiveBonusWindow.Select(
            now.AddHours(-1), now.AddMinutes(-45), 15,
            now.AddMinutes(-1), now.AddMinutes(59), 60,
            now);
        Assert.True(bonus.IsActive);
        Assert.Equal(60, bonus.Minutes);
        Assert.Equal(now.AddMinutes(59), bonus.UntilUtc);
    }

    [Fact]
    public void Active_child_bonus_without_device_bonus_uses_child_minutes()
    {
        var now = DateTime.UtcNow;
        var bonus = ActiveBonusWindow.Select(
            now.AddMinutes(-5), now.AddMinutes(10), 15,
            null, null, null,
            now);
        Assert.True(bonus.IsActive);
        Assert.Equal(15, bonus.Minutes);
        Assert.Equal(now.AddMinutes(10), bonus.UntilUtc);
    }

    [Fact]
    public void Both_active_uses_the_later_start()
    {
        var now = DateTime.UtcNow;
        var deviceLater = ActiveBonusWindow.Select(
            now.AddMinutes(-20), now.AddMinutes(10), 30,
            now.AddMinutes(-5), now.AddMinutes(55), 60,
            now);
        Assert.Equal(60, deviceLater.Minutes);
        Assert.Equal(now.AddMinutes(55), deviceLater.UntilUtc);

        var childLater = ActiveBonusWindow.Select(
            now.AddMinutes(-2), now.AddMinutes(28), 30,
            now.AddMinutes(-10), now.AddMinutes(50), 60,
            now);
        Assert.Equal(30, childLater.Minutes);
        Assert.Equal(now.AddMinutes(28), childLater.UntilUtc);
    }

    [Fact]
    public void Both_expired_has_no_active_bonus()
    {
        var now = DateTime.UtcNow;
        var bonus = ActiveBonusWindow.Select(
            now.AddHours(-1), now.AddMinutes(-45), 15,
            now.AddMinutes(-30), now.AddMinutes(-10), 60,
            now);
        Assert.False(bonus.IsActive);
        Assert.Null(bonus.Minutes);
        Assert.Null(bonus.UntilUtc);
    }

    [Fact]
    public void Lock_timer_status_detects_new_60_min_bonus_even_with_stale_15()
    {
        var now = DateTime.UtcNow;
        var previous = RuntimeState(now, LockOverrideKind.None, null, 15) with
        {
            BonusMinutes = 15,
            TimeUntilLockSeconds = 600,
            NextLockAtUtc = now.AddSeconds(600)
        };
        var current = RuntimeState(now, LockOverrideKind.Bonus, now.AddMinutes(60), 60);
        var change = LockTimerStatus.Detect(previous, current, now);
        Assert.Equal(LockTimerChangeKind.BonusAdded, change.Kind);
        Assert.Equal(60, change.Minutes);
    }

    [Fact]
    public void Both_expired_produces_no_bonus_message()
    {
        var now = DateTime.UtcNow;
        var current = RuntimeState(now, LockOverrideKind.None, null, null) with
        {
            BonusMinutes = null,
            TimeUntilLockSeconds = 900,
            NextLockAtUtc = now.AddSeconds(900)
        };
        var change = LockTimerStatus.Detect(RuntimeState(now, LockOverrideKind.None, null, null, isLocked: true), current, now);
        Assert.Equal(LockTimerChangeKind.None, change.Kind);
    }

    [Fact]
    public async Task Server_dto_keeps_expired_child_bonus_for_history_and_active_device_bonus_for_display()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.BonusStartUtc = now.AddHours(-1);
        stateRow.BonusUntilUtc = now.AddMinutes(-45);
        stateRow.BonusMinutes = 15;
        var phone = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);
        phone.PinBonusStartUtc = now.AddMinutes(-1);
        phone.PinBonusUntilUtc = now.AddMinutes(59);
        phone.PinBonusMinutes = 60;
        await h.Db.SaveChangesAsync();

        var dto = await h.Locks.GetDeviceStateForDeviceAsync(phone);
        Assert.Equal(15, dto.BonusMinutes);
        Assert.Equal(now.AddMinutes(-45), dto.BonusUntilUtc);
        Assert.Equal(60, dto.DevicePinBonusMinutes);
        Assert.Equal(now.AddMinutes(59), dto.DevicePinBonusUntilUtc);

        var active = ActiveBonusWindow.Select(
            dto.BonusStartUtc, dto.BonusUntilUtc, dto.BonusMinutes,
            dto.DevicePinBonusStartUtc, dto.DevicePinBonusUntilUtc, dto.DevicePinBonusMinutes,
            now);
        Assert.Equal(60, active.Minutes);

        var childState = await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id);
        Assert.NotEqual("bonus", childState.Reason);
        Assert.Equal(LockOverrideKind.None, childState.ActiveOverride);
    }

    [Fact]
    public void Windows_and_android_surfaces_use_the_shared_active_bonus_rule()
    {
        var root = FindRoot();
        var contracts = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Contracts", "LockEngine.cs"));
        Assert.Contains("ActiveBonusWindow", contracts, StringComparison.Ordinal);
        var windowsRuntime = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Client.Windows", "LockRuntime.cs"));
        Assert.Contains("ActiveBonusWindow.Select", windowsRuntime, StringComparison.Ordinal);
        Assert.Contains("effectiveBonusUntil", windowsRuntime, StringComparison.Ordinal);

        var androidBonus = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java",
            "net", "opcontrol", "parental", "core", "ActiveBonus.kt"));
        Assert.Contains("fun select(", androidBonus, StringComparison.Ordinal);
        var androidPill = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java",
            "net", "opcontrol", "parental", "service", "TimerPillController.kt"));
        Assert.Contains("ActiveBonus.fromState", androidPill, StringComparison.Ordinal);
        Assert.DoesNotContain("state?.bonusMinutes ?: state?.devicePinBonusMinutes", androidPill, StringComparison.Ordinal);
        var androidKid = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java",
            "net", "opcontrol", "parental", "ui", "MyOpControlScreen.kt"));
        Assert.Contains("ActiveBonus.fromState", androidKid, StringComparison.Ordinal);
        Assert.DoesNotContain("state?.bonusMinutes ?: state?.devicePinBonusMinutes", androidKid, StringComparison.Ordinal);
        var androidPresentation = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java",
            "net", "opcontrol", "parental", "service", "TimerPresentationBuilder.kt"));
        Assert.Contains("ActiveBonus.fromState", androidPresentation, StringComparison.Ordinal);
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }
}
