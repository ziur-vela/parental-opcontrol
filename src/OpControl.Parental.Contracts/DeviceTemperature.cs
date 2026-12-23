// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

public static class TemperatureSources
{
    public const string Cpu = "cpu";
    public const string System = "system";
    public const string Battery = "battery";
    public const string Disk = "disk";
}

public static class DeviceTemperaturePolicy
{
    public const double MinCpuCelsius = 10.0;
    public const double MaxCpuCelsius = 110.0;
    public const double MinBatteryCelsius = -20.0;
    public const double MaxBatteryCelsius = 80.0;
    public const double MaxDiskCelsius = 100.0;

    public static string? NormalizeSource(string? value) => value?.Trim().ToLowerInvariant() switch
    {
        TemperatureSources.Cpu or "processor" => TemperatureSources.Cpu,
        TemperatureSources.System => TemperatureSources.System,
        TemperatureSources.Battery => TemperatureSources.Battery,
        TemperatureSources.Disk => TemperatureSources.Disk,
        _ => null
    };

    public static bool IsPlausibleCpuCelsius(double celsius) =>
        !double.IsNaN(celsius) && celsius is >= MinCpuCelsius and <= MaxCpuCelsius;

    public static bool IsPlausibleBatteryCelsius(double celsius) =>
        !double.IsNaN(celsius) && celsius is >= MinBatteryCelsius and <= MaxBatteryCelsius;

    public static bool IsPlausibleDiskCelsius(double celsius) =>
        !double.IsNaN(celsius) && celsius is > 0.0 and <= MaxDiskCelsius;

    public static bool IsPlausible(double celsius, string? source) => NormalizeSource(source) switch
    {
        TemperatureSources.Cpu or TemperatureSources.System => IsPlausibleCpuCelsius(celsius),
        TemperatureSources.Battery => IsPlausibleBatteryCelsius(celsius),
        TemperatureSources.Disk => IsPlausibleDiskCelsius(celsius),
        _ => false
    };

    public static double? NormalizeCelsius(double? celsius, string? source)
    {
        if (celsius is not { } value) return null;
        return IsPlausible(value, source) ? Math.Round(value, 1) : null;
    }

    public static bool IsHotSensorSource(string? source) => NormalizeSource(source) is TemperatureSources.Cpu or TemperatureSources.System;

    /// <summary>
    /// "Too hot" is driven by Android's thermal status (SEVERE or higher) rather
    /// than a fixed number; on Windows/other sensors a processor/system reading
    /// of at least 95 C also counts.
    /// </summary>
    public static bool IsHot(int? thermalStatus, double? temperatureCelsius, string? temperatureSource) =>
        thermalStatus is { } status && status >= DeviceMetricsLimits.ThermalStatusSevere
        || (temperatureCelsius is { } celsius && IsHotSensorSource(temperatureSource)
            && celsius >= DeviceMetricsLimits.CpuTemperatureCelsius);

    public static double KelvinToCelsius(double kelvin) => kelvin - 273.15;

    public static double TenthsKelvinToCelsius(double tenthsKelvin) => tenthsKelvin / 10.0 - 273.15;

    /// <summary>ThermalZoneInformation reports Temperature in Kelvin and HighPrecisionTemperature in tenths of Kelvin.</summary>
    public static double? WindowsZoneCelsius(double? temperatureKelvin, double? highPrecisionTenthsKelvin)
    {
        if (highPrecisionTenthsKelvin is > 0) return TenthsKelvinToCelsius(highPrecisionTenthsKelvin.Value);
        if (temperatureKelvin is > 0) return KelvinToCelsius(temperatureKelvin.Value);
        return null;
    }

    public static double? Median(IEnumerable<double> values)
    {
        var sorted = values.Where(v => !double.IsNaN(v)).OrderBy(v => v).ToList();
        if (sorted.Count == 0) return null;
        var middle = sorted.Count / 2;
        return sorted.Count % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2.0;
    }

    /// <summary>Median of the plausible CPU/system zones; ignores bogus HAL values.</summary>
    public static double? PlausibleCpuMedian(IEnumerable<double> values) =>
        Median(values.Where(IsPlausibleCpuCelsius));
}

/// <summary>
/// Detects a fixed, not-real thermal value (the Dell case: always 25 C). Once
/// the reading has stayed constant while CPU load changed by at least 15
/// percentage points, the sensor is treated as unsupported. A real change
/// (for example 45 C to 53 C) marks the sensor as trusted.
/// </summary>
public sealed class FixedTemperatureDetector
{
    public const double ChangeCelsius = 0.2;
    public const int LoadDeltaPercent = 15;

    private double? _last;
    private int _minLoad = int.MaxValue;
    private int _maxLoad = int.MinValue;
    private bool _hasLoad;
    private bool _trusted;

    public bool IsSupported(double celsius, int cpuPercent, bool cpuValid)
    {
        if (_last is null)
        {
            _last = celsius;
            if (cpuValid) Track(cpuPercent);
            return true;
        }
        if (Math.Abs(celsius - _last.Value) >= ChangeCelsius)
        {
            _trusted = true;
            _last = celsius;
            return true;
        }
        _last = celsius;
        if (_trusted) return true;
        if (cpuValid) Track(cpuPercent);
        return !(_hasLoad && _maxLoad - _minLoad >= LoadDeltaPercent);
    }

    private void Track(int cpuPercent)
    {
        _hasLoad = true;
        if (cpuPercent < _minLoad) _minLoad = cpuPercent;
        if (cpuPercent > _maxLoad) _maxLoad = cpuPercent;
    }
}
