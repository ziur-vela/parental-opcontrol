// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System;
using System.IO;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job40bDashboardTimeTests
{
    [Fact]
    public void Greeting_uses_family_local_time_not_utc()
    {
        var zone = DashboardTime.Resolve("America/Hermosillo");
        // 6:44 PM in Hermosillo is already the next UTC day (01:44Z on Dec 23).
        var utc = new DateTime(2026, 12, 23, 1, 44, 0, DateTimeKind.Utc);
        var local = DashboardTime.Convert(utc, zone);
        Assert.Equal(22, local.Day);
        Assert.Equal(18, local.Hour);
        Assert.Equal("Home.GoodEvening", DashboardTime.GreetingKey(local));
        Assert.Equal("Home.GoodMorning", DashboardTime.GreetingKey(new DateTime(2026, 12, 22, 6, 44, 0)));
        Assert.Equal("Home.GoodMorning", DashboardTime.GreetingKey(new DateTime(2026, 12, 22, 11, 59, 0)));
        Assert.Equal("Home.GoodAfternoon", DashboardTime.GreetingKey(new DateTime(2026, 12, 22, 12, 0, 0)));
        Assert.Equal("Home.GoodAfternoon", DashboardTime.GreetingKey(new DateTime(2026, 12, 22, 17, 59, 0)));
        Assert.Equal("Home.GoodEvening", DashboardTime.GreetingKey(new DateTime(2026, 12, 22, 18, 0, 0)));
    }

    [Fact]
    public void Home_page_uses_the_family_zone_for_greeting_date_and_schedule_bar()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "src", "OpControl.Parental.Server")))
            dir = dir.Parent;
        Assert.NotNull(dir);
        var source = File.ReadAllText(Path.Combine(dir!.FullName, "src", "OpControl.Parental.Server",
            "Components", "Pages", "Home.razor"));
        Assert.Contains("DashboardTime.GreetingKey(FamilyNow)", source, StringComparison.Ordinal);
        Assert.Contains("FamilyNow.ToString(\"dddd, d MMMM\"", source, StringComparison.Ordinal);
        Assert.Contains("FamilyNow.TimeOfDay.TotalMinutes", source, StringComparison.Ordinal);
        Assert.Contains("FamilyNow.Date.AddHours(hour)", source, StringComparison.Ordinal);
        Assert.DoesNotContain("DateTime.Now", source, StringComparison.Ordinal);
        Assert.DoesNotContain("DateTime.Today", source, StringComparison.Ordinal);
    }
}
