// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.Json;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job48DeviceMetricsTests
{
    private static readonly DateTime Now = new(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc);

    private static DeviceMetricsDto Metrics(
        double? temperature = null,
        string? temperatureSource = null,
        int? thermalStatus = null,
        int? gpuPercent = null,
        int cpuPercent = 10,
        string? cpuSource = null) =>
        new(cpuPercent, 100, 1000, 500, 1000, 80, BatteryPowerState.Charging, 60, Now,
            CpuAvailable: true, ConnectionType: "wifi", CpuSource: cpuSource,
            TemperatureCelsius: temperature, TemperatureSource: temperatureSource,
            ThermalStatus: thermalStatus, GpuPercent: gpuPercent);

    private static ParentalDbContext NewDb() =>
        new(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job48-metrics-" + Guid.NewGuid()).Options);

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions()),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static AlertService NewAlerts(ParentalDbContext db)
    {
        var protection = new EphemeralDataProtectionProvider();
        var renderer = NewRenderer();
        var sender = new EmailSender(db, protection, renderer, Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance);
        return new AlertService(db, new DashboardEventBus(), protection, sender, renderer, NullLogger<AlertService>.Instance);
    }

    [Fact]
    public void Temperature_plausibility_rejects_bogus_values_and_out_of_range()
    {
        Assert.True(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(10));
        Assert.True(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(45));
        Assert.True(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(110));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(9.9));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(110.1));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleCpuCelsius(double.NaN));
        Assert.True(DeviceTemperaturePolicy.IsPlausibleBatteryCelsius(31.5));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleBatteryCelsius(90));
        Assert.True(DeviceTemperaturePolicy.IsPlausibleDiskCelsius(42));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleDiskCelsius(0));
        Assert.False(DeviceTemperaturePolicy.IsPlausibleDiskCelsius(101));
        Assert.Null(DeviceTemperaturePolicy.NormalizeCelsius(150, "cpu"));
        Assert.Null(DeviceTemperaturePolicy.NormalizeCelsius(45, "bogus"));
        Assert.Equal(45.6, DeviceTemperaturePolicy.NormalizeCelsius(45.64, "cpu"));
        Assert.Equal("cpu", DeviceTemperaturePolicy.NormalizeSource(" Processor "));
        Assert.Equal("disk", DeviceTemperaturePolicy.NormalizeSource("DISK"));
        Assert.Null(DeviceTemperaturePolicy.NormalizeSource("gpu"));
    }

    [Fact]
    public void Windows_thermal_counter_uses_kelvin_and_prefers_high_precision()
    {
        Assert.Equal(45.0, DeviceTemperaturePolicy.KelvinToCelsius(318.15), 3);
        Assert.Equal(45.0, DeviceTemperaturePolicy.TenthsKelvinToCelsius(3181.5), 3);
        Assert.Equal(45.0, DeviceTemperaturePolicy.WindowsZoneCelsius(318.15, null)!.Value, 3);
        Assert.Equal(45.0, DeviceTemperaturePolicy.WindowsZoneCelsius(318.15, 3181.5)!.Value, 3);
        Assert.Null(DeviceTemperaturePolicy.WindowsZoneCelsius(null, null));
        Assert.Null(DeviceTemperaturePolicy.WindowsZoneCelsius(0, 0));
    }

    [Fact]
    public void Several_plausible_zones_report_the_median_not_the_hottest()
    {
        Assert.Equal(45, DeviceTemperaturePolicy.PlausibleCpuMedian([25, 45, 53, 999])!.Value, 3);
        Assert.Equal(45, DeviceTemperaturePolicy.PlausibleCpuMedian([45])!.Value, 3);
        Assert.Null(DeviceTemperaturePolicy.PlausibleCpuMedian([5, 150]));
        Assert.Null(DeviceTemperaturePolicy.PlausibleCpuMedian([]));
    }

    [Fact]
    public void Fixed_25_c_while_cpu_load_changes_is_treated_as_unsupported()
    {
        var dell = new FixedTemperatureDetector();
        Assert.True(dell.IsSupported(25, cpuPercent: 5, cpuValid: true));
        Assert.False(dell.IsSupported(25, cpuPercent: 60, cpuValid: true));
        Assert.False(dell.IsSupported(25, cpuPercent: 10, cpuValid: true));

        var real = new FixedTemperatureDetector();
        Assert.True(real.IsSupported(45, cpuPercent: 10, cpuValid: true));
        Assert.True(real.IsSupported(53, cpuPercent: 30, cpuValid: true));
        // Once the sensor was seen changing, a stable reading is trusted again.
        Assert.True(real.IsSupported(53, cpuPercent: 80, cpuValid: true));
        Assert.True(real.IsSupported(53, cpuPercent: 5, cpuValid: true));
    }

    [Fact]
    public void Stable_readings_without_load_change_are_not_marked_fixed()
    {
        var detector = new FixedTemperatureDetector();
        Assert.True(detector.IsSupported(25, cpuPercent: 20, cpuValid: true));
        Assert.True(detector.IsSupported(25, cpuPercent: 25, cpuValid: true));
        Assert.True(detector.IsSupported(25, cpuPercent: 30, cpuValid: true));
        Assert.True(detector.IsSupported(25, cpuPercent: 20, cpuValid: true));
    }

    [Fact]
    public void Old_and_new_metrics_payloads_stay_compatible()
    {
        var options = new JsonSerializerOptions(JsonSerializerDefaults.Web);
        var oldJson = """
            {"cpuPercent":42,"ramUsedBytes":100,"ramTotalBytes":200,"diskFreeBytes":50,"diskTotalBytes":100,
             "batteryPercent":80,"batteryState":2,"uptimeSeconds":3600,"collectedUtc":"2026-12-23T10:00:00Z"}
            """;
        var old = JsonSerializer.Deserialize<DeviceMetricsDto>(oldJson, options)!;
        Assert.Equal(42, old.CpuPercent);
        Assert.True(old.CpuAvailable);
        Assert.Null(old.CpuSource);
        Assert.Null(old.TemperatureCelsius);
        Assert.Null(old.TemperatureSource);
        Assert.Null(old.ThermalStatus);
        Assert.Null(old.GpuPercent);

        var full = new DeviceMetricsDto(42, 100, 200, 50, 100, 80, BatteryPowerState.Charging, 3600,
            Now, CpuAvailable: true, ConnectionType: "wifi", CpuSource: "cpuidle",
            TemperatureCelsius: 45.5, TemperatureSource: "cpu", ThermalStatus: 2, GpuPercent: 12);
        var json = JsonSerializer.Serialize(full, options);
        Assert.Contains("\"temperatureCelsius\":45.5", json);
        Assert.Contains("\"temperatureSource\":\"cpu\"", json);
        Assert.Contains("\"thermalStatus\":2", json);
        Assert.Contains("\"gpuPercent\":12", json);
        Assert.Contains("\"cpuSource\":\"cpuidle\"", json);
        var back = JsonSerializer.Deserialize<DeviceMetricsDto>(json, options)!;
        Assert.Equal(45.5, back.TemperatureCelsius);
        Assert.Equal("cpu", back.TemperatureSource);
        Assert.Equal(2, back.ThermalStatus);
        Assert.Equal(12, back.GpuPercent);
        Assert.Equal("cpuidle", back.CpuSource);
    }

    [Fact]
    public async Task Server_stores_temperature_thermal_status_gpu_and_cpu_source()
    {
        using var db = NewDb();
        var family = new Family { Name = "Temp" };
        var child = new Child { FamilyId = family.Id, Name = "Kid" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android };
        db.AddRange(family, child, device);
        await db.SaveChangesAsync();
        var service = new DeviceMetricsService(db, new DeviceWarningEvaluator(), NewAlerts(db), new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);

        await service.RecordAsync(device.Id, Metrics(temperature: 45.64, temperatureSource: "CPU",
            thermalStatus: 2, gpuPercent: 35, cpuSource: "CPUIDLE"));

        var stored = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Equal(45.6, stored.MetricsTemperatureCelsius);
        Assert.Equal("cpu", stored.MetricsTemperatureSource);
        Assert.Equal(2, stored.MetricsThermalStatus);
        Assert.Equal(35, stored.MetricsGpuPercent);
        Assert.Equal("cpuidle", stored.MetricsCpuSource);

        await service.RecordAsync(device.Id, Metrics(temperature: 150, temperatureSource: "cpu",
            thermalStatus: 99, gpuPercent: 500, cpuSource: "bogus"));
        stored = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Null(stored.MetricsTemperatureCelsius);
        Assert.Null(stored.MetricsTemperatureSource);
        Assert.Null(stored.MetricsThermalStatus);
        Assert.Equal(100, stored.MetricsGpuPercent);
        Assert.Null(stored.MetricsCpuSource);
        Assert.Equal("cpuidle", DeviceMetricsService.NormalizeCpuSource(" cpuidle "));
        Assert.Null(DeviceMetricsService.NormalizeCpuSource("bogus"));
    }

    [Fact]
    public async Task Android_real_cpuidle_cpu_is_stored_and_available_for_the_cpu_gauge()
    {
        using var db = NewDb();
        var family = new Family { Name = "Cpu" };
        var child = new Child { FamilyId = family.Id, Name = "Kid" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android };
        db.AddRange(family, child, device);
        await db.SaveChangesAsync();
        var service = new DeviceMetricsService(db, new DeviceWarningEvaluator(), NewAlerts(db), new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);

        await service.RecordAsync(device.Id, new DeviceMetricsDto(67, 100, 1000, 500, 1000, 80,
            BatteryPowerState.Charging, 60, Now, CpuAvailable: true, ConnectionType: "wifi", CpuSource: "cpuidle"));

        var stored = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Equal(67, stored.MetricsCpuPercent);
        Assert.Equal("cpuidle", stored.MetricsCpuSource);
    }

    [Fact]
    public void Old_client_sample_leaves_temperature_fields_empty()
    {
        var old = new DeviceMetricsDto(42, 100, 200, 50, 100, 80, BatteryPowerState.Charging, 3600, Now);
        Assert.Null(old.TemperatureCelsius);
        Assert.Null(old.TemperatureSource);
        Assert.Null(old.ThermalStatus);
        Assert.Null(old.GpuPercent);
    }

    [Fact]
    public void Android_thermal_status_severe_or_higher_raises_one_sustained_warning()
    {
        var evaluator = new DeviceWarningEvaluator();
        var device = Guid.NewGuid();
        var battery = Metrics(temperature: 40, temperatureSource: "battery", thermalStatus: 3);
        Assert.Empty(evaluator.Evaluate(device, battery, Now));
        Assert.Empty(evaluator.Evaluate(device, battery, Now.AddMinutes(1)));
        var started = Assert.Single(evaluator.Evaluate(device, battery, Now.AddMinutes(2)));
        Assert.Equal(DeviceWarningKind.Temperature, started.Kind);
        Assert.Equal(DeviceWarningEventType.Started, started.Type);
        Assert.Equal(3, started.ExtremeValue);
        Assert.Equal(DeviceMetricsLimits.ThermalStatusSevere, started.Threshold);

        var worse = battery with { ThermalStatus = 4 };
        var updated = Assert.Single(evaluator.Evaluate(device, worse, Now.AddMinutes(3)));
        Assert.Equal(DeviceWarningEventType.Updated, updated.Type);
        Assert.Equal(4, updated.ExtremeValue);

        var cooled = battery with { ThermalStatus = 1 };
        var ended = Assert.Single(evaluator.Evaluate(device, cooled, Now.AddMinutes(4)));
        Assert.Equal(DeviceWarningEventType.Ended, ended.Type);
        Assert.Equal(DeviceWarningKind.Temperature, ended.Kind);
        Assert.Empty(evaluator.Evaluate(device, cooled, Now.AddMinutes(5)));
    }

    [Fact]
    public void Android_thermal_status_light_does_not_warn_even_with_a_warm_battery()
    {
        var evaluator = new DeviceWarningEvaluator();
        var device = Guid.NewGuid();
        var light = Metrics(temperature: 44, temperatureSource: "battery", thermalStatus: 1);
        Assert.Empty(evaluator.Evaluate(device, light, Now));
        Assert.Empty(evaluator.Evaluate(device, light, Now.AddMinutes(3)));
    }

    [Fact]
    public void Windows_processor_or_system_at_least_95_c_warns_but_disk_does_not()
    {
        var evaluator = new DeviceWarningEvaluator();
        var device = Guid.NewGuid();
        var disk = Metrics(temperature: 96, temperatureSource: "disk");
        Assert.Empty(evaluator.Evaluate(device, disk, Now));
        Assert.Empty(evaluator.Evaluate(device, disk, Now.AddMinutes(3)));

        var system = Metrics(temperature: 96, temperatureSource: "system");
        Assert.Empty(evaluator.Evaluate(device, system, Now));
        var started = Assert.Single(evaluator.Evaluate(device, system, Now.AddMinutes(2)));
        Assert.Equal(DeviceWarningKind.Temperature, started.Kind);
        Assert.Equal(96, started.ExtremeValue);
        Assert.Equal(DeviceMetricsLimits.CpuTemperatureCelsius, started.Threshold);

        var below = system with { TemperatureCelsius = 94 };
        Assert.Contains(evaluator.Evaluate(device, below, Now.AddMinutes(3)),
            e => e.Kind == DeviceWarningKind.Temperature && e.Type == DeviceWarningEventType.Ended);
    }

    [Fact]
    public void Temperature_warning_is_localized_in_both_languages()
    {
        Assert.Equal("Temperature", DeviceWarningText.Kind(DeviceWarningKind.Temperature, "en"));
        Assert.Equal("Temperatura", DeviceWarningText.Kind(DeviceWarningKind.Temperature, "es-MX"));
    }
}
