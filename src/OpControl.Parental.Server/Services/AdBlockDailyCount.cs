// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>
/// Sums the silent ad/tracker blocks reported by each device today. A device's
/// count is only used when its local date (child/device time zone) matches the
/// current day there, so a stale count from yesterday never shows as today's.
/// </summary>
public static class AdBlockDailyCount
{
    public static int Today(IEnumerable<Device> devices, DateTime nowUtc)
    {
        var total = 0;
        foreach (var device in devices)
        {
            if (device.AdBlocksCount is not { } count || count <= 0) continue;
            if (!DateOnly.TryParseExact(device.AdBlocksDate, "yyyy-MM-dd",
                    System.Globalization.CultureInfo.InvariantCulture,
                    System.Globalization.DateTimeStyles.None, out var reported)) continue;
            var zone = TimeZoneResolver.Resolve(device.TimeZoneId);
            var localNow = TimeZoneInfo.ConvertTimeFromUtc(DateTime.SpecifyKind(nowUtc, DateTimeKind.Utc), zone);
            if (reported == DateOnly.FromDateTime(localNow)) total += count;
        }
        return total;
    }
}
