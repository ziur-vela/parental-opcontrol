// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.RegularExpressions;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

public sealed record CategorySnapshotResult(bool Enabled, int Version, int DomainCount, byte[]? Content);

public sealed class RuleService
{
    private static readonly Regex DomainPattern = new(
        @"^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$",
        RegexOptions.Compiled | RegexOptions.IgnoreCase);

    private readonly ParentalDbContext _db;
    private readonly AlertService _alerts;
    private readonly ILogger<RuleService>? _logger;

    public RuleService(ParentalDbContext db, AlertService alerts, ILogger<RuleService>? logger = null)
    {
        _db = db;
        _alerts = alerts;
        _logger = logger;
    }

    public async Task EnsureChildAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        if (!await _db.Children.AnyAsync(c => c.Id == childId && c.FamilyId == familyId, ct))
            throw new InvalidOperationException(AppText.Get("Error.ChildNotFound"));
    }

    public static string NormalizeDomain(string input)
    {
        var value = NormalizeHost(input);
        if (value.StartsWith("www.", StringComparison.Ordinal)) value = value[4..];
        return value;
    }

    /// <summary>Keeps the exact host (including www.) for a subdomain rule.</summary>
    public static string NormalizeHost(string input)
    {
        var value = (input ?? "").Trim().ToLowerInvariant();
        if (value.Length == 0) throw new InvalidOperationException(AppText.Get("Error.EnterDomain"));
        if (value.StartsWith("http://", StringComparison.Ordinal)) value = value[7..];
        if (value.StartsWith("https://", StringComparison.Ordinal)) value = value[8..];
        var slash = value.IndexOf('/');
        if (slash >= 0) value = value[..slash];
        var at = value.IndexOf('@');
        if (at >= 0) value = value[(at + 1)..];
        var colon = value.IndexOf(':');
        if (colon >= 0) value = value[..colon];
        value = value.Trim('.');
        if (!DomainPattern.IsMatch(value))
            throw new InvalidOperationException(AppText.Get("Error.InvalidDomain"));
        return value;
    }

    public static string NormalizeAppIdentity(string identity)
    {
        var value = (identity ?? "").Trim();
        if (value.Length is < 2 or > 255) throw new InvalidOperationException(AppText.Get("Error.ChooseApp"));
        return value;
    }

    public async Task<(IReadOnlyList<WebsiteRuleDto> Sites, IReadOnlyList<AppRuleDto> Apps, IReadOnlyList<ItemBonusDto> Bonuses, IReadOnlyList<CategoryToggleDto> Categories)> GetDevicePolicyAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var sites = await _db.WebsiteRules.AsNoTracking()
            .Where(r => r.FamilyId == familyId && r.ChildId == childId)
            .OrderBy(r => r.Domain)
            .Select(r => new WebsiteRuleDto(r.Id, r.Domain, r.IsBlocked, r.Mode, r.ScheduleId, r.UpdatedUtc))
            .ToListAsync(ct);

        var apps = await _db.AppRules.AsNoTracking()
            .Where(r => r.FamilyId == familyId && r.ChildId == childId)
            .OrderBy(r => r.DisplayName)
            .Select(r => new AppRuleDto(r.Id, r.AppIdentity, r.DisplayName, r.Publisher, r.IsBlocked, r.Mode, r.ScheduleId, r.UpdatedUtc, r.DailyLimitMinutes, r.AlwaysAllowed))
            .ToListAsync(ct);

        var bonuses = await _db.ItemBonuses.AsNoTracking()
            .Where(b => b.FamilyId == familyId && b.ChildId == childId && b.UntilUtc > now)
            .OrderBy(b => b.UntilUtc)
            .Select(b => new ItemBonusDto(b.RuleType, b.Identity, b.UntilUtc, b.Minutes))
            .ToListAsync(ct);

        var categories = await _db.Categories.AsNoTracking().OrderBy(c => c.Name).ToListAsync(ct);
        var toggles = await _db.ChildCategories.AsNoTracking()
            .Where(c => c.FamilyId == familyId && c.ChildId == childId)
            .ToDictionaryAsync(c => c.CategoryKey, c => c.Enabled, ct);
        var categoryDtos = categories
            .Select(c => new CategoryToggleDto(c.Key, c.Name, toggles.GetValueOrDefault(c.Key), c.Version))
            .ToList();

        return (sites, apps, bonuses, categoryDtos);
    }

    public async Task<BrowserPolicyDto> GetBrowserPolicyAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var setting = await _db.ChildBrowserSettings.AsNoTracking()
            .FirstOrDefaultAsync(s => s.FamilyId == familyId && s.ChildId == childId, ct);
        var rules = await _db.BrowserPageRules.AsNoTracking()
            .Where(r => r.FamilyId == familyId && r.ChildId == childId)
            .OrderBy(r => r.Host).ThenBy(r => r.Path)
            .Select(r => new BrowserPageRuleDto(r.Id, r.Host, r.Path, r.UpdatedUtc))
            .ToListAsync(ct);
        return new BrowserPolicyDto(setting?.BlockYouTubeShorts ?? false, rules);
    }

    public async Task SetBlockYouTubeShortsAsync(Guid familyId, Guid childId, Guid? parentId, bool enabled, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var setting = await _db.ChildBrowserSettings
            .FirstOrDefaultAsync(s => s.FamilyId == familyId && s.ChildId == childId, ct);
        if (setting is null)
        {
            setting = new ChildBrowserSetting { FamilyId = familyId, ChildId = childId };
            _db.ChildBrowserSettings.Add(setting);
        }
        setting.BlockYouTubeShorts = enabled;
        setting.UpdatedByParentId = parentId;
        setting.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("YouTube Shorts browser rule set to {Enabled} by parent {ParentId}, child {ChildId}, family {FamilyId}",
            enabled, parentId, childId, familyId);
    }

    public async Task<BrowserPageRuleDto> AddBrowserPageRuleAsync(Guid familyId, Guid childId, Guid? parentId, string input, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        if (!BrowserPolicyRules.TryParsePageRule(input, out var host, out var path, out var error))
            throw new InvalidOperationException(AppText.Get(error switch
            {
                BrowserRuleParseError.Empty => "Error.BrowserRuleEmpty",
                BrowserRuleParseError.InvalidHost => "Error.BrowserRuleInvalidHost",
                BrowserRuleParseError.InvalidPath => "Error.BrowserRuleInvalidPath",
                _ => "Error.BrowserRuleTooLong"
            }));

        var exists = await _db.BrowserPageRules.AnyAsync(r => r.FamilyId == familyId && r.ChildId == childId
            && r.Host == host && r.Path == path, ct);
        if (exists) throw new InvalidOperationException(AppText.Get("Error.BrowserRuleExists", null, host + (path ?? "")));

        var rule = new BrowserPageRule
        {
            FamilyId = familyId,
            ChildId = childId,
            Host = host,
            Path = path,
            CreatedByParentId = parentId,
            CreatedUtc = DateTime.UtcNow,
            UpdatedUtc = DateTime.UtcNow
        };
        _db.BrowserPageRules.Add(rule);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Browser page rule {Pattern} added by parent {ParentId}, child {ChildId}, family {FamilyId}",
            host + (path ?? ""), parentId, childId, familyId);
        return new BrowserPageRuleDto(rule.Id, rule.Host, rule.Path, rule.UpdatedUtc);
    }

    public async Task RemoveBrowserPageRuleAsync(Guid familyId, Guid childId, Guid ruleId, CancellationToken ct = default)
    {
        var rule = await _db.BrowserPageRules.FirstOrDefaultAsync(r => r.Id == ruleId
            && r.FamilyId == familyId && r.ChildId == childId, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.BrowserRuleNotFound"));
        _db.BrowserPageRules.Remove(rule);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Browser page rule {Pattern} removed, child {ChildId}, family {FamilyId}",
            rule.Host + (rule.Path ?? ""), childId, familyId);
    }

    public async Task<WebsiteRule> UpsertWebsiteRuleAsync(Guid familyId, Guid childId, Guid? parentId, string domain, bool blocked, RuleMode mode, Guid? scheduleId, CancellationToken ct = default, bool exactHost = false)
    {
        try
        {
            return await UpsertWebsiteRuleCoreAsync(familyId, childId, parentId, domain, blocked, mode, scheduleId, ct, exactHost);
        }
        catch (Exception ex)
        {
            _logger?.LogError(ex, "Website rule {Action} failed for {Domain} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                blocked ? "block" : "allow", domain, parentId, childId, familyId);
            throw;
        }
    }

    private async Task<WebsiteRule> UpsertWebsiteRuleCoreAsync(Guid familyId, Guid childId, Guid? parentId, string domain, bool blocked, RuleMode mode, Guid? scheduleId, CancellationToken ct, bool exactHost)
    {
        domain = exactHost ? NormalizeHost(domain) : NormalizeDomain(domain);
        if (!blocked && mode != RuleMode.Always)
            throw new InvalidOperationException(AppText.Get("Error.AllowNoSchedule"));
        if (mode == RuleMode.Scheduled && scheduleId is null)
            throw new InvalidOperationException(AppText.Get("Error.PickSchedule"));
        if (scheduleId is { } sid)
        {
            var ok = await _db.Schedules.AnyAsync(s => s.Id == sid && s.FamilyId == familyId && s.ChildId == childId, ct);
            if (!ok) throw new InvalidOperationException(AppText.Get("Error.ScheduleNotFound"));
        }

        var rule = await _db.WebsiteRules.FirstOrDefaultAsync(r => r.FamilyId == familyId && r.ChildId == childId && r.Domain == domain, ct);
        if (rule is null)
        {
            rule = new WebsiteRule
            {
                FamilyId = familyId,
                ChildId = childId,
                Domain = domain,
                IsBlocked = blocked,
                Mode = mode,
                ScheduleId = scheduleId
            };
            _db.WebsiteRules.Add(rule);
        }
        else
        {
            rule.IsBlocked = blocked;
            rule.Mode = mode;
            rule.ScheduleId = mode == RuleMode.Scheduled ? scheduleId : null;
            rule.UpdatedUtc = DateTime.UtcNow;
        }

        await _db.SaveChangesAsync(ct);
        AddHistory(familyId, childId, "site", rule.Id, rule.Domain, rule.Domain,
            blocked ? RuleAction.Blocked : RuleAction.Allowed, mode, rule.ScheduleId, parentId);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Website rule {Action} for {Domain} (mode {Mode}) by parent {ParentId}, child {ChildId}, family {FamilyId}",
            blocked ? "blocked" : "allowed", rule.Domain, mode, parentId, childId, familyId);
        return rule;
    }

    public async Task RemoveWebsiteRuleAsync(Guid familyId, Guid childId, Guid? parentId, Guid ruleId, CancellationToken ct = default)
    {
        try
        {
            var rule = await _db.WebsiteRules.FirstOrDefaultAsync(r => r.Id == ruleId && r.FamilyId == familyId && r.ChildId == childId, ct);
            if (rule is null) return;
            _db.WebsiteRules.Remove(rule);
            AddHistory(familyId, childId, "site", rule.Id, rule.Domain, rule.Domain, RuleAction.Removed, rule.Mode, rule.ScheduleId, parentId);
            await _db.SaveChangesAsync(ct);
            _logger?.LogInformation("Website rule removed for {Domain} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                rule.Domain, parentId, childId, familyId);
        }
        catch (Exception ex)
        {
            _logger?.LogError(ex, "Website rule removal failed for rule {RuleId} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                ruleId, parentId, childId, familyId);
            throw;
        }
    }

    public async Task<AppRule> UpsertAppRuleAsync(Guid familyId, Guid childId, Guid? parentId, string identity, string displayName, string? publisher, bool blocked, RuleMode mode, Guid? scheduleId, CancellationToken ct = default)
    {
        try
        {
            return await UpsertAppRuleCoreAsync(familyId, childId, parentId, identity, displayName, publisher, blocked, mode, scheduleId, ct);
        }
        catch (Exception ex)
        {
            _logger?.LogError(ex, "App rule {Action} failed for {App} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                blocked ? "block" : "allow", identity, parentId, childId, familyId);
            throw;
        }
    }

    private async Task<AppRule> UpsertAppRuleCoreAsync(Guid familyId, Guid childId, Guid? parentId, string identity, string displayName, string? publisher, bool blocked, RuleMode mode, Guid? scheduleId, CancellationToken ct)
    {
        identity = NormalizeAppIdentity(identity);
        displayName = string.IsNullOrWhiteSpace(displayName) ? identity : displayName.Trim();
        if (!blocked && mode != RuleMode.Always)
            throw new InvalidOperationException(AppText.Get("Error.AllowNoSchedule"));
        if (mode == RuleMode.Scheduled && scheduleId is null)
            throw new InvalidOperationException(AppText.Get("Error.PickSchedule"));
        if (scheduleId is { } sid)
        {
            var ok = await _db.Schedules.AnyAsync(s => s.Id == sid && s.FamilyId == familyId && s.ChildId == childId, ct);
            if (!ok) throw new InvalidOperationException(AppText.Get("Error.ScheduleNotFound"));
        }

        var rule = await _db.AppRules.FirstOrDefaultAsync(r => r.FamilyId == familyId && r.ChildId == childId && r.AppIdentity == identity, ct);
        if (rule is null)
        {
            rule = new AppRule
            {
                FamilyId = familyId,
                ChildId = childId,
                AppIdentity = identity,
                DisplayName = displayName,
                Publisher = publisher,
                IsBlocked = blocked,
                Mode = mode,
                ScheduleId = scheduleId,
                AlwaysAllowed = !blocked
            };
            _db.AppRules.Add(rule);
        }
        else
        {
            rule.DisplayName = displayName;
            rule.Publisher = publisher ?? rule.Publisher;
            rule.IsBlocked = blocked;
            rule.Mode = mode;
            rule.ScheduleId = mode == RuleMode.Scheduled ? scheduleId : null;
            rule.AlwaysAllowed = !blocked;
            if (blocked) rule.DailyLimitMinutes = null;
            rule.UpdatedUtc = DateTime.UtcNow;
        }

        await _db.SaveChangesAsync(ct);
        AddHistory(familyId, childId, "app", rule.Id, rule.AppIdentity, rule.DisplayName,
            blocked ? RuleAction.Blocked : RuleAction.Allowed, mode, rule.ScheduleId, parentId);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("App rule {Action} for {App} (mode {Mode}) by parent {ParentId}, child {ChildId}, family {FamilyId}",
            blocked ? "blocked" : "allowed", rule.AppIdentity, mode, parentId, childId, familyId);
        return rule;
    }

    public async Task RemoveAppRuleAsync(Guid familyId, Guid childId, Guid? parentId, Guid ruleId, CancellationToken ct = default)
    {
        try
        {
            var rule = await _db.AppRules.FirstOrDefaultAsync(r => r.Id == ruleId && r.FamilyId == familyId && r.ChildId == childId, ct);
            if (rule is null) return;
            _db.AppRules.Remove(rule);
            AddHistory(familyId, childId, "app", rule.Id, rule.AppIdentity, rule.DisplayName, RuleAction.Removed, rule.Mode, rule.ScheduleId, parentId);
            await _db.SaveChangesAsync(ct);
            _logger?.LogInformation("App rule removed for {App} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                rule.AppIdentity, parentId, childId, familyId);
        }
        catch (Exception ex)
        {
            _logger?.LogError(ex, "App rule removal failed for rule {RuleId} by parent {ParentId}, child {ChildId}, family {FamilyId}",
                ruleId, parentId, childId, familyId);
            throw;
        }
    }

    public async Task AddItemBonusAsync(Guid familyId, Guid childId, Guid? parentId, string ruleType, string identity, int minutes, DateTime? appliedUtc = null, CancellationToken ct = default, bool record = true)
    {
        if (ruleType is not ("site" or "app"))
            throw new InvalidOperationException(AppText.Get("Error.UnknownRuleType"));
        await EnsureChildAsync(familyId, childId, ct);
        identity = ruleType == "site" ? NormalizeDomain(identity) : NormalizeAppIdentity(identity);
        minutes = Math.Clamp(minutes, 1, 1440);
        var now = DateTime.UtcNow;
        var anchor = appliedUtc is { } applied && applied <= now && applied > now.AddHours(-24) ? applied : now;
        var until = anchor.AddMinutes(minutes);

        var existing = await _db.ItemBonuses
            .Where(b => b.FamilyId == familyId && b.ChildId == childId && b.RuleType == ruleType && b.Identity == identity && b.UntilUtc > now)
            .ToListAsync(ct);
        if (existing.Count > 0)
        {
            foreach (var bonus in existing)
            {
                bonus.Minutes = minutes;
                bonus.UntilUtc = until > bonus.UntilUtc ? until : bonus.UntilUtc;
            }
        }
        else
        {
            _db.ItemBonuses.Add(new ItemBonus
            {
                FamilyId = familyId,
                ChildId = childId,
                RuleType = ruleType,
                Identity = identity,
                Minutes = minutes,
                UntilUtc = until,
                CreatedByParentId = parentId,
                CreatedUtc = now
            });
        }

        if (record) _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = childId,
            Option = $"item-bonus-{ruleType}",
            Detail = identity,
            Minutes = minutes,
            CreatedByParentId = parentId,
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Item bonus {Minutes}m added for {Type} {Identity} by parent {ParentId}, child {ChildId}, family {FamilyId}",
            minutes, ruleType, identity, parentId, childId, familyId);
    }

    /// <summary>Ends timed access before its time, so the normal rule applies again.</summary>
    public async Task EndItemBonusAsync(Guid familyId, Guid childId, string ruleType, string identity, CancellationToken ct = default)
    {
        if (ruleType is not ("site" or "app"))
            throw new InvalidOperationException(AppText.Get("Error.UnknownRuleType"));
        await EnsureChildAsync(familyId, childId, ct);
        identity = ruleType == "site" ? NormalizeDomain(identity) : NormalizeAppIdentity(identity);
        var active = await _db.ItemBonuses
            .Where(b => b.FamilyId == familyId && b.ChildId == childId && b.RuleType == ruleType && b.Identity == identity && b.UntilUtc > DateTime.UtcNow)
            .ToListAsync(ct);
        if (active.Count == 0) return;
        _db.ItemBonuses.RemoveRange(active);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Timed access ended for {Type} {Identity}, child {ChildId}, family {FamilyId}", ruleType, identity, childId, familyId);
    }

    public async Task ToggleCategoryAsync(Guid familyId, Guid childId, Guid? parentId, string key, bool enabled, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var category = await _db.Categories.FirstOrDefaultAsync(c => c.Key == key, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.CategoryNotFound"));
        var toggle = await _db.ChildCategories.FirstOrDefaultAsync(c => c.FamilyId == familyId && c.ChildId == childId && c.CategoryKey == key, ct);
        if (toggle is null)
        {
            toggle = new ChildCategory { FamilyId = familyId, ChildId = childId, CategoryKey = key, Enabled = enabled };
            _db.ChildCategories.Add(toggle);
        }
        else
        {
            toggle.Enabled = enabled;
            toggle.UpdatedUtc = DateTime.UtcNow;
        }
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = childId,
            CreatedByParentId = parentId,
            Option = "category-toggled",
            Detail = $"{category.Key}|{(enabled ? "1" : "0")}",
            CreatedUtc = DateTime.UtcNow
        });
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Category {Category} set to {Enabled} by parent {ParentId}, child {ChildId}, family {FamilyId}",
            key, enabled, parentId, childId, familyId);
    }

    public async Task<List<RuleHistoryDto>> GetHistoryAsync(Guid familyId, Guid childId, int take = 100, CancellationToken ct = default)
    {
        var rows = await _db.RuleHistory.AsNoTracking()
            .Where(h => h.FamilyId == familyId && h.ChildId == childId)
            .OrderByDescending(h => h.ChangedUtc)
            .Take(take)
            .ToListAsync(ct);
        return rows.Select(h => new RuleHistoryDto(h.Id, h.RuleType, h.Identity, h.DisplayName, h.Action.ToString(), h.Mode.ToString(), h.ChangedUtc, h.Note)).ToList();
    }

    public async Task<CategoryDeltaDto> GetCategoryDeltaAsync(string key, int sinceVersion, Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var category = await _db.Categories.AsNoTracking().FirstOrDefaultAsync(c => c.Key == key, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.CategoryNotFound"));
        var enabled = await _db.ChildCategories.AsNoTracking()
            .AnyAsync(c => c.FamilyId == familyId && c.ChildId == childId && c.CategoryKey == key && c.Enabled, ct);
        if (!enabled)
            return new CategoryDeltaDto(category.Key, category.Name, category.Version, sinceVersion, [], [], false);

        if (CategoryKeys.IsBulk(key))
            return new CategoryDeltaDto(category.Key, category.Name, category.Version, sinceVersion, [], [], true);

        var reset = sinceVersion <= 0 || sinceVersion > category.Version;
        var domains = await _db.CategoryDomains.AsNoTracking()
            .Where(d => d.CategoryKey == key)
            .ToListAsync(ct);
        var added = reset
            ? domains.Where(d => d.RemovedVersion is null).Select(d => d.Domain).ToList()
            : domains.Where(d => d.AddedVersion > sinceVersion && d.RemovedVersion is null).Select(d => d.Domain).ToList();
        var removed = reset
            ? new List<string>()
            : domains.Where(d => d.RemovedVersion is { } rv && rv > sinceVersion).Select(d => d.Domain).ToList();
        return new CategoryDeltaDto(category.Key, category.Name, category.Version, sinceVersion, added, removed, reset);
    }

    public async Task<CategorySnapshotResult> GetCategorySnapshotAsync(string key, int sinceVersion, Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var category = await _db.Categories.AsNoTracking().FirstOrDefaultAsync(c => c.Key == key, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.CategoryNotFound"));
        if (!CategoryKeys.IsBulk(key))
            throw new InvalidOperationException(AppText.Get("Error.CategoryNotFound"));
        var enabled = await _db.ChildCategories.AsNoTracking()
            .AnyAsync(c => c.FamilyId == familyId && c.ChildId == childId && c.CategoryKey == key && c.Enabled, ct);
        if (!enabled)
            return new CategorySnapshotResult(false, category.Version, 0, null);
        if (sinceVersion > 0 && sinceVersion == category.Version)
            return new CategorySnapshotResult(true, category.Version, 0, null);
        var stored = await _db.CategoryLists.AsNoTracking().FirstOrDefaultAsync(l => l.CategoryKey == key, ct);
        if (stored is null)
            return new CategorySnapshotResult(true, category.Version, 0, null);
        return new CategorySnapshotResult(true, stored.Version, stored.DomainCount, stored.Content);
    }

    public async Task SyncVisitsAsync(Device device, VisitBatchRequest request, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var incoming = request.Visits
            .Where(v => !string.IsNullOrWhiteSpace(v.Domain) && v.Domain.Length <= 255)
            .Select(v =>
            {
                var domain = DeviceText.Clean(v.Domain, 255).TrimEnd('.').ToLowerInvariant();
                var host = string.IsNullOrWhiteSpace(v.Host)
                    ? domain
                    : DeviceText.Clean(v.Host, 255).TrimEnd('.').ToLowerInvariant();
                if (host.Length == 0) host = domain;
                return new
                {
                    Domain = domain,
                    Host = host,
                    VisitedUtc = v.VisitedUtc.Kind == DateTimeKind.Utc ? v.VisitedUtc : v.VisitedUtc.ToUniversalTime(),
                    v.Blocked,
                    BlockReason = DeviceText.CleanOptional(v.BlockReason, 120),
                    Lookups = Math.Clamp(v.Lookups, 1, 10_000),
                    Background = BackgroundHosts.IsBackground(host) || BackgroundHosts.IsBackground(domain)
                };
            })
            .Where(v => v.Domain.Length > 0 && !BackgroundDomains.IsBackground(v.Domain))
            .Take(5000)
            .ToList();
        if (incoming.Count == 0) return;

        var touched = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var group in incoming.GroupBy(v => v.Host, StringComparer.OrdinalIgnoreCase))
        {
            var host = group.Key;
            var domain = group.First().Domain;
            var last = await _db.VisitRecords
                .Where(v => v.DeviceId == device.Id && v.Host == host)
                .OrderByDescending(v => v.VisitedUtc)
                .FirstOrDefaultAsync(ct);
            foreach (var item in group.OrderBy(v => v.VisitedUtc))
            {
                var reason = item.Blocked ? item.BlockReason : null;
                if (item.Blocked && string.IsNullOrWhiteSpace(reason))
                    reason = await ResolveBlockReasonAsync(device, host, ct);
                if (last is not null && item.VisitedUtc >= last.VisitedUtc
                    && item.VisitedUtc - last.VisitedUtc < TimeSpan.FromMinutes(5))
                {
                    last.Lookups += item.Lookups;
                    if (item.Background) last.Background = true;
                    if (item.Blocked)
                    {
                        last.Blocked = true;
                        last.BlockedLookups += item.Lookups;
                        if (!string.IsNullOrWhiteSpace(reason)) last.BlockReason = reason;
                    }
                }
                else
                {
                    last = new VisitRecord
                    {
                        FamilyId = device.FamilyId,
                        ChildId = device.ChildId,
                        DeviceId = device.Id,
                        Domain = domain,
                        Host = host,
                        Blocked = item.Blocked,
                        BlockReason = reason,
                        Lookups = item.Lookups,
                        BlockedLookups = item.Blocked ? item.Lookups : 0,
                        Background = item.Background,
                        VisitedUtc = item.VisitedUtc
                    };
                    _db.VisitRecords.Add(last);
                }
                if (!item.Background) touched.Add(domain);
            }
        }
        await _db.SaveChangesAsync(ct);

        var settings = await _db.FamilySettings.AsNoTracking().FirstOrDefaultAsync(s => s.FamilyId == device.FamilyId, ct);
        var hours = Math.Clamp(settings?.RepeatedBlockAlertHours ?? 6, 1, 24);
        var cooldownStart = now.AddHours(-hours);
        var (dayStartUtc, _) = UsageService.LocalDayBounds(TimeZoneResolver.Resolve(device.TimeZoneId), now);
        // One alert per child per site per local day, and never closer than the
        // configured cooldown. The stricter of the two lower bounds wins.
        var alertCutoff = dayStartUtc < cooldownStart ? dayStartUtc : cooldownStart;
        foreach (var domain in touched)
        {
            var recent = await _db.VisitRecords.AsNoTracking()
                .Where(v => v.FamilyId == device.FamilyId && v.ChildId == device.ChildId
                    && v.DeviceId == device.Id && v.Domain == domain && v.Blocked && !v.Background && v.VisitedUtc >= cooldownStart)
                .Select(v => new { v.Lookups, v.BlockedLookups, v.BlockReason })
                .ToListAsync(ct);
            var attempts = recent.Sum(v => Math.Max(1, v.BlockedLookups > 0 ? v.BlockedLookups : v.Lookups));
            if (attempts < 5) continue;
            if (await IsSiteAlertMutedAsync(device.FamilyId, device.ChildId, domain, ct)) continue;
            var already = (await _db.Alerts.AsNoTracking()
                .Where(a => a.FamilyId == device.FamilyId && a.ChildId == device.ChildId
                    && a.Type == "repeated-blocked-site" && a.CreatedUtc >= alertCutoff)
                .Select(a => a.ArgsJson)
                .ToListAsync(ct))
                .Any(args => AlertArgsMatchDomain(args, domain));
            if (already) continue;
            var reason = recent.Select(v => v.BlockReason).FirstOrDefault(r => !string.IsNullOrWhiteSpace(r)) ?? "unknown";
            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "repeated-blocked-site",
                new AlertContent("Alert.RepeatedBlocked.Title", "Alert.RepeatedBlocked.DetailReason",
                    domain, attempts.ToString(), device.Name, reason),
                null, ct);
        }
    }

    private static bool AlertArgsMatchDomain(string? json, string domain)
    {
        var args = AlertText.ParseArgs(json);
        return args.Length > 0 && string.Equals(args[0], domain, StringComparison.OrdinalIgnoreCase);
    }

    public async Task<bool> IsSiteAlertMutedAsync(Guid familyId, Guid childId, string domain, CancellationToken ct = default)
    {
        var value = CleanDomain(domain);
        return value.Length > 0 && await _db.MutedBlockedSites.AsNoTracking()
            .AnyAsync(m => m.FamilyId == familyId && m.ChildId == childId && m.Domain == value, ct);
    }

    public async Task<List<MutedBlockedSite>> GetMutedSiteAlertsAsync(Guid familyId, Guid childId, CancellationToken ct = default) =>
        await _db.MutedBlockedSites.AsNoTracking()
            .Where(m => m.FamilyId == familyId && m.ChildId == childId)
            .OrderBy(m => m.Domain)
            .ToListAsync(ct);

    public async Task MuteSiteAlertsAsync(Guid familyId, Guid childId, Guid? parentId, string domain, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        var value = NormalizeDomain(domain);
        if (await _db.MutedBlockedSites.AnyAsync(m => m.FamilyId == familyId && m.ChildId == childId && m.Domain == value, ct))
            return;
        _db.MutedBlockedSites.Add(new MutedBlockedSite
        {
            FamilyId = familyId,
            ChildId = childId,
            Domain = value,
            CreatedByParentId = parentId
        });
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Repeated-block alerts muted for child {ChildId} and {Domain}", childId, value);
    }

    public async Task UnmuteSiteAlertsAsync(Guid familyId, Guid childId, string domain, CancellationToken ct = default)
    {
        var value = CleanDomain(domain);
        if (value.Length == 0) return;
        var row = await _db.MutedBlockedSites.FirstOrDefaultAsync(
            m => m.FamilyId == familyId && m.ChildId == childId && m.Domain == value, ct);
        if (row is null) return;
        _db.MutedBlockedSites.Remove(row);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Repeated-block alerts unmuted for child {ChildId} and {Domain}", childId, value);
    }

    private static string CleanDomain(string domain) =>
        (domain ?? "").Trim().TrimEnd('.').ToLowerInvariant();

    private async Task<string> ResolveBlockReasonAsync(Device device, string domain, CancellationToken ct)
    {
        var parents = Parents(domain).ToList();
        var rules = await _db.WebsiteRules.AsNoTracking()
            .Where(r => r.FamilyId == device.FamilyId && r.ChildId == device.ChildId && parents.Contains(r.Domain))
            .ToListAsync(ct);
        if (rules.Any(r => !r.IsBlocked)) return "unknown";
        foreach (var rule in rules.Where(r => r.IsBlocked))
        {
            if (rule.Mode == RuleMode.Always) return "rule:always";
            if (rule.ScheduleId is { } id)
            {
                var name = await _db.Schedules.AsNoTracking().Where(s => s.Id == id).Select(s => s.Name).FirstOrDefaultAsync(ct);
                return string.IsNullOrWhiteSpace(name) ? "rule:schedule" : "rule:schedule:" + name;
            }
        }
        var enabled = await _db.ChildCategories.AsNoTracking()
            .Where(c => c.FamilyId == device.FamilyId && c.ChildId == device.ChildId && c.Enabled)
            .Select(c => c.CategoryKey)
            .ToListAsync(ct);
        foreach (var key in enabled)
        {
            if (await _db.CategoryDomains.AsNoTracking().AnyAsync(d => d.CategoryKey == key
                && d.RemovedVersion == null && parents.Contains(d.Domain), ct))
                return "category:" + key;
        }
        return "unknown";
    }

    private static IEnumerable<string> Parents(string domain)
    {
        var value = (domain ?? "").Trim().TrimEnd('.').ToLowerInvariant();
        while (value.Length > 0)
        {
            yield return value;
            var dot = value.IndexOf('.');
            if (dot < 0) break;
            value = value[(dot + 1)..];
        }
    }

    public async Task SyncAppInventoryAsync(Device device, AppInventoryRequest request, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var incoming = (request.Apps ?? [])
            .Select(a => SanitizeInstalledApp(device, a))
            .Where(a => a is not null)
            .Select(a => a!)
            .GroupBy(a => a.Identity, StringComparer.OrdinalIgnoreCase)
            .Select(g => g.First())
            .Take(2000)
            .ToList();
        var firstSync = !await _db.InstalledApps.AnyAsync(a => a.DeviceId == device.Id, ct);
        var newApps = await TrySaveInventoryBatchAsync(device, incoming, firstSync, now, ct);

        foreach (var app in newApps)
        {
            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "new-app",
                new AlertContent("Alert.NewApp.Title", "Alert.NewApp.Detail",
                    app.DisplayName, app.Identity, device.Name),
                TimeSpan.FromDays(1), ct);
        }
    }

    private AppInventoryItemDto? SanitizeInstalledApp(Device device, AppInventoryItemDto app)
    {
        var identity = DeviceText.Clean(app.Identity, 255);
        if (identity.Length == 0)
        {
            _logger?.LogWarning("Skipped an installed app with an empty identity from device {Device}", device.Name);
            return null;
        }
        if (DeviceText.HasControlCharacters(app.Identity) || DeviceText.HasControlCharacters(app.DisplayName)
            || DeviceText.HasControlCharacters(app.Publisher) || DeviceText.HasControlCharacters(app.Path)
            || DeviceText.HasControlCharacters(app.Version))
        {
            _logger?.LogWarning("Installed app {Identity} from device {Device} contained NUL or control characters; sanitized before saving",
                identity, device.Name);
        }
        var display = DeviceText.Clean(app.DisplayName, 255);
        var installed = app.InstalledUtc is { } when
            ? (when.Kind == DateTimeKind.Utc ? when : when.ToUniversalTime())
            : (DateTime?)null;
        if (installed is { } value && (value > DateTime.UtcNow.AddDays(1) || value < new DateTime(2000, 1, 1, 0, 0, 0, DateTimeKind.Utc)))
            installed = null;
        return new AppInventoryItemDto(
            identity,
            display.Length == 0 ? identity : display,
            DeviceText.CleanOptional(app.Publisher, 255),
            DeviceText.CleanOptional(app.Path, 1024),
            DeviceText.Clean(app.Source, 16) is { Length: > 0 } source ? source : "win32",
            DeviceText.CleanOptional(app.Version, 80),
            app.IsSystem,
            installed,
            CleanAppIcon(app.IconPngBase64));
    }

    private static string? CleanAppIcon(string? iconBase64)
    {
        if (string.IsNullOrWhiteSpace(iconBase64)) return null;
        var value = iconBase64.Trim();
        if (value.Length > 24576) return null;
        try
        {
            var bytes = Convert.FromBase64String(value);
            if (bytes.Length < 8 || bytes.Length > 18432) return null;
            if (bytes[0] != 0x89 || bytes[1] != 0x50 || bytes[2] != 0x4E || bytes[3] != 0x47
                || bytes[4] != 0x0D || bytes[5] != 0x0A || bytes[6] != 0x1A || bytes[7] != 0x0A)
                return null;
            return Convert.ToBase64String(bytes);
        }
        catch
        {
            return null;
        }
    }

    private async Task<List<(string Identity, string DisplayName)>> TrySaveInventoryBatchAsync(
        Device device, List<AppInventoryItemDto> incoming, bool firstSync, DateTime now, CancellationToken ct)
    {
        var newApps = new List<(string Identity, string DisplayName)>();
        try
        {
            newApps = await UpsertInventoryAsync(device, incoming, firstSync, now, ct);
            await _db.SaveChangesAsync(ct);
            return newApps;
        }
        catch (DbUpdateException ex)
        {
            _logger?.LogError(ex, "Installed-app batch for device {Device} failed; retrying row by row and skipping bad rows", device.Name);
            _db.ChangeTracker.Clear();
            return await UpsertInventoryOneByOneAsync(device, incoming, firstSync, ct);
        }
    }

    private async Task<List<(string Identity, string DisplayName)>> UpsertInventoryAsync(
        Device device, List<AppInventoryItemDto> incoming, bool firstSync, DateTime now, CancellationToken ct)
    {
        var existing = await _db.InstalledApps
            .Where(a => a.DeviceId == device.Id)
            .ToDictionaryAsync(a => a.Identity, ct);
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var newApps = new List<(string Identity, string DisplayName)>();

        foreach (var app in incoming)
        {
            seen.Add(app.Identity);
            if (existing.TryGetValue(app.Identity, out var row))
            {
                row.DisplayName = string.IsNullOrWhiteSpace(app.DisplayName) ? row.DisplayName : app.DisplayName;
                row.Publisher = app.Publisher;
                row.Path = app.Path;
                row.Source = app.Source;
                row.Version = app.Version;
                row.IsSystem = app.IsSystem;
                row.InstalledUtc = app.InstalledUtc;
                row.IconPngBase64 = app.IconPngBase64;
                row.LastSeenUtc = now;
                row.RemovedUtc = null;
            }
            else
            {
                _db.InstalledApps.Add(new InstalledApp
                {
                    FamilyId = device.FamilyId,
                    ChildId = device.ChildId,
                    DeviceId = device.Id,
                    Identity = app.Identity,
                    DisplayName = app.DisplayName,
                    Publisher = app.Publisher,
                    Path = app.Path,
                    Source = app.Source,
                    Version = app.Version,
                    IsSystem = app.IsSystem,
                    InstalledUtc = app.InstalledUtc,
                    IconPngBase64 = app.IconPngBase64,
                    IsNew = !firstSync,
                    FirstSeenUtc = now,
                    LastSeenUtc = now
                });
                if (!firstSync) newApps.Add((app.Identity, app.DisplayName));
            }
        }

        foreach (var (identity, row) in existing)
        {
            if (!seen.Contains(identity) && row.RemovedUtc is null)
                row.RemovedUtc = now;
        }
        return newApps;
    }

    private async Task<List<(string Identity, string DisplayName)>> UpsertInventoryOneByOneAsync(
        Device device, List<AppInventoryItemDto> incoming, bool firstSync, CancellationToken ct)
    {
        var newApps = new List<(string Identity, string DisplayName)>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var app in incoming)
        {
            seen.Add(app.Identity);
            try
            {
                var now = DateTime.UtcNow;
                var row = await _db.InstalledApps.FirstOrDefaultAsync(a => a.DeviceId == device.Id && a.Identity == app.Identity, ct);
                if (row is null)
                {
                    _db.InstalledApps.Add(new InstalledApp
                    {
                        FamilyId = device.FamilyId,
                        ChildId = device.ChildId,
                        DeviceId = device.Id,
                        Identity = app.Identity,
                        DisplayName = app.DisplayName,
                        Publisher = app.Publisher,
                        Path = app.Path,
                        Source = app.Source,
                        Version = app.Version,
                        IsSystem = app.IsSystem,
                        InstalledUtc = app.InstalledUtc,
                        IconPngBase64 = app.IconPngBase64,
                        IsNew = !firstSync,
                        FirstSeenUtc = now,
                        LastSeenUtc = now
                    });
                    if (!firstSync) newApps.Add((app.Identity, app.DisplayName));
                }
                else
                {
                    row.DisplayName = string.IsNullOrWhiteSpace(app.DisplayName) ? row.DisplayName : app.DisplayName;
                    row.Publisher = app.Publisher;
                    row.Path = app.Path;
                    row.Source = app.Source;
                    row.Version = app.Version;
                    row.IsSystem = app.IsSystem;
                    row.InstalledUtc = app.InstalledUtc;
                    row.IconPngBase64 = app.IconPngBase64;
                    row.LastSeenUtc = now;
                    row.RemovedUtc = null;
                }
                await _db.SaveChangesAsync(ct);
            }
            catch (Exception ex)
            {
                _logger?.LogError(ex, "Skipped installed app {Identity} from device {Device}: the row could not be saved", app.Identity, device.Name);
                _db.ChangeTracker.Clear();
            }
        }

        var existing = await _db.InstalledApps.Where(a => a.DeviceId == device.Id).ToListAsync(ct);
        foreach (var row in existing)
        {
            if (!seen.Contains(row.Identity) && row.RemovedUtc is null)
                row.RemovedUtc = DateTime.UtcNow;
        }
        await _db.SaveChangesAsync(ct);
        return newApps;
    }

    public async Task SyncBlockEventsAsync(Device device, BlockEventRequest request, CancellationToken ct = default)
    {
        var rows = request.Events
            .Where(e => e.RuleType is "site" or "app" && !string.IsNullOrWhiteSpace(e.Identity) && e.Identity.Length <= 255)
            .Take(500)
            .Select(e => new BlockEvent
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                RuleType = e.RuleType,
                Identity = DeviceText.Clean(e.Identity, 255).ToLowerInvariant(),
                DisplayName = DeviceText.Clean(e.DisplayName, 255) is { Length: > 0 } display
                    ? display
                    : DeviceText.Clean(e.Identity, 255),
                OccurredUtc = e.OccurredUtc.Kind == DateTimeKind.Utc ? e.OccurredUtc : e.OccurredUtc.ToUniversalTime()
            })
            .Where(r => r.Identity.Length > 0)
            .ToList();
        if (rows.Count == 0) return;
        _db.BlockEvents.AddRange(rows);
        await _db.SaveChangesAsync(ct);
        await RaiseRepeatedAppBlockAlertsAsync(device, rows, ct);
    }

    private async Task RaiseRepeatedAppBlockAlertsAsync(Device device, List<BlockEvent> rows, CancellationToken ct)
    {
        var appRows = rows.Where(r => r.RuleType == "app").ToList();
        if (appRows.Count == 0) return;
        var now = DateTime.UtcNow;
        var settings = await _db.FamilySettings.AsNoTracking().FirstOrDefaultAsync(s => s.FamilyId == device.FamilyId, ct);
        var hours = Math.Clamp(settings?.RepeatedBlockAlertHours ?? 6, 1, 24);
        var cooldownStart = now.AddHours(-hours);
        var (dayStartUtc, _) = UsageService.LocalDayBounds(TimeZoneResolver.Resolve(device.TimeZoneId), now);
        var alertCutoff = dayStartUtc < cooldownStart ? dayStartUtc : cooldownStart;
        foreach (var group in appRows.GroupBy(r => r.Identity, StringComparer.OrdinalIgnoreCase))
        {
            var identity = group.Key;
            var displayName = group.Select(r => r.DisplayName).FirstOrDefault(n => !string.IsNullOrWhiteSpace(n)) ?? identity;
            var attempts = await _db.BlockEvents.AsNoTracking()
                .CountAsync(b => b.FamilyId == device.FamilyId && b.ChildId == device.ChildId
                    && b.DeviceId == device.Id && b.RuleType == "app" && b.Identity == identity && b.OccurredUtc >= cooldownStart, ct);
            if (attempts < 5) continue;
            var already = (await _db.Alerts.AsNoTracking()
                .Where(a => a.FamilyId == device.FamilyId && a.ChildId == device.ChildId
                    && a.Type == "repeated-blocked-app" && a.CreatedUtc >= alertCutoff)
                .Select(a => a.ArgsJson)
                .ToListAsync(ct))
                .Any(args => AlertArgsMatchSecondArg(args, identity));
            if (already) continue;
            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "repeated-blocked-app",
                new AlertContent("Alert.RepeatedBlockedApp.Title", "Alert.RepeatedBlockedApp.Detail",
                    displayName, identity, attempts.ToString(), device.Name),
                null, ct);
        }
    }

    private static bool AlertArgsMatchSecondArg(string? json, string value)
    {
        var args = AlertText.ParseArgs(json);
        return args.Length > 1 && string.Equals(args[1], value, StringComparison.OrdinalIgnoreCase);
    }

    public async Task SetAppLimitAsync(Guid familyId, Guid childId, Guid? parentId, string identity, string displayName, string? publisher, int? minutes, bool alwaysAllowed, CancellationToken ct = default)
    {
        await EnsureChildAsync(familyId, childId, ct);
        identity = NormalizeAppIdentity(identity);
        displayName = DeviceText.Clean(displayName, 255) is { Length: > 0 } cleanDisplay ? cleanDisplay : identity;
        publisher = DeviceText.CleanOptional(publisher, 255);
        var rule = await _db.AppRules.FirstOrDefaultAsync(r => r.FamilyId == familyId && r.ChildId == childId && r.AppIdentity == identity, ct);

        if (minutes is null && !alwaysAllowed)
        {
            if (rule is null) return;
            rule.DailyLimitMinutes = null;
            rule.AlwaysAllowed = false;
            rule.UpdatedUtc = DateTime.UtcNow;
            if (!rule.IsBlocked && rule.Mode == RuleMode.Always)
                _db.AppRules.Remove(rule);
            await _db.SaveChangesAsync(ct);
            _db.OverrideEvents.Add(new OverrideEvent
            {
                FamilyId = familyId,
                ChildId = childId,
                CreatedByParentId = parentId,
                Option = "app-limit-removed",
                Detail = rule.DisplayName,
                CreatedUtc = DateTime.UtcNow
            });
            await _db.SaveChangesAsync(ct);
            if (!rule.IsBlocked)
            {
                AddHistory(familyId, childId, "app", rule.Id, rule.AppIdentity, rule.DisplayName, RuleAction.Removed, RuleMode.Always, null, parentId);
                await _db.SaveChangesAsync(ct);
            }
            return;
        }

        if (rule is null)
        {
            rule = new AppRule
            {
                FamilyId = familyId,
                ChildId = childId,
                AppIdentity = identity,
                DisplayName = displayName,
                Publisher = publisher,
                IsBlocked = false,
                Mode = RuleMode.Always
            };
            _db.AppRules.Add(rule);
        }

        rule.DisplayName = displayName;
        rule.Publisher = publisher ?? rule.Publisher;
        if (alwaysAllowed)
        {
            rule.IsBlocked = false;
            rule.Mode = RuleMode.Always;
            rule.ScheduleId = null;
            rule.AlwaysAllowed = true;
            rule.DailyLimitMinutes = null;
        }
        else
        {
            rule.IsBlocked = false;
            rule.Mode = RuleMode.Always;
            rule.ScheduleId = null;
            rule.AlwaysAllowed = false;
            rule.DailyLimitMinutes = Math.Clamp(minutes!.Value, 1, 1440);
        }
        rule.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = childId,
            CreatedByParentId = parentId,
            Option = alwaysAllowed ? "app-always-allowed" : "app-limit-set",
            Detail = rule.DisplayName + (minutes is { } value ? $" · {value} min" : ""),
            Minutes = minutes,
            CreatedUtc = DateTime.UtcNow
        });
        AddHistory(familyId, childId, "app", rule.Id, rule.AppIdentity, rule.DisplayName, RuleAction.Allowed, rule.Mode, rule.ScheduleId, parentId);
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("App {Action} for {App} by parent {ParentId}, child {ChildId}, family {FamilyId}",
            alwaysAllowed ? "always-allowed" : $"limit {minutes}m", rule.AppIdentity, parentId, childId, familyId);
    }

    public async Task SyncTamperEventsAsync(Device device, TamperEventRequest request, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var events = (request.Events ?? [])
            .Where(e => !string.IsNullOrWhiteSpace(e.Kind))
            .Take(100)
            .ToList();
        foreach (var item in events)
        {
            _db.ClientTamperEvents.Add(new ClientTamperEvent
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                Kind = DeviceText.Clean(item.Kind, 40),
                Detail = DeviceText.CleanOptional(item.Detail, 500),
                OccurredUtc = item.OccurredUtc.Kind == DateTimeKind.Utc ? item.OccurredUtc : item.OccurredUtc.ToUniversalTime(),
                CreatedUtc = now
            });
        }
        if (events.Count > 0) await _db.SaveChangesAsync(ct);

        foreach (var item in events)
        {
            var content = item.Kind == "browser-policy-removed"
                ? new AlertContent("Alert.BrowserPolicyRemoved.Title", "Alert.BrowserPolicyRemoved.Detail", device.Name)
                : string.IsNullOrWhiteSpace(item.Detail)
                    ? new AlertContent("Alert.Tampering.Title", "Alert.Tampering.Detail", item.Kind, device.Name)
                    : new AlertContent("Alert.Tampering.Title", "Alert.Tampering.DetailMore", item.Kind, device.Name, item.Detail);
            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "tampering", content, TimeSpan.FromHours(1), ct);
        }
    }

    private void AddHistory(Guid familyId, Guid childId, string ruleType, Guid ruleId, string identity, string displayName, RuleAction action, RuleMode mode, Guid? scheduleId, Guid? parentId, string? note = null)
    {
        _db.RuleHistory.Add(new RuleHistory
        {
            FamilyId = familyId,
            ChildId = childId,
            RuleType = ruleType,
            RuleId = ruleId,
            Identity = identity,
            DisplayName = displayName,
            Action = action,
            Mode = mode,
            ScheduleId = scheduleId,
            ChangedByParentId = parentId,
            Note = note
        });
    }
}
