// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job32AndroidAppTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required RuleService Rules { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job32-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(phone);
        await db.SaveChangesAsync();

        var protection = new EphemeralDataProtectionProvider();
        var emailOptions = Options.Create(new EmailOptions());
        var configuration = new Microsoft.Extensions.Configuration.ConfigurationBuilder().Build();
        var renderer = new EmailRenderer(emailOptions, configuration);
        var email = new EmailSender(db, protection, renderer, emailOptions, NullLogger<EmailSender>.Instance);
        var alerts = new AlertService(db, new DashboardEventBus(), protection, email, renderer,
            NullLogger<AlertService>.Instance);
        var rules = new RuleService(db, alerts, NullLogger<RuleService>.Instance);
        return new Harness { Db = db, Family = family, Child = child, Phone = phone, Rules = rules };
    }

    private static string PngBase64()
    {
        var bytes = new byte[] { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D };
        return Convert.ToBase64String(bytes);
    }

    [Fact]
    public void Inventory_contract_trailing_fields_are_optional_and_backward_compatible()
    {
        var oldShape = new AppInventoryItemDto("win32:notepad.exe|", "Notepad", null, null, "win32", "1.0");
        Assert.False(oldShape.IsSystem);
        Assert.Null(oldShape.InstalledUtc);
        Assert.Null(oldShape.IconPngBase64);

        var android = new AppInventoryItemDto(
            "android:com.example.game", "Game", null, null, "android", "2.0",
            true, new DateTime(2026, 12, 20, 10, 0, 0, DateTimeKind.Utc), PngBase64());
        Assert.True(android.IsSystem);
        Assert.NotNull(android.InstalledUtc);
        Assert.NotNull(android.IconPngBase64);
    }

    [Fact]
    public async Task Android_inventory_is_stored_with_source_system_flag_install_time_and_icon()
    {
        await using var h = await NewHarnessAsync();
        var installed = new DateTime(2026, 12, 20, 10, 0, 0, DateTimeKind.Utc);
        await h.Rules.SyncAppInventoryAsync(h.Phone, new AppInventoryRequest(
        [
            new AppInventoryItemDto("android:com.example.game", "Game", null, null, "android", "2.0",
                IsSystem: false, InstalledUtc: installed, IconPngBase64: PngBase64()),
            new AppInventoryItemDto("android:com.android.camera", "Camera", null, null, "android", "1.0",
                IsSystem: true, InstalledUtc: installed, IconPngBase64: "not-a-png")
        ], DateTime.UtcNow));

        var game = await h.Db.InstalledApps.SingleAsync(a => a.Identity == "android:com.example.game");
        Assert.Equal("android", game.Source);
        Assert.False(game.IsSystem);
        Assert.Equal(installed, game.InstalledUtc);
        Assert.Equal(PngBase64(), game.IconPngBase64);

        var camera = await h.Db.InstalledApps.SingleAsync(a => a.Identity == "android:com.android.camera");
        Assert.True(camera.IsSystem);
        Assert.Null(camera.IconPngBase64);
    }

    [Fact]
    public async Task Android_new_install_after_first_sync_creates_new_app_alert()
    {
        await using var h = await NewHarnessAsync();
        await h.Rules.SyncAppInventoryAsync(h.Phone, new AppInventoryRequest(
        [
            new AppInventoryItemDto("android:com.example.one", "One", null, null, "android", "1.0")
        ], DateTime.UtcNow));
        Assert.Equal(0, await h.Db.Alerts.CountAsync(a => a.Type == "new-app"));

        await h.Rules.SyncAppInventoryAsync(h.Phone, new AppInventoryRequest(
        [
            new AppInventoryItemDto("android:com.example.one", "One", null, null, "android", "1.0"),
            new AppInventoryItemDto("android:com.example.two", "Two", null, null, "android", "1.0")
        ], DateTime.UtcNow));

        var alert = await h.Db.Alerts.SingleAsync(a => a.Type == "new-app");
        Assert.Contains("android:com.example.two", alert.ArgsJson);
        var row = await h.Db.InstalledApps.SingleAsync(a => a.Identity == "android:com.example.two");
        Assert.True(row.IsNew);
    }

    [Fact]
    public async Task Repeated_android_app_blocks_create_one_repeated_blocked_app_alert()
    {
        await using var h = await NewHarnessAsync();
        var events = Enumerable.Range(0, 5)
            .Select(i => new BlockEventDto("app", "android:com.example.game", "Game", DateTime.UtcNow.AddSeconds(i)))
            .ToList();
        await h.Rules.SyncBlockEventsAsync(h.Phone, new BlockEventRequest(events));

        var alert = await h.Db.Alerts.SingleAsync(a => a.Type == "repeated-blocked-app");
        var (title, detail) = AlertText.Render(alert, "en");
        Assert.Contains("Game", title);
        Assert.Contains("5", detail);
        Assert.Contains("android:com.example.game", detail);

        await h.Rules.SyncBlockEventsAsync(h.Phone, new BlockEventRequest(events));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "repeated-blocked-app"));
    }

    [Fact]
    public async Task Fewer_than_five_android_app_blocks_do_not_alert()
    {
        await using var h = await NewHarnessAsync();
        var events = Enumerable.Range(0, 4)
            .Select(i => new BlockEventDto("app", "android:com.example.game", "Game", DateTime.UtcNow.AddSeconds(i)))
            .ToList();
        await h.Rules.SyncBlockEventsAsync(h.Phone, new BlockEventRequest(events));
        Assert.Equal(0, await h.Db.Alerts.CountAsync(a => a.Type == "repeated-blocked-app"));
        Assert.Equal(4, await h.Db.BlockEvents.CountAsync(b => b.RuleType == "app"));
    }

    [Fact]
    public void Android_app_rules_limits_and_bonuses_match_policy_rules()
    {
        var state = new DeviceStateDto(
            Guid.NewGuid(), "Emma", null, false, null, null, null, null,
            [], [],
            [
                new AppRuleDto(Guid.NewGuid(), "android:com.example.game", "Game", null, true, RuleMode.Always,
                    null, DateTime.UtcNow),
                new AppRuleDto(Guid.NewGuid(), "android:com.example.video", "Video", null, false, RuleMode.Always,
                    null, DateTime.UtcNow, DailyLimitMinutes: 30)
            ],
            [], [],
            DateTime.UtcNow,
            AppUsage: [new AppDailyUsageDto("android:com.example.video", 30 * 60, 30, false)]);

        Assert.True(PolicyRules.IsAppBlocked(state, "android:com.example.game", null, TimeZoneInfo.Utc, DateTime.UtcNow));
        Assert.True(PolicyRules.IsAppBlocked(state, "android:com.example.video", null, TimeZoneInfo.Utc, DateTime.UtcNow, out var reason));
        Assert.Equal("daily-limit", reason);

        var bonused = state with
        {
            ItemBonuses = [new ItemBonusDto("app", "android:com.example.game", DateTime.UtcNow.AddMinutes(10), 15)]
        };
        Assert.False(PolicyRules.IsAppBlocked(bonused, "android:com.example.game", null, TimeZoneInfo.Utc, DateTime.UtcNow));
    }

    [Fact]
    public void Android_strings_exist_in_english_and_spanish()
    {
        Assert.Equal("Repeated blocked app attempts: {0}", AppText.Get("Alert.RepeatedBlockedApp.Title", "en"));
        Assert.Contains("Intentos repetidos", AppText.Get("Alert.RepeatedBlockedApp.Title", "es-MX"));
        Assert.Equal("Android apps", AppText.Get("Apps.FilterAndroid", "en"));
        Assert.Equal("Aplicaciones de Android", AppText.Get("Apps.FilterAndroid", "es-MX"));
    }
}
