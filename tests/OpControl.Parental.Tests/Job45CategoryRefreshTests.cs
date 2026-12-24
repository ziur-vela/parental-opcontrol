// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Net;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

[Collection("Category refresh")]
public class Job45CategoryRefreshTests
{
    private static string Hosts(params string[] domains)
    {
        var lines = new List<string> { "# test block list" };
        foreach (var domain in domains) lines.Add("0.0.0.0 " + domain);
        return string.Join('\n', lines);
    }

    private static string[] Domains(string prefix, int count) =>
        Enumerable.Range(1, count).Select(i => $"{prefix}{i}.example.com").ToArray();

    private sealed class StubHandler : HttpMessageHandler
    {
        private readonly Func<string, int, Task<string>> _respond;
        private int _calls;
        private int _active;
        private int _maxActive;
        public int Calls => _calls;
        public int MaxActive => _maxActive;

        public StubHandler(Func<string, int, Task<string>> respond) => _respond = respond;

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var call = Interlocked.Increment(ref _calls);
            var active = Interlocked.Increment(ref _active);
            try
            {
                while (true)
                {
                    var currentMax = Volatile.Read(ref _maxActive);
                    if (active <= currentMax || Interlocked.CompareExchange(ref _maxActive, active, currentMax) == currentMax) break;
                }
                var body = await _respond(request.RequestUri!.ToString(), call);
                return new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(body) };
            }
            finally
            {
                Interlocked.Decrement(ref _active);
            }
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
        var database = "job45-cat-" + Guid.NewGuid();
        services.AddDbContext<ParentalDbContext>(o => o.UseInMemoryDatabase(database));
        var provider = services.BuildServiceProvider();
        var service = new CategoryRefreshService(provider.GetRequiredService<IServiceScopeFactory>(),
            new StubFactory(handler), NullLogger<CategoryRefreshService>.Instance);
        return (provider, service);
    }

    [Fact]
    public void Plan_deduplicates_normalizes_and_reactivates_removed_rows()
    {
        var existing = new List<CategoryDomain>
        {
            new() { CategoryKey = "social", Domain = "example.com", AddedVersion = 2 },
            new() { CategoryKey = "social", Domain = "Example.com", AddedVersion = 1 },
            new() { CategoryKey = "social", Domain = "old.example.com", AddedVersion = 1, RemovedVersion = 2 },
            new() { CategoryKey = "social", Domain = "gone.example.com", AddedVersion = 1 },
            new() { CategoryKey = "social", Domain = "MIXED.example.com", AddedVersion = 1 }
        };

        var plan = CategoryRefreshService.Plan("social", 3, existing,
            new[] { "example.com", "EXAMPLE.COM.", "old.example.com", "new.example.com", "mixed.example.com" });

        Assert.Equal(["new.example.com"], plan.Add);
        Assert.Single(plan.Reactivate);
        Assert.Equal("old.example.com", plan.Reactivate[0].Domain);
        Assert.Equal(3, plan.Reactivate[0].AddedVersion);
        Assert.Single(plan.Rename);
        Assert.Equal("MIXED.example.com", plan.Rename[0].Domain);
        Assert.Single(plan.Remove);
        Assert.Equal("gone.example.com", plan.Remove[0].Domain);
        Assert.NotEmpty(plan.DeleteDuplicates);
        Assert.DoesNotContain(plan.DeleteDuplicates, d => d.Domain == "old.example.com");
    }

    [Fact]
    public void ParseHosts_lowercases_trims_and_deduplicates()
    {
        var text = string.Join('\n',
            "0.0.0.0 Example.COM # inline",
            "0.0.0.0 example.com.",
            "0.0.0.0 bad/domain.com",
            "not a hosts line",
            "::1 localhost");
        var domains = CategoryRefreshService.ParseHosts(text);
        Assert.Equal(["example.com"], domains);
    }

    [Fact]
    public async Task Refresh_is_idempotent_and_reactivates_without_duplicates()
    {
        var first = Domains("a", 12);
        var second = first.Take(10).Append("old.example.com").ToArray();
        var third = first.Take(10).Append("old.example.com").Append("brandnew.example.com").ToArray();
        var round = 0;
        var handler = new StubHandler((url, call) =>
        {
            var list = round == 0 ? first : round == 1 ? second : third;
            return Task.FromResult(Hosts(list));
        });
        var (provider, service) = Build(handler);

        round = 0;
        await service.RefreshAsync(CancellationToken.None);
        round = 1;
        await service.RefreshAsync(CancellationToken.None);
        round = 2;
        await service.RefreshAsync(CancellationToken.None);

        using var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        var social = await db.Categories.AsNoTracking().SingleAsync(c => c.Key == "social");
        Assert.Equal(3, social.Version);
        Assert.NotNull(social.LastAttemptUtc);
        Assert.Null(social.LastError);

        var rows = await db.CategoryDomains.AsNoTracking().Where(d => d.CategoryKey == "social").ToListAsync();
        var active = rows.Where(d => d.RemovedVersion == null).Select(d => d.Domain).ToHashSet();
        Assert.Contains("old.example.com", active);
        Assert.Contains("brandnew.example.com", active);
        Assert.Single(rows, d => d.Domain == "old.example.com");
        Assert.All(rows, d => Assert.Equal(d.Domain.ToLowerInvariant(), d.Domain));
        Assert.Equal(12, active.Count);
        provider.Dispose();
    }

    [Fact]
    public async Task Failed_refresh_keeps_previous_list_and_records_error()
    {
        var good = Domains("keep", 12);
        var callCount = 0;
        var handler = new StubHandler((url, call) =>
        {
            if (url.EndsWith("social/hosts", StringComparison.Ordinal) && callCount++ > 0)
                return Task.FromResult(Hosts("one.example.com", "two.example.com"));
            return Task.FromResult(Hosts(good));
        });
        var (provider, service) = Build(handler);

        await service.RefreshAsync(CancellationToken.None);
        await service.RefreshAsync(CancellationToken.None);

        using var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        var social = await db.Categories.AsNoTracking().SingleAsync(c => c.Key == "social");
        Assert.Equal(1, social.Version);
        Assert.NotNull(social.LastError);
        Assert.Contains("small", social.LastError, StringComparison.OrdinalIgnoreCase);
        var active = await db.CategoryDomains.AsNoTracking()
            .Where(d => d.CategoryKey == "social" && d.RemovedVersion == null).CountAsync();
        Assert.Equal(12, active);
        provider.Dispose();
    }

    [Fact]
    public async Task Concurrent_refresh_triggers_run_one_at_a_time()
    {
        var entered = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var release = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var blocked = false;
        var handler = new StubHandler(async (url, call) =>
        {
            if (!blocked)
            {
                blocked = true;
                entered.TrySetResult();
                await release.Task;
            }
            return Hosts(Domains("c", 12));
        });
        var (provider, service) = Build(handler);

        var first = service.RefreshAsync(CancellationToken.None);
        await entered.Task.WaitAsync(TimeSpan.FromSeconds(10));
        var second = service.RefreshAsync(CancellationToken.None);
        await second.WaitAsync(TimeSpan.FromSeconds(10));
        Assert.Equal(1, handler.Calls);
        Assert.Equal(1, handler.MaxActive);
        release.TrySetResult();
        await first.WaitAsync(TimeSpan.FromSeconds(20));

        using var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        Assert.True(await db.Categories.CountAsync() >= 4);
        provider.Dispose();
    }

    [Fact]
    public void Manual_transactions_run_inside_the_retry_strategy()
    {
        // The in-memory test database hides this: Npgsql with retries refuses a transaction started outside the strategy.
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "src", "OpControl.Parental.Server"))) dir = dir.Parent;
        Assert.NotNull(dir);
        var root = Path.Combine(dir!.FullName, "src", "OpControl.Parental.Server");
        foreach (var file in Directory.EnumerateFiles(root, "*.cs", SearchOption.AllDirectories)
                     .Where(f => !f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}")))
        {
            var text = File.ReadAllText(file);
            var starts = text.Split("BeginTransactionAsync(").Length - 1;
            var strategies = text.Split("CreateExecutionStrategy(").Length - 1;
            Assert.True(starts <= strategies, Path.GetFileName(file) + " starts a transaction outside the execution strategy");
        }
    }
}
