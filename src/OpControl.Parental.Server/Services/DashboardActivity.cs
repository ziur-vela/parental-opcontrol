// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Server.Services;

public enum ActivityPeriod
{
    Day,
    Week,
    Month
}

public sealed record ActivityRange(
    ActivityPeriod Period,
    DateTime StartLocal,
    DateTime EndLocal,
    DateTime PreviousStartLocal,
    DateTime PreviousEndLocal)
{
    public int Days => Math.Max(1, (int)(EndLocal - StartLocal).TotalDays);

    public DateTime StartUtc(TimeZoneInfo tz) => UsageService.ToUtc(DateTime.SpecifyKind(StartLocal, DateTimeKind.Unspecified), tz);

    public DateTime EndUtc(TimeZoneInfo tz) => UsageService.ToUtc(DateTime.SpecifyKind(EndLocal, DateTimeKind.Unspecified), tz);

    public DateTime PreviousStartUtc(TimeZoneInfo tz) => UsageService.ToUtc(DateTime.SpecifyKind(PreviousStartLocal, DateTimeKind.Unspecified), tz);

    public DateTime PreviousEndUtc(TimeZoneInfo tz) => UsageService.ToUtc(DateTime.SpecifyKind(PreviousEndLocal, DateTimeKind.Unspecified), tz);
}

public sealed record ActivityBucket(DateTime LocalStart, IReadOnlyDictionary<Guid, int> ByDevice, int Total);

public sealed record ActivityIntervalPoint(DateTime StartUtc, int DurationSeconds, Guid DeviceId);

public sealed record ActivityComparison(bool HasComparison, int DeltaSeconds);

/// <summary>
/// Pure day/week/month ranges, local-time buckets and previous-period comparison
/// for the Activity tab. Everything uses the family's time zone, never the server's.
/// </summary>
public static class DashboardActivity
{
    public static ActivityRange For(ActivityPeriod period, DateTime anchorLocal)
    {
        var anchor = anchorLocal.Date;
        return period switch
        {
            ActivityPeriod.Week => new ActivityRange(period,
                anchor.AddDays(-6), anchor.AddDays(1),
                anchor.AddDays(-13), anchor.AddDays(-6)),
            ActivityPeriod.Month => MonthRange(anchor),
            _ => new ActivityRange(period, anchor, anchor.AddDays(1), anchor.AddDays(-1), anchor)
        };
    }

    private static ActivityRange MonthRange(DateTime anchor)
    {
        var start = new DateTime(anchor.Year, anchor.Month, 1);
        var end = start.AddMonths(1);
        var previous = start.AddMonths(-1);
        return new ActivityRange(ActivityPeriod.Month, start, end, previous, start);
    }

    public static List<ActivityBucket> BuildBuckets(
        ActivityRange range,
        IEnumerable<ActivityIntervalPoint> intervals,
        TimeZoneInfo tz)
    {
        var count = range.Period == ActivityPeriod.Day ? 24 : range.Days;
        var byDevice = new List<Dictionary<Guid, int>>(count);
        for (var i = 0; i < count; i++) byDevice.Add([]);

        foreach (var interval in intervals.Where(i => i.DurationSeconds > 0))
        {
            var local = TimeZoneInfo.ConvertTimeFromUtc(
                DateTime.SpecifyKind(interval.StartUtc, DateTimeKind.Utc), tz);
            var index = range.Period == ActivityPeriod.Day
                ? (local.Date - range.StartLocal.Date).Days * 24 + local.Hour
                : (local.Date - range.StartLocal.Date).Days;
            if (index < 0 || index >= count) continue;
            var map = byDevice[index];
            map[interval.DeviceId] = map.GetValueOrDefault(interval.DeviceId) + interval.DurationSeconds;
        }

        var buckets = new List<ActivityBucket>(count);
        for (var i = 0; i < count; i++)
        {
            var localStart = range.Period == ActivityPeriod.Day
                ? range.StartLocal.AddHours(i)
                : range.StartLocal.AddDays(i);
            buckets.Add(new ActivityBucket(localStart, byDevice[i], byDevice[i].Values.Sum()));
        }
        return buckets;
    }

    public static string ShortDuration(int seconds)
    {
        var value = Math.Max(0, seconds);
        var span = TimeSpan.FromSeconds(value);
        if (span.TotalHours >= 1)
            return span.Minutes == 0
                ? $"{(int)span.TotalHours}h"
                : $"{(int)span.TotalHours}h {span.Minutes:00}m";
        return $"{span.Minutes}m";
    }

    public static ActivityComparison Compare(int totalSeconds, int previousSeconds) =>
        previousSeconds > 0
            ? new ActivityComparison(true, totalSeconds - previousSeconds)
            : new ActivityComparison(false, 0);

    public static DateTime LocalToday(TimeZoneInfo tz, DateTime utcNow) =>
        DateTime.SpecifyKind(
            DateOnly.FromDateTime(TimeZoneInfo.ConvertTimeFromUtc(DateTime.SpecifyKind(utcNow, DateTimeKind.Utc), tz))
                .ToDateTime(TimeOnly.MinValue),
            DateTimeKind.Unspecified);
}
