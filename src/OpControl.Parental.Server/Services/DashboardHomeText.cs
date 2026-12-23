// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Server.Services;

public enum HomeStatusState
{
    LockedSchedule,
    LockedDailyLimit,
    LockedManual,
    LockedFocus,
    LockedDevice,
    Bonus,
    UnlockedUntil,
    FreeTime,
    NoLimit,
    AllLocked,
    SomeLocked
}

public enum HomeStatusTone
{
    Locked,
    Bonus,
    Unlocked,
    NoLimit
}

public sealed record HomeDeviceLock(
    Guid Id,
    string Name,
    bool Active,
    string? Kind,
    DateTime? UntilUtc,
    bool Suspended,
    DateTime? SuspendedUntilUtc,
    DateTime? PinBonusUntilUtc,
    DateTime? PinUnlockUntilUtc);

public sealed record HomeStatusInput(
    bool ChildLocked,
    string? ChildReason,
    string? ScheduleName,
    DateTime? ChildEndsUtc,
    DateTime? BonusUntilUtc,
    int? BonusMinutes,
    DateTime? UnlockedUntilUtc,
    HomeDeviceLock? Device,
    IReadOnlyList<HomeDeviceLock> Devices,
    bool AllSelected,
    bool LimitEnabled,
    int LimitMinutes,
    int UsedTodaySeconds,
    int? LimitRemainingSeconds,
    string? ActiveApp,
    string? ParentName,
    DateTime? NextScheduleLockUtc,
    string? NextScheduleName,
    DateTime NowUtc);

public sealed record HomeStatusResult(
    HomeStatusState State,
    string Big,
    string Subtitle,
    HomeStatusTone Tone,
    DateTime? NextLockUtc,
    string? NextLockName);

/// <summary>Pure status-card wording for every Home state, shared with the tests.</summary>
public static class DashboardHomeText
{
    public static string CompactDuration(int seconds)
    {
        var value = Math.Max(0, seconds);
        var span = TimeSpan.FromSeconds(value);
        if (span.TotalHours >= 1)
            return span.Minutes == 0 ? $"{(int)span.TotalHours}h" : $"{(int)span.TotalHours}h {span.Minutes:00}m";
        return $"{Math.Max(1, span.Minutes)}m";
    }

    public static bool DeviceLockEffective(HomeDeviceLock device, DateTime nowUtc) =>
        device.Active
        && (device.UntilUtc is null || device.UntilUtc > nowUtc)
        && !(device.Suspended && device.SuspendedUntilUtc is { } suspended && suspended > nowUtc);

    public static HomeStatusResult Describe(HomeStatusInput input,
        Func<string, object[], string> t, Func<DateTime, string> formatTime)
    {
        string T(string key, params object[] args) => t(key, args);
        var now = input.NowUtc;
        var nextLock = input.NextScheduleLockUtc;
        var nextName = input.NextScheduleName;

        HomeStatusResult Make(HomeStatusState state, string big, string subtitle, HomeStatusTone tone) =>
            new(state, big, subtitle, tone, nextLock, nextName);

        string FreeSubtitle() => input.ActiveApp is { Length: > 0 } app
            ? T("Home.StatusUnlockedUsing", app)
            : T("Home.StatusUnlocked");

        HomeStatusResult LockedSchedule() =>
            Make(HomeStatusState.LockedSchedule,
                input.ScheduleName is { Length: > 0 } name
                    ? (input.ChildEndsUtc is { } ends
                        ? T("Home.StatusLockedScheduleUntil", name, formatTime(ends))
                        : T("Home.StatusLockedSchedule", name))
                    : T("Home.StatusLockedSchedule", T("Home.ASchedule")),
                T("Home.StatusScheduleSub"), HomeStatusTone.Locked);

        HomeStatusResult LockedDailyLimit() => Make(HomeStatusState.LockedDailyLimit,
            input.ChildEndsUtc is { } dailyEnd
                ? T("Home.StatusLockedDailyLimitUntil", formatTime(dailyEnd))
                : T("Home.StatusLockedDailyLimit"),
            T("Home.StatusDailyLimitSub"), HomeStatusTone.Locked);

        HomeStatusResult LockedManual() => Make(HomeStatusState.LockedManual,
            T("Home.StatusLockedBy", input.ParentName is { Length: > 0 } parent ? parent : T("Home.AParent")),
            T("Home.StatusManualSub"), HomeStatusTone.Locked);

        HomeStatusResult BonusResult(DateTime until)
        {
            var left = Math.Max(0, (int)Math.Ceiling((until - now).TotalSeconds));
            return Make(HomeStatusState.Bonus,
                T("Home.StatusBonusLeft", CompactDuration(left)),
                input.ActiveApp is { Length: > 0 } app
                    ? T("Home.StatusBonusUsing", app)
                    : T("Home.StatusBonusActive"),
                HomeStatusTone.Bonus);
        }

        HomeStatusResult UnlockedUntil(DateTime until) => Make(HomeStatusState.UnlockedUntil,
            T("Home.StatusUnlockedUntil", formatTime(until)), FreeSubtitle(), HomeStatusTone.Unlocked);

        // A single selected device follows its own lock, focus, device bonus and unlock rules first.
        if (!input.AllSelected && input.Device is { } device)
        {
            if (DeviceLockEffective(device, now))
            {
                var focus = string.Equals(device.Kind, "focus", StringComparison.OrdinalIgnoreCase);
                if (focus)
                    return Make(HomeStatusState.LockedFocus,
                        device.UntilUtc is { } focusUntil
                            ? T("Home.StatusLockedFocusUntil", formatTime(focusUntil))
                            : T("Home.StatusLockedFocus"),
                        T("Home.StatusFocusSub"), HomeStatusTone.Locked);
                var lockedBy = input.ParentName is { Length: > 0 } parentName ? parentName : T("Home.AParent");
                return Make(HomeStatusState.LockedDevice,
                    device.UntilUtc is { } deviceUntil
                        ? T("Home.StatusLockedByUntil", lockedBy, formatTime(deviceUntil))
                        : T("Home.StatusLockedBy", lockedBy),
                    T("Home.StatusLockedDeviceSub"), HomeStatusTone.Locked);
            }
            if (device.Active && device.Suspended && device.SuspendedUntilUtc is { } suspended && suspended > now)
                return BonusResult(suspended);
            if (device.PinBonusUntilUtc is { } deviceBonus && deviceBonus > now)
                return BonusResult(deviceBonus);
            if (device.PinUnlockUntilUtc is { } deviceUnlock && deviceUnlock > now)
                return UnlockedUntil(deviceUnlock);
        }

        if (input.ChildLocked)
        {
            return input.ChildReason switch
            {
                "schedule" => LockedSchedule(),
                "daily-limit" => LockedDailyLimit(),
                _ => LockedManual()
            };
        }

        if (!input.AllSelected)
        {
            if (input.BonusUntilUtc is { } bonus && bonus > now) return BonusResult(bonus);
            if (input.UnlockedUntilUtc is { } unlocked && unlocked > now) return UnlockedUntil(unlocked);
        }
        else
        {
            var locked = input.Devices.Where(d => DeviceLockEffective(d, now)).ToList();
            if (locked.Count > 0 && locked.Count == input.Devices.Count)
                return Make(HomeStatusState.AllLocked, T("Home.StatusAllLocked"), T("Home.StatusAllLockedSub"), HomeStatusTone.Locked);
            if (locked.Count > 0)
                return Make(HomeStatusState.SomeLocked, T("Home.StatusSomeLocked"), T("Home.StatusSomeLockedSub"), HomeStatusTone.Bonus);
        }

        var hasLimit = input.LimitEnabled && input.LimitMinutes > 0;
        if (hasLimit)
        {
            var remaining = input.LimitRemainingSeconds
                ?? Math.Max(0, input.LimitMinutes * 60 - input.UsedTodaySeconds);
            if (remaining <= 0) return LockedDailyLimit();
            return Make(HomeStatusState.FreeTime, CompactDuration(remaining), FreeSubtitle(), HomeStatusTone.Unlocked);
        }

        return Make(HomeStatusState.NoLimit, T("Home.StatusNoLimit"), FreeSubtitle(), HomeStatusTone.NoLimit);
    }
}
