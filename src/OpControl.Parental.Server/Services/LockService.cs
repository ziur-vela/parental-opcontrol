// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;

namespace OpControl.Parental.Server.Services;

public enum LockAction
{
    Lock,
    Unlock,
    Bonus
}

public static class DeviceLockKinds
{
    public const string Device = "device";
    public const string Focus = "focus";
}

public sealed class LockService
{
    private readonly ParentalDbContext _db;
    private readonly IHubContext<ParentalHub> _hub;
    private readonly DashboardEventBus _events;
    private readonly RuleService _rules;
    private readonly UsageService _usage;
    private readonly AlertService _alerts;
    private readonly ILogger<LockService> _logger;
    private readonly Luna.LunaStagingOptions _lunaStaging;

    public LockService(ParentalDbContext db, IHubContext<ParentalHub> hub, DashboardEventBus events, RuleService rules, UsageService usage, AlertService alerts, ILogger<LockService> logger, Luna.LunaStagingOptions? lunaStaging = null)
    {
        _db = db;
        _hub = hub;
        _events = events;
        _rules = rules;
        _usage = usage;
        _alerts = alerts;
        _logger = logger;
        _lunaStaging = lunaStaging ?? Luna.LunaStagingOptions.Disabled;
    }

    public async Task<LockState> EnsureLockStateAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var state = await _db.LockStates.FirstOrDefaultAsync(s => s.ChildId == childId && s.FamilyId == familyId, ct);
        if (state is not null)
            return state;

        state = new LockState { FamilyId = familyId, ChildId = childId, ManualLock = false, UpdatedUtc = DateTime.UtcNow };
        _db.LockStates.Add(state);
        await _db.SaveChangesAsync(ct);
        return state;
    }

    public async Task<LockStateDto> GetStateAsync(Guid familyId, Guid childId, string? timeZoneId = null, CancellationToken ct = default)
    {
        var child = await _db.Children.AsNoTracking().FirstOrDefaultAsync(c => c.Id == childId && c.FamilyId == familyId, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.ChildNotFound"));
        var state = await EnsureLockStateAsync(familyId, childId, ct);
        var schedules = await LoadScheduleDtosAsync(familyId, childId, ct);
        var zone = timeZoneId is null
            ? await DashboardTime.FamilyZoneAsync(_db, familyId, ct)
            : ResolveTimeZone(timeZoneId);
        var now = DateTime.UtcNow;
        var daily = await _usage.BuildDailyLimitAsync(familyId, childId, zone, now, ct);
        return BuildDto(state, schedules, zone, now, daily);
    }

    public async Task<DeviceStateDto> GetDeviceStateAsync(Guid familyId, Guid childId, CancellationToken ct = default) =>
        await GetDeviceStateAsync(familyId, childId, null, ct);

    public async Task<DeviceStateDto> GetDeviceStateForDeviceAsync(Device device, CancellationToken ct = default) =>
        await BuildDeviceStateAsync(device.FamilyId, device.ChildId, device.ClientLanguage, device, ct);

    public static bool IsDeviceLockActive(Device device, DateTime nowUtc) =>
        device.DeviceLockActive
        && (device.DeviceLockUntilUtc is null || device.DeviceLockUntilUtc.Value > nowUtc);

    public static bool IsDeviceLockEffective(Device device, DateTime nowUtc) =>
        IsDeviceLockActive(device, nowUtc)
        && !(device.DeviceLockSuspendedUntilUtc is { } suspended && suspended > nowUtc);

    private static string NormalizeDeviceLockKind(string? kind) =>
        string.Equals(kind, DeviceLockKinds.Focus, StringComparison.OrdinalIgnoreCase)
            ? DeviceLockKinds.Focus
            : DeviceLockKinds.Device;

    public async Task<DeviceStateDto> GetDeviceStateAsync(Guid familyId, Guid childId, string? deviceLanguage, CancellationToken ct = default) =>
        await BuildDeviceStateAsync(familyId, childId, deviceLanguage, null, ct);

    private async Task<DeviceStateDto> BuildDeviceStateAsync(Guid familyId, Guid childId, string? deviceLanguage, Device? device, CancellationToken ct)
    {
        var child = await _db.Children.AsNoTracking().FirstOrDefaultAsync(c => c.Id == childId && c.FamilyId == familyId, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.ChildNotFound"));
        var state = await EnsureLockStateAsync(familyId, childId, ct);
        var schedules = await LoadScheduleDtosAsync(familyId, childId, ct);
        var parentName = await ParentDisplayNameAsync(familyId, ct);
        var policy = await _rules.GetDevicePolicyAsync(familyId, childId, ct);
        var browserPolicy = await _rules.GetBrowserPolicyAsync(familyId, childId, ct);
        var tz = device is null
            ? await DashboardTime.FamilyZoneAsync(_db, familyId, ct)
            : await DeviceTimeZonePolicy.EffectiveZoneAsync(_db, familyId, device.TimeZoneId, ct);
        var now = DateTime.UtcNow;
        var dailyLimit = device is null
            ? await _usage.BuildDailyLimitAsync(familyId, childId, tz, now, ct)
            : await _usage.BuildDailyLimitForDeviceAsync(device, tz, now, ct);
        var appUsage = await _usage.AppUsageTodayAsync(familyId, childId, tz, now, ct);
        var limitSettings = await _usage.EnsureLimitAsync(familyId, childId, ct);
        var language = string.IsNullOrWhiteSpace(deviceLanguage)
            ? await FamilyLanguageAsync(familyId, ct)
            : AppCulture.Normalize(deviceLanguage);
        var childLuna = await _db.ChildLunaSettings.AsNoTracking()
            .FirstOrDefaultAsync(s => s.FamilyId == familyId && s.ChildId == childId, ct);
        var familyLuna = await _db.LunaFamilySettings.AsNoTracking()
            .FirstOrDefaultAsync(s => s.FamilyId == familyId, ct);
        var lunaEnabled = childLuna is { Enabled: true }
            && Luna.LunaReadiness.IsReady(familyLuna, _lunaStaging.AllowStagingProvider);
        var lunaAssistantEnabled = lunaEnabled && childLuna is { AssistantEnabled: true };
        var dto = new DeviceStateDto(
            childId, child.Name, parentName, state.ManualLock, state.UnlockUntilUtc, state.BonusUntilUtc,
            state.BonusMinutes, state.OverridePinHash, schedules, policy.Sites, policy.Apps, policy.Bonuses,
            policy.Categories, now, appUsage, dailyLimit, limitSettings.SpokenWarnings, language, lunaEnabled,
            LunaThemes.Normalize(childLuna?.Theme), browserPolicy, state.UnlockStartUtc, state.BonusStartUtc,
            LunaAssistantEnabled: lunaAssistantEnabled);
        if (device is null)
            return dto;

        var deviceLockRecordActive = IsDeviceLockActive(device, now);
        var deviceLockEffective = IsDeviceLockEffective(device, now);
        var pinBonusActive = device.PinBonusUntilUtc is { } pinBonus && pinBonus > now;
        var pinUnlockActive = device.PinUnlockUntilUtc is { } pinUnlock && pinUnlock > now;
        var legacyManualLock = (state.ManualLock && !pinBonusActive && !pinUnlockActive) || deviceLockEffective;
        return dto with
        {
            OverridePinHash = DeviceDailyLimitRules.PinHashFor(device, state.OverridePinHash),
            ManualLock = legacyManualLock,
            BaseManualLock = state.ManualLock,
            ReduceMicrosoftBackground = device.ReduceMicrosoftBackgroundConnections,
            DeviceLockActive = deviceLockRecordActive,
            DeviceLockUntilUtc = deviceLockRecordActive ? device.DeviceLockUntilUtc : null,
            DeviceLockKind = deviceLockRecordActive ? NormalizeDeviceLockKind(device.DeviceLockKind) : null,
            DeviceLockSuspendedUntilUtc = deviceLockRecordActive ? device.DeviceLockSuspendedUntilUtc : null,
            DevicePinUnlockStartUtc = device.PinUnlockStartUtc,
            DevicePinUnlockUntilUtc = device.PinUnlockUntilUtc,
            DevicePinBonusStartUtc = device.PinBonusStartUtc,
            DevicePinBonusUntilUtc = device.PinBonusUntilUtc,
            DevicePinBonusMinutes = device.PinBonusMinutes,
            ForceStopBlockedApps = device.ForceStopBlockedApps,
            TimerPillOnPhones = TimerPillPolicies.Normalize(device.TimerPillOnPhones)
        };
    }

    public static (bool Locked, string? Name, DateTime? EndsUtc) ScheduleStatus(
        Device device, IReadOnlyList<ScheduleDto> schedules, string? familyDefaultTimeZoneId, DateTime nowUtc)
    {
        var tz = DeviceTimeZonePolicy.EffectiveZone(device.TimeZoneId, familyDefaultTimeZoneId);
        var active = LockRules.ActiveSchedule(schedules, tz, nowUtc);
        if (active is null) return (false, null, null);
        return (true, active.Name, LockRules.CurrentScheduleEnd(active, tz, nowUtc));
    }

    private async Task<TimeZoneInfo> DeviceZoneAsync(Device device, CancellationToken ct) =>
        await DeviceTimeZonePolicy.EffectiveZoneAsync(_db, device.FamilyId, device.TimeZoneId, ct);

    private async Task<DateTime> DeviceNextLockCycleUtcAsync(Device device, IReadOnlyList<ScheduleDto> schedules, DateTime nowUtc, CancellationToken ct)
    {
        var zone = await DeviceZoneAsync(device, ct);
        var daily = await _usage.BuildDailyLimitForDeviceAsync(device, zone, nowUtc, ct);
        return LockRules.NextLockCycleUtc(schedules, zone, nowUtc, daily) ?? nowUtc;
    }

    private static void ClearDevicePinOverrides(Device device)
    {
        device.PinUnlockStartUtc = null;
        device.PinUnlockUntilUtc = null;
        device.PinBonusStartUtc = null;
        device.PinBonusUntilUtc = null;
        device.PinBonusMinutes = null;
    }

    private async Task ClearChildDevicePinOverridesAsync(Guid familyId, Guid childId, CancellationToken ct)
    {
        var devices = await _db.Devices
            .Where(d => d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked)
            .ToListAsync(ct);
        foreach (var item in devices)
            ClearDevicePinOverrides(item);
    }

    public async Task<LockStateDto> ApplyAsync(Guid familyId, Guid childId, Guid? parentId, LockAction action, int? minutes = null, CancellationToken ct = default)
    {
        var childExists = await _db.Children.AnyAsync(c => c.Id == childId && c.FamilyId == familyId, ct);
        if (!childExists)
            throw new InvalidOperationException(AppText.Get("Error.ChildNotFound"));

        var state = await EnsureLockStateAsync(familyId, childId, ct);
        var now = DateTime.UtcNow;
        var schedules = await LoadScheduleDtosAsync(familyId, childId, ct);
        var zone = await DashboardTime.FamilyZoneAsync(_db, familyId, ct);
        var daily = await _usage.BuildDailyLimitAsync(familyId, childId, zone, now, ct);
        DateTime? unlockUntil = null;

        switch (action)
        {
            case LockAction.Lock:
                state.ManualLock = true;
                state.UnlockStartUtc = null;
                state.UnlockUntilUtc = null;
                state.BonusStartUtc = null;
                state.BonusUntilUtc = null;
                state.BonusMinutes = null;
                await ClearChildDevicePinOverridesAsync(familyId, childId, ct);
                _db.OverrideEvents.Add(new OverrideEvent
                {
                    FamilyId = familyId,
                    ChildId = childId,
                    CreatedByParentId = parentId,
                    Option = "dashboard-lock",
                    CreatedUtc = now
                });
                break;
            case LockAction.Unlock:
                state.ManualLock = false;
                state.BonusStartUtc = null;
                state.BonusUntilUtc = null;
                state.BonusMinutes = null;
                unlockUntil = LockRules.NextLockCycleUtc(schedules, zone, now, daily);
                state.UnlockStartUtc = now;
                state.UnlockUntilUtc = unlockUntil;
                var devices = await _db.Devices
                    .Where(d => d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked)
                    .ToListAsync(ct);
                foreach (var device in devices)
                {
                    var deviceUnlockUntil = await DeviceNextLockCycleUtcAsync(device, schedules, now, ct);
                    device.PinUnlockStartUtc = now;
                    device.PinUnlockUntilUtc = deviceUnlockUntil;
                    device.PinBonusStartUtc = null;
                    device.PinBonusUntilUtc = null;
                    device.PinBonusMinutes = null;
                }
                _db.OverrideEvents.Add(new OverrideEvent
                {
                    FamilyId = familyId,
                    ChildId = childId,
                    CreatedByParentId = parentId,
                    Option = "dashboard-unlock",
                    Detail = $"until {unlockUntil:o}",
                    CreatedUtc = now
                });
                break;
            case LockAction.Bonus:
                var bonusMinutes = Math.Clamp(minutes ?? 15, 1, 1440);
                var (bonusStart, bonusEnd) = LockEngine.ExtendBonus(
                    state.BonusStartUtc, state.BonusUntilUtc, now, bonusMinutes);
                state.ManualLock = false;
                state.UnlockStartUtc = null;
                state.UnlockUntilUtc = null;
                state.BonusStartUtc = bonusStart;
                state.BonusUntilUtc = bonusEnd;
                state.BonusMinutes = bonusMinutes;
                await ClearChildDevicePinOverridesAsync(familyId, childId, ct);
                _db.OverrideEvents.Add(new OverrideEvent
                {
                    FamilyId = familyId,
                    ChildId = childId,
                    CreatedByParentId = parentId,
                    Option = "dashboard-bonus",
                    Minutes = bonusMinutes,
                    CreatedUtc = now
                });
                break;
            default:
                throw new ArgumentOutOfRangeException(nameof(action));
        }

        state.UpdatedUtc = now;
        await _db.SaveChangesAsync(ct);

        var dto = BuildDto(state, schedules, zone, now, daily);
        _events.PublishLockState(dto);
        await PublishDeviceStateAsync(familyId, childId, ct);
        _logger.LogInformation("Lock action {Action} applied to child {ChildId} (unlockUntil={UnlockUntilUtc} locked={Locked} reason={Reason})",
            action, childId, dto.UnlockUntilUtc, dto.IsLocked, dto.Reason);
        return dto;
    }

    public async Task<LockStateDto> ApplyDeviceOverrideAsync(Device device, DeviceOverrideRequest request, CancellationToken ct = default)
    {
        var state = await EnsureLockStateAsync(device.FamilyId, device.ChildId, ct);
        var now = DateTime.UtcNow;
        var applied = request.AppliedUtc is { } requested
            && requested <= now.AddMinutes(1)
            && requested > now.AddHours(-24)
                ? (requested.Kind == DateTimeKind.Utc ? requested : requested.ToUniversalTime())
                : now;
        var schedules = await LoadScheduleDtosAsync(device.FamilyId, device.ChildId, ct);
        var zone = await DeviceZoneAsync(device, ct);
        var daily = await _usage.BuildDailyLimitForDeviceAsync(device, zone, now, ct);
        DateTime? unlockUntil = null;
        if (request.Option == "app-bonus")
            return await ApplyDeviceAppBonusAsync(device, state, request, schedules, zone, daily, applied, now, ct);
        if (request.Option == "lock-now")
        {
            ClearDevicePinOverrides(device);
            ApplyDeviceLock(device, DeviceLockKinds.Device, null, null, applied);
            _db.OverrideEvents.Add(new OverrideEvent
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                Option = "pin-lock-now",
                Detail = device.Name,
                CreatedUtc = now
            });
            await _db.SaveChangesAsync(ct);
            var lockNowDto = BuildDto(state, schedules, zone, now, daily);
            _events.PublishLockState(lockNowDto);
            await PublishDeviceStateAsync(device.FamilyId, device.ChildId, ct);
            _events.PublishDeviceLockChanged(device.ChildId);
            _logger.LogInformation("Device lock now sent from device {DeviceId} for child {ChildId}", device.Id, device.ChildId);
            return lockNowDto;
        }
        var option = request.Option switch
        {
            "unlock-until-next" => "pin-unlock-until-next",
            "bonus" => "pin-bonus",
            _ => null
        } ?? throw new InvalidOperationException(AppText.Get("Error.UnknownOverride"));
        var bonusMinutes = Math.Clamp(request.Minutes ?? 15, 1, 1440);

        if (IsDeviceLockActive(device, now))
        {
            if (request.Option == "unlock-until-next")
            {
                ClearDeviceLock(device);
                _db.OverrideEvents.Add(new OverrideEvent
                {
                    FamilyId = device.FamilyId,
                    ChildId = device.ChildId,
                    DeviceId = device.Id,
                    Option = option,
                    Minutes = null,
                    CreatedUtc = now,
                    Detail = $"device-lock-cleared|{device.Name}"
                });
            }
            else
            {
                var from = device.DeviceLockSuspendedUntilUtc is { } suspendedUntil && suspendedUntil > now
                    ? suspendedUntil
                    : now;
                device.DeviceLockSuspendedUntilUtc = from.AddMinutes(bonusMinutes);
                _db.OverrideEvents.Add(new OverrideEvent
                {
                    FamilyId = device.FamilyId,
                    ChildId = device.ChildId,
                    DeviceId = device.Id,
                    Option = option,
                    Minutes = bonusMinutes,
                    CreatedUtc = now,
                    Detail = $"device-lock-suspended|{device.Name}|{bonusMinutes}"
                });
            }
            await _db.SaveChangesAsync(ct);

            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "pin-override",
                option == "pin-bonus"
                    ? new AlertContent("Alert.PinOverride.BonusTitle", "Alert.PinOverride.BonusDetail",
                        device.Name, bonusMinutes.ToString())
                    : new AlertContent("Alert.PinOverride.UnlockTitle", "Alert.PinOverride.UnlockDetail", device.Name),
                TimeSpan.FromMinutes(1), ct);

            var clearedDto = BuildDto(state, schedules, zone, now, daily);
            _events.PublishLockState(clearedDto);
            await PublishDeviceStateAsync(device.FamilyId, device.ChildId, ct);
            _events.PublishDeviceLockChanged(device.ChildId);
            _logger.LogInformation("Device PIN override {Option} affected device lock on {DeviceId} for child {ChildId} ({Minutes} min)",
                option, device.Id, device.ChildId, option == "pin-bonus" ? bonusMinutes : 0);
            return clearedDto;
        }

        if (request.Option == "unlock-until-next")
        {
            unlockUntil = LockRules.NextLockCycleUtc(schedules, zone, applied, daily);
            device.PinUnlockStartUtc = applied;
            device.PinUnlockUntilUtc = unlockUntil;
            device.PinBonusStartUtc = null;
            device.PinBonusUntilUtc = null;
            device.PinBonusMinutes = null;
        }
        else
        {
            var (bonusStart, bonusEnd) = LockEngine.ExtendBonus(
                device.PinBonusStartUtc, device.PinBonusUntilUtc, applied, bonusMinutes);
            device.PinUnlockStartUtc = null;
            device.PinUnlockUntilUtc = null;
            device.PinBonusStartUtc = bonusStart;
            device.PinBonusUntilUtc = bonusEnd;
            device.PinBonusMinutes = bonusMinutes;
        }

        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            Option = option,
            Minutes = request.Option == "bonus" ? bonusMinutes : null,
            CreatedUtc = now,
            Detail = request.Option == "unlock-until-next"
                ? $"until {unlockUntil:o}|{device.Name}" + (applied == now ? "" : $"|applied {applied:o}")
                : $"device-bonus|{device.Name}|{bonusMinutes}"
        });
        await _db.SaveChangesAsync(ct);

        await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "pin-override",
            option == "pin-bonus"
                ? new AlertContent("Alert.PinOverride.BonusTitle", "Alert.PinOverride.BonusDetail",
                    device.Name, bonusMinutes.ToString())
                : new AlertContent("Alert.PinOverride.UnlockTitle", "Alert.PinOverride.UnlockDetail", device.Name),
            TimeSpan.FromMinutes(1), ct);

        var dto = BuildDto(state, schedules, zone, now, daily);
        _events.PublishLockState(dto);
        await PublishDeviceStateAsync(device.FamilyId, device.ChildId, ct);
        _logger.LogInformation("Device PIN override {Option} applied only to device {DeviceId} for child {ChildId} (unlockUntil={UnlockUntilUtc})",
            option, device.Id, device.ChildId, unlockUntil);
        return dto;
    }

    public async Task<LockStateDto> ApplyDashboardDeviceBonusAsync(Device device, Guid? parentId, int minutes, CancellationToken ct = default)
    {
        var bonusMinutes = Math.Clamp(minutes, 1, 1440);
        var state = await EnsureLockStateAsync(device.FamilyId, device.ChildId, ct);
        var now = DateTime.UtcNow;
        var schedules = await LoadScheduleDtosAsync(device.FamilyId, device.ChildId, ct);
        var zone = await DeviceZoneAsync(device, ct);
        var daily = await _usage.BuildDailyLimitForDeviceAsync(device, zone, now, ct);
        var lockActive = IsDeviceLockActive(device, now);

        if (lockActive)
        {
            var from = device.DeviceLockSuspendedUntilUtc is { } suspendedUntil && suspendedUntil > now
                ? suspendedUntil
                : now;
            device.DeviceLockSuspendedUntilUtc = from.AddMinutes(bonusMinutes);
        }
        else
        {
            var baseStart = device.PinBonusStartUtc;
            var baseEnd = device.PinBonusUntilUtc;
            if (state.BonusUntilUtc is { } childEnd && (baseEnd is null || childEnd > baseEnd))
            {
                baseStart = null;
                baseEnd = childEnd;
            }
            var (bonusStart, bonusEnd) = LockEngine.ExtendBonus(baseStart, baseEnd, now, bonusMinutes);
            device.PinUnlockStartUtc = null;
            device.PinUnlockUntilUtc = null;
            device.PinBonusStartUtc = bonusStart;
            device.PinBonusUntilUtc = bonusEnd;
            device.PinBonusMinutes = bonusMinutes;
        }

        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = "dashboard-bonus-device",
            Minutes = bonusMinutes,
            CreatedUtc = now,
            Detail = lockActive
                ? $"device-lock-suspended|{device.Name}|{bonusMinutes}"
                : $"device-bonus|{device.Name}|{bonusMinutes}"
        });
        await _db.SaveChangesAsync(ct);

        var dto = BuildDto(state, schedules, zone, now, daily);
        _events.PublishLockState(dto);
        await PublishDeviceStateAsync(device.FamilyId, device.ChildId, ct);
        if (lockActive) _events.PublishDeviceLockChanged(device.ChildId);
        _logger.LogInformation("Dashboard bonus {Minutes} min applied only to device {DeviceId} for child {ChildId}",
            bonusMinutes, device.Id, device.ChildId);
        return dto;
    }

    /// <summary>A parent typed the PIN on a blocked app: only that app gets time, the device stays as it is.</summary>
    private async Task<LockStateDto> ApplyDeviceAppBonusAsync(Device device, LockState state, DeviceOverrideRequest request,
        IReadOnlyList<ScheduleDto> schedules, TimeZoneInfo zone, DailyLimitDto? daily, DateTime applied, DateTime now, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(request.Identity) || request.Identity.Length > 512)
            throw new InvalidOperationException(AppText.Get("Error.UnknownOverride"));
        var minutes = Math.Clamp(request.Minutes ?? 15, 1, 1440);
        await _rules.AddItemBonusAsync(device.FamilyId, device.ChildId, null, "app", request.Identity, minutes, applied, ct, record: false);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            Option = "item-bonus-app",
            Minutes = minutes,
            CreatedUtc = now,
            Detail = request.Identity.Trim()
        });
        await _db.SaveChangesAsync(ct);
        await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "pin-override",
            new AlertContent("Alert.PinOverride.BonusTitle", "Alert.PinOverride.BonusDetail", device.Name, minutes.ToString()),
            TimeSpan.FromMinutes(1), ct);
        var dto = BuildDto(state, schedules, zone, now, daily);
        _events.PublishLockState(dto);
        await PublishDeviceStateAsync(device.FamilyId, device.ChildId, ct);
        _logger.LogInformation("App time {Minutes} min for {Identity} given on device {DeviceId} for child {ChildId}",
            minutes, request.Identity, device.Id, device.ChildId);
        return dto;
    }

    public async Task<DeviceStateDto> LockDeviceAsync(Guid familyId, Guid deviceId, Guid? parentId, int? minutes, DateTime? untilUtc, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var until = ResolveDeviceLockUntil(minutes, untilUtc, now);
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.DeviceNotFound"));
        ApplyDeviceLock(device, DeviceLockKinds.Device, until, parentId, now);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = "device-lock",
            Detail = $"{device.Name}|{FormatAuditUntil(until)}",
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, device.ChildId, ct);
        _events.PublishDeviceLockChanged(device.ChildId);
        _logger.LogInformation("Device lock applied to {DeviceId} for child {ChildId} until {Until} by {ParentId}",
            device.Id, device.ChildId, until, parentId);
        return await GetDeviceStateForDeviceAsync(device, ct);
    }

    public async Task<DeviceStateDto> UnlockDeviceAsync(Guid familyId, Guid deviceId, Guid? parentId, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.DeviceNotFound"));
        ClearDeviceLock(device);

        // Bedtime, a lock for all devices or a used-up day would still hold it: "Unlock" frees this device from
        // those too, until the next lock, like the parent PIN on the device does.
        var state = await EnsureLockStateAsync(familyId, device.ChildId, ct);
        var schedules = await LoadScheduleDtosAsync(familyId, device.ChildId, ct);
        var zone = await DeviceZoneAsync(device, ct);
        var daily = await _usage.BuildDailyLimitForDeviceAsync(device, zone, now, ct);
        if (BuildDto(state, schedules, zone, now, daily).IsLocked)
        {
            ClearDevicePinOverrides(device);
            device.PinUnlockStartUtc = now;
            device.PinUnlockUntilUtc = LockRules.NextLockCycleUtc(schedules, zone, now, daily);
        }
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = "device-unlock",
            Detail = device.Name,
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, device.ChildId, ct);
        _events.PublishDeviceLockChanged(device.ChildId);
        _logger.LogInformation("Device lock cleared on {DeviceId} for child {ChildId} by {ParentId}",
            device.Id, device.ChildId, parentId);
        return await GetDeviceStateForDeviceAsync(device, ct);
    }

    public async Task<int> StartFocusAsync(Guid familyId, Guid childId, Guid? parentId, int? minutes, DateTime? untilUtc, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var now = DateTime.UtcNow;
        var until = ResolveDeviceLockUntil(minutes, untilUtc, now);
        var devices = await _db.Devices
            .Where(d => d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked && d.Platform == DevicePlatform.Android)
            .OrderBy(d => d.Name)
            .ToListAsync(ct);
        if (devices.Count == 0)
            throw new InvalidOperationException(AppText.Get("Error.NoAndroidDevices"));

        foreach (var device in devices)
            ApplyDeviceLock(device, DeviceLockKinds.Focus, until, parentId, now);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = childId,
            CreatedByParentId = parentId,
            Option = "focus-start",
            Detail = $"{string.Join(", ", devices.Select(d => d.Name))}|{FormatAuditUntil(until)}",
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, childId, ct);
        _events.PublishDeviceLockChanged(childId);
        _logger.LogInformation("Focus mode started for child {ChildId} on {Count} Android devices until {Until} by {ParentId}",
            childId, devices.Count, until, parentId);
        return devices.Count;
    }

    public async Task<int> EndFocusAsync(Guid familyId, Guid childId, Guid? parentId, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var now = DateTime.UtcNow;
        var devices = await _db.Devices
            .Where(d => d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked
                && d.DeviceLockActive && d.DeviceLockKind == DeviceLockKinds.Focus)
            .OrderBy(d => d.Name)
            .ToListAsync(ct);
        foreach (var device in devices)
            ClearDeviceLock(device);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = childId,
            CreatedByParentId = parentId,
            Option = "focus-end",
            Detail = string.Join(", ", devices.Select(d => d.Name)),
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, childId, ct);
        _events.PublishDeviceLockChanged(childId);
        _logger.LogInformation("Focus mode ended for child {ChildId} on {Count} devices by {ParentId}",
            childId, devices.Count, parentId);
        return devices.Count;
    }

    public async Task<int> ExpireDeviceLocksAsync(DateTime nowUtc, CancellationToken ct = default)
    {
        var due = await _db.Devices
            .Where(d => d.DeviceLockActive && d.DeviceLockUntilUtc != null && d.DeviceLockUntilUtc <= nowUtc)
            .ToListAsync(ct);
        if (due.Count == 0) return 0;
        foreach (var device in due)
        {
            var kind = NormalizeDeviceLockKind(device.DeviceLockKind);
            ClearDeviceLock(device);
            _db.OverrideEvents.Add(new OverrideEvent
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                Option = "device-lock-expired",
                Detail = $"{device.Name}|{kind}",
                CreatedUtc = nowUtc
            });
        }
        await _db.SaveChangesAsync(ct);
        foreach (var group in due.GroupBy(d => new { d.FamilyId, d.ChildId }))
        {
            await PublishDeviceStateAsync(group.Key.FamilyId, group.Key.ChildId, ct);
            _events.PublishDeviceLockChanged(group.Key.ChildId);
        }
        _logger.LogInformation("Expired {Count} device lock(s)", due.Count);
        return due.Count;
    }

    private static DateTime? ResolveDeviceLockUntil(int? minutes, DateTime? untilUtc, DateTime nowUtc)
    {
        if (minutes is not null && untilUtc is not null)
            throw new InvalidOperationException(AppText.Get("Error.LockDurationOneOption"));
        if (minutes is { } value)
        {
            if (value < 1 || value > 1440)
                throw new InvalidOperationException(AppText.Get("Error.LockMinutesRange"));
            return nowUtc.AddMinutes(value);
        }
        if (untilUtc is { } requested)
        {
            var until = requested.Kind switch
            {
                DateTimeKind.Utc => requested,
                DateTimeKind.Local => requested.ToUniversalTime(),
                _ => DateTime.SpecifyKind(requested, DateTimeKind.Utc)
            };
            if (until <= nowUtc)
                throw new InvalidOperationException(AppText.Get("Error.LockUntilFuture"));
            return until;
        }
        return null;
    }

    private static void ApplyDeviceLock(Device device, string kind, DateTime? untilUtc, Guid? parentId, DateTime nowUtc)
    {
        device.DeviceLockActive = true;
        device.DeviceLockUntilUtc = untilUtc;
        device.DeviceLockKind = kind;
        device.DeviceLockSetByParentId = parentId;
        device.DeviceLockSetUtc = nowUtc;
        device.DeviceLockSuspendedUntilUtc = null;
    }

    private static void ClearDeviceLock(Device device)
    {
        device.DeviceLockActive = false;
        device.DeviceLockUntilUtc = null;
        device.DeviceLockKind = null;
        device.DeviceLockSetByParentId = null;
        device.DeviceLockSetUtc = null;
        device.DeviceLockSuspendedUntilUtc = null;
    }

    private static string FormatAuditUntil(DateTime? until) =>
        until is { } value ? value.ToString("o") : "";

    public async Task SetPinAsync(Guid familyId, Guid childId, string pin, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        if (pin.Length is < 4 or > 12 || !pin.All(char.IsDigit))
            throw new InvalidOperationException(AppText.Get("Error.PinFormat"));
        var state = await EnsureLockStateAsync(familyId, childId, ct);
        state.OverridePinHash = PinHasher.Hash(pin);
        state.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, childId, ct);
    }

    /// <summary>Sets a PIN for one TV only, or goes back to the shared parent PIN with a null pin.</summary>
    public async Task SetTvPinAsync(Guid familyId, Guid deviceId, Guid? parentId, string? pin, CancellationToken ct = default)
    {
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId && !d.IsRevoked, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.DeviceNotFoundFamily"));
        if (!DeviceDailyLimitRules.IsTv(device))
            throw new InvalidOperationException(AppText.Get("Error.TvPinOnly"));
        if (pin is not null && (pin.Length is < 4 or > 12 || !pin.All(char.IsAsciiDigit)))
            throw new InvalidOperationException(AppText.Get("Error.PinFormat"));
        device.OwnPinHash = pin is null ? null : PinHasher.Hash(pin);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = pin is null ? "tv-pin-cleared" : "tv-pin-set",
            Detail = device.Name,
            CreatedUtc = DateTime.UtcNow
        });
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, device.ChildId, ct);
    }

    public async Task ClearPinAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var state = await EnsureLockStateAsync(familyId, childId, ct);
        state.OverridePinHash = null;
        state.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
        await PublishDeviceStateAsync(familyId, childId, ct);
    }

    public async Task<bool> HasPinAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var state = await EnsureLockStateAsync(familyId, childId, ct);
        return !string.IsNullOrWhiteSpace(state.OverridePinHash);
    }

    public async Task<List<OverrideEventDto>> GetHistoryAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        return await _db.OverrideEvents.AsNoTracking()
            .Where(e => e.FamilyId == familyId && e.ChildId == childId)
            .OrderByDescending(e => e.CreatedUtc)
            .Take(50)
            .Select(e => new OverrideEventDto(e.Id, e.Option, e.Minutes, e.CreatedUtc, e.Detail))
            .ToListAsync(ct);
    }

    public async Task PublishDeviceStateAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var devices = await _db.Devices.AsNoTracking()
            .Where(d => d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked)
            .ToListAsync(ct);
        if (devices.Count == 0)
        {
            var state = await GetDeviceStateAsync(familyId, childId, ct);
            await _hub.Clients.Group(DeviceGroups.Child(childId)).SendAsync(DeviceHubMethods.DeviceStateChanged, state);
            return;
        }
        foreach (var device in devices)
        {
            var state = await GetDeviceStateForDeviceAsync(device, ct);
            await _hub.Clients.Group(DeviceGroups.Device(device.Id)).SendAsync(DeviceHubMethods.DeviceStateChanged, state);
        }
    }

    public async Task<string> FamilyLanguageAsync(Guid familyId, CancellationToken ct = default) =>
        AppCulture.Normalize(await _db.Families.AsNoTracking().Where(f => f.Id == familyId).Select(f => f.DefaultLanguage).FirstOrDefaultAsync(ct));

    public async Task<LockStateDto> PublishCurrentStateAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var dto = await GetStateAsync(familyId, childId, null, ct);
        _events.PublishLockState(dto);
        await PublishDeviceStateAsync(familyId, childId, ct);
        return dto;
    }

    public async Task EnsureChildAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        if (!await _db.Children.AnyAsync(c => c.Id == childId && c.FamilyId == familyId, ct))
            throw new InvalidOperationException(AppText.Get("Error.ChildNotFound"));
    }

    private async Task<List<ScheduleDto>> LoadScheduleDtosAsync(Guid familyId, Guid childId, CancellationToken ct)
    {
        return await _db.Schedules.AsNoTracking()
            .Where(s => s.FamilyId == familyId && s.ChildId == childId)
            .OrderBy(s => s.StartMinutes)
            .Select(s => new ScheduleDto(s.Id, s.Name, s.DaysMask, s.StartMinutes, s.EndMinutes, s.IsEnabled))
            .ToListAsync(ct);
    }

    private async Task<string?> ParentDisplayNameAsync(Guid familyId, CancellationToken ct)
    {
        return await _db.Users.AsNoTracking()
            .Where(u => u.FamilyId == familyId)
            .OrderBy(u => u.RoleInFamily == FamilyRole.Owner ? 0 : 1)
            .Select(u => u.DisplayName)
            .FirstOrDefaultAsync(ct);
    }

    private static LockStateDto BuildDto(LockState state, IReadOnlyList<ScheduleDto> schedules, TimeZoneInfo tz, DateTime now, DailyLimitDto? daily = null)
    {
        var result = LockEngine.Evaluate(new LockEngineInput(
            state.ManualLock, state.UnlockStartUtc, state.UnlockUntilUtc,
            state.BonusStartUtc, state.BonusUntilUtc, state.BonusMinutes,
            schedules, daily, now, tz));
        return new LockStateDto(
            state.ChildId,
            result.IsLocked,
            state.ManualLock,
            state.UnlockUntilUtc,
            state.BonusUntilUtc,
            state.BonusMinutes,
            result.EndsUtc,
            now,
            LegacyReason(result),
            result.ScheduleName,
            result.TimeUntilLockSeconds,
            result.TimeUntilLockKind,
            result.TimeUntilLockIsUsage,
            result.NextLockAtUtc,
            result.NextScheduleLockUtc,
            result.NextScheduleName,
            result.ActiveOverride,
            result.ActiveOverrideStartUtc,
            result.ActiveOverrideEndUtc,
            result.LimitRemainingSeconds,
            result.LimitMinutes,
            result.UnlockedUntilUtc,
            result.HasPill);
    }

    public static string LegacyReason(LockEngineResult result) => LockEngine.LegacyReason(result);

    private static TimeZoneInfo ResolveTimeZone(string? id) => TimeZoneResolver.Resolve(id);
}
