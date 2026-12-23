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

public class Job45DeviceMetricsTests
{
    private static ParentalDbContext NewDb() =>
        new(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job45-metrics-" + Guid.NewGuid()).Options);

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
    public void Old_windows_metrics_json_stays_compatible_and_android_flags_round_trip()
    {
        var oldJson = """
            {"cpuPercent":42,"ramUsedBytes":100,"ramTotalBytes":200,"diskFreeBytes":50,"diskTotalBytes":100,
             "batteryPercent":80,"batteryState":2,"uptimeSeconds":3600,"collectedUtc":"2026-12-23T10:00:00Z"}
            """;
        var old = JsonSerializer.Deserialize<DeviceMetricsDto>(oldJson, new JsonSerializerOptions(JsonSerializerDefaults.Web))!;
        Assert.Equal(42, old.CpuPercent);
        Assert.True(old.CpuAvailable);
        Assert.Null(old.ConnectionType);

        var android = new DeviceMetricsDto(0, 100, 200, 50, 100, 80, BatteryPowerState.Charging, 3600,
            DateTime.UtcNow, CpuAvailable: false, ConnectionType: "wifi");
        var json = JsonSerializer.Serialize(android, new JsonSerializerOptions(JsonSerializerDefaults.Web));
        Assert.Contains("\"cpuAvailable\":false", json);
        Assert.Contains("\"connectionType\":\"wifi\"", json);
        var back = JsonSerializer.Deserialize<DeviceMetricsDto>(json, new JsonSerializerOptions(JsonSerializerDefaults.Web))!;
        Assert.False(back.CpuAvailable);
        Assert.Equal("wifi", back.ConnectionType);
    }

    [Fact]
    public void Cpu_warning_is_ignored_when_cpu_is_not_available()
    {
        var evaluator = new DeviceWarningEvaluator();
        var deviceId = Guid.NewGuid();
        var start = new DateTime(2026, 12, 23, 10, 0, 0, DateTimeKind.Utc);
        var android = new DeviceMetricsDto(99, 10, 100, 50, 100, 80, BatteryPowerState.OnBattery, 60, start,
            CpuAvailable: false, ConnectionType: "wifi");
        Assert.Empty(evaluator.Evaluate(deviceId, android, start));
        Assert.Empty(evaluator.Evaluate(deviceId, android, start.AddMinutes(5)));

        var windows = android with { CpuAvailable = true, ConnectionType = null };
        Assert.Empty(evaluator.Evaluate(deviceId, windows, start));
        var events = evaluator.Evaluate(deviceId, windows, start.AddMinutes(3));
        Assert.Contains(events, e => e.Kind == DeviceWarningKind.Cpu && e.Type == DeviceWarningEventType.Started);
    }

    [Fact]
    public async Task Android_sample_stores_no_cpu_and_keeps_connection_type()
    {
        using var db = NewDb();
        var family = new Family { Name = "Metrics" };
        var child = new Child { FamilyId = family.Id, Name = "Kid" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android };
        db.AddRange(family, child, device);
        await db.SaveChangesAsync();
        var service = new DeviceMetricsService(db, new DeviceWarningEvaluator(), NewAlerts(db), new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);

        await service.RecordAsync(device.Id, new DeviceMetricsDto(0, 300, 1000, 200, 1000, 77,
            BatteryPowerState.OnBattery, 5, DateTime.UtcNow, CpuAvailable: false, ConnectionType: "Mobile"));

        var stored = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Null(stored.MetricsCpuPercent);
        Assert.Equal("mobile", stored.MetricsConnectionType);
        Assert.Equal(300, stored.MetricsRamUsedBytes);
        Assert.Equal(77, stored.MetricsBatteryPercent);
        Assert.Equal("wifi", DeviceMetricsService.NormalizeConnectionType("Wi-Fi"));
        Assert.Null(DeviceMetricsService.NormalizeConnectionType("bogus"));
    }

    [Fact]
    public async Task Phone_battery_warning_alert_is_suppressed_when_location_is_on()
    {
        using var db = NewDb();
        var family = new Family { Name = "Battery" };
        var child = new Child { FamilyId = family.Id, Name = "Kid" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android };
        db.AddRange(family, child, device);
        db.FamilySettings.Add(new FamilySettings { FamilyId = family.Id, AlertOnDeviceWarnings = true });
        db.DeviceLocationSettings.Add(new DeviceLocationSetting
        {
            DeviceId = device.Id, FamilyId = family.Id, ChildId = child.Id,
            Enabled = true, PermissionState = "granted"
        });
        await db.SaveChangesAsync();
        var service = new DeviceMetricsService(db, new DeviceWarningEvaluator(), NewAlerts(db), new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);

        await service.RecordAsync(device.Id, new DeviceMetricsDto(0, 10, 100, 50, 100, 5,
            BatteryPowerState.OnBattery, 60, DateTime.UtcNow, CpuAvailable: false, ConnectionType: "wifi"));
        Assert.True(await db.DeviceWarnings.AnyAsync(w => w.DeviceId == device.Id && w.Kind == DeviceWarningKind.Battery));
        Assert.False(await db.Alerts.AnyAsync(a => a.DeviceId == device.Id && a.Type == "device-warning"));

        // With location off (denied) the device-warning low-battery alert is the only one left.
        var setting = await db.DeviceLocationSettings.SingleAsync(s => s.DeviceId == device.Id);
        setting.PermissionState = "denied";
        db.DeviceWarnings.RemoveRange(db.DeviceWarnings);
        await db.SaveChangesAsync();
        var second = new DeviceMetricsService(db, new DeviceWarningEvaluator(), NewAlerts(db), new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);
        await second.RecordAsync(device.Id, new DeviceMetricsDto(0, 10, 100, 50, 100, 5,
            BatteryPowerState.OnBattery, 60, DateTime.UtcNow, CpuAvailable: false, ConnectionType: "wifi"));
        Assert.True(await db.Alerts.AnyAsync(a => a.DeviceId == device.Id && a.Type == "device-warning"));
    }
}
