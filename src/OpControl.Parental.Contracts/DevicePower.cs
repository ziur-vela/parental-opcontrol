// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

public enum DevicePowerAction
{
    Restart = 0,
    Sleep = 1,
    PowerOff = 2,
    ScreenOff = 3
}

public enum DevicePowerStatus
{
    Pending = 0,
    Accepted = 1,
    Done = 2,
    Failed = 3,
    Cancelled = 4
}

/// <summary>A parent-requested power action sent to the Windows client.</summary>
public sealed record DevicePowerCommandDto(
    Guid Id,
    DevicePowerAction Action,
    DateTime RunAtUtc,
    int NoticeSeconds);

/// <summary>The client's accepted / done / failed report for a power action.</summary>
public sealed record DevicePowerResultDto(
    Guid Id,
    DevicePowerAction Action,
    DevicePowerStatus Status,
    string? Detail,
    DateTime Utc);

public static class DevicePowerRules
{
    public const int MinimumNoticeSeconds = 5;
    public const int OneMinuteSeconds = 60;
    public const int FiveMinutesSeconds = 300;
    public const int SleepNoticeSeconds = 5;
    public const int ScreenOffNoticeSeconds = 0;

    /// <summary>Now maps to a 5-second notice so the child can read it.</summary>
    public static int NormalizeDelay(int seconds) =>
        seconds <= MinimumNoticeSeconds ? MinimumNoticeSeconds
        : seconds <= OneMinuteSeconds ? OneMinuteSeconds
        : FiveMinutesSeconds;

    public static bool CanCancel(DevicePowerStatus status, DateTime runAtUtc, DateTime nowUtc) =>
        status is DevicePowerStatus.Pending or DevicePowerStatus.Accepted && runAtUtc > nowUtc;

    public static bool Supports(DevicePlatform platform, DevicePowerAction action) =>
        Supports(platform, action, isTv: false);

    /// <summary>Android TV keeps Restart; Android phones keep ScreenOff. Other actions stay Windows only.</summary>
    public static bool Supports(DevicePlatform platform, DevicePowerAction action, bool isTv) =>
        platform == DevicePlatform.Windows
        || (platform == DevicePlatform.Android && (isTv ? action == DevicePowerAction.Restart : action == DevicePowerAction.ScreenOff));

    public static bool CanRequest(bool online, DevicePlatform platform) =>
        online && platform is DevicePlatform.Windows or DevicePlatform.Android;

    public static bool CanRequest(bool online, DevicePlatform platform, DevicePowerAction action) =>
        online && Supports(platform, action);

    public static bool CanRequest(bool online, DevicePlatform platform, DevicePowerAction action, bool isTv) =>
        online && Supports(platform, action, isTv);

    public static int NoticeSeconds(DevicePowerAction action, int requestedSeconds) => action switch
    {
        DevicePowerAction.Sleep => SleepNoticeSeconds,
        DevicePowerAction.ScreenOff => ScreenOffNoticeSeconds,
        _ => NormalizeDelay(requestedSeconds)
    };
}
