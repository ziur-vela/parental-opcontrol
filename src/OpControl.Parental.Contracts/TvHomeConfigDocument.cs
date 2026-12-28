// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.Json;
using System.Text.Json.Nodes;

namespace OpControl.Parental.Contracts;

public sealed record TvConfigEnvelopeDto(
    Guid DeviceId,
    int Revision,
    string ConfigJson,
    string UpdatedBy,
    DateTime UpdatedUtc);

public sealed record TvConfigSaveRequest(int BaseRevision, string ConfigJson);

public sealed record TvAppReportItem(
    string PackageName,
    string Label,
    string? Version = null,
    string? BannerWebpBase64 = null);

public sealed record TvAppsReportRequest(
    IReadOnlyList<TvAppReportItem> Apps,
    DateTime? CollectedUtc = null);

public sealed record TvPictureUploadedDto(string Hash, int Width, int Height, int Bytes);

public static class TvHomeConfigLimits
{
    public const int Version = 1;
    public const int MaxApps = 50;
    public const int MaxPicturesPerTv = 30;
    public const int MaxBannerBytes = 40 * 1024;
    public const int MaxPictureBytes = 10 * 1024 * 1024;
    public const int MaxPicturePixels = 25_000_000;
    public const int AppPictureWidth = 528;
    public const int AppPictureHeight = 300;
    public const int BackgroundWidth = 1280;
    public const int BackgroundHeight = 720;
    public const string ServerPicturePrefix = "server:";
}

/// <summary>
/// Validates and normalizes the TV home layout the Android TV app already uses.
/// A damaged or unknown document is refused so it can never replace a good one.
/// </summary>
public static class TvHomeConfigDocument
{
    private static readonly HashSet<string> Themes = new(StringComparer.Ordinal) { "space", "treehouse", "picture", "show" };
    private static readonly HashSet<string> PictureModes = new(StringComparer.Ordinal) { "app", "color", "custom" };
    private static readonly HashSet<string> Colors = new(StringComparer.Ordinal)
        { "#ff8fb1", "#3ddc97", "#5b8cff", "#ffb547", "#b18cff", "#ffffff" };

    public static bool TryNormalize(string? raw, out string normalized)
    {
        normalized = "";
        if (string.IsNullOrWhiteSpace(raw) || raw.Length > 256 * 1024) return false;
        JsonNode? node;
        try { node = JsonNode.Parse(raw); }
        catch { return false; }
        if (node is not JsonObject root) return false;
        var version = Int(root, "version");
        if (version != TvHomeConfigLimits.Version) return false;
        var apps = new JsonArray();
        if (root.TryGetPropertyValue("apps", out var appsNode))
        {
            if (appsNode is not JsonArray source) return false;
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (var entry in source)
            {
                if (entry is not JsonObject item) return false;
                var packageName = CleanString(item, "packageName", 128, required: true);
                if (packageName is null) return false;
                if (!seen.Add(packageName)) continue;
                if (apps.Count >= TvHomeConfigLimits.MaxApps) break;
                if (!OptionalString(item, "label", 80) || !OptionalString(item, "name", 40) ||
                    !OptionalString(item, "customPictureUri", 1024)) return false;
                var mode = (StringValue(item, "pictureMode") ?? "").Trim().ToLowerInvariant();
                if (mode.Length > 0 && !PictureModes.Contains(mode)) return false;
                if (mode.Length == 0) mode = "app";
                var color = (StringValue(item, "color") ?? "").Trim().ToLowerInvariant();
                if (color.Length > 0 && !Colors.Contains(color)) return false;
                if (color.Length == 0) color = "#ff8fb1";
                var uri = CleanString(item, "customPictureUri", 1024, required: false);
                if (!ValidPictureReference(uri)) return false;
                var app = new JsonObject
                {
                    ["packageName"] = packageName,
                    ["label"] = CleanString(item, "label", 80, required: false) ?? "",
                    ["name"] = CleanString(item, "name", 40, required: false) ?? "",
                    ["pictureMode"] = mode,
                    ["color"] = color
                };
                if (!string.IsNullOrWhiteSpace(uri)) app["customPictureUri"] = uri;
                apps.Add(app);
            }
        }
        var theme = (StringValue(root, "theme") ?? "").Trim().ToLowerInvariant();
        if (theme.Length > 0 && !Themes.Contains(theme)) return false;
        if (theme.Length == 0) theme = "space";
        if (!OptionalString(root, "customWallpaperUri", 1024)) return false;
        var wallpaper = CleanString(root, "customWallpaperUri", 1024, required: false);
        if (!ValidPictureReference(wallpaper)) return false;
        var result = new JsonObject
        {
            ["version"] = TvHomeConfigLimits.Version,
            ["initialized"] = Bool(root, "initialized", false),
            ["theme"] = theme,
            ["movingBackground"] = Bool(root, "movingBackground", true),
            ["showClock"] = Bool(root, "showClock", true),
            ["showTimeLeft"] = Bool(root, "showTimeLeft", true),
            ["showAppNames"] = Bool(root, "showAppNames", true),
            ["sounds"] = Bool(root, "sounds", true),
            ["mainScreenChosen"] = Bool(root, "mainScreenChosen", false),
            ["apps"] = apps
        };
        if (!string.IsNullOrWhiteSpace(wallpaper)) result["customWallpaperUri"] = wallpaper;
        normalized = result.ToJsonString();
        return true;
    }

    public static IReadOnlyList<string> PictureHashes(string? raw)
    {
        if (!TryNormalize(raw, out var normalized)) return [];
        var result = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        try
        {
            if (JsonNode.Parse(normalized) is not JsonObject root) return [];
            AddHash(root["customWallpaperUri"]?.GetValue<string>(), result);
            if (root["apps"] is JsonArray apps)
                foreach (var entry in apps)
                    if (entry is JsonObject app) AddHash(app["customPictureUri"]?.GetValue<string>(), result);
        }
        catch { }
        return result.ToList();
    }

    private static void AddHash(string? uri, HashSet<string> hashes)
    {
        if (uri is null || !uri.StartsWith(TvHomeConfigLimits.ServerPicturePrefix, StringComparison.Ordinal)) return;
        var hash = uri[TvHomeConfigLimits.ServerPicturePrefix.Length..].Trim();
        if (IsHash(hash)) hashes.Add(hash.ToLowerInvariant());
    }

    public static bool IsHash(string? value) =>
        value is { Length: 64 } && value.All(c => c is >= '0' and <= '9' or >= 'a' and <= 'f' or >= 'A' and <= 'F');

    private static bool ValidPictureReference(string? uri)
    {
        if (string.IsNullOrWhiteSpace(uri)) return true;
        if (uri.StartsWith(TvHomeConfigLimits.ServerPicturePrefix, StringComparison.Ordinal))
            return IsHash(uri[TvHomeConfigLimits.ServerPicturePrefix.Length..]);
        return true;
    }

    private static string? StringValue(JsonObject obj, string name)
    {
        if (!obj.TryGetPropertyValue(name, out var node) || node is null) return null;
        return node is JsonValue value && value.TryGetValue<string>(out var text) ? text : null;
    }

    private static bool OptionalString(JsonObject obj, string name, int max)
    {
        if (!obj.TryGetPropertyValue(name, out var node) || node is null) return true;
        return node is JsonValue value && value.TryGetValue<string>(out _);
    }

    private static string? CleanString(JsonObject obj, string name, int max, bool required)
    {
        if (!obj.TryGetPropertyValue(name, out var node) || node is null) return required ? null : null;
        if (node is not JsonValue value || !value.TryGetValue<string>(out var text)) return required ? null : null;
        var clean = new string(text.Where(c => !char.IsControl(c)).ToArray()).Trim();
        if (clean.Length == 0) return required ? null : null;
        return clean.Length > max ? clean[..max] : clean;
    }

    private static int? Int(JsonObject obj, string name)
    {
        if (!obj.TryGetPropertyValue(name, out var node) || node is null) return null;
        if (node is not JsonValue value || !value.TryGetValue<int>(out var number)) return null;
        return number;
    }

    private static bool Bool(JsonObject obj, string name, bool fallback)
    {
        if (!obj.TryGetPropertyValue(name, out var node) || node is null) return fallback;
        return node is JsonValue value && value.TryGetValue<bool>(out var flag) ? flag : fallback;
    }
}
