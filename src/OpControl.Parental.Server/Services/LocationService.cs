// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Collections.Concurrent;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;

namespace OpControl.Parental.Server.Services;

public sealed class LocationValidationException(string message) : Exception(message);
public sealed class LocationException(string message) : Exception(message);

/// <summary>Simple per-device request rate limit for location uploads.</summary>
public sealed class LocationRateLimiter
{
    private readonly ConcurrentDictionary<Guid, Queue<DateTime>> _requests = new();
    private readonly object _gate = new();

    public bool TryAcquire(Guid deviceId, DateTime nowUtc, int maxPerMinute = LocationRules.MaxRequestsPerMinute)
    {
        lock (_gate)
        {
            var queue = _requests.GetOrAdd(deviceId, _ => new Queue<DateTime>());
            var cutoff = nowUtc.AddMinutes(-1);
            while (queue.Count > 0 && queue.Peek() <= cutoff) queue.Dequeue();
            if (queue.Count >= maxPerMinute) return false;
            queue.Enqueue(nowUtc);
            return true;
        }
    }
}

public sealed record LocationBatchResult(int Accepted, int Duplicates);

public static class LocationMapDefaults
{
    public const string DarkStyleUrl = "https://tiles.openfreemap.org/styles/dark";
    public const string LightStyleUrl = "https://tiles.openfreemap.org/styles/positron";
}


public sealed class LocationService
{
    private readonly ParentalDbContext _db;
    private readonly IHubContext<ParentalHub> _hub;
    private readonly AlertService _alerts;
    private readonly DashboardEventBus _events;
    private readonly DevicePresenceService _presence;
    private readonly ILogger<LocationService> _logger;

    public LocationService(ParentalDbContext db, IHubContext<ParentalHub> hub, AlertService alerts,
        DashboardEventBus events, DevicePresenceService presence, ILogger<LocationService> logger)
    {
        _db = db;
        _hub = hub;
        _alerts = alerts;
        _events = events;
        _presence = presence;
        _logger = logger;
    }

    public async Task<DeviceLocationSetting> EnsureSettingAsync(Device device, CancellationToken ct = default)
    {
        var setting = await _db.DeviceLocationSettings.FirstOrDefaultAsync(s => s.DeviceId == device.Id, ct);
        if (setting is not null) return setting;
        setting = new DeviceLocationSetting
        {
            DeviceId = device.Id,
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            UpdatedUtc = DateTime.UtcNow
        };
        _db.DeviceLocationSettings.Add(setting);
        await _db.SaveChangesAsync(ct);
        return setting;
    }

    public async Task<LocationBatchResult> ProcessBatchAsync(Device device, LocationBatchRequest request, CancellationToken ct = default)
    {
        if (device.Platform != DevicePlatform.Android)
            throw new LocationValidationException(AppText.Get("Error.LocationPhonesOnly"));
        var points = request.Points ?? [];
        if (points.Count == 0) return new LocationBatchResult(0, 0);
        if (points.Count > LocationRules.MaxPointsPerBatch)
            throw new LocationValidationException(AppText.Get("Error.LocationBatchTooLarge", LocationRules.MaxPointsPerBatch));

        var now = DateTime.UtcNow;
        foreach (var point in points)
        {
            var error = LocationRules.ValidatePoint(point, now);
            if (error is not null)
                throw new LocationValidationException(AppText.Get("Error.LocationInvalidPoint", null, error));
        }

        var setting = await EnsureSettingAsync(device, ct);
        if (!setting.Enabled) return new LocationBatchResult(0, 0);

        var ordered = points
            .Select(p => new NormalizedPoint(p.ClientId.Trim(), p.Latitude, p.Longitude, p.AccuracyMeters,
                DateTime.SpecifyKind(p.RecordedUtc, DateTimeKind.Utc), p.SpeedMps, p.BatteryPercent, p.Charging,
                LocationRules.NormalizeSource(p.Source), p.IsMock))
            .OrderBy(p => p.RecordedUtc)
            .ToList();
        var clientIds = ordered.Select(p => p.ClientId).Distinct().ToList();
        var existing = await _db.LocationPoints.AsNoTracking()
            .Where(p => p.DeviceId == device.Id && clientIds.Contains(p.ClientId))
            .Select(p => p.ClientId)
            .ToListAsync(ct);
        var existingSet = existing.ToHashSet(StringComparer.Ordinal);

        var fresh = new List<NormalizedPoint>();
        var seen = new HashSet<string>(StringComparer.Ordinal);
        var duplicates = 0;
        foreach (var point in ordered)
        {
            if (existingSet.Contains(point.ClientId) || !seen.Add(point.ClientId))
            {
                duplicates++;
                continue;
            }
            fresh.Add(point);
        }
        if (fresh.Count == 0) return new LocationBatchResult(0, duplicates);

        var child = await _db.Children.AsNoTracking().FirstOrDefaultAsync(c => c.Id == device.ChildId && c.FamilyId == device.FamilyId, ct);
        var childName = child?.Name ?? "";
        var places = await _db.LocationPlaces.AsNoTracking()
            .Where(p => p.FamilyId == device.FamilyId && p.ChildId == device.ChildId && p.IsEnabled)
            .ToListAsync(ct);
        var placeIds = places.Select(p => p.Id).ToList();
        var states = await _db.LocationPlaceStates
            .Where(s => s.DeviceId == device.Id && placeIds.Contains(s.PlaceId))
            .ToDictionaryAsync(s => s.PlaceId, ct);

        var accepted = 0;
        foreach (var point in fresh)
        {
            var entity = new LocationPoint
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                ClientId = point.ClientId,
                Latitude = point.Latitude,
                Longitude = point.Longitude,
                AccuracyMeters = point.AccuracyMeters,
                SpeedMps = point.SpeedMps,
                BatteryPercent = point.BatteryPercent,
                Charging = point.Charging,
                Source = point.Source,
                IsMock = point.IsMock,
                RecordedUtc = point.RecordedUtc,
                ReceivedUtc = now
            };
            _db.LocationPoints.Add(entity);
            accepted++;

            var newer = setting.LastRecordedUtc is null || point.RecordedUtc >= setting.LastRecordedUtc;
            if (newer)
            {
                setting.LastLatitude = point.Latitude;
                setting.LastLongitude = point.Longitude;
                setting.LastAccuracyMeters = point.AccuracyMeters;
                setting.LastSpeedMps = point.SpeedMps;
                setting.LastBatteryPercent = point.BatteryPercent ?? setting.LastBatteryPercent;
                setting.LastCharging = point.Charging ?? setting.LastCharging;
                setting.LastSource = point.Source;
                setting.LastIsMock = point.IsMock;
                setting.LastRecordedUtc = point.RecordedUtc;
                setting.LastReceivedUtc = now;
            }

            await HandleBatteryAsync(device, childName, setting, point, newer, now, places, ct);

            if (point.IsMock)
            {
                if (setting.LastAlertedIssue != "mock")
                {
                    await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-mock",
                        new AlertContent("Alert.LocationMock.Title", "Alert.LocationMock.Detail", device.Name, childName),
                        null, ct);
                    setting.LastAlertedIssue = "mock";
                    setting.IsMock = true;
                }
            }
            else
            {
                if (setting.LastAlertedIssue == "mock")
                {
                    setting.LastAlertedIssue = null;
                    setting.IsMock = false;
                }
                await ProcessPlacesAsync(device, childName, places, states, point, newer, now, ct);
            }
        }

        setting.UpdatedUtc = now;
        try
        {
            await _db.SaveChangesAsync(ct);
        }
        catch (DbUpdateException)
        {
            // A concurrent upload may have inserted the same client ids. Treat them as duplicates.
            _db.ChangeTracker.Clear();
            var check = await EnsureSettingAsync(device, ct);
            check.UpdatedUtc = DateTime.UtcNow;
            await _db.SaveChangesAsync(ct);
            _logger.LogInformation("Location batch for device {DeviceId} collided with a concurrent upload", device.Id);
            _events.PublishLocationChanged(device.Id);
            return new LocationBatchResult(0, duplicates + fresh.Count);
        }
        _events.PublishLocationChanged(device.Id);
        _logger.LogInformation("Location batch for device {DeviceId}: {Accepted} accepted, {Duplicates} duplicates",
            device.Id, accepted, duplicates);
        return new LocationBatchResult(accepted, duplicates);
    }

    private sealed record NormalizedPoint(string ClientId, double Latitude, double Longitude, double AccuracyMeters,
        DateTime RecordedUtc, double? SpeedMps, int? BatteryPercent, bool? Charging, string Source, bool IsMock);

    private async Task HandleBatteryAsync(Device device, string childName, DeviceLocationSetting setting, NormalizedPoint point,
        bool newer, DateTime now, List<LocationPlace> places, CancellationToken ct)
    {
        if (!newer) return;
        if (point.BatteryPercent is not { } battery) return;
        if (point.Charging == true || battery > LocationRules.LowBatteryResetPercent)
        {
            setting.LowBatteryAlerted = false;
            return;
        }
        if (battery > LocationRules.LowBatteryPercent || setting.LowBatteryAlerted) return;
        if (LocationRules.IsLateForAlerts(point.RecordedUtc, now)) return;
        setting.LowBatteryAlerted = true;

        var placeName = places
            .Where(p => LocationRules.DistanceMeters(point.Latitude, point.Longitude, p.CenterLatitude, p.CenterLongitude) <= p.RadiusMeters)
            .OrderBy(p => LocationRules.DistanceMeters(point.Latitude, point.Longitude, p.CenterLatitude, p.CenterLongitude))
            .Select(p => p.Name)
            .FirstOrDefault();
        var content = placeName is null
            ? new AlertContent("Alert.LocationLowBattery.Title", "Alert.LocationLowBattery.Detail", device.Name, battery.ToString())
            : new AlertContent("Alert.LocationLowBattery.Title", "Alert.LocationLowBattery.DetailPlace", device.Name, battery.ToString(), placeName);
        await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-low-battery", content, null, ct);
    }

    private async Task ProcessPlacesAsync(Device device, string childName, List<LocationPlace> places,
        Dictionary<Guid, LocationPlaceState> states, NormalizedPoint point, bool newer, DateTime now, CancellationToken ct)
    {
        foreach (var place in places)
        {
            var state = states.GetValueOrDefault(place.Id);
            if (state is null)
            {
                state = new LocationPlaceState
                {
                    DeviceId = device.Id,
                    PlaceId = place.Id,
                    FamilyId = device.FamilyId,
                    Inside = false,
                    UpdatedUtc = now
                };
                states[place.Id] = state;
                _db.LocationPlaceStates.Add(state);
            }
            var distance = LocationRules.DistanceMeters(point.Latitude, point.Longitude, place.CenterLatitude, place.CenterLongitude);
            var result = LocationRules.EvaluatePlace(state.Inside, state.CandidateKind, state.CandidateCount,
                distance, point.AccuracyMeters, place.RadiusMeters);
            if (result.Ignored) continue;
            var applyState = newer || state.LastPointRecordedUtc is null;
            if (applyState)
            {
                if (!newer) state.Inside = result.Inside;
                else
                {
                    state.Inside = result.Inside;
                    state.CandidateKind = result.CandidateKind;
                    state.CandidateCount = result.CandidateCount;
                    state.LastPointRecordedUtc = point.RecordedUtc;
                    state.UpdatedUtc = now;
                }
            }
            if (result.Transition == PlaceTransition.None) continue;
            var transition = result.Transition == PlaceTransition.Arrived ? "arrived" : "left";
            var late = LocationRules.IsLateForAlerts(point.RecordedUtc, now);
            var alertWanted = transition == "arrived" ? place.AlertOnArrive : place.AlertOnLeave;
            var sendAlert = alertWanted && !late;
            var placeEvent = new LocationPlaceEvent
            {
                FamilyId = device.FamilyId,
                ChildId = device.ChildId,
                DeviceId = device.Id,
                PlaceId = place.Id,
                PlaceName = place.Name,
                Kind = transition,
                OccurredUtc = point.RecordedUtc,
                ReceivedUtc = now,
                AlertSent = sendAlert
            };
            _db.LocationPlaceEvents.Add(placeEvent);
            if (sendAlert)
            {
                var content = transition == "arrived"
                    ? new AlertContent("Alert.LocationArrived.Title", "Alert.LocationArrived.Detail", place.Name, childName, device.Name)
                    : new AlertContent("Alert.LocationLeft.Title", "Alert.LocationLeft.Detail", place.Name, childName, device.Name);
                await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id,
                    transition == "arrived" ? "location-arrived" : "location-left", content, null, ct);
            }
        }
    }

    public async Task ProcessStatusAsync(Device device, LocationStatusRequest request, CancellationToken ct = default)
    {
        if (device.Platform != DevicePlatform.Android)
            throw new LocationValidationException(AppText.Get("Error.LocationPhonesOnly"));
        var setting = await EnsureSettingAsync(device, ct);
        var now = DateTime.UtcNow;
        var child = await _db.Children.AsNoTracking().FirstOrDefaultAsync(c => c.Id == device.ChildId && c.FamilyId == device.FamilyId, ct);
        var childName = child?.Name ?? "";
        var state = LocationRules.NormalizePermissionState(request.PermissionState);
        var issue = !request.LocationEnabled ? "location-off" : state switch
        {
            "denied" => "denied",
            "background-missing" => "background-missing",
            "approximate" => "approximate",
            _ => null
        };
        var previous = setting.LastAlertedIssue;
        if (issue != previous)
        {
            if (issue is not null)
            {
                if (issue == "location-off")
                {
                    await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-off",
                        new AlertContent("Alert.LocationOff.Title", "Alert.LocationOff.Detail", device.Name, childName), null, ct);
                }
                else
                {
                    var detailKey = issue switch
                    {
                        "denied" => "Alert.LocationPermission.Denied.Detail",
                        "background-missing" => "Alert.LocationPermission.Background.Detail",
                        _ => "Alert.LocationPermission.Approximate.Detail"
                    };
                    await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-permission",
                        new AlertContent("Alert.LocationPermission.Title", detailKey, device.Name, childName), null, ct);
                    _db.ClientTamperEvents.Add(new ClientTamperEvent
                    {
                        FamilyId = device.FamilyId,
                        ChildId = device.ChildId,
                        DeviceId = device.Id,
                        Kind = "location-permission-changed",
                        Detail = issue,
                        OccurredUtc = request.OccurredUtc ?? now
                    });
                }
                setting.LastAlertedIssue = issue;
            }
            else
            {
                await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-restored",
                    new AlertContent("Alert.LocationRestored.Title", "Alert.LocationRestored.Detail", device.Name, childName), null, ct);
                setting.LastAlertedIssue = null;
            }
        }
        if (request.IsMock && !setting.IsMock)
        {
            await _alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "location-mock",
                new AlertContent("Alert.LocationMock.Title", "Alert.LocationMock.Detail", device.Name, childName), null, ct);
        }
        setting.IsMock = request.IsMock;
        setting.PermissionState = state;
        setting.LocationServiceEnabled = request.LocationEnabled;
        setting.StatusUtc = request.OccurredUtc ?? now;
        setting.UpdatedUtc = now;
        await _db.SaveChangesAsync(ct);
        _events.PublishLocationChanged(device.Id);
        _logger.LogInformation("Location status for device {DeviceId}: {State}, enabled={Enabled}, mock={Mock}",
            device.Id, state, request.LocationEnabled, request.IsMock);
    }

    public async Task<List<LocationPlace>> GetPlacesAsync(Guid familyId, Guid childId, CancellationToken ct = default) =>
        await _db.LocationPlaces.AsNoTracking()
            .Where(p => p.FamilyId == familyId && p.ChildId == childId)
            .OrderBy(p => p.Name)
            .ToListAsync(ct);

    public async Task<(string DarkUrl, string LightUrl)> GetMapStylesAsync(CancellationToken ct = default)
    {
        var settings = await _db.ServerSettings.AsNoTracking().FirstOrDefaultAsync(s => s.Id == 1, ct);
        var dark = string.IsNullOrWhiteSpace(settings?.LocationMapStyleDarkUrl) ? LocationMapDefaults.DarkStyleUrl : settings!.LocationMapStyleDarkUrl!.Trim();
        var light = string.IsNullOrWhiteSpace(settings?.LocationMapStyleLightUrl) ? LocationMapDefaults.LightStyleUrl : settings!.LocationMapStyleLightUrl!.Trim();
        return (dark, light);
    }

    public async Task SaveMapStylesAsync(string? darkUrl, string? lightUrl, CancellationToken ct = default)
    {
        static string? Clean(string? value, string fallback)
        {
            if (string.IsNullOrWhiteSpace(value)) return null;
            var trimmed = value.Trim();
            if (!Uri.TryCreate(trimmed, UriKind.Absolute, out var uri) || (uri.Scheme != Uri.UriSchemeHttps && uri.Scheme != Uri.UriSchemeHttp) || trimmed.Length > 500)
                throw new LocationException(AppText.Get("Error.LocationMapUrl"));
            return trimmed == fallback ? null : trimmed;
        }
        var settings = await _db.ServerSettings.FirstOrDefaultAsync(s => s.Id == 1, ct);
        if (settings is null)
        {
            settings = new ServerSettings { Id = 1 };
            _db.ServerSettings.Add(settings);
        }
        settings.LocationMapStyleDarkUrl = Clean(darkUrl, LocationMapDefaults.DarkStyleUrl);
        settings.LocationMapStyleLightUrl = Clean(lightUrl, LocationMapDefaults.LightStyleUrl);
        settings.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
    }

    public async Task<LocationPlace> SavePlaceAsync(Guid familyId, Guid childId, Guid? parentId, Guid? placeId,
        string name, string icon, double latitude, double longitude, int radiusMeters, bool alertOnArrive, bool alertOnLeave, CancellationToken ct = default)
    {
        var trimmed = (name ?? "").Trim();
        if (trimmed.Length == 0) throw new LocationException(AppText.Get("Error.LocationPlaceName"));
        if (trimmed.Length > 80) trimmed = trimmed[..80];
        var iconValue = (icon ?? "home").Trim().ToLowerInvariant();
        if (iconValue.Length == 0 || iconValue.Length > 24) iconValue = "home";
        if (!double.IsFinite(latitude) || latitude < -90 || latitude > 90) throw new LocationException(AppText.Get("Error.LocationPlacePosition"));
        if (!double.IsFinite(longitude) || longitude < -180 || longitude > 180) throw new LocationException(AppText.Get("Error.LocationPlacePosition"));
        var childExists = await _db.Children.AsNoTracking().AnyAsync(c => c.Id == childId && c.FamilyId == familyId, ct);
        if (!childExists) throw new LocationException(AppText.Get("Error.ChildNotFound"));
        LocationPlace place;
        if (placeId is { } id)
        {
            place = await _db.LocationPlaces.FirstOrDefaultAsync(p => p.Id == id && p.FamilyId == familyId && p.ChildId == childId, ct)
                ?? throw new LocationException(AppText.Get("Error.LocationPlaceNotFound"));
        }
        else
        {
            place = new LocationPlace { FamilyId = familyId, ChildId = childId, CreatedByParentId = parentId, CreatedUtc = DateTime.UtcNow };
            _db.LocationPlaces.Add(place);
        }
        place.Name = trimmed;
        place.Icon = iconValue;
        place.CenterLatitude = latitude;
        place.CenterLongitude = longitude;
        place.RadiusMeters = LocationRules.ClampRadius(radiusMeters);
        place.AlertOnArrive = alertOnArrive;
        place.AlertOnLeave = alertOnLeave;
        place.IsEnabled = true;
        place.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
        return place;
    }

    public async Task DeletePlaceAsync(Guid familyId, Guid childId, Guid placeId, CancellationToken ct = default)
    {
        var place = await _db.LocationPlaces.FirstOrDefaultAsync(p => p.Id == placeId && p.FamilyId == familyId && p.ChildId == childId, ct)
            ?? throw new LocationException(AppText.Get("Error.LocationPlaceNotFound"));
        _db.LocationPlaces.Remove(place);
        var states = await _db.LocationPlaceStates.Where(s => s.PlaceId == placeId && s.FamilyId == familyId).ToListAsync(ct);
        _db.LocationPlaceStates.RemoveRange(states);
        var events = await _db.LocationPlaceEvents.Where(e => e.PlaceId == placeId && e.FamilyId == familyId).ToListAsync(ct);
        _db.LocationPlaceEvents.RemoveRange(events);
        await _db.SaveChangesAsync(ct);
    }

    public async Task<List<LocationPoint>> GetPointsAsync(Guid familyId, Guid childId, Guid deviceId, DateTime fromUtc, DateTime toUtc, CancellationToken ct = default) =>
        await _db.LocationPoints.AsNoTracking()
            .Where(p => p.FamilyId == familyId && p.ChildId == childId && p.DeviceId == deviceId
                && p.RecordedUtc >= fromUtc && p.RecordedUtc < toUtc)
            .OrderBy(p => p.RecordedUtc)
            .ToListAsync(ct);

    public async Task<List<LocationPlaceEvent>> GetPlaceEventsAsync(Guid familyId, Guid childId, Guid deviceId, DateTime fromUtc, DateTime toUtc, CancellationToken ct = default) =>
        await _db.LocationPlaceEvents.AsNoTracking()
            .Where(e => e.FamilyId == familyId && e.ChildId == childId && e.DeviceId == deviceId
                && e.OccurredUtc >= fromUtc && e.OccurredUtc < toUtc)
            .OrderBy(e => e.OccurredUtc)
            .ToListAsync(ct);

    public async Task<List<LocationCommand>> GetCommandsAsync(Guid familyId, Guid childId, Guid deviceId, int take = 10, CancellationToken ct = default) =>
        await _db.LocationCommands.AsNoTracking()
            .Where(c => c.FamilyId == familyId && c.ChildId == childId && c.DeviceId == deviceId)
            .OrderByDescending(c => c.CreatedUtc)
            .Take(take)
            .ToListAsync(ct);

    public async Task<DateTime?> GetLiveUntilUtcAsync(Guid deviceId, DateTime? nowUtc = null, CancellationToken ct = default)
    {
        var now = nowUtc ?? DateTime.UtcNow;
        var start = await _db.LocationCommands.AsNoTracking()
            .Where(c => c.DeviceId == deviceId && c.Kind == LocationCommandKinds.StartLive
                && c.Status == LocationCommandStatus.Accepted && c.LiveUntilUtc != null && c.LiveUntilUtc > now)
            .OrderByDescending(c => c.AcceptedUtc)
            .FirstOrDefaultAsync(ct);
        if (start is null) return null;
        var stopped = await _db.LocationCommands.AsNoTracking()
            .AnyAsync(c => c.DeviceId == deviceId && c.Kind == LocationCommandKinds.StopLive
                && c.CreatedUtc >= (start.AcceptedUtc ?? start.CreatedUtc)
                && (c.Status == LocationCommandStatus.Accepted || c.Status == LocationCommandStatus.Answered), ct);
        return stopped ? null : start.LiveUntilUtc;
    }

    public async Task<LocationCommand> RequestCommandAsync(Guid familyId, Guid deviceId, Guid parentId, string parentName,
        string kind, CancellationToken ct = default)
    {
        if (!LocationCommandKinds.IsValid(kind)) throw new LocationException(AppText.Get("Error.LocationCommandUnknown"));
        var device = await _db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == familyId && !d.IsRevoked, ct)
            ?? throw new LocationException(AppText.Get("Error.DeviceNotFound"));
        if (device.Platform != DevicePlatform.Android)
            throw new LocationException(AppText.Get("Error.LocationPhonesOnly"));

        var now = DateTime.UtcNow;
        if (kind is LocationCommandKinds.LocateNow or LocationCommandKinds.StartLive or LocationCommandKinds.RingPhone)
        {
            var existing = await _db.LocationCommands
                .Where(c => c.DeviceId == device.Id && c.Kind == kind
                    && (c.Status == LocationCommandStatus.Pending || c.Status == LocationCommandStatus.Accepted)
                    && c.ExpiresUtc > now)
                .OrderByDescending(c => c.CreatedUtc)
                .FirstOrDefaultAsync(ct);
            if (existing is not null) return existing;
        }

        var command = new LocationCommand
        {
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            Kind = kind,
            Status = LocationCommandStatus.Pending,
            RequestedByParentId = parentId,
            RequestedByName = parentName ?? "",
            CreatedUtc = now,
            ExpiresUtc = now.Add(LocationRules.CommandExpiry(kind))
        };
        _db.LocationCommands.Add(command);
        await _db.SaveChangesAsync(ct);

        await SendCommandAsync(device, command, ct);
        _events.PublishLocationChanged(device.Id);
        _logger.LogInformation("Location command {Kind} {CommandId} for device {DeviceId} by {Parent}, expires {Expires:u}",
            kind, command.Id, device.Id, parentName, command.ExpiresUtc);
        return command;
    }

    private async Task SendCommandAsync(Device device, LocationCommand command, CancellationToken ct)
    {
        if (!_presence.IsOnline(device.Id)) return;
        var payload = new LocationCommandDto(command.Id, command.Kind, command.ExpiresUtc,
            command.Kind == LocationCommandKinds.StartLive ? LocationRules.LiveDurationSeconds
            : command.Kind == LocationCommandKinds.RingPhone ? LocationRules.RingDurationSeconds : null);
        try
        {
            await _hub.Clients.Group(DeviceGroups.Device(device.Id)).SendAsync(DeviceHubMethods.LocationCommand, payload, ct);
            command.SentUtc = DateTime.UtcNow;
            await _db.SaveChangesAsync(ct);
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Location command {CommandId} could not be sent to {DeviceId}", command.Id, device.Id);
        }
    }

    /// <summary>Returns only still-valid pending commands when a phone reconnects; expired ones are never sent late.</summary>
    public async Task<List<LocationCommand>> GetPendingOnConnectAsync(Device device, CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var pending = await _db.LocationCommands
            .Where(c => c.DeviceId == device.Id && c.Status == LocationCommandStatus.Pending && c.ExpiresUtc > now)
            .OrderBy(c => c.CreatedUtc)
            .Take(10)
            .ToListAsync(ct);
        foreach (var command in pending) command.SentUtc = now;
        if (pending.Count > 0) await _db.SaveChangesAsync(ct);
        return pending;
    }

    public static LocationCommandDto ToCommandDto(LocationCommand command) => new(command.Id, command.Kind, command.ExpiresUtc,
        command.Kind == LocationCommandKinds.StartLive ? LocationRules.LiveDurationSeconds
        : command.Kind == LocationCommandKinds.RingPhone ? LocationRules.RingDurationSeconds : null);

    public async Task ApplyCommandResultAsync(Guid deviceId, LocationCommandResultDto result, CancellationToken ct = default)
    {
        var command = await _db.LocationCommands.FirstOrDefaultAsync(c => c.Id == result.Id && c.DeviceId == deviceId, ct);
        if (command is null) return;
        if (!LocationCommandKinds.IsValid(result.Kind) || !string.Equals(command.Kind, result.Kind, StringComparison.Ordinal)) return;
        if (command.Status == LocationCommandStatus.Expired) return;
        var now = DateTime.UtcNow;
        var status = (result.Status ?? "").Trim().ToLowerInvariant();
        if (status is "accepted" or "started")
        {
            if (command.Status != LocationCommandStatus.Pending && command.Status != LocationCommandStatus.Accepted) return;
            command.Status = LocationCommandStatus.Accepted;
            command.AcceptedUtc ??= now;
            if (command.Kind == LocationCommandKinds.StartLive)
                command.LiveUntilUtc = now.AddSeconds(LocationRules.LiveDurationSeconds);
        }
        else if (status is "answered" or "ok" or "completed" or "done")
        {
            command.Status = LocationCommandStatus.Answered;
            command.CompletedUtc = now;
        }
        else if (status is "failed" or "error" or "denied")
        {
            command.Status = LocationCommandStatus.Failed;
            command.CompletedUtc = now;
        }
        else
        {
            return;
        }
        if (!string.IsNullOrWhiteSpace(result.Detail))
            command.ResultDetail = result.Detail.Length > 300 ? result.Detail[..300] : result.Detail;
        await _db.SaveChangesAsync(ct);
        _events.PublishLocationChanged(deviceId);
        _logger.LogInformation("Location command {CommandId} ({Kind}) reported {Status}", command.Id, command.Kind, command.Status);
    }

    public async Task<int> SweepCommandsAsync(DateTime? nowUtc = null, CancellationToken ct = default)
    {
        var now = nowUtc ?? DateTime.UtcNow;
        var expired = await _db.LocationCommands
            .Where(c => (c.Status == LocationCommandStatus.Pending || c.Status == LocationCommandStatus.Accepted)
                && c.ExpiresUtc <= now)
            .Take(200)
            .ToListAsync(ct);
        if (expired.Count == 0) return 0;
        foreach (var command in expired)
        {
            command.Status = LocationCommandStatus.Expired;
            command.CompletedUtc = now;
            command.ResultDetail ??= AppText.Get("Location.CommandExpired");
        }
        await _db.SaveChangesAsync(ct);
        foreach (var deviceId in expired.Select(c => c.DeviceId).Distinct())
            _events.PublishLocationChanged(deviceId);
        return expired.Count;
    }

    public async Task<int> DeleteHistoryAsync(Guid familyId, Guid? childId = null, CancellationToken ct = default)
    {
        var points = await _db.LocationPoints.Where(p => p.FamilyId == familyId && (childId == null || p.ChildId == childId)).ToListAsync(ct);
        var removed = points.Count;
        _db.LocationPoints.RemoveRange(points);
        var events = await _db.LocationPlaceEvents.Where(e => e.FamilyId == familyId && (childId == null || e.ChildId == childId)).ToListAsync(ct);
        _db.LocationPlaceEvents.RemoveRange(events);
        var deviceIds = await _db.Devices.AsNoTracking()
            .Where(d => d.FamilyId == familyId && (childId == null || d.ChildId == childId))
            .Select(d => d.Id).ToListAsync(ct);
        var states = await _db.LocationPlaceStates.Where(s => s.FamilyId == familyId && deviceIds.Contains(s.DeviceId)).ToListAsync(ct);
        _db.LocationPlaceStates.RemoveRange(states);
        var affected = await _db.DeviceLocationSettings.Where(s => s.FamilyId == familyId && (childId == null || s.ChildId == childId)).ToListAsync(ct);
        foreach (var setting in affected)
        {
            setting.LastLatitude = null;
            setting.LastLongitude = null;
            setting.LastAccuracyMeters = null;
            setting.LastSpeedMps = null;
            setting.LastBatteryPercent = null;
            setting.LastCharging = null;
            setting.LastSource = null;
            setting.LastIsMock = null;
            setting.LastRecordedUtc = null;
            setting.LastReceivedUtc = null;
            setting.LowBatteryAlerted = false;
            setting.UpdatedUtc = DateTime.UtcNow;
        }
        await _db.SaveChangesAsync(ct);
        foreach (var device in deviceIds)
            _events.PublishLocationChanged(device);
        return removed;
    }

    /// <summary>Removes all location rows for a deleted device.</summary>
    public async Task DeleteForDeviceAsync(Guid deviceId, CancellationToken ct = default)
    {
        var points = await _db.LocationPoints.Where(p => p.DeviceId == deviceId).ToListAsync(ct);
        _db.LocationPoints.RemoveRange(points);
        var events = await _db.LocationPlaceEvents.Where(e => e.DeviceId == deviceId).ToListAsync(ct);
        _db.LocationPlaceEvents.RemoveRange(events);
        var states = await _db.LocationPlaceStates.Where(s => s.DeviceId == deviceId).ToListAsync(ct);
        _db.LocationPlaceStates.RemoveRange(states);
        var commands = await _db.LocationCommands.Where(c => c.DeviceId == deviceId).ToListAsync(ct);
        _db.LocationCommands.RemoveRange(commands);
        var settings = await _db.DeviceLocationSettings.Where(s => s.DeviceId == deviceId).ToListAsync(ct);
        _db.DeviceLocationSettings.RemoveRange(settings);
        await _db.SaveChangesAsync(ct);
    }

    /// <summary>Removes all location rows for a deleted child (places too).</summary>
    public async Task DeleteForChildAsync(Guid familyId, Guid childId, CancellationToken ct = default)
    {
        var deviceIds = await _db.Devices.AsNoTracking()
            .Where(d => d.FamilyId == familyId && d.ChildId == childId)
            .Select(d => d.Id).ToListAsync(ct);
        var points = await _db.LocationPoints.Where(p => p.FamilyId == familyId && p.ChildId == childId).ToListAsync(ct);
        _db.LocationPoints.RemoveRange(points);
        var events = await _db.LocationPlaceEvents.Where(e => e.FamilyId == familyId && e.ChildId == childId).ToListAsync(ct);
        _db.LocationPlaceEvents.RemoveRange(events);
        var states = await _db.LocationPlaceStates.Where(s => s.FamilyId == familyId && deviceIds.Contains(s.DeviceId)).ToListAsync(ct);
        _db.LocationPlaceStates.RemoveRange(states);
        var commands = await _db.LocationCommands.Where(c => c.FamilyId == familyId && c.ChildId == childId).ToListAsync(ct);
        _db.LocationCommands.RemoveRange(commands);
        var settings = await _db.DeviceLocationSettings.Where(s => s.FamilyId == familyId && s.ChildId == childId).ToListAsync(ct);
        _db.DeviceLocationSettings.RemoveRange(settings);
        var places = await _db.LocationPlaces.Where(p => p.FamilyId == familyId && p.ChildId == childId).ToListAsync(ct);
        _db.LocationPlaces.RemoveRange(places);
        await _db.SaveChangesAsync(ct);
    }

    public async Task SaveHistoryDaysAsync(Guid familyId, int days, CancellationToken ct = default)
    {
        if (!LocationRules.AllowedHistoryDays.Contains(days))
            throw new LocationException(AppText.Get("Error.LocationRetention"));
        var settings = await _alerts.EnsureSettingsAsync(familyId, ct);
        settings.LocationHistoryDays = days;
        settings.UpdatedUtc = DateTime.UtcNow;
        await _db.SaveChangesAsync(ct);
    }

    public async Task<int> PurgeFamilyAsync(Guid familyId, DateTime nowUtc, CancellationToken ct = default)
    {
        var settings = await _db.FamilySettings.AsNoTracking().FirstOrDefaultAsync(s => s.FamilyId == familyId, ct);
        var days = settings?.LocationHistoryDays ?? 30;
        var removed = 0;
        if (days <= 0)
        {
            var points = await _db.LocationPoints.Where(p => p.FamilyId == familyId).ToListAsync(ct);
            var keepIds = points
                .GroupBy(p => p.DeviceId)
                .Select(g => g.OrderByDescending(p => p.RecordedUtc).First().Id)
                .ToHashSet();
            var drop = points.Where(p => !keepIds.Contains(p.Id)).ToList();
            _db.LocationPoints.RemoveRange(drop);
            removed += drop.Count;
            var events = await _db.LocationPlaceEvents.Where(e => e.FamilyId == familyId).ToListAsync(ct);
            _db.LocationPlaceEvents.RemoveRange(events);
            await _db.SaveChangesAsync(ct);
            return removed;
        }
        var cutoff = LocationRules.RetentionCutoff(days, nowUtc)!.Value;
        var oldPoints = await _db.LocationPoints.Where(p => p.FamilyId == familyId && p.RecordedUtc < cutoff).ToListAsync(ct);
        _db.LocationPoints.RemoveRange(oldPoints);
        removed += oldPoints.Count;
        var oldEvents = await _db.LocationPlaceEvents.Where(e => e.FamilyId == familyId && e.OccurredUtc < cutoff).ToListAsync(ct);
        _db.LocationPlaceEvents.RemoveRange(oldEvents);
        await _db.SaveChangesAsync(ct);
        return removed;
    }

    public async Task<int> PurgeAllAsync(DateTime? nowUtc = null, CancellationToken ct = default)
    {
        var now = nowUtc ?? DateTime.UtcNow;
        var familyIds = await _db.Families.AsNoTracking().Select(f => f.Id).ToListAsync(ct);
        var total = 0;
        foreach (var familyId in familyIds)
            total += await PurgeFamilyAsync(familyId, now, ct);
        return total;
    }

    public async Task<List<PlaceDistance>> NearestPlacesAsync(
        Guid familyId, Guid childId, double latitude, double longitude, CancellationToken ct = default)
    {
        var places = await GetPlacesAsync(familyId, childId, ct);
        return places
            .Select(p => new PlaceDistance(p, LocationRules.DistanceMeters(latitude, longitude, p.CenterLatitude, p.CenterLongitude)))
            .OrderBy(p => p.DistanceMeters)
            .ToList();
    }
}

public sealed record PlaceDistance(LocationPlace Place, double DistanceMeters)
{
    public bool Inside => DistanceMeters <= Place.RadiusMeters;
}

/// <summary>Purges old location points every ten minutes using each family's retention setting.</summary>
public sealed class LocationRetentionService : BackgroundService
{
    private readonly IServiceScopeFactory _scopes;
    private readonly ILogger<LocationRetentionService> _logger;

    public LocationRetentionService(IServiceScopeFactory scopes, ILogger<LocationRetentionService> logger)
    {
        _scopes = scopes;
        _logger = logger;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromMinutes(10));
        while (await timer.WaitForNextTickAsync(stoppingToken))
        {
            try
            {
                using var scope = _scopes.CreateScope();
                await scope.ServiceProvider.GetRequiredService<LocationService>().PurgeAllAsync(null, stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogWarning(ex, "Location retention purge failed");
            }
        }
    }
}

/// <summary>Marks unexpired location commands as expired once their deadline passes.</summary>
public sealed class LocationCommandSweeper : BackgroundService
{
    private readonly IServiceScopeFactory _scopes;
    private readonly ILogger<LocationCommandSweeper> _logger;

    public LocationCommandSweeper(IServiceScopeFactory scopes, ILogger<LocationCommandSweeper> logger)
    {
        _scopes = scopes;
        _logger = logger;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromSeconds(10));
        while (await timer.WaitForNextTickAsync(stoppingToken))
        {
            try
            {
                using var scope = _scopes.CreateScope();
                await scope.ServiceProvider.GetRequiredService<LocationService>().SweepCommandsAsync(null, stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogWarning(ex, "Location command sweep failed");
            }
        }
    }
}
