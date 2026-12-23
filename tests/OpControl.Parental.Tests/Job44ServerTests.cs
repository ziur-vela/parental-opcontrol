// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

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

public sealed class Job44ServerTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "job44-" + Guid.NewGuid().ToString("N"));

    public Job44ServerTests()
    {
        Directory.CreateDirectory(_dir);
    }

    public void Dispose()
    {
        try { Directory.Delete(_dir, recursive: true); } catch { }
    }

    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required UpdateService Updates { get; init; }
        public required ReleaseCatalog Catalog { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required Device Laptop { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private ReleaseCatalog Catalog() => new(
        new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
        {
            ["Releases:Path"] = _dir
        }).Build(),
        NullLogger<ReleaseCatalog>.Instance);

    private void WriteFile(string name, byte[] bytes)
    {
        var path = Path.Combine(_dir, name);
        File.WriteAllBytes(path, bytes);
        File.SetLastWriteTimeUtc(path, new DateTime(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc));
    }

    private async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job44-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC", ClientVersion = "0.17.39"
        };
        var laptop = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma Laptop",
            Platform = DevicePlatform.Windows, TimeZoneId = "UTC", ClientVersion = "0.17.39"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(phone);
        db.Devices.Add(laptop);
        await db.SaveChangesAsync();

        var protection = new EphemeralDataProtectionProvider();
        var emailOptions = Options.Create(new EmailOptions());
        var configuration = new ConfigurationBuilder().Build();
        var renderer = new EmailRenderer(emailOptions, configuration);
        var email = new EmailSender(db, protection, renderer, emailOptions, NullLogger<EmailSender>.Instance);
        var alerts = new AlertService(db, new DashboardEventBus(), protection, email, renderer, NullLogger<AlertService>.Instance);
        var catalog = Catalog();
        var updates = new UpdateService(db, catalog, new NullHubContext(), alerts, new DashboardEventBus(), NullLogger<UpdateService>.Instance);
        return new Harness { Db = db, Updates = updates, Catalog = catalog, Family = family, Child = child, Phone = phone, Laptop = laptop };
    }

    [Fact]
    public void Catalog_reports_the_newest_apk_with_size_sha_and_no_windows_release()
    {
        var catalog = Catalog();
        Assert.Null(catalog.CurrentApkInfo());
        Assert.Null(catalog.Current());
        Assert.Null(catalog.CurrentInfo());

        WriteFile("OpControlParental-0.17.39.apk", [1, 2, 3]);
        WriteFile("OpControlParental-0.17.40.apk", [4, 5, 6, 7]);
        WriteFile("OpControlParental-0.17.41-beta.apk", [8]);

        var apk = catalog.CurrentApkInfo();
        Assert.NotNull(apk);
        Assert.Equal("0.17.41-beta", apk!.Version);
        Assert.Equal(1, apk.SizeBytes);
        Assert.Equal(Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(new byte[] { 8 })).ToLowerInvariant(), apk.Sha256);
        Assert.Equal("0.17.41-beta", catalog.CurrentApk()?.Version);
        Assert.Null(catalog.Current());

        File.Delete(Path.Combine(_dir, "OpControlParental-0.17.41-beta.apk"));
        var second = catalog.CurrentApkInfo();
        Assert.Equal("0.17.40", second!.Version);
        Assert.Equal(4, second.SizeBytes);
    }

    [Fact]
    public void Device_update_info_returns_null_without_apk_and_apk_catalog_with_it()
    {
        var catalog = Catalog();
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job44-info-" + Guid.NewGuid()).Options);
        var service = new UpdateService(db, catalog, new NullHubContext(),
            new AlertService(db, new DashboardEventBus(), new EphemeralDataProtectionProvider(),
                new EmailSender(db, new EphemeralDataProtectionProvider(), new EmailRenderer(Options.Create(new EmailOptions()), new ConfigurationBuilder().Build()),
                    Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
                new EmailRenderer(Options.Create(new EmailOptions()), new ConfigurationBuilder().Build()),
                NullLogger<AlertService>.Instance),
            new DashboardEventBus(), NullLogger<UpdateService>.Instance);

        var phone = new Device { Platform = DevicePlatform.Android, ClientVersion = "0.17.39" };
        var laptop = new Device { Platform = DevicePlatform.Windows, ClientVersion = "0.17.39" };
        Assert.Null(service.BuildInfo(phone));
        Assert.Null(service.BuildInfo(laptop));

        WriteFile("OpControlParental-0.17.40.apk", new byte[2048]);
        var info = service.BuildInfo(phone);
        Assert.NotNull(info);
        Assert.Equal("0.17.40", info!.Version);
        Assert.Equal("0.17.39", info.CurrentVersion);
        Assert.Equal(2048, info.SizeBytes);
        Assert.Equal("/api/device/update/download?version=0.17.40", info.DownloadPath);
        Assert.False(info.Requested);
        Assert.Null(service.BuildInfo(laptop));

        phone.ClientVersion = "0.17.40";
        Assert.Null(service.BuildInfo(phone));
        phone.UpdateTargetVersion = "0.17.40";
        var requested = service.BuildInfo(phone);
        Assert.NotNull(requested);
        Assert.True(requested!.Requested);
    }

    [Fact]
    public async Task Android_update_request_targets_the_apk_and_status_reports_versions()
    {
        WriteFile("OpControlParental-0.17.39.msi", new byte[100]);
        WriteFile("OpControlParental-0.17.40.apk", new byte[2048]);
        await using var h = await NewHarnessAsync();

        var ok = h.Updates.BuildInfo(h.Phone);
        Assert.Equal("0.17.40", ok?.Version);
        Assert.Null(h.Updates.BuildInfo(h.Laptop));

        var requested = await h.Updates.RequestAsync(h.Family.Id, h.Phone.Id, Guid.NewGuid());
        Assert.Equal("0.17.40", requested.ToVersion);
        Assert.Equal("requested", requested.Status);

        await h.Db.Entry(h.Phone).ReloadAsync();
        Assert.Equal("0.17.40", h.Phone.UpdateTargetVersion);
        Assert.Equal("requested", h.Phone.UpdateStatus);

        await h.Updates.RecordHealthAsync(h.Phone, new DeviceUpdateHealthRequest("0.17.40", "0.17.39", "checking"));
        Assert.Equal("checking", h.Phone.UpdateStatus);
        Assert.Equal("0.17.40", h.Phone.UpdateTargetVersion);

        await h.Updates.RecordHealthAsync(h.Phone, new DeviceUpdateHealthRequest("0.17.40", "0.17.39", "waiting", "Waiting for the installer confirmation"));
        Assert.Equal("waiting", h.Phone.UpdateStatus);
        Assert.NotNull(h.Phone.UpdateRequestedUtc);

        await h.Updates.RecordHealthAsync(h.Phone, new DeviceUpdateHealthRequest("0.17.40", "0.17.39", "updated", "Updated"));
        Assert.Equal("updated", h.Phone.UpdateStatus);
        Assert.Equal("0.17.40", h.Phone.ClientVersion);
        Assert.Equal("0.17.39", h.Phone.PreviousClientVersion);
        Assert.Null(h.Phone.UpdateRequestedUtc);
        Assert.Null(h.Phone.UpdateTargetVersion);
        var events = await h.Db.DeviceUpdateEvents.Where(e => e.DeviceId == h.Phone.Id).OrderBy(e => e.CreatedUtc).ToListAsync();
        Assert.Contains(events, e => e.Status == "requested" && e.ToVersion == "0.17.40");
        Assert.Contains(events, e => e.Status == "waiting");
        Assert.Contains(events, e => e.Status == "updated" && e.FromVersion == "0.17.39" && e.ToVersion == "0.17.40");
    }

    [Fact]
    public async Task Android_update_failure_clears_request_and_creates_an_alert()
    {
        WriteFile("OpControlParental-0.17.40.apk", new byte[2048]);
        await using var h = await NewHarnessAsync();
        await h.Updates.RequestAsync(h.Family.Id, h.Phone.Id, null);
        await h.Updates.RecordHealthAsync(h.Phone, new DeviceUpdateHealthRequest("0.17.40", "0.17.39", "failed", "sha256-mismatch: bad hash"));
        Assert.Equal("failed", h.Phone.UpdateStatus);
        Assert.Null(h.Phone.UpdateRequestedUtc);
        Assert.Null(h.Phone.UpdateTargetVersion);
        Assert.Equal("0.17.39", h.Phone.ClientVersion);
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "update-failed"));
    }

    [Fact]
    public async Task Windows_update_info_still_uses_the_msi_catalog()
    {
        WriteFile("OpControlParental-0.17.39.msi", new byte[100]);
        WriteFile("OpControlParental-0.17.40.msi", new byte[200]);
        WriteFile("OpControlParental-0.17.40.apk", new byte[2048]);
        await using var h = await NewHarnessAsync();
        var info = h.Updates.BuildInfo(h.Laptop);
        Assert.Equal("0.17.40", info?.Version);
        Assert.Contains("version=0.17.40", info!.DownloadPath);
        Assert.Contains("OpControlParental-0.17.40.msi", h.Catalog.Current()?.MsiPath ?? "");
    }

    [Fact]
    public void Android_release_strings_and_certificate_exist_in_both_languages()
    {
        Assert.Equal(AndroidRelease.PackageName, "net.opcontrol.parental");
        Assert.Equal(AndroidRelease.Publisher, "OpControl");
        Assert.StartsWith("3C:47:71:3C:", AndroidRelease.CertificateSha256);
        Assert.EndsWith(":4B:07:71", AndroidRelease.CertificateSha256);
        Assert.Contains("Android", AppText.Get("Downloads.AndroidTitle", "en"));
        Assert.Contains("Android", AppText.Get("Downloads.AndroidTitle", "es-MX"));
        Assert.Contains("OpControl", AppText.Get("Downloads.ApkSigned", "es-MX"));
        Assert.NotEqual(AppText.Get("UpdateStatus.waiting", "en"), AppText.Get("UpdateStatus.waiting", "es-MX"));
    }
}
