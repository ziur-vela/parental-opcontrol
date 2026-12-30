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

public sealed class Job33BonusTimezoneTests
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

    private static async Task<Harness> NewHarnessAsync(string? phoneZone = "UTC", string? pcZone = "UTC")
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job33-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = phoneZone ?? ""
        };
        var pc = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "DEMO-PC",
            Platform = DevicePlatform.Windows, TimeZoneId = pcZone ?? ""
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
        return new Harness { Db = db, Family = family, Child = child, Phone = phone, Pc = pc, Locks = locks, Hub = hub, Events = events };
    }

    [Fact]
    public async Task Unlocking_one_device_also_frees_it_from_a_schedule_and_only_it()
    {
        await using var h = await NewHarnessAsync();
        var start = DateTime.UtcNow.AddMinutes(-30);
        var from = start.Hour * 60 + start.Minute;
        h.Db.Schedules.Add(new Schedule
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "Bedtime", IsEnabled = true, DaysMask = 127,
            StartMinutes = from, EndMinutes = (from + 180) % 1440
        });
        await h.Db.SaveChangesAsync();

        var state = await h.Locks.UnlockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid());

        Assert.True(state.DevicePinUnlockUntilUtc > DateTime.UtcNow.AddMinutes(30));
        Assert.Null((await h.Db.Devices.AsNoTracking().SingleAsync(d => d.Id == h.Pc.Id)).PinUnlockUntilUtc);
    }

    [Fact]
    public async Task Unlocking_a_device_nothing_else_holds_leaves_no_override()
    {
        await using var h = await NewHarnessAsync();
        await h.Locks.UnlockDeviceAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid());
        Assert.Null((await h.Db.Devices.AsNoTracking().SingleAsync(d => d.Id == h.Phone.Id)).PinUnlockUntilUtc);
    }

    [Fact]
    public async Task App_time_from_a_device_opens_only_that_app()
    {
        await using var h = await NewHarnessAsync();
        await h.Locks.ApplyDeviceOverrideAsync(h.Phone, new DeviceOverrideRequest("app-bonus", 30, null, "android:org.smarttube.stable"));
        var bonus = await h.Db.ItemBonuses.AsNoTracking().SingleAsync();
        Assert.Equal("app", bonus.RuleType);
        Assert.InRange(bonus.UntilUtc, DateTime.UtcNow.AddMinutes(29), DateTime.UtcNow.AddMinutes(31));
        Assert.Null((await h.Db.Devices.AsNoTracking().SingleAsync(d => d.Id == h.Phone.Id)).PinBonusUntilUtc);
        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Locks.ApplyDeviceOverrideAsync(h.Phone, new DeviceOverrideRequest("app-bonus", 30)));
    }

    private static async Task<DeviceStateDto> StateForAsync(Harness h, Device device) =>
        await h.Locks.GetDeviceStateForDeviceAsync(await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == device.Id));

    private static LockEngineResult Evaluate(DeviceStateDto state, DateTime nowUtc, TimeZoneInfo? zone = null) =>
        LockEngine.Evaluate(new LockEngineInput(
            state.BaseManualLock ?? state.ManualLock,
            state.UnlockStartUtc, state.UnlockUntilUtc,
            state.BonusStartUtc, state.BonusUntilUtc, state.BonusMinutes,
            state.Schedules, state.DailyLimit, nowUtc, zone ?? TimeZoneInfo.Utc,
            state.DeviceLockActive, state.DeviceLockUntilUtc, state.DeviceLockSuspendedUntilUtc,
            state.DevicePinUnlockStartUtc, state.DevicePinUnlockUntilUtc,
            state.DevicePinBonusStartUtc, state.DevicePinBonusUntilUtc, state.DevicePinBonusMinutes));

    [Fact]
    public async Task Device_lock_pin_bonus_suspends_then_relocks_offline_and_keeps_other_device_locked()
    {
        await using var h = await NewHarnessAsync();
        var parent = Guid.NewGuid();
        await h.Locks.LockDeviceAsync(h.Family.Id, h.Pc.Id, parent, null, null);
        await h.Locks.StartFocusAsync(h.Family.Id, h.Child.Id, parent, null, null);
        var before = DateTime.UtcNow;

        await h.Locks.ApplyDeviceOverrideAsync(
            await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id),
            new DeviceOverrideRequest("bonus", 15, before));

        var phoneRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.True(phoneRow.DeviceLockActive);
        Assert.Equal(DeviceLockKinds.Focus, phoneRow.DeviceLockKind);
        Assert.NotNull(phoneRow.DeviceLockSuspendedUntilUtc);
        Assert.InRange(phoneRow.DeviceLockSuspendedUntilUtc!.Value, before.AddMinutes(14), before.AddMinutes(16));

        var phoneState = await StateForAsync(h, h.Phone);
        Assert.False(phoneState.ManualLock);
        Assert.False(phoneState.BaseManualLock);
        Assert.True(phoneState.DeviceLockActive);
        Assert.Equal(DeviceLockKinds.Focus, phoneState.DeviceLockKind);
        Assert.NotNull(phoneState.DeviceLockSuspendedUntilUtc);
        Assert.False(Evaluate(phoneState, before.AddMinutes(1)).IsLocked);
        Assert.Equal(LockOverrideKind.Bonus, Evaluate(phoneState, before.AddMinutes(1)).ActiveOverride);
        var relocked = Evaluate(phoneState, phoneState.DeviceLockSuspendedUntilUtc!.Value.AddSeconds(1));
        Assert.True(relocked.IsLocked);
        Assert.Equal(LockEngineReason.LockNow, relocked.Reason);

        var pcState = await StateForAsync(h, h.Pc);
        Assert.True(pcState.ManualLock);
        Assert.True(pcRow.DeviceLockActive);
        Assert.Null(pcRow.DeviceLockSuspendedUntilUtc);

        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "pin-bonus");
        Assert.Equal(15, audit.Minutes);
        Assert.Equal("device-lock-suspended|Phone|15", audit.Detail);
        var alert = await h.Db.Alerts.SingleAsync(a => a.Type == "pin-override");
        var (_, enDetail) = AlertText.Render(alert, "en");
        var (_, esDetail) = AlertText.Render(alert, "es-MX");
        Assert.Contains("Phone", enDetail);
        Assert.Contains("15", enDetail);
        Assert.Contains("Phone", esDetail);
        Assert.Contains("15", esDetail);

        // A second bonus while suspended extends from the existing suspension end.
        var extendedBefore = phoneRow.DeviceLockSuspendedUntilUtc.Value;
        await h.Locks.ApplyDeviceOverrideAsync(
            await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id),
            new DeviceOverrideRequest("bonus", 10, DateTime.UtcNow));
        var extended = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.Equal(extendedBefore.AddMinutes(10), extended.DeviceLockSuspendedUntilUtc!.Value);
        Assert.True(extended.DeviceLockActive);

    }

    [Fact]
    public async Task Child_level_pin_bonus_is_per_device_while_dashboard_bonus_stays_child_wide()
    {
        await using var h = await NewHarnessAsync();
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.ManualLock = true;
        await h.Db.SaveChangesAsync();
        var before = DateTime.UtcNow;

        var dto = await h.Locks.ApplyDeviceOverrideAsync(
            await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id),
            new DeviceOverrideRequest("bonus", 20, before));

        var phoneRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.Equal(20, phoneRow.PinBonusMinutes);
        Assert.NotNull(phoneRow.PinBonusUntilUtc);
        Assert.InRange(phoneRow.PinBonusUntilUtc!.Value, before.AddMinutes(19), before.AddMinutes(21));
        Assert.Null(pcRow.PinBonusUntilUtc);

        Assert.True(dto.ManualLock);
        Assert.Null(dto.BonusUntilUtc);
        var childState = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.True(childState.ManualLock);
        Assert.Null(childState.BonusUntilUtc);

        var phoneState = await StateForAsync(h, h.Phone);
        var pcState = await StateForAsync(h, h.Pc);
        Assert.False(phoneState.ManualLock);
        Assert.True(phoneState.BaseManualLock);
        Assert.NotNull(phoneState.DevicePinBonusUntilUtc);
        Assert.True(pcState.ManualLock);
        Assert.False(Evaluate(phoneState, before.AddMinutes(1)).IsLocked);
        Assert.True(Evaluate(pcState, before.AddMinutes(1)).IsLocked);
        var afterBonus = Evaluate(phoneState, phoneState.DevicePinBonusUntilUtc!.Value.AddSeconds(1));
        Assert.True(afterBonus.IsLocked);
        Assert.Equal(LockEngineReason.LockNow, afterBonus.Reason);

        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "pin-bonus");
        Assert.Equal("device-bonus|Phone|20", audit.Detail);
        var alert = await h.Db.Alerts.SingleAsync(a => a.Type == "pin-override");
        var (_, enDetail) = AlertText.Render(alert, "en");
        var (_, esDetail) = AlertText.Render(alert, "es-MX");
        Assert.Contains("Phone", enDetail);
        Assert.Contains("20", enDetail);
        Assert.Contains("Phone", esDetail);
        Assert.Contains("20", esDetail);

        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, Guid.NewGuid(), LockAction.Bonus, 15);
        var bonusState = await h.Locks.GetDeviceStateAsync(h.Family.Id, h.Child.Id);
        Assert.NotNull(bonusState.BonusUntilUtc);
        Assert.Equal(15, bonusState.BonusMinutes);
        var phoneAfter = await StateForAsync(h, h.Phone);
        var pcAfter = await StateForAsync(h, h.Pc);
        Assert.False(phoneAfter.ManualLock);
        Assert.False(pcAfter.ManualLock);
        Assert.Null(phoneAfter.DevicePinBonusUntilUtc);
        Assert.NotNull(phoneAfter.BonusUntilUtc);
        Assert.NotNull(pcAfter.BonusUntilUtc);
    }

    [Fact]
    public async Task Child_level_pin_unlock_until_next_is_per_device_and_uses_each_device_zone()
    {
        await using var h = await NewHarnessAsync("America/Hermosillo", "UTC");
        var schedule = new Schedule
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "All day",
            DaysMask = 127, StartMinutes = 0, EndMinutes = 23 * 60 + 59, IsEnabled = true
        };
        h.Db.Schedules.Add(schedule);
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.ManualLock = true;
        await h.Db.SaveChangesAsync();
        var before = DateTime.UtcNow;

        var dto = await h.Locks.ApplyDeviceOverrideAsync(
            await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id),
            new DeviceOverrideRequest("unlock-until-next", null, before));

        var phoneRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        var schedules = new[] { new ScheduleDto(schedule.Id, schedule.Name, schedule.DaysMask, schedule.StartMinutes, schedule.EndMinutes, true) };
        var hermosillo = TimeZoneResolver.Resolve("America/Hermosillo");
        var utc = TimeZoneInfo.Utc;
        var expectedPhone = LockRules.NextLockCycleUtc(schedules, hermosillo, before, null)!.Value;
        var expectedPc = LockRules.NextLockCycleUtc(schedules, utc, before, null)!.Value;
        Assert.NotEqual(expectedPhone, expectedPc);
        Assert.Equal(expectedPhone, phoneRow.PinUnlockUntilUtc);
        Assert.Null(pcRow.PinUnlockUntilUtc);
        Assert.True(dto.ManualLock);
        Assert.Null(dto.UnlockUntilUtc);

        var childState = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.True(childState.ManualLock);
        Assert.Null(childState.UnlockUntilUtc);

        var phoneState = await StateForAsync(h, h.Phone);
        var pcState = await StateForAsync(h, h.Pc);
        Assert.False(phoneState.ManualLock);
        Assert.True(phoneState.BaseManualLock);
        Assert.Equal(expectedPhone, phoneState.DevicePinUnlockUntilUtc);
        Assert.True(pcState.ManualLock);
        Assert.False(Evaluate(phoneState, before.AddMinutes(1), hermosillo).IsLocked);
        Assert.True(Evaluate(phoneState, expectedPhone.AddSeconds(1), hermosillo).IsLocked);

        var audit = await h.Db.OverrideEvents.SingleAsync(e => e.Option == "pin-unlock-until-next");
        Assert.Contains($"until {expectedPhone:o}|Phone", audit.Detail);
        var alert = await h.Db.Alerts.SingleAsync(a => a.Type == "pin-override");
        var (_, detail) = AlertText.Render(alert, "en");
        Assert.Contains("Phone", detail);
    }

    [Fact]
    public async Task Dashboard_unlock_until_next_computes_each_device_deadline_in_its_own_zone()
    {
        await using var h = await NewHarnessAsync("America/Hermosillo", "UTC");
        var schedule = new Schedule
        {
            FamilyId = h.Family.Id, ChildId = h.Child.Id, Name = "All day",
            DaysMask = 127, StartMinutes = 0, EndMinutes = 23 * 60 + 59, IsEnabled = true
        };
        h.Db.Schedules.Add(schedule);
        var stateRow = await h.Db.LockStates.FirstAsync(s => s.ChildId == h.Child.Id);
        stateRow.ManualLock = true;
        await h.Db.SaveChangesAsync();
        var before = DateTime.UtcNow;

        await h.Locks.ApplyAsync(h.Family.Id, h.Child.Id, Guid.NewGuid(), LockAction.Unlock);
        var phoneRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pcRow = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        var schedules = new[] { new ScheduleDto(schedule.Id, schedule.Name, schedule.DaysMask, schedule.StartMinutes, schedule.EndMinutes, true) };
        var expectedPhone = LockRules.NextLockCycleUtc(schedules, TimeZoneResolver.Resolve("America/Hermosillo"), before, null)!.Value;
        var expectedPc = LockRules.NextLockCycleUtc(schedules, TimeZoneInfo.Utc, before, null)!.Value;
        Assert.Equal(expectedPhone, phoneRow.PinUnlockUntilUtc);
        Assert.Equal(expectedPc, pcRow.PinUnlockUntilUtc);
        Assert.NotEqual(expectedPhone, expectedPc);
        var childState = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.False(childState.ManualLock);
        Assert.NotNull(childState.UnlockUntilUtc);
        var phoneState = await StateForAsync(h, h.Phone);
        var pcState = await StateForAsync(h, h.Pc);
        Assert.Equal(expectedPhone, phoneState.DevicePinUnlockUntilUtc);
        Assert.Equal(expectedPc, pcState.DevicePinUnlockUntilUtc);
        Assert.False(Evaluate(phoneState, before.AddMinutes(1), TimeZoneResolver.Resolve("America/Hermosillo")).IsLocked);
        Assert.False(Evaluate(pcState, before.AddMinutes(1)).IsLocked);
    }

    [Fact]
    public void Device_zone_fallback_is_device_then_family_default_then_utc()
    {
        Assert.Equal("America/Hermosillo", DeviceTimeZonePolicy.EffectiveZone("America/Hermosillo", "America/Mexico_City").Id);
        Assert.Equal("America/Mexico_City", DeviceTimeZonePolicy.EffectiveZone("", "America/Mexico_City").Id);
        Assert.Equal("America/Mexico_City", DeviceTimeZonePolicy.EffectiveZone(null, "America/Mexico_City").Id);
        Assert.Equal("UTC", DeviceTimeZonePolicy.EffectiveZone(null, null).Id);
        Assert.Equal("UTC", DeviceTimeZonePolicy.EffectiveZone("  ", "").Id);
    }

    [Fact]
    public async Task Schedule_transitions_are_per_device_timezone_without_duplicate_spam()
    {
        await using var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job33-sched-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android, TimeZoneId = "America/Hermosillo" };
        var tablet = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Tablet", Platform = DevicePlatform.Android, TimeZoneId = "America/Hermosillo" };
        var pc = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "DEMO-PC", Platform = DevicePlatform.Windows, TimeZoneId = "UTC" };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.AddRange(phone, tablet, pc);
        db.Schedules.Add(new Schedule
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "School",
            DaysMask = 127,
            StartMinutes = 10 * 60, EndMinutes = 12 * 60, IsEnabled = true
        });
        await db.SaveChangesAsync();

        await ScheduleTransitionService.EvaluateAsync(db, new DateTime(2026, 12, 22, 15, 5, 0, DateTimeKind.Utc));
        Assert.Equal(0, await db.OverrideEvents.CountAsync(e => e.Option.StartsWith("schedule-")));
        Assert.Equal(2, await db.ScheduleZoneRuntimeStates.CountAsync());

        var t1 = new DateTime(2026, 12, 22, 17, 5, 0, DateTimeKind.Utc); // 10:05 Hermosillo, 17:05 UTC
        await ScheduleTransitionService.EvaluateAsync(db, t1);
        Assert.Equal(1, await db.OverrideEvents.CountAsync(e => e.Option == "schedule-start"));
        var start = await db.OverrideEvents.SingleAsync(e => e.Option == "schedule-start");
        Assert.Equal("School|America/Hermosillo|Phone, Tablet", start.Detail);

        await ScheduleTransitionService.EvaluateAsync(db, t1.AddMinutes(1));
        Assert.Equal(1, await db.OverrideEvents.CountAsync(e => e.Option == "schedule-start"));

        await ScheduleTransitionService.EvaluateAsync(db, new DateTime(2026, 12, 22, 19, 5, 0, DateTimeKind.Utc));
        Assert.Equal(1, await db.OverrideEvents.CountAsync(e => e.Option == "schedule-end"));
        var end = await db.OverrideEvents.SingleAsync(e => e.Option == "schedule-end");
        Assert.Equal("School|America/Hermosillo|Phone, Tablet", end.Detail);

        await ScheduleTransitionService.EvaluateAsync(db, new DateTime(2026, 12, 23, 10, 5, 0, DateTimeKind.Utc));
        var utcStart = await db.OverrideEvents.SingleAsync(e => e.Option == "schedule-start" && e.Detail.Contains("|UTC|"));
        Assert.Equal("School|UTC|DEMO-PC", utcStart.Detail);
        Assert.Equal(1, await db.OverrideEvents.CountAsync(e => e.Option == "schedule-start" && e.Detail.Contains("|UTC|")));
    }

    [Fact]
    public void Home_schedule_status_reflects_each_device_zone()
    {
        var phone = new Device { Name = "Phone", TimeZoneId = "America/Hermosillo" };
        var pc = new Device { Name = "DEMO-PC", TimeZoneId = "UTC" };
        var schedules = new[]
        {
            new ScheduleDto(Guid.NewGuid(), "School", 1 << (int)DayOfWeek.Tuesday, 10 * 60, 12 * 60, true)
        };
        var now = new DateTime(2026, 12, 22, 17, 5, 0, DateTimeKind.Utc);
        var phoneStatus = LockService.ScheduleStatus(phone, schedules, null, now);
        var pcStatus = LockService.ScheduleStatus(pc, schedules, null, now);
        Assert.True(phoneStatus.Locked);
        Assert.Equal("School", phoneStatus.Name);
        Assert.Equal(new DateTime(2026, 12, 22, 19, 0, 0, DateTimeKind.Utc), phoneStatus.EndsUtc);
        Assert.False(pcStatus.Locked);
        Assert.Null(pcStatus.Name);

        var fallback = new Device { Name = "NoZone", TimeZoneId = "" };
        Assert.Equal("America/Hermosillo", DeviceTimeZonePolicy.EffectiveZone(fallback.TimeZoneId, "America/Hermosillo").Id);
    }

    [Fact]
    public void Shared_engine_suspends_device_lock_then_relocks_and_pin_override_restores_manual_lock()
    {
        var now = new DateTime(2026, 12, 22, 17, 0, 0, DateTimeKind.Utc);
        var deviceState = new DeviceStateDto(
            Guid.NewGuid(), "Emma", null, false, null, null, null, null,
            [], [], [], [], [], now,
            BaseManualLock: false,
            DeviceLockActive: true,
            DeviceLockSuspendedUntilUtc: now.AddMinutes(15),
            DeviceLockKind: "focus");
        var oldShape = new DeviceStateDto(
            Guid.NewGuid(), "Emma", null, false, null, null, null, null,
            [], [], [], [], [], now);
        Assert.Null(oldShape.BaseManualLock);
        Assert.False(oldShape.DeviceLockActive);
        Assert.Null(oldShape.DeviceLockSuspendedUntilUtc);

        var during = Evaluate(deviceState, now.AddMinutes(1));
        Assert.False(during.IsLocked);
        Assert.Equal(LockOverrideKind.Bonus, during.ActiveOverride);
        Assert.Equal(14 * 60, during.TimeUntilLockSeconds);
        var after = Evaluate(deviceState, now.AddMinutes(16));
        Assert.True(after.IsLocked);
        Assert.Equal(LockEngineReason.LockNow, after.Reason);

        var pinState = oldShape with
        {
            BaseManualLock = true,
            ManualLock = false,
            DevicePinBonusStartUtc = now,
            DevicePinBonusUntilUtc = now.AddMinutes(15),
            DevicePinBonusMinutes = 15
        };
        Assert.False(Evaluate(pinState, now.AddMinutes(1)).IsLocked);
        Assert.True(Evaluate(pinState, now.AddMinutes(16)).IsLocked);
    }

    [Fact]
    public void New_strings_and_dashboard_plumbing_exist_in_english_and_spanish()
    {
        var root = FindRoot();
        var en = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx"));
        var es = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx"));
        foreach (var key in new[]
                 {
                     "Activity.PinSuspendedDeviceLockDetail", "Activity.PinBonusDeviceDetail",
                     "Activity.PinUnlockDeviceDetail", "Activity.ScheduleZoneDetail",
                     "Activity.ScheduleZoneDevicesDetail", "Home.LockBadgeSchedule", "Home.ScheduleBadgeTitle",
                     "Alert.PinOverride.BonusDetail"
                 })
        {
            Assert.Contains($"name=\"{key}\"", en, StringComparison.Ordinal);
            Assert.Contains($"name=\"{key}\"", es, StringComparison.Ordinal);
        }
        Assert.DoesNotContain("—", en[en.IndexOf("name=\"Activity.PinSuspendedDeviceLockDetail\"", StringComparison.Ordinal)..]);
        Assert.DoesNotContain("—", es[es.IndexOf("name=\"Activity.PinSuspendedDeviceLockDetail\"", StringComparison.Ordinal)..]);

        var home = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor"));
        Assert.Contains("LockService.ScheduleStatus", home, StringComparison.Ordinal);
        Assert.Contains("schedule.Locked", home, StringComparison.Ordinal);
        Assert.Contains("Home.StateLocked", home, StringComparison.Ordinal);
        Assert.Contains("Home.StatusLockedScheduleUntil", File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Services", "DashboardHomeText.cs")), StringComparison.Ordinal);

        var windows = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Client.Windows", "LockRuntime.cs"));
        Assert.Contains("DeviceLockSuspendedUntilUtc", windows, StringComparison.Ordinal);
        Assert.Contains("DevicePinBonusUntilUtc", windows, StringComparison.Ordinal);
        Assert.Contains("BaseManualLock", windows, StringComparison.Ordinal);

        var android = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java", "net", "opcontrol", "parental", "core", "LockEngine.kt"));
        Assert.Contains("deviceLockSuspendedUntilUtc", android, StringComparison.Ordinal);
        Assert.Contains("devicePinBonusUntilUtc", android, StringComparison.Ordinal);
        var androidRuntime = File.ReadAllText(Path.Combine(root, "android", "app", "src", "main", "java", "net", "opcontrol", "parental", "core", "LockRuntime.kt"));
        Assert.Contains("deviceLockSuspendedUntilUtc", androidRuntime, StringComparison.Ordinal);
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
        public IHubClients Clients { get; } = new RecordingClients();
        public IGroupManager Groups { get; } = new RecordingGroups();
    }

    private sealed class RecordingClients : IHubClients
    {
        public IClientProxy All => new NoopProxy();
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => new NoopProxy();
        public IClientProxy Client(string connectionId) => new NoopProxy();
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => new NoopProxy();
        public IClientProxy Group(string groupName) => new NoopProxy();
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => new NoopProxy();
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => new NoopProxy();
        public IClientProxy User(string userId) => new NoopProxy();
        public IClientProxy Users(IReadOnlyList<string> userIds) => new NoopProxy();
    }

    private sealed class NoopProxy : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }

    private sealed class RecordingGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }
}
