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

public sealed class Job30PerDeviceLockTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required Device Pc { get; init; }
        public required LockService Locks { get; init; }
        public required RecordingHub Hub { get; init; }
        public required DashboardEventBus Events { get; init; }

        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static AlertService NewAlerts(ParentalDbContext db, DashboardEventBus events)
    {
        var protection = new EphemeralDataProtectionProvider();
        return new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
    }

    private static async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job30-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var pc = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "DEMO-PC",
            Platform = DevicePlatform.Windows, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.AddRange(phone, pc);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var alerts = NewAlerts(db, events);
        var hub = new RecordingHub();
        var locks = new LockService(db, hub, events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        return new Harness
        {
            Db = db, Family = family, Child = child, Phone = phone, Pc = pc,
            Locks = locks, Hub = hub, Events = events
        };
    }

    private static async Task<DeviceStateDto> StateForAsync(Harness h, Device device) =>
        await h.Locks.GetDeviceStateForDeviceAsync(await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == device.Id));

    [Fact]
    public async Task Device_lock_only_locks_that_device_and_keeps_child_state_unchanged()
    {
        await using var h = await NewHarnessAsync();
        var parent = Guid.NewGuid();

        var phoneState = await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, parent, 30, null);

        Assert.True(phoneState.ManualLock);
        Assert.Equal(DeviceLockKinds.Device, phoneState.DeviceLockKind);
        Assert.NotNull(phoneState.DeviceLockUntilUtc);
        Assert.InRange(phoneState.DeviceLockUntilUtc!.Value, DateTime.UtcNow.AddMinutes(29), DateTime.UtcNow.AddMinutes(31));

        var pcState = await StateForAsync(h, h.Pc);
        Assert.False(pcState.ManualLock);
        Assert.Null(pcState.DeviceLockKind);
        Assert.Null(pcState.DeviceLockUntilUtc);

        var childState = await h.Locks.GetStateAsync(h.Family.Id, h.Child.Id, null);
        Assert.False(childState.IsLocked);
        Assert.False(childState.ManualLock);

        var row = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.True(row.DeviceLockActive);
        Assert.Equal(parent, row.DeviceLockSetByParentId);
        Assert.NotNull(row.DeviceLockSetUtc);
        Assert.Equal(h.Phone.Id, (await h.Db.OverrideEvents.SingleAsync(e => e.Option == "device-lock")).DeviceId);
    }

    [Fact]
    public async Task Device_lock_without_duration_stays_locked_until_unlocked()
    {
        await using var h = await NewHarnessAsync();
        var state = await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid(), null, null);

        Assert.True(state.ManualLock);
        Assert.Null(state.DeviceLockUntilUtc);
        Assert.Equal(DeviceLockKinds.Device, state.DeviceLockKind);
        var row = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.True(row.DeviceLockActive);
        Assert.Null(row.DeviceLockUntilUtc);
    }

    [Fact]
    public async Task Child_unlock_bonus_and_unlock_until_next_do_not_clear_device_lock()
    {
        await using var h = await NewHarnessAsync();
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid(), null, null);
        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, Guid.NewGuid(), LockAction.Lock);
        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, Guid.NewGuid(), LockAction.Unlock);
        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, Guid.NewGuid(), LockAction.Bonus, 30);

        var row = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.True(row.DeviceLockActive);
        Assert.Equal(DeviceLockKinds.Device, row.DeviceLockKind);

        var phoneState = await StateForAsync(h, h.Phone);
        Assert.True(phoneState.ManualLock);
        Assert.True(phoneState.BonusUntilUtc is not null);

        await h.Locks.ApplyDeviceOverrideAsync(await h.Db.Devices.FirstAsync(d => d.Id == h.Pc.Id),
            new DeviceOverrideRequest("unlock-until-next", null, DateTime.UtcNow));
        var afterPcOverride = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.True(afterPcOverride.DeviceLockActive);
    }

    [Fact]
    public async Task Expired_device_lock_is_ignored_immediately_and_cleared_by_expiry()
    {
        await using var h = await NewHarnessAsync();
        var expired = DateTime.UtcNow.AddMinutes(-5);
        var phone = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);
        phone.DeviceLockActive = true;
        phone.DeviceLockUntilUtc = expired;
        phone.DeviceLockKind = DeviceLockKinds.Device;
        phone.DeviceLockSetByParentId = Guid.NewGuid();
        await h.Db.SaveChangesAsync();

        var beforeSweep = await StateForAsync(h, h.Phone);
        Assert.False(beforeSweep.ManualLock);
        Assert.Null(beforeSweep.DeviceLockUntilUtc);
        Assert.Null(beforeSweep.DeviceLockKind);

        h.Hub.Sent.Clear();
        var count = await h.Locks.ExpireDeviceLocksAsync(DateTime.UtcNow);

        Assert.Equal(1, count);
        var cleared = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.False(cleared.DeviceLockActive);
        Assert.Null(cleared.DeviceLockUntilUtc);
        Assert.Null(cleared.DeviceLockKind);
        Assert.Null(cleared.DeviceLockSetByParentId);
        Assert.True(await h.Db.OverrideEvents.AnyAsync(e => e.Option == "device-lock-expired" && e.DeviceId == h.Phone.Id));
        var published = h.Hub.Sent.Single(s => s.Group == DeviceGroups.Device(h.Phone.Id));
        var state = Assert.IsType<DeviceStateDto>(published.Args[0]);
        Assert.False(state.ManualLock);
    }

    [Fact]
    public async Task Expiry_does_not_clear_unexpired_locks()
    {
        await using var h = await NewHarnessAsync();
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid(), 30, null);

        var count = await h.Locks.ExpireDeviceLocksAsync(DateTime.UtcNow);

        Assert.Equal(0, count);
        Assert.True((await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id)).DeviceLockActive);
    }

    [Fact]
    public async Task Override_with_active_device_lock_clears_only_that_device_lock()
    {
        await using var h = await NewHarnessAsync();
        var parent = Guid.NewGuid();
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.ManualLock = true;
        stateRow.BonusStartUtc = DateTime.UtcNow.AddMinutes(-5);
        stateRow.BonusUntilUtc = DateTime.UtcNow.AddMinutes(25);
        stateRow.BonusMinutes = 30;
        await h.Db.SaveChangesAsync();

        await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, parent, null, null);
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Pc.Id, parent, null, null);
        var phone = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);

        var dto = await h.Locks.ApplyDeviceOverrideAsync(phone,
            new DeviceOverrideRequest("unlock-until-next", null, DateTime.UtcNow));

        var phoneRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.False(phoneRow.DeviceLockActive);
        Assert.Null(phoneRow.DeviceLockKind);
        Assert.True(pcRow.DeviceLockActive);

        var childState = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.True(childState.ManualLock);
        Assert.Null(childState.UnlockUntilUtc);
        Assert.Equal(30, childState.BonusMinutes);
        Assert.True(dto.ManualLock);
        Assert.True(dto.IsLocked);

        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "pin-unlock-until-next");
        Assert.Equal(phone.Id, audit.DeviceId);
        Assert.Equal("device-lock-cleared|Phone", audit.Detail);
        Assert.True(await h.Db.Alerts.AnyAsync(a => a.Type == "pin-override" && a.DeviceId == h.Phone.Id));
    }

    [Fact]
    public async Task Override_without_device_lock_applies_only_to_that_device()
    {
        await using var h = await NewHarnessAsync();
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.ManualLock = true;
        await h.Db.SaveChangesAsync();
        var pc = await h.Db.Devices.FirstAsync(d => d.Id == h.Pc.Id);

        var dto = await h.Locks.ApplyDeviceOverrideAsync(pc,
            new DeviceOverrideRequest("unlock-until-next", null, DateTime.UtcNow));

        // Child-level manual lock stays for the other device; only this device gets the PIN override.
        Assert.True(dto.ManualLock);
        Assert.Null(dto.UnlockUntilUtc);
        var childState = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.True(childState.ManualLock);
        Assert.Null(childState.UnlockUntilUtc);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.False(pcRow.DeviceLockActive);
        Assert.NotNull(pcRow.PinUnlockUntilUtc);
        var phoneState = await StateForAsync(h, h.Phone);
        Assert.True(phoneState.ManualLock);
        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "pin-unlock-until-next");
        Assert.Contains($"until {pcRow.PinUnlockUntilUtc:o}", audit.Detail);
        Assert.Contains("|DEMO-PC", audit.Detail);
    }

    [Fact]
    public async Task Focus_locks_only_android_devices_and_end_focus_keeps_manual_device_locks()
    {
        await using var h = await NewHarnessAsync();
        var tablet = new Device
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "Tablet",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var linux = new Device
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "Linux PC",
            Platform = DevicePlatform.Linux, TimeZoneId = "UTC"
        };
        var revokedPhone = new Device
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "Old phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC", IsRevoked = true
        };
        h.Db.Devices.AddRange(tablet, linux, revokedPhone);
        await h.Db.SaveChangesAsync();
        var parent = Guid.NewGuid();
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Pc.Id, parent, null, null);
        h.Hub.Sent.Clear();

        var count = await h.Locks.StartFocusAsync(h.Family.Id, h.Child.Id, parent, 60, null);

        Assert.Equal(2, count);
        var rows = await h.Db.Devices.AsNoTracking().Where(d => d.ChildId == h.Child.Id).ToListAsync();
        foreach (var name in new[] { "Phone", "Tablet" })
        {
            var row = rows.Single(d => d.Name == name);
            Assert.True(row.DeviceLockActive);
            Assert.Equal(DeviceLockKinds.Focus, row.DeviceLockKind);
            Assert.Equal(parent, row.DeviceLockSetByParentId);
            Assert.NotNull(row.DeviceLockUntilUtc);
        }
        foreach (var name in new[] { "DEMO-PC", "Linux PC", "Old phone" })
        {
            var row = rows.Single(d => d.Name == name);
            if (name == "DEMO-PC") continue;
            Assert.False(row.DeviceLockActive);
        }
        Assert.Equal(DeviceLockKinds.Device, rows.Single(d => d.Name == "DEMO-PC").DeviceLockKind);

        var focusState = await StateForAsync(h, h.Phone);
        Assert.True(focusState.ManualLock);
        Assert.Equal(DeviceLockKinds.Focus, focusState.DeviceLockKind);
        var pcState = await StateForAsync(h, h.Pc);
        Assert.True(pcState.ManualLock);
        Assert.Equal(DeviceLockKinds.Device, pcState.DeviceLockKind);

        var phonePublished = h.Hub.Sent.Single(s => s.Group == DeviceGroups.Device(h.Phone.Id));
        Assert.True(Assert.IsType<DeviceStateDto>(phonePublished.Args[0]).ManualLock);
        var windowsPublished = h.Hub.Sent.Single(s => s.Group == DeviceGroups.Device(h.Pc.Id));
        Assert.Equal(DeviceLockKinds.Device, Assert.IsType<DeviceStateDto>(windowsPublished.Args[0]).DeviceLockKind);

        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "focus-start");
        Assert.Equal(parent, audit.CreatedByParentId);
        Assert.StartsWith("Phone, Tablet|", audit.Detail);

        var ended = await h.Locks.EndFocusAsync(h.Family.Id, h.Child.Id, parent);
        Assert.Equal(2, ended);
        var afterEnd = await h.Db.Devices.AsNoTracking().Where(d => d.ChildId == h.Child.Id).ToListAsync();
        Assert.All(afterEnd.Where(d => d.Platform == DevicePlatform.Android), d => Assert.False(d.DeviceLockActive));
        var pcRow = afterEnd.Single(d => d.Name == "DEMO-PC");
        Assert.True(pcRow.DeviceLockActive);
        Assert.Equal(DeviceLockKinds.Device, pcRow.DeviceLockKind);
        var endAudit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "focus-end");
        Assert.Equal(parent, endAudit.CreatedByParentId);
        Assert.Equal("Phone, Tablet", endAudit.Detail);
    }

    [Fact]
    public async Task Focus_with_no_android_devices_is_rejected()
    {
        await using var h = await NewHarnessAsync();
        var androidless = new Child { FamilyId = h.Family.Id, Name = "Windows only" };
        var onlyPc = new Device
        {
            FamilyId = h.Family.Id, ChildId = androidless.Id, Name = "PC",
            Platform = DevicePlatform.Windows, TimeZoneId = "UTC"
        };
        h.Db.Children.Add(androidless);
        h.Db.Devices.Add(onlyPc);
        await h.Db.SaveChangesAsync();

        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.StartFocusAsync(h.Family.Id, androidless.Id, Guid.NewGuid(), 30, null));
    }

    [Fact]
    public async Task Unlock_device_records_audit_and_publishes_state()
    {
        await using var h = await NewHarnessAsync();
        var parent = Guid.NewGuid();
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, parent, null, null);
        h.Hub.Sent.Clear();

        var state = await h.Locks.UnlockDeviceAsync(h.Family.Id, h.Phone.Id, parent);

        Assert.False(state.ManualLock);
        Assert.Null(state.DeviceLockKind);
        Assert.Null(state.DeviceLockUntilUtc);
        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "device-unlock");
        Assert.Equal(parent, audit.CreatedByParentId);
        Assert.Equal("Phone", audit.Detail);
        var published = h.Hub.Sent.Single(s => s.Group == DeviceGroups.Device(h.Phone.Id));
        Assert.False(Assert.IsType<DeviceStateDto>(published.Args[0]).ManualLock);
    }

    [Fact]
    public async Task Device_lock_validation_rejects_bad_durations_and_unknown_devices()
    {
        await using var h = await NewHarnessAsync();
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, null, 0, null));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, null, 1441, null));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, null, 30, DateTime.UtcNow.AddHours(1)));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, null, null, DateTime.UtcNow.AddMinutes(-1)));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.LockDeviceAsync(h.Family.Id, Guid.NewGuid(), null, 30, null));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.StartFocusAsync(h.Family.Id, h.Child.Id, null, 0, null));
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.StartFocusAsync(h.Family.Id, Guid.NewGuid(), null, 30, null));
    }

    [Fact]
    public async Task Device_lock_accepts_an_explicit_future_until_time()
    {
        await using var h = await NewHarnessAsync();
        var until = DateTime.UtcNow.AddHours(2);
        var state = await h.Locks.LockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid(), null, until);

        Assert.Equal(until, state.DeviceLockUntilUtc);
    }

    [Fact]
    public void Lock_permission_is_required_for_dashboard_and_api()
    {
        var denied = new FamilyAccess(Guid.NewGuid(), Guid.NewGuid(), "Parent", FamilyRole.Parent,
            ParentPermissions.ViewReports, false, FamilyStatus.Active);
        Assert.False(denied.Has(ParentPermissions.LockUnlockBonus));
        Assert.Throws<PermissionDeniedException>(() => denied.Require(ParentPermissions.LockUnlockBonus));

        var allowed = denied with { Permissions = ParentPermissions.LockUnlockBonus };
        Assert.True(allowed.Has(ParentPermissions.LockUnlockBonus));
        allowed.Require(ParentPermissions.LockUnlockBonus);

        var root = FindRoot();
        var program = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Program.cs"));
        foreach (var endpoint in new[]
                 {
                     "/api/devices/{deviceId:guid}/lock", "/api/devices/{deviceId:guid}/unlock",
                     "/api/children/{childId:guid}/focus", "/api/children/{childId:guid}/focus/end"
                 })
        {
            var index = program.IndexOf($"MapPost(\"{endpoint}\"", StringComparison.Ordinal);
            Assert.True(index >= 0, endpoint);
            var nextEndpoint = program.IndexOf("app.Map", index + 10, StringComparison.Ordinal);
            var block = nextEndpoint < 0 ? program[index..] : program[index..nextEndpoint];
            Assert.Contains("antiforgery.ValidateRequestAsync(context)", block, StringComparison.Ordinal);
            Assert.Contains("family.RequireAsync(ParentPermissions.LockUnlockBonus, ct)", block, StringComparison.Ordinal);
        }

        var devices = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.Contains("ParentPermissions.LockUnlockBonus", devices, StringComparison.Ordinal);
        Assert.Contains("_canLock", devices, StringComparison.Ordinal);
        var home = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor"));
        Assert.Contains("_canLock", home, StringComparison.Ordinal);
    }

    [Fact]
    public void Expiry_service_runs_every_30_seconds_and_is_registered()
    {
        var root = FindRoot();
        var service = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Services", "DeviceLockExpiryService.cs"));
        Assert.Contains("TimeSpan.FromSeconds(30)", service, StringComparison.Ordinal);
        Assert.Contains("ExpireDeviceLocksAsync(DateTime.UtcNow", service, StringComparison.Ordinal);
        var program = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Program.cs"));
        Assert.Contains("AddHostedService<DeviceLockExpiryService>()", program, StringComparison.Ordinal);
    }

    [Fact]
    public void Dashboard_pages_expose_device_lock_and_focus_controls()
    {
        var root = FindRoot();
        var devices = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.Contains("Devices.LockDevice", devices, StringComparison.Ordinal);
        Assert.Contains("Devices.UnlockDevice", devices, StringComparison.Ordinal);
        Assert.Contains("Devices.LockStatusLockedByUntil", devices, StringComparison.Ordinal);
        Assert.Contains("LockDeviceAsync", devices, StringComparison.Ordinal);
        Assert.Contains("UnlockDeviceAsync", devices, StringComparison.Ordinal);
        Assert.Contains("Events.DeviceLockChanged += OnLockChanged", devices, StringComparison.Ordinal);
        var powerIndex = devices.IndexOf("device-power-actions", StringComparison.Ordinal);
        var lockIndex = devices.IndexOf("class=\"device-lock\"", StringComparison.Ordinal);
        Assert.True(powerIndex >= 0 && lockIndex > powerIndex, "Device lock control must be next to the power controls.");

        var home = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor"));
        Assert.Contains("Home.Lock", home, StringComparison.Ordinal);
        Assert.Contains("Home.Unlock", home, StringComparison.Ordinal);
        Assert.Contains("Home.FocusLock", home, StringComparison.Ordinal);
        Assert.Contains("Home.Focus30", home, StringComparison.Ordinal);
        Assert.Contains("Home.Focus1h", home, StringComparison.Ordinal);
        Assert.Contains("Home.Focus2h", home, StringComparison.Ordinal);
        Assert.Contains("Home.FocusUntil", home, StringComparison.Ordinal);
        Assert.Contains("Home.EndFocus", home, StringComparison.Ordinal);
        Assert.Contains("LockDeviceAsync", home, StringComparison.Ordinal);
        Assert.Contains("UnlockDeviceAsync", home, StringComparison.Ordinal);
        Assert.Contains("ApplyDashboardDeviceBonusAsync", home, StringComparison.Ordinal);
        Assert.Contains("Events.DeviceLockChanged += OnDeviceLockChanged", home, StringComparison.Ordinal);
        Assert.Contains("StartFocusAsync", home, StringComparison.Ordinal);

        var activity = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Activity.razor"));
        Assert.Contains("Activity.Option.DeviceLock", activity, StringComparison.Ordinal);
        Assert.Contains("Activity.Option.DeviceUnlock", activity, StringComparison.Ordinal);
        Assert.Contains("Activity.Option.FocusStart", activity, StringComparison.Ordinal);
        Assert.Contains("Activity.Option.FocusEnd", activity, StringComparison.Ordinal);
        Assert.Contains("Activity.Option.DeviceLockExpired", activity, StringComparison.Ordinal);

        var css = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "wwwroot", "css", "parental.css"));
        Assert.Contains(".device-lock", css, StringComparison.Ordinal);
        Assert.Contains(".lock-badge", css, StringComparison.Ordinal);
    }

    [Fact]
    public void New_strings_exist_in_english_and_spanish_without_em_dashes()
    {
        var root = FindRoot();
        var en = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx"));
        var es = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx"));
        foreach (var key in new[]
                 {
                     "Devices.LockSection", "Devices.LockDevice", "Devices.UnlockDevice",
                     "Devices.LockStatusLockedByUntil", "Devices.LockStatusFocusByUntil",
                     "Home.LockAll", "Home.UnlockAll", "Home.FocusMode", "Home.EndFocus",
                     "Home.LockBadgeLeft", "Home.LockBadgeFocusLeft", "Home.FocusActiveUntil",
                     "Activity.Option.DeviceLock", "Activity.Option.DeviceUnlock",
                     "Activity.Option.FocusStart", "Activity.Option.FocusEnd",
                     "Activity.Option.DeviceLockExpired",
                     "Error.DeviceNotFound", "Error.LockDurationOneOption", "Error.LockMinutesRange",
                     "Error.LockUntilFuture", "Error.NoAndroidDevices", "Error.LockTimePast"
                 })
        {
            Assert.Contains($"name=\"{key}\"", en, StringComparison.Ordinal);
            Assert.Contains($"name=\"{key}\"", es, StringComparison.Ordinal);
        }
        Assert.DoesNotContain("—", en[en.IndexOf("name=\"Devices.LockSection\"", StringComparison.Ordinal)..]);
        Assert.DoesNotContain("—", es[es.IndexOf("name=\"Devices.LockSection\"", StringComparison.Ordinal)..]);
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private sealed class RecordingHub : IHubContext<ParentalHub>
    {
        public List<(string Group, string Method, object?[] Args)> Sent { get; } = [];
        public IHubClients Clients { get; }
        public IGroupManager Groups { get; } = new NoopGroupManager();
        public RecordingHub() => Clients = new RecordingClients(Sent);
    }

    private sealed class RecordingClients(List<(string Group, string Method, object?[] Args)> sent) : IHubClients
    {
        private readonly RecordingProxy _all = new("all", sent);
        public IClientProxy All => _all;
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => _all;
        public IClientProxy Client(string connectionId) => new RecordingProxy(connectionId, sent);
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => _all;
        public IClientProxy Group(string groupName) => new RecordingProxy(groupName, sent);
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => new RecordingProxy(groupName, sent);
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => _all;
        public IClientProxy User(string userId) => new RecordingProxy(userId, sent);
        public IClientProxy Users(IReadOnlyList<string> userIds) => _all;
    }

    private sealed class RecordingProxy(string group, List<(string Group, string Method, object?[] Args)> sent) : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default)
        {
            sent.Add((group, method, args));
            return Task.CompletedTask;
        }
    }

    private sealed class NoopGroupManager : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }
}
