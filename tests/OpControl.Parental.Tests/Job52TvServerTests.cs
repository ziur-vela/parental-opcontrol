// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using SkiaSharp;
using Microsoft.Extensions.Logging.Abstractions;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job52TvServerTests
{
    private static string Root()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static Dictionary<string, string> ReadResx(string name)
    {
        var path = Path.Combine(Root(), "src", "OpControl.Parental.Server", "Resources", name);
        var doc = System.Xml.Linq.XDocument.Load(path);
        return doc.Root!.Elements("data").ToDictionary(e => (string)e.Attribute("name")!,
            e => (string?)e.Element("value") ?? "");
    }

    [Fact]
    public void Tv_is_a_device_type_and_only_a_reported_tv_is_shown_as_tv()
    {
        Assert.Equal(5, (int)DeviceFormFactor.Tv);
        Assert.Equal(DeviceFormFactor.Tv, DeviceForm.Parse(" TV "));
        Assert.Equal(DevicePlatform.Android, DeviceForm.PlatformFor(DeviceFormFactor.Tv));
        Assert.Contains(DeviceFormFactor.Tv, DeviceForm.Choices(DevicePlatform.Android));
        Assert.DoesNotContain(DeviceFormFactor.Tv, DeviceForm.Choices(DevicePlatform.Windows));
        Assert.Equal(DeviceFormFactor.Tv, DeviceForm.Resolve(DevicePlatform.Android, DeviceFormFactor.Phone, DeviceFormFactor.Tv, null));
        Assert.Equal(DeviceFormFactor.Tv, DeviceForm.Resolve(DevicePlatform.Android, DeviceFormFactor.Tablet, DeviceFormFactor.Tv, null));
        Assert.Equal(DeviceFormFactor.Phone, DeviceForm.Resolve(DevicePlatform.Android, DeviceFormFactor.Tv, DeviceFormFactor.Auto, null));
        Assert.Equal(DeviceFormFactor.Phone, DeviceForm.Resolve(DevicePlatform.Android, DeviceFormFactor.Tv, DeviceFormFactor.Phone, null));
        Assert.Equal(DeviceFormFactor.Tablet, DeviceForm.Resolve(DevicePlatform.Android, DeviceFormFactor.Tv, DeviceFormFactor.Tablet, null));
    }

    [Fact]
    public void Crash_guard_alert_has_en_and_es_text_with_what_to_do()
    {
        var en = ReadResx("AppStrings.resx");
        var es = ReadResx("AppStrings.es-MX.resx");
        Assert.Contains("took over", en["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("Parents", en["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("This TV", en["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("Make this the main screen", en["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("volvió la original", es["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("Papás", es["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("Esta TV", es["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Contains("pantalla principal", es["Alert.Tamper.TvHomeCrashGuard"]);
        Assert.Equal(en["Alert.Tamper.TvHomeCrashGuard"], en["Activity.Tamper.TvHomeCrashGuard"]);
        Assert.Equal(es["Alert.Tamper.TvHomeCrashGuard"], es["Activity.Tamper.TvHomeCrashGuard"]);
    }

    [Fact]
    public void Tv_has_an_icon_and_restart_only()
    {
        var razor = File.ReadAllText(Path.Combine(Root(), "src", "OpControl.Parental.Server", "Components", "Shared", "DeviceIcon.razor"));
        Assert.Contains("DeviceFormFactor.Tv", razor);
        Assert.Contains("Device.Icon.Tv", File.ReadAllText(Path.Combine(Root(), "src", "OpControl.Parental.Server", "Services", "DeviceFormView.cs")));
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.Restart, isTv: true));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.ScreenOff, isTv: true));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.Sleep, isTv: true));
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.ScreenOff, isTv: false));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.Restart, isTv: false));
    }

    [Fact]
    public void Tv_hides_location_camera_messages_battery_and_phone_only_controls()
    {
        var root = Root();
        var devices = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.Contains("form != DeviceFormFactor.Tv", devices);
        Assert.Contains("@if (!tv)", devices);
        Assert.Contains("_canMessage && !tv", devices);
        Assert.Contains("form == DeviceFormFactor.Tv", devices);
        var home = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor"));
        Assert.Contains("Form != DeviceFormFactor.Tv", home);
        Assert.Contains("TargetCanMessage", home);
        var remote = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Remote.razor"));
        Assert.Contains("IsTv: false", remote);
        var location = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Location.razor"));
        Assert.Contains("DeviceFormView.Of(d) != DeviceFormFactor.Tv", location);
        var messages = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Messages.razor"));
        Assert.Contains("DetectedFormFactor != DeviceFormFactor.Tv", messages);
    }

    [Fact]
    public async Task Tv_own_limit_keeps_shared_and_own_usage_separate()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var tv = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "TV", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Tv, UsesOwnDailyLimit = true, TimeZoneId = "UTC"
        };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Phone, TimeZoneId = "UTC"
        };
        db.Families.Add(family); db.Children.Add(child); db.Devices.Add(tv); db.Devices.Add(phone);
        db.ScreenTimeLimits.Add(new ScreenTimeLimit
        {
            FamilyId = family.Id, ChildId = child.Id, Enabled = true,
            MondayMinutes = 120, TuesdayMinutes = 120, WednesdayMinutes = 120, ThursdayMinutes = 120,
            FridayMinutes = 120, SaturdayMinutes = 120, SundayMinutes = 120
        });
        var now = new DateTime(2026, 12, 27, 12, 0, 0, DateTimeKind.Utc);
        db.UsageIntervals.Add(new UsageInterval
        {
            FamilyId = family.Id, ChildId = child.Id, DeviceId = tv.Id, AppIdentity = "app:video",
            AppDisplayName = "Video", StartUtc = now.AddMinutes(-30), DurationSeconds = 30 * 60, Active = true, CountsTowardLimit = true
        });
        db.UsageIntervals.Add(new UsageInterval
        {
            FamilyId = family.Id, ChildId = child.Id, DeviceId = phone.Id, AppIdentity = "app:game",
            AppDisplayName = "Game", StartUtc = now.AddMinutes(-20), DurationSeconds = 20 * 60, Active = true, CountsTowardLimit = true
        });
        await db.SaveChangesAsync();

        var usage = new UsageService(db, null!);
        var shared = await usage.BuildDailyLimitAsync(family.Id, child.Id, TimeZoneInfo.Utc, now);
        Assert.Equal(20 * 60, shared.UsedTodaySeconds);

        var own = await usage.BuildDailyLimitForDeviceAsync(tv, TimeZoneInfo.Utc, now);
        Assert.False(own.Enabled);
        Assert.Equal(30 * 60, own.UsedTodaySeconds);
        var phoneLimit = await usage.BuildDailyLimitForDeviceAsync(phone, TimeZoneInfo.Utc, now);
        Assert.Equal(20 * 60, phoneLimit.UsedTodaySeconds);

        await usage.SetDeviceLimitAsync(family.Id, tv.Id, null, usesOwnDailyLimit: true, enabled: true,
            10, 10, 10, 10, 10, 10, 10);
        var limited = await usage.BuildDailyLimitForDeviceAsync(tv, TimeZoneInfo.Utc, now);
        Assert.True(limited.Enabled);
        Assert.Equal(10, limited.TodayMinutes);
        Assert.Equal(30 * 60, limited.UsedTodaySeconds);
        Assert.Equal(20 * 60, (await usage.BuildDailyLimitAsync(family.Id, child.Id, TimeZoneInfo.Utc, now)).UsedTodaySeconds);

        await usage.SetDeviceLimitAsync(family.Id, tv.Id, null, usesOwnDailyLimit: false, enabled: true,
            300, 300, 300, 300, 300, 300, 300);
        var sharedAgain = await usage.BuildDailyLimitAsync(family.Id, child.Id, TimeZoneInfo.Utc, now);
        Assert.Equal(50 * 60, sharedAgain.UsedTodaySeconds);
        Assert.Equal(50 * 60, (await usage.BuildDailyLimitForDeviceAsync(tv, TimeZoneInfo.Utc, now)).UsedTodaySeconds);
    }

    [Fact]
    public async Task Only_a_tv_can_have_its_own_daily_limit()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Phone
        };
        var tv = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "TV", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Tv, UsesOwnDailyLimit = true
        };
        db.Families.Add(family); db.Children.Add(child); db.Devices.Add(phone); db.Devices.Add(tv);
        await db.SaveChangesAsync();
        var usage = new UsageService(db, null!);
        Assert.False(DeviceDailyLimitRules.UsesOwn(phone));
        Assert.True(DeviceDailyLimitRules.UsesOwn(tv));
        await Assert.ThrowsAsync<InvalidOperationException>(() => usage.EnsureDeviceLimitAsync(family.Id, phone.Id));
        var row = await usage.EnsureDeviceLimitAsync(family.Id, tv.Id);
        Assert.False(row.Enabled);
        Assert.Equal(child.Id, row.ChildId);
    }

    [Fact]
    public void Tv_limit_choice_lives_in_the_schedule_page_and_the_endpoint_checks_family()
    {
        var root = Root();
        var schedule = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Schedule.razor"));
        Assert.Contains("Schedule.TvOwn", schedule);
        Assert.Contains("Schedule.TvShared", schedule);
        Assert.Contains("Schedule.TvOwnOff", schedule);
        Assert.Contains("SetDeviceLimitAsync", schedule);
        var program = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Program.cs"));
        Assert.Contains("/api/devices/{deviceId:guid}/daily-limit", program);
        Assert.Contains("EnsureDeviceInFamilyAsync", program);
        var locks = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Services", "LockService.cs"));
        Assert.Contains("BuildDailyLimitForDeviceAsync(device", locks);
        var en = ReadResx("AppStrings.resx");
        var es = ReadResx("AppStrings.es-MX.resx");
        foreach (var key in new[] { "Schedule.TvOwn", "Schedule.TvShared", "Schedule.TvOwnOff", "Schedule.TvLimitTitle" })
        {
            Assert.True(en.ContainsKey(key));
            Assert.True(es.ContainsKey(key));
        }
    }

    [Fact]
    public async Task Child_summary_uses_the_tv_own_limit_numbers()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var tv = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "TV", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Tv, UsesOwnDailyLimit = true, TimeZoneId = "UTC"
        };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android,
            DetectedFormFactor = DeviceFormFactor.Phone, TimeZoneId = "UTC"
        };
        db.Families.Add(family); db.Children.Add(child); db.Devices.Add(tv); db.Devices.Add(phone);
        db.ScreenTimeLimits.Add(new ScreenTimeLimit { FamilyId = family.Id, ChildId = child.Id, Enabled = true, MondayMinutes = 120, TuesdayMinutes = 120, WednesdayMinutes = 120, ThursdayMinutes = 120, FridayMinutes = 120, SaturdayMinutes = 120, SundayMinutes = 120 });
        db.DeviceDailyLimits.Add(new DeviceDailyLimit
        {
            DeviceId = tv.Id, FamilyId = family.Id, ChildId = child.Id, Enabled = true,
            MondayMinutes = 45, TuesdayMinutes = 45, WednesdayMinutes = 45, ThursdayMinutes = 45,
            FridayMinutes = 45, SaturdayMinutes = 45, SundayMinutes = 45
        });
        var now = DateTime.UtcNow.Date.AddHours(12);
        db.UsageIntervals.Add(new UsageInterval
        {
            FamilyId = family.Id, ChildId = child.Id, DeviceId = tv.Id, AppIdentity = "app:video",
            AppDisplayName = "Video", StartUtc = now.AddMinutes(-5), DurationSeconds = 10 * 60, Active = true, CountsTowardLimit = true
        });
        db.UsageIntervals.Add(new UsageInterval
        {
            FamilyId = family.Id, ChildId = child.Id, DeviceId = phone.Id, AppIdentity = "app:game",
            AppDisplayName = "Game", StartUtc = now.AddMinutes(-5), DurationSeconds = 15 * 60, Active = true, CountsTowardLimit = true
        });
        await db.SaveChangesAsync();

        var summaryService = new ChildSummaryService(db);
        var tvSummary = await summaryService.BuildAsync(tv);
        Assert.True(tvSummary.ScreenTimeEnabled);
        Assert.Equal(10 * 60, tvSummary.UsedTodaySeconds);
        var phoneSummary = await summaryService.BuildAsync(phone);
        Assert.Equal(15 * 60, phoneSummary.UsedTodaySeconds);
        Assert.Equal(120, phoneSummary.TodayLimitMinutes);
    }

    private static ParentalDbContext NewDb() =>
        new(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job52-" + Guid.NewGuid())
            .Options);


    [Fact]
    public void Lock_now_from_the_tv_is_a_queued_server_override_with_old_server_fallback()
    {
        var root = Root();
        var locks = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Services", "LockService.cs"));
        Assert.Contains("request.Option == \"lock-now\"", locks);
        Assert.Contains("Option = \"pin-lock-now\"", locks);
        Assert.Contains("ApplyDeviceLock(device, DeviceLockKinds.Device, null, null, applied)", locks);
        var androidRoot = Path.Combine(root, "android", "app", "src", "main", "java", "net", "opcontrol", "parental");
        var settings = File.ReadAllText(Path.Combine(androidRoot, "tv", "TvSettingsActivity.kt"));
        Assert.Contains("applyLockOverride(\"lock-now\", null)", settings);
        var sync = File.ReadAllText(Path.Combine(androidRoot, "sync", "DeviceSyncManager.kt"));
        Assert.Contains("(request.option == \"lock-now\" || request.option == AppRepository.APP_TIME_OPTION) && status == 400", sync);
        var repo = File.ReadAllText(Path.Combine(androidRoot, "storage", "AppRepository.kt"));
        Assert.Contains("applyLockOverride(\"lock-now\", null, nowUtc)", repo);
    }


    [Fact]
    public void Tv_layout_document_is_validated_and_damaged_or_unknown_ones_refused()
    {
        var hash = new string('a', 64);
        var good = "{\"version\":1,\"initialized\":true,\"apps\":[{\"packageName\":\"com.example.video\",\"label\":\"Video\",\"name\":\"Videos\",\"pictureMode\":\"custom\",\"color\":\"#5b8cff\",\"customPictureUri\":\"server:" + hash + "\"}],\"theme\":\"space\",\"movingBackground\":true,\"showClock\":true,\"showTimeLeft\":true,\"showAppNames\":false,\"mainScreenChosen\":false}";
        Assert.True(TvHomeConfigDocument.TryNormalize(good, out var normalized));
        Assert.Contains("com.example.video", normalized);
        Assert.Single(TvHomeConfigDocument.PictureHashes(normalized));
        Assert.False(TvHomeConfigDocument.TryNormalize("{not json", out _));
        Assert.False(TvHomeConfigDocument.TryNormalize("[]", out _));
        Assert.False(TvHomeConfigDocument.TryNormalize("""{"version":9,"apps":[]}""", out _));
        Assert.False(TvHomeConfigDocument.TryNormalize("""{"version":1,"apps":{}}""", out _));
        Assert.False(TvHomeConfigDocument.TryNormalize("""{"version":1,"apps":[{"packageName":""}]}""", out _));
        Assert.False(TvHomeConfigDocument.TryNormalize("""{"version":1,"apps":[{"packageName":"a","customPictureUri":"server:nope"}]}""", out _));
    }

    [Fact]
    public async Task Tv_config_revisions_reject_older_bases_and_refuse_damaged_documents()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var tv = TvDevice(family.Id, child.Id, "TV");
        db.Families.Add(family); db.Children.Add(child); db.Devices.Add(tv);
        await db.SaveChangesAsync();
        var hub = new RecordingHub();
        var path = Path.Combine(Path.GetTempPath(), "job52-tv-" + Guid.NewGuid().ToString("N"));
        var store = new TvPictureStore(new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?> { ["TvPictures:Path"] = path }).Build());
        var pictures = new TvPictureService(db, store, NullLogger<TvPictureService>.Instance);
        var configs = new TvConfigService(db, hub, new DashboardEventBus(), NullLogger<TvConfigService>.Instance, pictures);
        var firstJson = """{"version":1,"initialized":true,"apps":[],"theme":"space"}""";
        var first = await configs.SaveAsync(family.Id, tv.Id, 0, firstJson, null, "Ana");
        Assert.Equal(1, first.Revision);
        Assert.Equal("Ana", first.UpdatedBy);
        Assert.Contains(hub.Sent, m => m == DeviceHubMethods.TvConfigChanged);

        var conflict = await Assert.ThrowsAsync<TvConfigException>(() => configs.SaveAsync(family.Id, tv.Id, 0,
            """{"version":1,"initialized":true,"apps":[],"theme":"treehouse"}""", null, "Luis"));
        Assert.True(conflict.Conflict);
        Assert.Equal(1, conflict.Current!.Revision);

        var secondJson = """{"version":1,"initialized":true,"apps":[{"packageName":"com.example.tv","label":"TV","name":"TV","pictureMode":"color","color":"#3ddc97"}],"theme":"treehouse"}""";
        var second = await configs.SaveAsync(family.Id, tv.Id, 1, secondJson, null, "Luis");
        Assert.Equal(2, second.Revision);
        await Assert.ThrowsAsync<TvConfigException>(() => configs.SaveAsync(family.Id, tv.Id, 2, "{broken", null, "Ana"));
        await Assert.ThrowsAsync<TvConfigException>(() => configs.SaveAsync(family.Id, tv.Id, 2, """{"version":5}""", null, "Ana"));
        var still = await configs.GetAsync(family.Id, tv.Id);
        Assert.Equal(2, still!.Revision);
        Assert.Contains("com.example.tv", still.ConfigJson);
    }

    [Fact]
    public void Tv_pictures_are_reencoded_to_webp_with_crop_and_bad_content_refused()
    {
        using var source = new SKBitmap(1000, 600);
        using (var canvas = new SKCanvas(source)) canvas.Clear(new SKColor(200, 60, 90));
        using var image = SKImage.FromBitmap(source);
        using var png = image.Encode(SKEncodedImageFormat.Png, 100);
        var pngBytes = png.ToArray();

        var (webp, width, height, hash) = TvPictureService.Process(pngBytes, "app");
        Assert.Equal(528, width);
        Assert.Equal(300, height);
        Assert.True(TvAppsService.IsWebp(webp));
        Assert.Equal(64, hash.Length);
        var background = TvPictureService.Process(pngBytes, "background");
        Assert.Equal(1280, background.Width);
        Assert.Equal(720, background.Height);

        using var jpeg = image.Encode(SKEncodedImageFormat.Jpeg, 85);
        Assert.True(TvPictureService.Process(jpeg.ToArray(), "app").Webp.Length > 0);
        using var sourceWebp = image.Encode(SKEncodedImageFormat.Webp, 80);
        Assert.True(TvPictureService.Process(sourceWebp.ToArray(), "app").Webp.Length > 0);
        Assert.Throws<TvPictureException>(() => TvPictureService.Process(System.Text.Encoding.UTF8.GetBytes("<html>not an image</html>"), "app"));
        Assert.Throws<TvPictureException>(() => TvPictureService.Process(new byte[TvHomeConfigLimits.MaxPictureBytes + 1], "app"));
    }

    [Fact]
    public async Task Tv_pictures_belong_to_the_family_and_device_and_are_cleaned_when_unused()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var otherFamily = new Family { Name = "Other" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var otherChild = new Child { FamilyId = otherFamily.Id, Name = "Leo" };
        var tv = TvDevice(family.Id, child.Id, "TV");
        var otherTv = TvDevice(family.Id, child.Id, "TV 2");
        var foreignTv = TvDevice(otherFamily.Id, otherChild.Id, "Foreign TV");
        db.Families.AddRange(family, otherFamily); db.Children.AddRange(child, otherChild);
        db.Devices.AddRange(tv, otherTv, foreignTv);
        await db.SaveChangesAsync();
        var path = Path.Combine(Path.GetTempPath(), "job52-tvp-" + Guid.NewGuid().ToString("N"));
        var store = new TvPictureStore(new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?> { ["TvPictures:Path"] = path }).Build());
        var service = new TvPictureService(db, store, NullLogger<TvPictureService>.Instance);
        using var source = new SKBitmap(400, 300);
        using (var canvas = new SKCanvas(source)) canvas.Clear(new SKColor(10, 120, 220));
        using var image = SKImage.FromBitmap(source);
        var png = image.Encode(SKEncodedImageFormat.Png, 100).ToArray();
        TvPicture row;
        using (var stream = new MemoryStream(png)) row = await service.UploadAsync(tv, stream, "app", null);
        Assert.NotNull(await service.ReadForDeviceAsync(tv, row.Hash));
        Assert.Null(await service.ReadForDeviceAsync(otherTv, row.Hash));
        Assert.Null(await service.ReadForDeviceAsync(foreignTv, row.Hash));
        Assert.NotNull(await service.ReadForParentAsync(family.Id, tv.Id, row.Hash));
        Assert.Null(await service.ReadForParentAsync(family.Id, otherTv.Id, row.Hash));
        Assert.Null(await service.ReadForParentAsync(otherFamily.Id, tv.Id, row.Hash));
        Assert.True(File.Exists(store.PathFor(family.Id, row.Hash)));

        await service.CleanupUnusedAsync(tv, [], default);
        Assert.Null(await service.ReadForDeviceAsync(tv, row.Hash));
        Assert.False(File.Exists(store.PathFor(family.Id, row.Hash)));
    }

    [Fact]
    public async Task Tv_installed_apps_keep_banners_per_version_and_reject_bad_ones()
    {
        await using var db = NewDb();
        var family = new Family { Name = "F" };
        var child = new Child { FamilyId = family.Id, Name = "Ana" };
        var tv = TvDevice(family.Id, child.Id, "TV");
        db.Families.Add(family); db.Children.Add(child); db.Devices.Add(tv);
        await db.SaveChangesAsync();
        var apps = new TvAppsService(db);
        using var tiny = new SKBitmap(2, 2);
        using var tinyImage = SKImage.FromBitmap(tiny);
        var webp = tinyImage.Encode(SKEncodedImageFormat.Webp, 50).ToArray();
        var base64 = Convert.ToBase64String(webp);
        await apps.SyncAsync(tv, new TvAppsReportRequest([
            new TvAppReportItem("com.example.video", "Video", "1.0", base64)
        ]));
        var rows = await apps.GetAsync(family.Id, tv.Id);
        Assert.Single(rows);
        Assert.NotNull(rows[0].BannerWebp);

        await apps.SyncAsync(tv, new TvAppsReportRequest([
            new TvAppReportItem("com.example.video", "Video", "1.0")
        ]));
        rows = await apps.GetAsync(family.Id, tv.Id);
        Assert.NotNull(rows[0].BannerWebp);

        await apps.SyncAsync(tv, new TvAppsReportRequest([
            new TvAppReportItem("com.example.video", "Video", "2.0")
        ]));
        rows = await apps.GetAsync(family.Id, tv.Id);
        Assert.Null(rows[0].BannerWebp);

        var tooBig = new byte[TvHomeConfigLimits.MaxBannerBytes + 1];
        "RIFF0000WEBP".Select((c, i) => (byte)c).ToArray().CopyTo(tooBig, 0);
        await Assert.ThrowsAsync<InvalidOperationException>(() => apps.SyncAsync(tv, new TvAppsReportRequest([
            new TvAppReportItem("com.example.big", "Big", "1.0", Convert.ToBase64String(tooBig))
        ])));
        await Assert.ThrowsAsync<InvalidOperationException>(() => apps.SyncAsync(tv, new TvAppsReportRequest([
            new TvAppReportItem("com.example.bad", "Bad", "1.0", Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes("not an image")))
        ])));
    }

    [Fact]
    public void Tv_screen_editor_and_device_sync_sources_exist_with_texts()
    {
        var root = Root();
        var page = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "TvScreen.razor"));
        Assert.Contains("tv-tiles-editor", page);
        Assert.Contains("MoveAppBefore", page);
        Assert.Contains("UploadAppPictureAsync", page);
        Assert.Contains("UploadWallpaperAsync", page);
        Assert.Contains("DiscardAsync", page);
        Assert.Contains("TvConfigService", page);
        var js = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "wwwroot", "js", "tv-screen.js"));
        Assert.Contains("ondrop", js);
        var android = Path.Combine(root, "android", "app", "src", "main", "java", "net", "opcontrol", "parental");
        var store = File.ReadAllText(Path.Combine(android, "tv", "TvStore.kt"));
        Assert.Contains("object TvServerPictures", store);
        Assert.Contains("api/device/tv/pictures/", store);
        Assert.Contains("applyServer", store);
        var sync = File.ReadAllText(Path.Combine(android, "sync", "DeviceSyncManager.kt"));
        Assert.Contains("syncTvConfig", sync);
        Assert.Contains("syncTvApps", sync);
        var reporter = File.ReadAllText(Path.Combine(android, "sync", "TvAppsReporter.kt"));
        Assert.Contains("MAX_BANNER_BYTES = 40 * 1024", reporter);
        Assert.Contains("WEBP", reporter);
        var connection = File.ReadAllText(Path.Combine(android, "service", "ConnectionService.kt"));
        Assert.Contains("TvConfigChanged", connection);
        var en = ReadResx("AppStrings.resx");
        var es = ReadResx("AppStrings.es-MX.resx");
        foreach (var key in new[] { "TvScreen.PageTitle", "TvScreen.Theme", "TvScreen.AppsOnHome", "TvScreen.Discard", "Error.TvConfigInvalid", "Error.TvPictureTooLarge" })
        {
            Assert.True(en.ContainsKey(key));
            Assert.True(es.ContainsKey(key));
        }
    }

    private static Device TvDevice(Guid familyId, Guid childId, string name) => new()
    {
        FamilyId = familyId, ChildId = childId, Name = name, Platform = DevicePlatform.Android,
        DetectedFormFactor = DeviceFormFactor.Tv, UsesOwnDailyLimit = true, TimeZoneId = "UTC"
    };

    private sealed class RecordingHub : IHubContext<ParentalHub>
    {
        public List<string> Sent { get; } = [];
        public IHubClients Clients { get; }
        public IGroupManager Groups { get; } = new NullGroups();
        public RecordingHub() => Clients = new RecordingClients(Sent);
    }

    private sealed class RecordingClients(List<string> sent) : IHubClients
    {
        public IClientProxy All => new RecordingProxy(sent);
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => new RecordingProxy(sent);
        public IClientProxy Client(string connectionId) => new RecordingProxy(sent);
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => new RecordingProxy(sent);
        public IClientProxy Group(string groupName) => new RecordingProxy(sent);
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => new RecordingProxy(sent);
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => new RecordingProxy(sent);
        public IClientProxy User(string userId) => new RecordingProxy(sent);
        public IClientProxy Users(IReadOnlyList<string> userIds) => new RecordingProxy(sent);
    }

    private sealed class RecordingProxy(List<string> sent) : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default)
        {
            sent.Add(method);
            return Task.CompletedTask;
        }
    }

    private sealed class NullGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }


    [Fact]
    public void Add_device_offers_tv_with_warning_steps_commands_and_undo()
    {
        var root = Root();
        var page = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Pages", "AddDevice.cshtml"));
        Assert.Contains("DeviceFormFactor.Tv", page);
        Assert.Contains("AddDevice.TvBeta", page);
        Assert.Contains("AddDevice.AndroidBeta", page);
        Assert.Contains("AddDevice.TvExperimental", page);
        Assert.Contains("AddDevice.TvStepDeveloper", page);
        Assert.Contains("AddDevice.TvStepNetwork", page);
        Assert.Contains("AddDevice.TvFactoryReset", page);
        Assert.Contains("opcontrolparental://enroll?server={encodedServer}&code={encodedCode}", page);
        Assert.Contains("adb shell settings put secure enabled_accessibility_services", page);
        Assert.Contains("adb shell pm disable net.opcontrol.parental/.tv.TvHomeAlias", page);
        Assert.Contains("adb uninstall net.opcontrol.parental", page);
        Assert.Contains("ocpCopy(", page);
        var en = ReadResx("AppStrings.resx");
        var es = ReadResx("AppStrings.es-MX.resx");
        Assert.Equal("Experimental beta", en["AddDevice.AndroidBeta"]);
        Assert.Equal("Beta experimental", es["AddDevice.AndroidBeta"]);
        Assert.Equal("Experimental, for experts", en["AddDevice.TvBeta"]);
        Assert.Equal("Experimental, para expertos", es["AddDevice.TvBeta"]);
        Assert.Contains("factory reset", en["AddDevice.TvFactoryReset"].ToLowerInvariant());
        Assert.Contains("restablezca", es["AddDevice.TvFactoryReset"].ToLowerInvariant());
        foreach (var key in new[] { "AddDevice.TvExperimental", "AddDevice.TvStepDeveloper", "AddDevice.TvStepNetwork",
                     "AddDevice.TvStepConnect", "AddDevice.TvStepInstall", "AddDevice.TvCommands",
                     "AddDevice.TvRestricted", "AddDevice.TvMakeMain", "AddDevice.TvUndoTitle", "AddDevice.TvUndoHelp" })
        {
            Assert.True(en.ContainsKey(key));
            Assert.True(es.ContainsKey(key));
        }
    }


    [Fact]
    public void Readme_has_the_tv_column_and_the_experimental_beta_section_in_both_languages()
    {
        var root = Root();
        var en = File.ReadAllText(Path.Combine(root, "README.md"));
        var es = File.ReadAllText(Path.Combine(root, "README.es.md"));
        Assert.Contains("| Android TV (experimental, for experts) |", en);
        Assert.Contains("### Android TV: experimental beta, for experts only", en);
        Assert.Contains("factory reset with the button", en);
        Assert.Contains("needs a computer with adb", en);
        Assert.Contains("| Android TV (experimental, para expertos) |", es);
        Assert.Contains("### Android TV: beta experimental, solo para expertos", es);
        Assert.Contains("restablecimiento de fábrica", es);
        Assert.Contains("computadora con adb", es);
    }

    [Fact]
    public void Pictures_live_in_storage_that_survives_an_update()
    {
        var releases = Path.Combine(Path.GetTempPath(), "releases-" + Guid.NewGuid().ToString("N"));
        IConfiguration With(params (string Key, string? Value)[] values) =>
            new ConfigurationBuilder().AddInMemoryCollection(values.ToDictionary(v => v.Key, v => v.Value)).Build();
        Assert.Equal(Path.Combine(releases, "tv-pictures"), new TvPictureStore(With(("Releases:Path", releases))).Root);
        Assert.Equal("/somewhere", new TvPictureStore(With(("Releases:Path", releases), ("TvPictures:Path", "/somewhere"))).Root);
    }

    [Fact]
    public void Layout_accepts_the_picture_show_and_sounds()
    {
        Assert.True(TvHomeConfigDocument.TryNormalize("{\"version\":1,\"theme\":\"show\",\"sounds\":false}", out var json));
        Assert.Contains("\"theme\":\"show\"", json);
        Assert.Contains("\"sounds\":false", json);
        Assert.Contains("\"showAppNames\":true", json);
    }

    [Fact]
    public void Preinstalled_phone_apps_and_apps_with_a_rule_are_always_listed()
    {
        var phone = Guid.NewGuid();
        AppFilterRow Row(string identity, bool rule = false) => new(identity, identity, null, true, false, new HashSet<Guid> { phone }, rule);
        var shown = DashboardFilters.Apps(
            [Row("android:com.google.android.youtube"), Row("android:com.android.settings"), Row("win32:svchost.exe"), Row("win32:notepad.exe", rule: true)],
            null, null, includeSystem: false).Select(r => r.Identity).ToList();
        Assert.Equal(["android:com.google.android.youtube", "win32:notepad.exe"], shown);
    }

    [Fact]
    public void A_tv_pin_only_ever_changes_the_tv()
    {
        var tv = new Device { Platform = DevicePlatform.Android, DetectedFormFactor = DeviceFormFactor.Tv, OwnPinHash = "tv" };
        var phone = new Device { Platform = DevicePlatform.Android, DetectedFormFactor = DeviceFormFactor.Phone, FormFactor = DeviceFormFactor.Tv, OwnPinHash = "tv" };
        Assert.Equal("tv", DeviceDailyLimitRules.PinHashFor(tv, "shared"));
        Assert.Equal("shared", DeviceDailyLimitRules.PinHashFor(phone, "shared"));
        tv.OwnPinHash = null;
        Assert.Equal("shared", DeviceDailyLimitRules.PinHashFor(tv, "shared"));
    }
}
