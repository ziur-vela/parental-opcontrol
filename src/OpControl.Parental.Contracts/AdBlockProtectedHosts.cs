// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

/// <summary>
/// Hosts that must never be blocked by the ads/tracker list. Explicit parent
/// rules and the other category lists keep their normal behavior; this list only
/// guards the silent ads filter so connectivity, updates, push, maps, our server
/// and Google Play/sign-in/system update keep working when the list matches one
/// of them.
/// </summary>
public static class AdBlockProtectedHosts
{
    private static readonly string[] Patterns =
    [
        // Our server, Luna, updates and remote support.
        "opcontrol.net",
        "luna.opcontrol.net",
        "tailscale.com",
        "ts.net",
        "beta.tailscale.net",
        "login.tailscale.com",
        "controlplane.tailscale.com",

        // Push delivery (Android/FCM, web push, Windows WNS).
        "fcm.googleapis.com",
        "mtalk.google.com",
        "alt1-mtalk.google.com",
        "alt2-mtalk.google.com",
        "updates.push.services.mozilla.com",
        "notifications.mozilla.org",
        "*.push.apple.com",
        "web.push.apple.com",
        "*.notify.windows.com",
        "*.wns.windows.com",

        // Location map tiles and styles.
        "openfreemap.org",
        "*.openfreemap.org",
        "tiles.openfreemap.org",
        "tile.openstreetmap.org",
        "*.tile.openstreetmap.org",
        "tile.openstreetmap.de",

        // Connectivity checks and captive portal detection.
        "connectivitycheck.gstatic.com",
        "captive.apple.com",
        "connectivity-check.ubuntu.com",
        "detectportal.firefox.com",
        "connectivitycheck.platform.hicloud.com",
        "clients3.google.com",
        "*.msftconnecttest.com",
        "*.msftncsi.com",
        "dns.msftncsi.com",

        // Google Play, sign-in, system update and shared Google APIs/static hosts.
        "accounts.google.com",
        "accounts.googleusercontent.com",
        "accounts.youtube.com",
        "play.google.com",
        "play.googleapis.com",
        "android.clients.google.com",
        "update.googleapis.com",
        "dl.google.com",
        "*.gvt1.com",
        "*.gvt2.com",
        "*.googleapis.com",
        "*.googleusercontent.com",
        "*.gstatic.com",
        "*.ggpht.com"
    ];

    public static IReadOnlyList<string> All => Patterns;

    public static bool IsProtected(string? host)
    {
        var value = (host ?? "").Trim().TrimEnd('.').ToLowerInvariant();
        if (value.Length == 0) return false;
        if (BackgroundDomains.IsBackground(value)) return true;
        foreach (var pattern in Patterns)
        {
            if (pattern.StartsWith("*.", StringComparison.Ordinal))
            {
                var suffix = pattern[2..];
                if (value.Equals(suffix, StringComparison.OrdinalIgnoreCase)
                    || value.EndsWith("." + suffix, StringComparison.Ordinal))
                    return true;
            }
            else if (value.Equals(pattern, StringComparison.OrdinalIgnoreCase)
                || value.EndsWith("." + pattern, StringComparison.Ordinal))
            {
                return true;
            }
        }
        return false;
    }

    public static bool MatchesAny(string? domain, IEnumerable<string> hosts) =>
        hosts.Any(host => IsProtected(host) && MatchesDomain(host, domain));

    private static bool MatchesDomain(string rule, string? domain)
    {
        var value = (domain ?? "").Trim().TrimEnd('.').ToLowerInvariant();
        var normalized = rule.Trim().TrimEnd('.').ToLowerInvariant();
        if (value.Length == 0 || normalized.Length == 0) return false;
        return value.Equals(normalized, StringComparison.OrdinalIgnoreCase)
            || value.EndsWith("." + normalized, StringComparison.Ordinal);
    }
}
