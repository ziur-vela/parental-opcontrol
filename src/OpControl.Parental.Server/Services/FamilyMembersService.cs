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

    public FamilyMembersService(ParentalDbContext db, ILogger<FamilyMembersService>? logger = null)
    {
        _db = db;
        _logger = logger;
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
        _logger?.LogInformation("Device {DeviceId} removed from family {FamilyId} by parent {ParentId}", deviceId, familyId, parentId);
        return device;
    }
}
