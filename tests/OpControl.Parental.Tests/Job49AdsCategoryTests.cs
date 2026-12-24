// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

[Collection("Category refresh")]
public class Job49AdsCategoryTests
{
    private static string OnlyDomains(IEnumerable<string> domains) =>
        "# HaGeZi-style only-domains\n" + string.Join('\n', domains) + "\n";

    private static string[] AdsDomains(string prefix, int count) =>
        Enumerable.Range(1, count).Select(i => $"{prefix}{i}.ads.example").ToArray();

    private sealed class StubHandler : HttpMessageHandler
    {
        private readonly Func<string, int, Task<string>> _respond;
        private int _calls;
        public int Calls => _calls;
        public StubHandler(Func<string, int, Task<string>> respond) => _respond = respond;

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var call = Interlocked.Increment(ref _calls);
            var body = await _respond(request.RequestUri!.ToString(), call);
            return new HttpResponseMessage(System.Net.HttpStatusCode.OK) { Content = new StringContent(body) };
        }
    }

    private sealed class StubFactory : IHttpClientFactory
    {
        private readonly HttpMessageHandler _handler;
        public StubFactory(HttpMessageHandler handler) => _handler = handler;
        public HttpClient CreateClient(string name) => new(_handler, disposeHandler: false);
    }

    private static (ServiceProvider Provider, CategoryRefreshService Service) Build(StubHandler handler)
    {
        var services = new ServiceCollection();
        var database = "job49-ads-" + Guid.NewGuid();
        services.AddDbContext<ParentalDbContext>(o => o.UseInMemoryDatabase(database));
        var provider = services.BuildServiceProvider();
        var service = new CategoryRefreshService(provider.GetRequiredService<IServiceScopeFactory>(),
            new StubFactory(handler), NullLogger<CategoryRefreshService>.Instance);
        return (provider, service);
    }

    private static string Hosts(string[] domains) =>
        string.Join('\n', domains.Select(d => "0.0.0.0 " + d));

    [Fact]
    public void ParseOnlyDomains_accepts_one_domain_per_line_and_skips_bad_lines()
    {
        var text = string.Join('\n',
            "# comment",
            "Ads.Example.COM",
            "ads.example.com.",
            "0.0.0.0 hosts-not-this-format.com",
            "bad/domain.com",
            "  tracker.example  ",
            "! adblock comment");
        Assert.Equal(["ads.example.com", "tracker.example"], CategoryRefreshService.ParseOnlyDomains(text));
    }

    [Fact]
    public void CompressDomains_roundtrips_sorted_domains()
    {
        var domains = AdsDomains("d", 50);
        var compressed = CategoryRefreshService.CompressDomains(domains);
        Assert.NotEmpty(compressed);
        Assert.True(compressed.Length < domains.Sum(d => d.Length));
        Assert.Equal(domains, CategoryRefreshService.DecompressDomains(compressed));
    }

    [Fact]
    public async Task Ads_refresh_stores_one_compressed_list_and_updates_version()
    {
        var first = AdsDomains("a", 1200);
        var second = first.Take(1190).Append("new.ads.example").Append("tracker.example").ToArray();
        var round = 0;
        var handler = new StubHandler((url, call) =>
        {
            if (url.Contains("hagezi", StringComparison.Ordinal))
            {
                var list = round == 0 ? first : round == 1 ? second : second;
                return Task.FromResult(OnlyDomains(list));
            }
            return Task.FromResult(Hosts(AdsDomains("c", 12)));
        });
        var (provider, service) = Build(handler);

        round = 0;
        await service.RefreshAsync(CancellationToken.None);
        using var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        var category = await db.Categories.AsNoTracking().SingleAsync(c => c.Key == CategoryKeys.Ads);
        Assert.Equal("Ads and trackers", category.Name);
        Assert.Equal(1, category.Version);
        var blob = await db.CategoryLists.AsNoTracking().SingleAsync(l => l.CategoryKey == CategoryKeys.Ads);
        Assert.Equal(1200, blob.DomainCount);
        Assert.Equal(1, blob.Version);
        Assert.Empty(await db.CategoryDomains.AsNoTracking().Where(d => d.CategoryKey == CategoryKeys.Ads).ToListAsync());
        Assert.Equal(1200, CategoryRefreshService.DecompressDomains(blob.Content).Count);

        round = 1;
        await service.RefreshAsync(CancellationToken.None);
        var updated = await db.CategoryLists.AsNoTracking().SingleAsync(l => l.CategoryKey == CategoryKeys.Ads);
        Assert.Equal(1192, updated.DomainCount);
        Assert.Equal(2, updated.Version);
        var domains = CategoryRefreshService.DecompressDomains(updated.Content);
        Assert.Contains("new.ads.example", domains);
        Assert.Contains("tracker.example", domains);
        Assert.DoesNotContain("a1200.ads.example", domains);
        Assert.Single(await db.CategoryLists.AsNoTracking().Where(l => l.CategoryKey == CategoryKeys.Ads).ToListAsync());
        provider.Dispose();
    }

    [Fact]
    public async Task Ads_suspicious_small_or_failed_download_keeps_previous_list()
    {
        var good = AdsDomains("keep", 1200);
        var call = 0;
        var handler = new StubHandler((url, c) =>
        {
            if (url.Contains("hagezi", StringComparison.Ordinal))
            {
                call++;
                if (call == 1) return Task.FromResult(OnlyDomains(good));
                if (call == 2) return Task.FromResult(OnlyDomains(AdsDomains("tiny", 20)));
                if (call == 3) throw new HttpRequestException("network down");
                return Task.FromResult(OnlyDomains(good));
            }
            return Task.FromResult(Hosts(AdsDomains("c", 12)));
        });
        var (provider, service) = Build(handler);

        await service.RefreshAsync(CancellationToken.None);
        await service.RefreshAsync(CancellationToken.None);
        using (var scope = provider.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
            var category = await db.Categories.AsNoTracking().SingleAsync(c => c.Key == CategoryKeys.Ads);
            Assert.Equal(1, category.Version);
            Assert.NotNull(category.LastError);
            Assert.Contains("small", category.LastError, StringComparison.OrdinalIgnoreCase);
        }
        await service.RefreshAsync(CancellationToken.None);

        using (var scope = provider.CreateScope())
        {
            var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
            var category = await db.Categories.AsNoTracking().SingleAsync(c => c.Key == CategoryKeys.Ads);
            Assert.Equal(1, category.Version);
            Assert.NotNull(category.LastError);
            Assert.Contains("fetch", category.LastError, StringComparison.OrdinalIgnoreCase);
            var blob = await db.CategoryLists.AsNoTracking().SingleAsync(l => l.CategoryKey == CategoryKeys.Ads);
            Assert.Equal(1200, blob.DomainCount);
            Assert.Equal(1, blob.Version);
        }
        provider.Dispose();
    }

    [Fact]
    public async Task Ads_category_is_off_by_default_and_snapshot_respects_enable_and_version()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job49-snapshot-" + Guid.NewGuid()).Options);
        var familyId = Guid.NewGuid();
        var childId = Guid.NewGuid();
        var domains = AdsDomains("s", 1200);
        db.Categories.Add(new Category { Key = CategoryKeys.Ads, Name = "Ads and trackers", Version = 3, SourceUrl = "test" });
        db.CategoryLists.Add(new CategoryList
        {
            CategoryKey = CategoryKeys.Ads,
            Version = 3,
            DomainCount = domains.Length,
            Content = CategoryRefreshService.CompressDomains(domains)
        });
        await db.SaveChangesAsync();
        var rules = new RuleService(db, null!);

        var disabled = await rules.GetCategorySnapshotAsync(CategoryKeys.Ads, 0, familyId, childId);
        Assert.False(disabled.Enabled);
        Assert.Null(disabled.Content);

        var policy = await rules.GetDevicePolicyAsync(familyId, childId);
        Assert.Contains(policy.Categories, c => c.Key == CategoryKeys.Ads && !c.Enabled);

        db.ChildCategories.Add(new ChildCategory { FamilyId = familyId, ChildId = childId, CategoryKey = CategoryKeys.Ads, Enabled = true });
        await db.SaveChangesAsync();

        var full = await rules.GetCategorySnapshotAsync(CategoryKeys.Ads, 0, familyId, childId);
        Assert.True(full.Enabled);
        Assert.Equal(3, full.Version);
        Assert.Equal(1200, full.DomainCount);
        Assert.NotNull(full.Content);
        Assert.Equal(1200, CategoryRefreshService.DecompressDomains(full.Content!).Count);

        var current = await rules.GetCategorySnapshotAsync(CategoryKeys.Ads, 3, familyId, childId);
        Assert.True(current.Enabled);
        Assert.Null(current.Content);
        db.Dispose();
    }

    [Fact]
    public void Protected_hosts_never_match_the_ads_filter_and_windows_ignores_the_category()
    {
        foreach (var host in new[]
                 {
                     "school.opcontrol.net", "luna.opcontrol.net", "play.googleapis.com",
                     "accounts.google.com", "android.clients.google.com", "connectivitycheck.gstatic.com",
                     "tiles.openfreemap.org", "fcm.googleapis.com", "dl.google.com",
                     "update.googleapis.com", "mtalk.google.com", "captive.apple.com"
                 })
        {
            Assert.True(AdBlockProtectedHosts.IsProtected(host), host);
        }
        Assert.True(AdBlockProtectedHosts.MatchesAny("www.play.googleapis.com", ["play.googleapis.com"]));
        Assert.False(AdBlockProtectedHosts.IsProtected("doubleclick.net"));
        Assert.False(CategoryKeys.IsSupportedOnWindows(CategoryKeys.Ads));
        Assert.True(CategoryKeys.IsSupportedOnWindows("social"));
        Assert.True(CategoryKeys.IsBulk(CategoryKeys.Ads));
        Assert.False(CategoryKeys.IsBulk("social"));
    }

    [Fact]
    public void Daily_ad_count_only_uses_devices_whose_local_day_is_today()
    {
        var now = new DateTime(2026, 12, 24, 3, 0, 0, DateTimeKind.Utc);
        var devices = new List<Device>
        {
            new() { Id = Guid.NewGuid(), TimeZoneId = "America/Hermosillo", AdBlocksCount = 214, AdBlocksDate = "2026-12-23" },
            new() { Id = Guid.NewGuid(), TimeZoneId = "America/Hermosillo", AdBlocksCount = 999, AdBlocksDate = "2026-12-22" },
            new() { Id = Guid.NewGuid(), TimeZoneId = "UTC", AdBlocksCount = 10, AdBlocksDate = "2026-12-24" },
            new() { Id = Guid.NewGuid(), TimeZoneId = "UTC", AdBlocksCount = null, AdBlocksDate = null }
        };
        Assert.Equal(224, AdBlockDailyCount.Today(devices, now));
        // Hermosillo is UTC-7: 2026-12-24 03:00Z is still 2026-12-23 20:00 locally.
        Assert.Equal(214, AdBlockDailyCount.Today(devices.Take(1), now));
    }

    [Fact]
    public async Task Device_metrics_store_the_daily_ad_count_and_date()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job49-metrics-" + Guid.NewGuid()).Options);
        var familyId = Guid.NewGuid();
        var childId = Guid.NewGuid();
        var device = new Device { FamilyId = familyId, ChildId = childId, Name = "Phone", TimeZoneId = "America/Hermosillo" };
        db.Devices.Add(device);
        await db.SaveChangesAsync();
        var alerts = new AlertService(db, new DashboardEventBus(), new Microsoft.AspNetCore.DataProtection.EphemeralDataProtectionProvider(),
            null!, null!, NullLogger<AlertService>.Instance);
        var service = new DeviceMetricsService(db, new DeviceWarningEvaluator(), alerts, new DashboardEventBus(),
            NullLogger<DeviceMetricsService>.Instance);
        var metrics = new DeviceMetricsDto(10, 100, 1000, 500, 1000, 80, BatteryPowerState.Charging, 60,
            new DateTime(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc), AdBlocksToday: 214, AdBlocksDate: "2026-12-23");
        await service.RecordAsync(device.Id, metrics);
        var stored = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Equal(214, stored.AdBlocksCount);
        Assert.Equal("2026-12-23", stored.AdBlocksDate);

        var badDate = metrics with { AdBlocksToday = 5, AdBlocksDate = "not-a-date" };
        await service.RecordAsync(device.Id, badDate);
        var still = await db.Devices.AsNoTracking().SingleAsync(d => d.Id == device.Id);
        Assert.Equal(214, still.AdBlocksCount);
        db.Dispose();
    }
}
