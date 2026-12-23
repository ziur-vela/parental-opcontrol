// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

public enum ScheduleBlockKind
{
    Locks,
    UsedByRules
}

public sealed record ScheduleBlock(
    int Day,
    Guid ScheduleId,
    string Name,
    int StartMinute,
    int EndMinute,
    int Lane,
    ScheduleBlockKind Kind);

public sealed record ScheduleWeekPlan(
    IReadOnlyList<DayOfWeek> DayOrder,
    IReadOnlyDictionary<DayOfWeek, IReadOnlyList<ScheduleBlock>> Days,
    int MaxLanes);

public enum ScheduleNextKind
{
    Lock,
    Unlock
}

public sealed record ScheduleNextEvent(DateTime WhenUtc, ScheduleNextKind Kind, string? ScheduleName);

/// <summary>
/// Pure week-view and "what happens next" math for the Schedule tab. Overnight
/// schedules wrap into the next day, overlapping windows get separate lanes so
/// neither is hidden, and rule-only schedules are marked so they look different
/// from lock schedules.
/// </summary>
public static class DashboardSchedule
{
    public static readonly IReadOnlyList<DayOfWeek> MondayFirst =
    [
        DayOfWeek.Monday, DayOfWeek.Tuesday, DayOfWeek.Wednesday, DayOfWeek.Thursday,
        DayOfWeek.Friday, DayOfWeek.Saturday, DayOfWeek.Sunday
    ];

    public static ScheduleWeekPlan BuildWeek(
        IReadOnlyList<ScheduleDto> schedules,
        IReadOnlyDictionary<Guid, int>? ruleUses = null)
    {
        var raw = new Dictionary<DayOfWeek, List<ScheduleBlock>>();
        foreach (var day in MondayFirst) raw[day] = [];

        foreach (var schedule in schedules.Where(s => s.IsEnabled))
        {
            if (schedule.StartMinutes == schedule.EndMinutes) continue;
            var kind = ruleUses is not null && ruleUses.TryGetValue(schedule.Id, out var uses) && uses > 0
                ? ScheduleBlockKind.UsedByRules
                : ScheduleBlockKind.Locks;
            for (var bit = 0; bit < 7; bit++)
            {
                if ((schedule.DaysMask & (1 << bit)) == 0) continue;
                var day = (DayOfWeek)bit;
                if (schedule.StartMinutes < schedule.EndMinutes)
                {
                    raw[day].Add(new ScheduleBlock(bit, schedule.Id, schedule.Name,
                        schedule.StartMinutes, schedule.EndMinutes, 0, kind));
                }
                else
                {
                    raw[day].Add(new ScheduleBlock(bit, schedule.Id, schedule.Name,
                        schedule.StartMinutes, 1440, 0, kind));
                    if (schedule.EndMinutes > 0)
                    {
                        var next = (DayOfWeek)((bit + 1) % 7);
                        raw[next].Add(new ScheduleBlock((bit + 1) % 7, schedule.Id, schedule.Name,
                            0, schedule.EndMinutes, 0, kind));
                    }
                }
            }
        }

        var maxLanes = 1;
        var result = new Dictionary<DayOfWeek, IReadOnlyList<ScheduleBlock>>();
        foreach (var day in MondayFirst)
        {
            var laneEnds = new List<int>();
            var placed = new List<ScheduleBlock>();
            foreach (var block in raw[day].OrderBy(b => b.StartMinute).ThenBy(b => b.EndMinute).ThenBy(b => b.Name))
            {
                var lane = -1;
                for (var i = 0; i < laneEnds.Count; i++)
                {
                    if (laneEnds[i] <= block.StartMinute)
                    {
                        lane = i;
                        break;
                    }
                }
                if (lane < 0)
                {
                    lane = laneEnds.Count;
                    laneEnds.Add(block.EndMinute);
                }
                else
                {
                    laneEnds[lane] = block.EndMinute;
                }
                placed.Add(block with { Lane = lane });
            }
            result[day] = placed.OrderBy(b => b.Lane).ThenBy(b => b.StartMinute).ToList();
            maxLanes = Math.Max(maxLanes, Math.Max(1, laneEnds.Count));
        }

        return new ScheduleWeekPlan(MondayFirst, result, maxLanes);
    }

    /// <summary>
    /// Active schedule unlock first (when one is running), then the next enabled
    /// schedule starts in chronological order.
    /// </summary>
    public static IReadOnlyList<ScheduleNextEvent> Upcoming(
        IReadOnlyList<ScheduleDto> schedules,
        TimeZoneInfo tz,
        DateTime nowUtc,
        int limit = 3)
    {
        var events = new List<ScheduleNextEvent>();
        var cursor = nowUtc;
        var active = LockRules.ActiveSchedule(schedules, tz, nowUtc);
        if (active is not null)
        {
            var end = LockRules.CurrentScheduleEnd(active, tz, nowUtc);
            if (end is { } endUtc && endUtc > nowUtc)
            {
                events.Add(new ScheduleNextEvent(endUtc, ScheduleNextKind.Unlock, active.Name));
                cursor = endUtc;
            }
        }

        while (events.Count < limit)
        {
            var next = LockRules.NextScheduleStartWithName(schedules, tz, cursor);
            if (next is null) break;
            events.Add(new ScheduleNextEvent(next.Utc, ScheduleNextKind.Lock, next.ScheduleName));
            cursor = next.Utc;
        }

        return events;
    }

    public static int RuleUseCount(
        IEnumerable<WebsiteRule> siteRules,
        IEnumerable<AppRule> appRules,
        Guid scheduleId) =>
        siteRules.Count(r => r.ScheduleId == scheduleId) + appRules.Count(r => r.ScheduleId == scheduleId);

    public static (int Sites, int Apps) RuleUseBreakdown(
        IEnumerable<WebsiteRule> siteRules,
        IEnumerable<AppRule> appRules,
        Guid scheduleId) =>
        (siteRules.Count(r => r.ScheduleId == scheduleId), appRules.Count(r => r.ScheduleId == scheduleId));
}
