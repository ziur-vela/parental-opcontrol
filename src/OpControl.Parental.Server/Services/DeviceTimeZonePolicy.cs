// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>
/// A device reports its Windows/IANA zone; the effective zone stays automatic
/// unless a parent explicitly overrides it on the device card.
/// </summary>
public static class DeviceTimeZonePolicy
{
    /// <summary>
    /// Deterministic effective device zone: the device's own zone when present, otherwise the
    /// explicit family default zone, otherwise UTC. Missing/blank ids are treated as unset;
    /// an unknown id resolves to UTC in <see cref="TimeZoneResolver"/>.
    /// </summary>
    public static TimeZoneInfo EffectiveZone(string? deviceTimeZoneId, string? familyDefaultTimeZoneId)
    {
        if (!string.IsNullOrWhiteSpace(deviceTimeZoneId))
            return TimeZoneResolver.Resolve(deviceTimeZoneId);
        if (!string.IsNullOrWhiteSpace(familyDefaultTimeZoneId))
            return TimeZoneResolver.Resolve(familyDefaultTimeZoneId);
        return TimeZoneInfo.Utc;
    }

    public static async Task<TimeZoneInfo> EffectiveZoneAsync(
        ParentalDbContext db, Guid familyId, string? deviceTimeZoneId, CancellationToken ct = default)
    {
        if (!string.IsNullOrWhiteSpace(deviceTimeZoneId))
            return TimeZoneResolver.Resolve(deviceTimeZoneId);
        var familyDefault = await db.FamilySettings.AsNoTracking()
            .Where(s => s.FamilyId == familyId)
            .Select(s => s.TimeZoneId)
            .FirstOrDefaultAsync(ct);
        return EffectiveZone(null, familyDefault);
    }

    public static void ApplyReported(Device device, string? reportedId)
    {
        if (string.IsNullOrWhiteSpace(reportedId)) return;
        var value = reportedId.Trim();
        if (value.Length > 80) value = value[..80];
        device.ReportedTimeZoneId = value;
        if (string.IsNullOrWhiteSpace(device.TimeZoneOverrideId))
            device.TimeZoneId = TimeZoneResolver.ToIanaId(value);
    }

    public static void ApplyOverride(Device device, string? overrideId)
    {
        if (string.IsNullOrWhiteSpace(overrideId) || string.Equals(overrideId, "auto", StringComparison.OrdinalIgnoreCase))
        {
            device.TimeZoneOverrideId = null;
            device.TimeZoneId = TimeZoneResolver.ToIanaId(device.ReportedTimeZoneId ?? device.TimeZoneId);
            return;
        }

        var zone = TimeZoneResolver.Resolve(overrideId);
        device.TimeZoneOverrideId = zone.Id;
        device.TimeZoneId = zone.Id;
    }
}
