// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

/// <summary>Stable category keys shared by the server and the clients.</summary>
public static class CategoryKeys
{
    public const string Ads = "ads";

    /// <summary>
    /// Categories stored as one compressed list instead of one database row per
    /// domain. They avoid a row per domain for lists with ~200k entries.
    /// </summary>
    public static bool IsBulk(string? key) =>
        string.Equals(key, Ads, StringComparison.OrdinalIgnoreCase);

    /// <summary>The Windows client does not keep the large ads list yet.</summary>
    public static bool IsSupportedOnWindows(string? key) =>
        !string.Equals(key, Ads, StringComparison.OrdinalIgnoreCase);
}
