// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Security.Cryptography;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>Apps a TV reports as openable there, with one small WebP banner per app version.</summary>
public sealed class TvAppsService
{
    private readonly ParentalDbContext _db;

    public TvAppsService(ParentalDbContext db)
    {
        _db = db;
    }

    public async Task SyncAsync(Device device, TvAppsReportRequest request, CancellationToken ct = default)
    {
        var items = (request.Apps ?? []).Take(500).ToList();
        var existing = await _db.TvInstalledApps
            .Where(a => a.FamilyId == device.FamilyId && a.DeviceId == device.Id)
            .ToListAsync(ct);
        var now = DateTime.UtcNow;
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var item in items)
        {
            var package = DeviceText.Clean(item.PackageName, 128).Trim();
            if (package.Length == 0 || !seen.Add(package)) continue;
            var label = DeviceText.Clean(item.Label, 120).Trim();
            if (label.Length == 0) label = package;
            var version = DeviceText.CleanOptional(item.Version, 80);
            byte[]? banner = null;
            if (!string.IsNullOrWhiteSpace(item.BannerWebpBase64))
            {
                try { banner = Convert.FromBase64String(item.BannerWebpBase64); }
                catch { throw new InvalidOperationException(AppText.Get("Error.TvBannerInvalid")); }
                if (banner.Length == 0 || banner.Length > TvHomeConfigLimits.MaxBannerBytes || !IsWebp(banner))
                    throw new InvalidOperationException(AppText.Get("Error.TvBannerInvalid"));
            }
            var row = existing.FirstOrDefault(a => string.Equals(a.PackageName, package, StringComparison.OrdinalIgnoreCase));
            if (row is null)
            {
                row = new TvInstalledApp
                {
                    FamilyId = device.FamilyId,
                    ChildId = device.ChildId,
                    DeviceId = device.Id,
                    PackageName = package
                };
                _db.TvInstalledApps.Add(row);
                existing.Add(row);
            }
            var versionChanged = !string.Equals(row.Version, version, StringComparison.Ordinal);
            row.Label = label;
            row.Version = version;
            row.UpdatedUtc = now;
            if (banner is not null)
            {
                row.BannerWebp = banner;
                row.BannerHash = Convert.ToHexString(SHA256.HashData(banner)).ToLowerInvariant();
            }
            else if (versionChanged)
            {
                row.BannerWebp = null;
                row.BannerHash = null;
            }
        }
        var removed = existing.Where(a => !seen.Contains(a.PackageName)).ToList();
        if (removed.Count > 0) _db.TvInstalledApps.RemoveRange(removed);
        await _db.SaveChangesAsync(ct);
    }

    public async Task<List<TvInstalledApp>> GetAsync(Guid familyId, Guid deviceId, CancellationToken ct = default) =>
        await _db.TvInstalledApps.AsNoTracking()
            .Where(a => a.FamilyId == familyId && a.DeviceId == deviceId)
            .OrderBy(a => a.Label)
            .ToListAsync(ct);

    public async Task<byte[]?> GetBannerAsync(Guid familyId, Guid deviceId, string package, CancellationToken ct = default)
    {
        var row = await _db.TvInstalledApps.AsNoTracking()
            .FirstOrDefaultAsync(a => a.FamilyId == familyId && a.DeviceId == deviceId && a.PackageName == package, ct);
        return row?.BannerWebp;
    }

    public static bool IsWebp(byte[] bytes) =>
        bytes.Length >= 12 && bytes[0] == (byte)'R' && bytes[1] == (byte)'I' && bytes[2] == (byte)'F' && bytes[3] == (byte)'F'
        && bytes[8] == (byte)'W' && bytes[9] == (byte)'E' && bytes[10] == (byte)'B' && bytes[11] == (byte)'P';
}
