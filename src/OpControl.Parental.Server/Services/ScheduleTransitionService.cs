// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

public sealed class ScheduleTransitionService : BackgroundService
{
    private readonly IServiceScopeFactory _scopes;
    private readonly ILogger<ScheduleTransitionService> _logger;

    public ScheduleTransitionService(IServiceScopeFactory scopes, ILogger<ScheduleTransitionService> logger)
    {
        _scopes = scopes;
        _logger = logger;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromSeconds(30));
        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                using var scope = _scopes.CreateScope();
                var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
                await EvaluateAsync(db, DateTime.UtcNow, stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogWarning(ex, "Schedule transition evaluation failed");
            }

            try { await timer.WaitForNextTickAsync(stoppingToken); }
            catch (OperationCanceledException) { break; }
        }
    }

    /// <summary>
    /// Evaluates schedule start/end transitions per child and per effective device time zone.
    /// Devices in the same zone share one transition state; devices in different zones are
    /// evaluated independently so a Hermosillo phone and a UTC device both get correct events.
    /// </summary>
    public static async Task EvaluateAsync(ParentalDbContext db, DateTime now, CancellationToken ct = default)
    {
        var children = await db.Children.AsNoTracking()
            .Select(c => new { c.Id, c.FamilyId })
            .ToListAsync(ct);
        var familyZones = await db.FamilySettings.AsNoTracking()
            .ToDictionaryAsync(s => s.FamilyId, s => s.TimeZoneId, ct);

        foreach (var child in children)
        {
            var schedules = await db.Schedules.AsNoTracking()
                .Where(s => s.ChildId == child.Id)
                .Select(s => new ScheduleDto(s.Id, s.Name, s.DaysMask, s.StartMinutes, s.EndMinutes, s.IsEnabled))
                .ToListAsync(ct);

            var devices = await db.Devices.AsNoTracking()
                .Where(d => d.ChildId == child.Id && !d.IsRevoked)
                .Select(d => new { d.Id, d.Name, d.TimeZoneId })
                .ToListAsync(ct);
            familyZones.TryGetValue(child.FamilyId, out var familyZoneId);
            var zones = devices
                .GroupBy(d => DeviceTimeZonePolicy.EffectiveZone(d.TimeZoneId, familyZoneId).Id, StringComparer.OrdinalIgnoreCase)
                .ToDictionary(
                    g => g.Key,
                    g => g.Select(d => d.Name).OrderBy(n => n, StringComparer.OrdinalIgnoreCase).ToList(),
                    StringComparer.OrdinalIgnoreCase);
            if (zones.Count == 0)
            {
                var fallback = DeviceTimeZonePolicy.EffectiveZone(null, familyZoneId).Id;
                zones[fallback] = [];
            }

            var states = await db.ScheduleZoneRuntimeStates
                .Where(s => s.ChildId == child.Id)
                .ToListAsync(ct);

            foreach (var (zoneId, deviceNames) in zones)
            {
                var tz = TimeZoneResolver.Resolve(zoneId);
                var active = LockRules.ActiveSchedule(schedules, tz, now);
                var state = states.FirstOrDefault(s => string.Equals(s.TimeZoneId, zoneId, StringComparison.OrdinalIgnoreCase));
                if (state is null)
                {
                    db.ScheduleZoneRuntimeStates.Add(new ScheduleZoneRuntimeState
                    {
                        FamilyId = child.FamilyId,
                        ChildId = child.Id,
                        TimeZoneId = zoneId,
                        ActiveScheduleId = active?.Id,
                        ActiveScheduleName = active?.Name,
                        UpdatedUtc = now
                    });
                    continue;
                }

                if (state.ActiveScheduleId == active?.Id && state.ActiveScheduleName == active?.Name)
                    continue;

                var previousName = state.ActiveScheduleName;
                state.ActiveScheduleId = active?.Id;
                state.ActiveScheduleName = active?.Name;
                state.UpdatedUtc = now;

                if (active is not null)
                {
                    db.OverrideEvents.Add(new OverrideEvent
                    {
                        FamilyId = child.FamilyId,
                        ChildId = child.Id,
                        Option = "schedule-start",
                        Detail = FormatDetail(active.Name, zoneId, deviceNames),
                        CreatedUtc = now
                    });
                }
                else
                {
                    db.OverrideEvents.Add(new OverrideEvent
                    {
                        FamilyId = child.FamilyId,
                        ChildId = child.Id,
                        Option = "schedule-end",
                        Detail = FormatDetail(previousName ?? "", zoneId, deviceNames),
                        CreatedUtc = now
                    });
                }
            }

            foreach (var stale in states.Where(s => !zones.Keys.Contains(s.TimeZoneId, StringComparer.OrdinalIgnoreCase)))
                db.ScheduleZoneRuntimeStates.Remove(stale);
        }

        await db.SaveChangesAsync(ct);
    }

    private static string FormatDetail(string scheduleName, string zoneId, IReadOnlyList<string> deviceNames)
    {
        var devices = deviceNames.Count == 0 ? "" : "|" + string.Join(", ", deviceNames);
        return $"{scheduleName}|{zoneId}{devices}";
    }
}
