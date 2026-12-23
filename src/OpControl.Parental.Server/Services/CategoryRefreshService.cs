// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.IO.Compression;
using System.Text;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>
/// Result of comparing one downloaded category list with the stored rows. The plan
/// is pure so duplicates, case variants and previously removed domains can be
/// tested without a database.
/// </summary>
public sealed record CategoryDomainPlan(
    IReadOnlyList<string> Add,
    IReadOnlyList<CategoryDomain> Reactivate,
    IReadOnlyList<CategoryDomain> Rename,
    IReadOnlyList<CategoryDomain> Remove,
    IReadOnlyList<CategoryDomain> DeleteDuplicates)
{
    public int ChangedCount => Add.Count + Reactivate.Count + Rename.Count + Remove.Count + DeleteDuplicates.Count;
}

public sealed class CategoryRefreshService : BackgroundService
{
    private static readonly (string Key, string Name, string Url)[] Sources =
    [
        ("adult", "Adult content", "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts"),
        ("gambling", "Gambling", "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/gambling-only/hosts"),
        ("social", "Social media", "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/social/hosts"),
        ("fakenews", "Fake news", "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/fakenews-only/hosts"),
        (CategoryKeys.Ads, "Ads and trackers", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt")
    ];

    // One refresh at a time across the whole process.
    private static readonly SemaphoreSlim RefreshGate = new(1, 1);

    private readonly IServiceScopeFactory _scopes;
    private readonly IHttpClientFactory _httpFactory;
    private readonly ILogger<CategoryRefreshService> _logger;

    public CategoryRefreshService(IServiceScopeFactory scopes, IHttpClientFactory httpFactory, ILogger<CategoryRefreshService> logger)
    {
        _scopes = scopes;
        _httpFactory = httpFactory;
        _logger = logger;
    }

    public static IReadOnlyList<(string Key, string Name, string Url)> CategorySources => Sources;

    /// <summary>Minimum credible list size for each category; smaller downloads keep the old list.</summary>
    public static int MinimumDomains(string key) => CategoryKeys.IsBulk(key) ? 1_000 : 10;

    public static string NormalizeDomain(string raw) =>
        raw.Trim().TrimEnd('.').ToLowerInvariant();

    public static bool IsValidDomain(string domain)
    {
        if (domain.Length is < 3 or > 253 || !domain.Contains('.')) return false;
        if (domain.Contains('/') || domain.Contains(':') || domain.Contains(' ')) return false;
        return domain.Split('.').All(label => label.Length > 0 && label.Length <= 63);
    }

    /// <summary>
    /// Plans the stored rows for one category. Re-added domains reactivate the old
    /// row instead of inserting a duplicate, case variants are folded to one row
    /// and domains no longer in the list are versioned out.
    /// </summary>
    public static CategoryDomainPlan Plan(string categoryKey, int newVersion, IReadOnlyList<CategoryDomain> existing, IReadOnlyCollection<string> target)
    {
        var targetSet = target
            .Select(NormalizeDomain)
            .Where(IsValidDomain)
            .ToHashSet(StringComparer.Ordinal);
        var add = new List<string>();
        var reactivate = new List<CategoryDomain>();
        var rename = new List<CategoryDomain>();
        var remove = new List<CategoryDomain>();
        var delete = new List<CategoryDomain>();
        var groups = existing
            .Where(d => string.Equals(d.CategoryKey, categoryKey, StringComparison.OrdinalIgnoreCase))
            .GroupBy(d => NormalizeDomain(d.Domain), StringComparer.Ordinal)
            .ToDictionary(g => g.Key, g => g.ToList(), StringComparer.Ordinal);

        foreach (var (domain, rows) in groups)
        {
            var canonical = rows
                .OrderBy(r => r.RemovedVersion is null ? 0 : 1)
                .ThenByDescending(r => r.AddedVersion)
                .ThenBy(r => r.Domain, StringComparer.Ordinal)
                .First();
            foreach (var row in rows)
            {
                if (!ReferenceEquals(row, canonical)) delete.Add(row);
            }
            if (targetSet.Contains(domain))
            {
                if (canonical.Domain != domain) rename.Add(canonical);
                if (canonical.RemovedVersion is not null)
                {
                    canonical.AddedVersion = newVersion;
                    reactivate.Add(canonical);
                }
            }
            else if (canonical.RemovedVersion is null)
            {
                remove.Add(canonical);
            }
        }

        foreach (var domain in targetSet.OrderBy(d => d, StringComparer.Ordinal))
        {
            if (!groups.ContainsKey(domain)) add.Add(domain);
        }

        return new CategoryDomainPlan(add, reactivate, rename, remove, delete);
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        await Task.Delay(TimeSpan.FromSeconds(10), stoppingToken);
        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                await RefreshAsync(stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogWarning(ex, "Category refresh failed");
            }

            try { await Task.Delay(TimeSpan.FromHours(24), stoppingToken); }
            catch (OperationCanceledException) { break; }
        }
    }

    public async Task RefreshAsync(CancellationToken ct)
    {
        if (!await RefreshGate.WaitAsync(0, ct))
        {
            _logger.LogInformation("Category refresh already running; skipping this trigger");
            return;
        }
        try
        {
            using var scope = _scopes.CreateScope();
            var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
            var client = _httpFactory.CreateClient("categories");
            client.Timeout = TimeSpan.FromMinutes(2);

            try
            {
                await RefreshAiAsync(db, ct);
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                _logger.LogWarning(ex, "AI category refresh failed; keeping the previous version");
                await RecordFailureAsync(db, AiCategoryCatalog.Key, AiCategoryCatalog.DisplayName, AiCategoryCatalog.SourceUrl,
                    ex.Message, clearTracker: true, ct);
            }

            foreach (var (key, name, url) in Sources)
            {
                await RefreshOneAsync(db, client, key, name, url, ct);
            }
        }
        finally
        {
            RefreshGate.Release();
        }
    }

    private async Task RefreshOneAsync(ParentalDbContext db, HttpClient client, string key, string name, string url, CancellationToken ct)
    {
        List<string> domains;
        try
        {
            var text = await client.GetStringAsync(url, ct);
            domains = CategoryKeys.IsBulk(key) ? ParseOnlyDomains(text) : ParseHosts(text);
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException)
        {
            _logger.LogWarning("Could not fetch {Category} list: {Message}; keeping the previous version", key, ex.Message);
            await RecordFailureAsync(db, key, name, url, $"Could not fetch list: {ex.Message}", clearTracker: false, ct);
            return;
        }

        var normalized = domains.Where(IsValidDomain).Select(NormalizeDomain).Distinct(StringComparer.Ordinal).ToList();
        var minimum = MinimumDomains(key);
        if (normalized.Count < minimum)
        {
            _logger.LogWarning("Category {Category} list was unexpectedly small ({Count}); keeping previous version", key, normalized.Count);
            await RecordFailureAsync(db, key, name, url, $"List was unexpectedly small ({normalized.Count})", clearTracker: false, ct);
            return;
        }

        if (CategoryKeys.IsBulk(key))
        {
            var previousCount = await db.CategoryLists.AsNoTracking()
                .Where(l => l.CategoryKey == key)
                .Select(l => (int?)l.DomainCount)
                .FirstOrDefaultAsync(ct) ?? 0;
            if (previousCount > 0 && normalized.Count < previousCount / 2)
            {
                _logger.LogWarning("Category {Category} list shrank suspiciously ({Count} from {Previous}); keeping previous version", key, normalized.Count, previousCount);
                await RecordFailureAsync(db, key, name, url, $"List shrank suspiciously ({normalized.Count} from {previousCount})", clearTracker: false, ct);
                return;
            }
            await RefreshBulkAsync(db, key, name, url, normalized, ct);
            return;
        }

        var now = DateTime.UtcNow;
        try
        {
            await InTransactionAsync(db, async () =>
            {
                var category = await db.Categories.FirstOrDefaultAsync(c => c.Key == key, ct);
                var created = category is null;
                if (category is null)
                {
                    category = new Category { Key = key, Name = name, Version = 0, SourceUrl = url };
                    db.Categories.Add(category);
                    await db.SaveChangesAsync(ct);
                }

                var existing = await db.CategoryDomains.Where(d => d.CategoryKey == key).ToListAsync(ct);
                var newVersion = category.Version + 1;
                var plan = Plan(key, newVersion, existing, normalized);

                if (plan.DeleteDuplicates.Count > 0)
                {
                    db.CategoryDomains.RemoveRange(plan.DeleteDuplicates);
                    await db.SaveChangesAsync(ct);
                }
                foreach (var row in plan.Reactivate)
                    row.RemovedVersion = null;
                foreach (var row in plan.Rename)
                    row.Domain = NormalizeDomain(row.Domain);
                foreach (var row in plan.Remove)
                    row.RemovedVersion = newVersion;
                foreach (var domain in plan.Add)
                {
                    db.CategoryDomains.Add(new CategoryDomain
                    {
                        CategoryKey = key,
                        Domain = domain,
                        AddedVersion = newVersion
                    });
                }

                category.Name = name;
                category.Version = newVersion;
                category.FetchedUtc = now;
                category.SourceUrl = url;
                category.LastAttemptUtc = now;
                category.LastErrorUtc = null;
                category.LastError = null;
                await db.SaveChangesAsync(ct);

                var active = normalized.Count;
                _logger.LogInformation(
                    "Category {Category} refreshed v{Version}: {Active} domains (+{Added} / ~{Reactivated} / -{Removed} / {Deduped} cleaned)",
                    key, newVersion, active, plan.Add.Count, plan.Reactivate.Count, plan.Remove.Count, plan.DeleteDuplicates.Count);
                if (created)
                    _logger.LogInformation("Category {Category} created at v{Version}", key, newVersion);
            }, ct);
        }
        catch (Exception ex) when (ex is not OperationCanceledException)
        {
            _logger.LogWarning(ex, "Category {Category} refresh failed; keeping the previous list", key);
            await RecordFailureAsync(db, key, name, url, ex.Message, clearTracker: true, ct);
        }
    }

    private async Task RefreshBulkAsync(ParentalDbContext db, string key, string name, string url, List<string> normalized, CancellationToken ct)
    {
        var now = DateTime.UtcNow;
        try
        {
            await InTransactionAsync(db, async () =>
            {
                var category = await db.Categories.FirstOrDefaultAsync(c => c.Key == key, ct);
                var created = category is null;
                if (category is null)
                {
                    category = new Category { Key = key, Name = name, Version = 0, SourceUrl = url };
                    db.Categories.Add(category);
                    await db.SaveChangesAsync(ct);
                }

                var stored = await db.CategoryLists.FirstOrDefaultAsync(l => l.CategoryKey == key, ct);
                var previous = stored?.Content is { Length: > 0 } ? DecompressDomains(stored.Content).ToHashSet(StringComparer.Ordinal) : new HashSet<string>(StringComparer.Ordinal);
                var target = normalized.OrderBy(d => d, StringComparer.Ordinal).ToList();
                var targetSet = target.ToHashSet(StringComparer.Ordinal);
                var added = targetSet.Count(d => !previous.Contains(d));
                var removed = previous.Count(d => !targetSet.Contains(d));
                // Phones download the whole list on a new version, so an unchanged list keeps its version.
                var newVersion = stored is not null && added == 0 && removed == 0 ? category.Version : category.Version + 1;

                var content = CompressDomains(target);
                if (stored is null)
                {
                    stored = new CategoryList { CategoryKey = key };
                    db.CategoryLists.Add(stored);
                }
                stored.Version = newVersion;
                stored.DomainCount = target.Count;
                stored.Content = content;
                stored.UpdatedUtc = now;

                category.Name = name;
                category.Version = newVersion;
                category.FetchedUtc = now;
                category.SourceUrl = url;
                category.LastAttemptUtc = now;
                category.LastErrorUtc = null;
                category.LastError = null;
                await db.SaveChangesAsync(ct);

                _logger.LogInformation(
                    "Category {Category} refreshed v{Version}: {Active} domains (+{Added} / -{Removed}) stored as {Bytes} gzip bytes",
                    key, newVersion, target.Count, added, removed, content.Length);
                if (created)
                    _logger.LogInformation("Category {Category} created at v{Version}", key, newVersion);
            }, ct);
        }
        catch (Exception ex) when (ex is not OperationCanceledException)
        {
            _logger.LogWarning(ex, "Category {Category} refresh failed; keeping the previous list", key);
            await RecordFailureAsync(db, key, name, url, ex.Message, clearTracker: true, ct);
        }
    }

    private async Task RecordFailureAsync(ParentalDbContext db, string key, string name, string url, string message, bool clearTracker, CancellationToken ct)
    {
        try
        {
            if (clearTracker) db.ChangeTracker.Clear();
            var now = DateTime.UtcNow;
            var category = await db.Categories.FirstOrDefaultAsync(c => c.Key == key, ct);
            if (category is null)
            {
                category = new Category { Key = key, Name = name, Version = 0, SourceUrl = url };
                db.Categories.Add(category);
            }
            category.LastAttemptUtc = now;
            category.LastErrorUtc = now;
            category.LastError = message.Length > 500 ? message[..500] : message;
            await db.SaveChangesAsync(ct);
        }
        catch (Exception ex) when (ex is not OperationCanceledException)
        {
            _logger.LogWarning(ex, "Could not record category refresh failure for {Category}", key);
        }
    }

    /// <summary>
    /// PostgreSQL runs with automatic retries, which only allow a manual transaction inside the execution strategy.
    /// Each attempt starts with a clean change tracker so a retry never replays half of the previous one.
    /// </summary>
    private static async Task InTransactionAsync(ParentalDbContext db, Func<Task> work, CancellationToken ct)
    {
        if (!db.Database.IsRelational())
        {
            await work();
            return;
        }
        await db.Database.CreateExecutionStrategy().ExecuteAsync(async () =>
        {
            db.ChangeTracker.Clear();
            await using var tx = await db.Database.BeginTransactionAsync(ct);
            await work();
            await tx.CommitAsync(ct);
        });
    }

    private async Task RefreshAiAsync(ParentalDbContext db, CancellationToken ct)
    {
        await InTransactionAsync(db, async () =>
        {
            var build = AiCategoryCatalog.BuildDefault();
            var version = await AiCategoryCatalog.ApplyAsync(db, build, AiCategoryCatalog.Current.Version, ct);
            var category = await db.Categories.FirstOrDefaultAsync(c => c.Key == AiCategoryCatalog.Key, ct);
            if (category is not null)
            {
                category.LastAttemptUtc = DateTime.UtcNow;
                category.LastErrorUtc = null;
                category.LastError = null;
                await db.SaveChangesAsync(ct);
            }
            _logger.LogInformation(
                "Category {Category} refreshed v{Version}: {Active} domains from {Entries} entries ({Excluded} excluded)",
                AiCategoryCatalog.Key, version, build.Domains.Count, build.Entries.Count, build.Excluded.Count);
        }, ct);
    }

    public static List<string> ParseOnlyDomains(string text)
    {
        var domains = new List<string>();
        using var reader = new StringReader(text);
        while (reader.ReadLine() is { } line)
        {
            var comment = line.IndexOf('#');
            if (comment >= 0) line = line[..comment];
            line = line.Trim();
            if (line.Length == 0 || line.StartsWith('!') || line.StartsWith("//", StringComparison.Ordinal)) continue;
            var parts = line.Split([' ', '\t'], StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length != 1) continue;
            var host = NormalizeDomain(parts[0]);
            if (!IsValidDomain(host)) continue;
            domains.Add(host);
        }
        return domains.Distinct(StringComparer.Ordinal).ToList();
    }

    public static byte[] CompressDomains(IEnumerable<string> domains)
    {
        using var output = new MemoryStream();
        using (var gzip = new GZipStream(output, CompressionLevel.SmallestSize, leaveOpen: true))
        using (var writer = new StreamWriter(gzip, new UTF8Encoding(false)))
        {
            foreach (var domain in domains)
                writer.Write(domain + "\n");
        }
        return output.ToArray();
    }

    public static List<string> DecompressDomains(byte[] content)
    {
        var domains = new List<string>();
        using var input = new MemoryStream(content, writable: false);
        using var gzip = new GZipStream(input, CompressionMode.Decompress);
        using var reader = new StreamReader(gzip, Encoding.UTF8);
        while (reader.ReadLine() is { } line)
        {
            line = NormalizeDomain(line);
            if (IsValidDomain(line)) domains.Add(line);
        }
        return domains;
    }

    public static List<string> ParseHosts(string text)
    {
        var domains = new List<string>();
        using var reader = new StringReader(text);
        while (reader.ReadLine() is { } line)
        {
            line = line.Trim();
            if (line.Length == 0 || line.StartsWith('#')) continue;
            var comment = line.IndexOf('#');
            if (comment >= 0) line = line[..comment].Trim();
            var parts = line.Split([' ', '\t'], StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length < 2) continue;
            var host = NormalizeDomain(parts[1]);
            if (!IsValidDomain(host)) continue;
            domains.Add(host);
        }
        return domains.Distinct(StringComparer.Ordinal).ToList();
    }
}
