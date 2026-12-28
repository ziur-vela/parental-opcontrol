// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;

namespace OpControl.Parental.Server.Services;

public sealed class TvConfigException(string message, bool conflict = false, TvConfigEnvelopeDto? current = null) : Exception(message)
{
    public bool Conflict { get; } = conflict;
    public TvConfigEnvelopeDto? Current { get; } = current;
}

/// <summary>Stores the TV home layout per device with revisions and pushes changes to the TV.</summary>
public sealed class TvConfigService
{
    private readonly ParentalDbContext _db;
    private readonly IHubContext<ParentalHub> _hub;
    private readonly DashboardEventBus _events;
    private readonly TvPictureService? _pictures;
    private readonly ILogger<TvConfigService> _logger;

    public TvConfigService(ParentalDbContext db, IHubContext<ParentalHub> hub, DashboardEventBus events,
        ILogger<TvConfigService> logger, TvPictureService? pictures = null)
    {
        _db = db;
        _hub = hub;
        _events = events;
        _logger = logger;
        _pictures = pictures;
    }

    public async Task<TvConfigEnvelopeDto?> GetAsync(Guid familyId, Guid deviceId, CancellationToken ct = default)
    {
        var row = await _db.DeviceTvConfigs.AsNoTracking()
            .FirstOrDefaultAsync(c => c.DeviceId == deviceId && c.FamilyId == familyId, ct);
        return row is null ? null : ToEnvelope(row);
    }

    public async Task<TvConfigEnvelopeDto?> GetForDeviceAsync(Device device, CancellationToken ct = default) =>
        await GetAsync(device.FamilyId, device.Id, ct);

    public async Task<TvConfigEnvelopeDto> SaveAsync(Guid familyId, Guid deviceId, int baseRevision, string? configJson,
        Guid? parentId, string updatedBy, CancellationToken ct = default)
    {
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId && !d.IsRevoked, ct)
            ?? throw new TvConfigException(AppText.Get("Error.DeviceNotFoundFamily"));
        if (!TvHomeConfigDocument.TryNormalize(configJson, out var normalized))
            throw new TvConfigException(AppText.Get("Error.TvConfigInvalid"));
        var row = await _db.DeviceTvConfigs.FirstOrDefaultAsync(c => c.DeviceId == deviceId && c.FamilyId == familyId, ct);
        if (row is not null && baseRevision != row.Revision)
            throw new TvConfigException(AppText.Get("Error.TvConfigConflict"), conflict: true, current: ToEnvelope(row));
        if (row is null && baseRevision != 0)
            throw new TvConfigException(AppText.Get("Error.TvConfigConflict"), conflict: true);
        if (row is null)
        {
            row = new DeviceTvConfig
            {
                DeviceId = deviceId,
                FamilyId = familyId,
                ChildId = device.ChildId,
                Revision = 1
            };
            _db.DeviceTvConfigs.Add(row);
        }
        else
        {
            row.Revision += 1;
        }
        row.ConfigJson = normalized;
        row.UpdatedBy = string.IsNullOrWhiteSpace(updatedBy) ? "Parent" : updatedBy.Trim();
        row.UpdatedByParentId = parentId;
        row.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);

        var envelope = ToEnvelope(row);
        try
        {
            await _hub.Clients.Group(DeviceGroups.Device(deviceId))
                .SendAsync(DeviceHubMethods.TvConfigChanged, envelope, ct);
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Could not push TV config revision {Revision} to device {DeviceId}", row.Revision, deviceId);
        }
        if (_pictures is not null)
        {
            try { await _pictures.CleanupUnusedAsync(device, TvHomeConfigDocument.PictureHashes(normalized), ct); }
            catch (Exception ex) { _logger.LogWarning(ex, "TV picture cleanup failed for device {DeviceId}", deviceId); }
        }
        _events.PublishTvConfigChanged(deviceId);
        _logger.LogInformation("TV config for device {DeviceId} saved at revision {Revision} by {UpdatedBy}", deviceId, row.Revision, row.UpdatedBy);
        return envelope;
    }

    public static TvConfigEnvelopeDto ToEnvelope(DeviceTvConfig row) =>
        new(row.DeviceId, row.Revision, row.ConfigJson, row.UpdatedBy, row.UpdatedUtc);
}
