// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

public enum RuleListFilter
{
    All,
    Blocked,
    Allowed
}

public sealed record WebsiteFilterRow(
    string Domain,
    bool IsBlocked,
    bool HasRule,
    bool BlockedOnSchedule);

public sealed record AppFilterRow(
    string Identity,
    string DisplayName,
    string? Publisher,
    bool IsSystem,
    bool Blocked,
    IReadOnlySet<Guid> DeviceIds);

/// <summary>Pure filtering and permission gates for the Permissions tab.</summary>
public static class DashboardFilters
{
    public static IEnumerable<WebsiteFilterRow> Websites(IEnumerable<WebsiteFilterRow> rows, RuleListFilter filter) =>
        filter switch
        {
            RuleListFilter.Blocked => rows.Where(r => r.IsBlocked),
            RuleListFilter.Allowed => rows.Where(r => !r.IsBlocked),
            _ => rows
        };

    public static IEnumerable<AppFilterRow> Apps(
        IEnumerable<AppFilterRow> rows,
        Guid? deviceId,
        string? search,
        bool includeSystem)
    {
        var query = rows;
        if (!includeSystem) query = query.Where(r => !r.IsSystem);
        if (deviceId is { } id) query = query.Where(r => r.DeviceIds.Contains(id));
        if (!string.IsNullOrWhiteSpace(search))
        {
            var term = search.Trim();
            query = query.Where(r =>
                r.DisplayName.Contains(term, StringComparison.OrdinalIgnoreCase)
                || r.Identity.Contains(term, StringComparison.OrdinalIgnoreCase)
                || (r.Publisher ?? "").Contains(term, StringComparison.OrdinalIgnoreCase));
        }
        return query;
    }

    public static bool CanManageWebsites(ParentPermissions permissions, bool isOwner) =>
        isOwner || (permissions & ParentPermissions.WebsiteRules) == ParentPermissions.WebsiteRules;

    public static bool CanManageApps(ParentPermissions permissions, bool isOwner) =>
        isOwner || (permissions & ParentPermissions.AppRules) == ParentPermissions.AppRules;

    public static bool CanOpenPermissions(ParentPermissions permissions, bool isOwner) =>
        CanManageWebsites(permissions, isOwner) || CanManageApps(permissions, isOwner);

    public static string Initial(string? value)
    {
        var clean = (value ?? "").Trim().TrimStart('+').Trim();
        return clean.Length == 0 ? "?" : clean[..1].ToUpperInvariant();
    }
}
