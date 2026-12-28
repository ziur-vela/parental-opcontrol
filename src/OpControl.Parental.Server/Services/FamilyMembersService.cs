// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>Adds children to a family and takes devices out of it.</summary>
public sealed class FamilyMembersService
{
    public const int MaxChildren = 20;
    private readonly ParentalDbContext _db;
    private readonly ILogger<FamilyMembersService>? _logger;
    private readonly TvPictureService? _pictures;

    public FamilyMembersService(ParentalDbContext db, ILogger<FamilyMembersService>? logger = null, TvPictureService? pictures = null)
    {
        _db = db;
        _logger = logger;
        _pictures = pictures;
    }

    public async Task<Child> AddChildAsync(Guid familyId, string? name, DateOnly? dateOfBirth, CancellationToken ct = default)
    {
        var clean = DeviceText.Clean(name, 120).Trim();
        if (clean.Length == 0) throw new InvalidOperationException(AppText.Get("Children.NameRequired"));
        var today = DateOnly.FromDateTime(DateTime.UtcNow);
        if (dateOfBirth > today) throw new InvalidOperationException(AppText.Get("Children.FutureDate"));
        if (dateOfBirth < new DateOnly(1900, 1, 1)) throw new InvalidOperationException(AppText.Get("Children.InvalidDate"));
        var names = await _db.Children.AsNoTracking().Where(c => c.FamilyId == familyId).Select(c => c.Name).ToListAsync(ct);
        if (names.Any(n => string.Equals(n.Trim(), clean, StringComparison.CurrentCultureIgnoreCase)))
            throw new InvalidOperationException(AppText.Get("Children.NameTaken", null, clean));
        if (names.Count >= MaxChildren) throw new InvalidOperationException(AppText.Get("Children.TooMany", MaxChildren));

        var child = new Child { FamilyId = familyId, Name = clean, DateOfBirth = dateOfBirth };
        _db.Children.Add(child);
        _db.LockStates.Add(new LockState { FamilyId = familyId, ChildId = child.Id, ManualLock = false, UpdatedUtc = DateTime.UtcNow });
        _db.ScreenTimeLimits.Add(new ScreenTimeLimit { FamilyId = familyId, ChildId = child.Id });
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Child {ChildId} added to family {FamilyId}", child.Id, familyId);
        return child;
    }

    /// <summary>
    /// Takes a device out of the family. Its access ends and it leaves every list; its history stays in Activity.
    /// The app itself has to be uninstalled on the device.
    /// </summary>
    public async Task<Device> RemoveDeviceAsync(Guid familyId, Guid deviceId, Guid? parentId, CancellationToken ct = default)
    {
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId && !d.IsRevoked, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.DeviceNotFoundFamily"));
        var now = DateTime.UtcNow;
        device.IsRevoked = true;
        device.NotifyOffline = false;
        device.NotifyOnline = false;
        var apps = await _db.InstalledApps
            .Where(a => a.FamilyId == familyId && a.DeviceId == deviceId && a.RemovedUtc == null)
            .ToListAsync(ct);
        foreach (var app in apps)
        {
            app.RemovedUtc = now;
            app.IsNew = false;
        }
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = "device-removed",
            Detail = device.Name,
            CreatedUtc = now
        });
        await _db.SaveChangesAsync(ct);
        if (_pictures is not null) await _pictures.DeleteDevicePicturesAsync(familyId, deviceId, ct);
        _logger?.LogInformation("Device {DeviceId} removed from family {FamilyId} by parent {ParentId}", deviceId, familyId, parentId);
        return device;
    }

    /// <summary>Devices removed lately, newest first, so a mistake can be undone.</summary>
    public async Task<List<RemovedDevice>> RecentlyRemovedAsync(Guid familyId, CancellationToken ct = default)
    {
        var since = DateTime.UtcNow.AddDays(-RestoreDays);
        var removals = await _db.OverrideEvents.AsNoTracking()
            .Where(e => e.FamilyId == familyId && e.Option == "device-removed" && e.DeviceId != null && e.CreatedUtc >= since)
            .GroupBy(e => e.DeviceId!.Value)
            .Select(g => new { DeviceId = g.Key, RemovedUtc = g.Max(e => e.CreatedUtc) })
            .ToDictionaryAsync(x => x.DeviceId, x => x.RemovedUtc, ct);
        if (removals.Count == 0) return [];
        var ids = removals.Keys.ToList();
        var devices = await _db.Devices.AsNoTracking()
            .Where(d => d.FamilyId == familyId && d.IsRevoked && ids.Contains(d.Id))
            .ToListAsync(ct);
        return devices.Select(d => new RemovedDevice(d, removals[d.Id])).OrderByDescending(x => x.RemovedUtc).ToList();
    }

    /// <summary>Undoes a removal. The device kept its own setup, so it reconnects by itself.</summary>
    public async Task<Device> RestoreDeviceAsync(Guid familyId, Guid deviceId, Guid? parentId, CancellationToken ct = default)
    {
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId && d.IsRevoked, ct)
            ?? throw new InvalidOperationException(AppText.Get("Error.DeviceNotFoundFamily"));
        var removedUtc = await _db.OverrideEvents.AsNoTracking()
            .Where(e => e.FamilyId == familyId && e.DeviceId == deviceId && e.Option == "device-removed")
            .OrderByDescending(e => e.CreatedUtc)
            .Select(e => (DateTime?)e.CreatedUtc)
            .FirstOrDefaultAsync(ct);
        if (removedUtc is null || removedUtc < DateTime.UtcNow.AddDays(-RestoreDays))
            throw new InvalidOperationException(AppText.Get("Error.DeviceNotFoundFamily"));
        device.IsRevoked = false;
        device.NotifyOffline = true;
        // Only the apps hidden by that removal come back, not ones uninstalled earlier.
        var apps = await _db.InstalledApps
            .Where(a => a.FamilyId == familyId && a.DeviceId == deviceId && a.RemovedUtc == removedUtc)
            .ToListAsync(ct);
        foreach (var app in apps) app.RemovedUtc = null;
        _db.OverrideEvents.Add(new OverrideEvent
        {
            FamilyId = familyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            CreatedByParentId = parentId,
            Option = "device-restored",
            Detail = device.Name,
            CreatedUtc = DateTime.UtcNow
        });
        await _db.SaveChangesAsync(ct);
        _logger?.LogInformation("Device {DeviceId} restored to family {FamilyId} by parent {ParentId}", deviceId, familyId, parentId);
        return device;
    }

    public const int RestoreDays = 30;
}

public sealed record RemovedDevice(Device Device, DateTime RemovedUtc);
