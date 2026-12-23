// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

public enum PlaceTransition
{
    None = 0,
    Arrived = 1,
    Left = 2
}

public sealed record HysteresisResult(
    bool Inside,
    string? CandidateKind,
    int CandidateCount,
    PlaceTransition Transition,
    bool Ignored,
    bool? AlertAllowed);

public static class LocationRules
{
    public const int MaxPointsPerBatch = 500;
    public const int MaxRequestsPerMinute = 30;
    public const int FreshAlertMinutes = 30;
    public const int StaleAfterMinutes = 10;
    public const int MinPlaceRadiusMeters = 100;
    public const int MaxPlaceRadiusMeters = 1000;
    public const int LowBatteryPercent = 10;
    public const int LowBatteryResetPercent = 15;
    public const int LiveDurationSeconds = 600;
    public const int RingDurationSeconds = 120;
    public const int MaxPointAgeDays = 30;
    public const double OutsideFactor = 1.5;
    public static readonly int[] AllowedHistoryDays = [0, 7, 30, 90];

    public static readonly string[] PermissionStates = ["granted", "approximate", "background-missing", "denied", "unknown"];

    public static string NormalizePermissionState(string? value)
    {
        var normalized = (value ?? "").Trim().ToLowerInvariant();
        return PermissionStates.Contains(normalized) ? normalized : "unknown";
    }

    public static string NormalizeSource(string? value)
    {
        var normalized = (value ?? "").Trim().ToLowerInvariant();
        return normalized is "gps" or "network" or "fused" or "passive" ? normalized : "unknown";
    }

    /// <summary>Returns null when the point is acceptable, otherwise a short reason key.</summary>
    public static string? ValidatePoint(LocationPointDto? point, DateTime nowUtc)
    {
        if (point is null) return "point-null";
        var clientId = (point.ClientId ?? "").Trim();
        if (clientId.Length == 0 || clientId.Length > 80) return "client-id";
        if (!double.IsFinite(point.Latitude) || point.Latitude < -90 || point.Latitude > 90) return "latitude";
        if (!double.IsFinite(point.Longitude) || point.Longitude < -180 || point.Longitude > 180) return "longitude";
        if (!double.IsFinite(point.AccuracyMeters) || point.AccuracyMeters < 0 || point.AccuracyMeters > 5000) return "accuracy";
        if (point.SpeedMps is { } speed && (!double.IsFinite(speed) || speed < 0 || speed > 150)) return "speed";
        if (point.BatteryPercent is { } battery && (battery < 0 || battery > 100)) return "battery";
        if (point.RecordedUtc == default) return "recorded-utc";
        var recorded = DateTime.SpecifyKind(point.RecordedUtc, DateTimeKind.Utc);
        if (recorded > nowUtc.AddMinutes(5)) return "future";
        if (recorded < nowUtc.AddDays(-MaxPointAgeDays)) return "too-old";
        return null;
    }

    public static double DistanceMeters(double lat1, double lon1, double lat2, double lon2)
    {
        const double earthRadius = 6371000.0;
        static double Rad(double value) => value * Math.PI / 180.0;
        var dLat = Rad(lat2 - lat1);
        var dLon = Rad(lon2 - lon1);
        var a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2)
            + Math.Cos(Rad(lat1)) * Math.Cos(Rad(lat2))
            * Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
        return 2 * earthRadius * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1 - a));
    }

    public static int ClampRadius(int radius) => Math.Clamp(radius, MinPlaceRadiusMeters, MaxPlaceRadiusMeters);

    /// <summary>
    /// Arrive/leave detection with hysteresis. Points with accuracy worse than the
    /// place radius are ignored. Leaving needs two consecutive outside points or one
    /// clearly outside point; arriving needs two consecutive inside points or one
    /// clearly inside point. That prevents flapping at the edge of the circle.
    /// </summary>
    public static HysteresisResult EvaluatePlace(
        bool inside, string? candidateKind, int candidateCount,
        double distanceMeters, double accuracyMeters, int radiusMeters)
    {
        if (radiusMeters <= 0) radiusMeters = MinPlaceRadiusMeters;
        if (!double.IsFinite(distanceMeters) || !double.IsFinite(accuracyMeters) || accuracyMeters > radiusMeters)
            return new HysteresisResult(inside, candidateKind, candidateCount, PlaceTransition.None, true, null);

        var isInside = distanceMeters <= radiusMeters;
        var clearlyInside = distanceMeters + accuracyMeters <= radiusMeters;
        var clearlyOutside = distanceMeters > radiusMeters * OutsideFactor && distanceMeters - accuracyMeters > radiusMeters;

        if (!inside)
        {
            if (!isInside)
                return new HysteresisResult(false, null, 0, PlaceTransition.None, false, null);
            var count = candidateKind == "inside" ? candidateCount + 1 : 1;
            if (clearlyInside || count >= 2)
                return new HysteresisResult(true, null, 0, PlaceTransition.Arrived, false, null);
            return new HysteresisResult(false, "inside", count, PlaceTransition.None, false, null);
        }
        else
        {
            if (isInside)
                return new HysteresisResult(true, null, 0, PlaceTransition.None, false, null);
            var count = candidateKind == "outside" ? candidateCount + 1 : 1;
            if (clearlyOutside || count >= 2)
                return new HysteresisResult(false, null, 0, PlaceTransition.Left, false, null);
            return new HysteresisResult(true, "outside", count, PlaceTransition.None, false, null);
        }
    }

    /// <summary>True when a point is old enough that an alert must not be pushed (record only).</summary>
    public static bool IsLateForAlerts(DateTime recordedUtc, DateTime nowUtc) =>
        nowUtc - DateTime.SpecifyKind(recordedUtc, DateTimeKind.Utc) > TimeSpan.FromMinutes(FreshAlertMinutes);

    public static bool IsStale(DateTime? recordedUtc, DateTime nowUtc) =>
        recordedUtc is null || nowUtc - DateTime.SpecifyKind(recordedUtc.Value, DateTimeKind.Utc) > TimeSpan.FromMinutes(StaleAfterMinutes);

    /// <summary>Compact age bucket used by the page wording and tests.</summary>
    public static string AgeBucket(TimeSpan age)
    {
        if (age < TimeSpan.Zero) age = TimeSpan.Zero;
        if (age < TimeSpan.FromMinutes(1)) return "now";
        if (age < TimeSpan.FromHours(1)) return "minutes";
        if (age < TimeSpan.FromDays(1)) return "hours";
        return "days";
    }

    public static int AgeAmount(TimeSpan age)
    {
        if (age < TimeSpan.Zero) age = TimeSpan.Zero;
        if (age < TimeSpan.FromMinutes(1)) return 0;
        if (age < TimeSpan.FromHours(1)) return (int)age.TotalMinutes;
        if (age < TimeSpan.FromDays(1)) return (int)age.TotalHours;
        return (int)age.TotalDays;
    }

    public static DateTime? RetentionCutoff(int historyDays, DateTime nowUtc) =>
        historyDays <= 0 ? null : nowUtc - TimeSpan.FromDays(historyDays);

    public static bool IsMoving(double? speedMps) => speedMps is { } speed && speed >= 1.0;

    public static TimeSpan CommandExpiry(string kind) => kind is LocationCommandKinds.RingPhone or LocationCommandKinds.StopRing
        ? TimeSpan.FromMinutes(10)
        : TimeSpan.FromSeconds(60);
}
