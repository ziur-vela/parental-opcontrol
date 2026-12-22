// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>
/// Resolves friendly app names for per-app lists. The rule name wins, then the
/// installed-app inventory (InstalledApps.DisplayName), then the display name
/// sent with the usage interval, then the raw identity as a last resort.
/// </summary>
public static class AppDisplayNames
{
    public static Dictionary<string, string> FromInstalled(IEnumerable<InstalledApp> apps)
    {
        var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        foreach (var app in apps
                     .Where(a => !string.IsNullOrWhiteSpace(a.Identity) && !string.IsNullOrWhiteSpace(a.DisplayName))
                     .OrderByDescending(a => a.RemovedUtc is null)
                     .ThenByDescending(a => a.LastSeenUtc))
        {
            var identity = app.Identity.Trim();
            if (!map.ContainsKey(identity)) map[identity] = app.DisplayName.Trim();
        }
        return map;
    }

    public static string Resolve(
        string identity,
        string? ruleName,
        IReadOnlyDictionary<string, string> installed,
        IEnumerable<string?>? intervalNames = null)
    {
        if (!string.IsNullOrWhiteSpace(ruleName)) return ruleName.Trim();
        var key = (identity ?? "").Trim();
        if (installed.TryGetValue(key, out var installedName) && !string.IsNullOrWhiteSpace(installedName))
            return installedName.Trim();
        if (intervalNames is not null)
        {
            foreach (var name in intervalNames)
                if (!string.IsNullOrWhiteSpace(name)) return name.Trim();
        }
        return key;
    }
}
