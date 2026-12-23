// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.Json;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job45ActivitySummaryTests
{
    private static ParentalDbContext NewDb() =>
        new(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job45-activity-" + Guid.NewGuid()).Options);

    [Fact]
    public async Task Child_summary_includes_screen_time_per_day_for_the_week()
    {
        using var db = NewDb();
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android, TimeZoneId = "UTC" };
        db.AddRange(family, child, device);
        db.ScreenTimeLimits.Add(new ScreenTimeLimit
        {
            FamilyId = family.Id, ChildId = child.Id, Enabled = true,
            MondayMinutes = 60, TuesdayMinutes = 70, WednesdayMinutes = 80, ThursdayMinutes = 90,
            FridayMinutes = 100, SaturdayMinutes = 200, SundayMinutes = 210
        });
        var tz = TimeZoneResolver.Resolve("UTC");
        var now = DateTime.UtcNow;
        var weekStart = ChildSummaryService.LocalWeekStartUtc(tz, now);
        var (dayStart, _) = UsageService.LocalDayBounds(tz, now);
        db.UsageIntervals.AddRange(
            new UsageInterval { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, AppIdentity = "android:com.a", AppDisplayName = "App A", StartUtc = weekStart.AddHours(1), DurationSeconds = 600 },
            new UsageInterval { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, AppIdentity = "android:com.a", AppDisplayName = "App A", StartUtc = dayStart.AddHours(1), DurationSeconds = 1200 });
        await db.SaveChangesAsync();

        var service = new ChildSummaryService(db);
        var summary = await service.BuildAsync(device);

        Assert.NotNull(summary.Days);
        Assert.Equal(7, summary.Days!.Count);
        Assert.Equal(1800, summary.UsedWeekSeconds);
        Assert.Equal(1800, summary.Days.Sum(d => d.Seconds));
        var today = summary.Days.First(d => d.Date == DateOnly.FromDateTime(TimeZoneInfo.ConvertTimeFromUtc(now, tz)).ToString("yyyy-MM-dd"));
        Assert.True(today.LimitMinutes > 0);
        Assert.Equal((int)TimeZoneInfo.ConvertTimeFromUtc(now, tz).DayOfWeek, today.Day);
        Assert.Equal(summary.UsedWeekSeconds, summary.UsedWeekSeconds);
    }

    [Fact]
    public void Days_field_is_trailing_and_backward_compatible()
    {
        var oldJson = """
            {"childId":"11111111-1111-1111-1111-111111111111","childName":"Emma","deviceName":"PC",
             "generatedUtc":"2026-12-23T10:00:00Z","screenTimeEnabled":true,"todayLimitMinutes":60,
             "usedTodaySeconds":10,"usedWeekSeconds":20,"weekdays":[],"schedules":[],"categories":[],
             "websites":[],"apps":[],"appsToday":[],"appsWeek":[],"visits":[],"history":[],
             "recentMessages":[],"unreadMessages":0}
            """;
        var dto = JsonSerializer.Deserialize<ChildSummaryDto>(oldJson, new JsonSerializerOptions(JsonSerializerDefaults.Web))!;
        Assert.Null(dto.Days);
        Assert.Equal("Emma", dto.ChildName);
    }
}
