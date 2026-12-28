// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Security.Claims;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Auth;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;

namespace OpControl.Parental.Server.Hubs;

[Authorize(AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName)]
public sealed class ParentalHub : Hub
{
    private readonly ParentalDbContext _db;
    private readonly DevicePresenceService _presence;
    private readonly LockService _locks;
    private readonly MessageService _messages;
    private readonly DeviceMetricsService _metrics;
    private readonly DeviceMetricsFocusService _focus;
    private readonly DevicePowerService _power;
    private readonly LocationService _location;
    private readonly TvConfigService _tvConfig;
    private readonly ILogger<ParentalHub> _logger;

    public ParentalHub(ParentalDbContext db, DevicePresenceService presence, LockService locks, MessageService messages,
        DeviceMetricsService metrics, DeviceMetricsFocusService focus, DevicePowerService power, LocationService location,
        TvConfigService tvConfig, ILogger<ParentalHub> logger)
    {
        _db = db;
        _presence = presence;
        _locks = locks;
        _messages = messages;
        _metrics = metrics;
        _focus = focus;
        _power = power;
        _location = location;
        _tvConfig = tvConfig;
        _logger = logger;
    }

    public override async Task OnConnectedAsync()
    {
        var device = await CurrentDeviceAsync();
        if (device is null)
        {
            Context.Abort();
            return;
        }

        await Groups.AddToGroupAsync(Context.ConnectionId, DeviceGroups.Device(device.Id));
        await Groups.AddToGroupAsync(Context.ConnectionId, DeviceGroups.Child(device.ChildId));
        await _presence.ConnectedAsync(device);
        await _focus.SendCurrentAsync(device.Id);

        var state = await _locks.GetDeviceStateForDeviceAsync(device);
        await Clients.Caller.SendAsync(DeviceHubMethods.DeviceStateChanged, state);
        var tvConfig = await _tvConfig.GetForDeviceAsync(device);
        if (tvConfig is not null)
            await Clients.Caller.SendAsync(DeviceHubMethods.TvConfigChanged, tvConfig);

        foreach (var message in await _messages.GetPendingForDeviceAsync(device, 100, Context.ConnectionAborted))
            await Clients.Caller.SendAsync(DeviceHubMethods.MessageReceived, message, Context.ConnectionAborted);

        foreach (var command in await _location.GetPendingOnConnectAsync(device, Context.ConnectionAborted))
            await Clients.Caller.SendAsync(DeviceHubMethods.LocationCommand, LocationService.ToCommandDto(command), Context.ConnectionAborted);

        _logger.LogInformation("Device {DeviceId} ({DeviceName}) connected on {ConnectionId}", device.Id, device.Name, Context.ConnectionId);
        await base.OnConnectedAsync();
    }

    public override async Task OnDisconnectedAsync(Exception? exception)
    {
        var device = await CurrentDeviceAsync();
        if (device is not null)
        {
            await _presence.DisconnectedAsync(device);
            _logger.LogInformation("Device {DeviceId} disconnected from {ConnectionId}", device.Id, Context.ConnectionId);
        }

        await base.OnDisconnectedAsync(exception);
    }

    public async Task Heartbeat(DateTime utc, string? timeZoneId, string? clientVersion)
    {
        // A device that a parent removed loses its live connection at the next heartbeat.
        if (await CurrentDeviceAsync() is not { } device)
        {
            Context.Abort();
            return;
        }
        await _presence.HeartbeatAsync(device.Id, utc, timeZoneId, clientVersion);
    }

    public async Task ReportMetrics(DeviceMetricsDto metrics)
    {
        var value = Context.User?.FindFirstValue(ParentalClaims.DeviceId);
        if (Guid.TryParse(value, out var deviceId))
            await _metrics.RecordAsync(deviceId, metrics, Context.ConnectionAborted);
    }

    public async Task ReportPowerResult(DevicePowerResultDto result)
    {
        var value = Context.User?.FindFirstValue(ParentalClaims.DeviceId);
        if (Guid.TryParse(value, out var deviceId))
            await _power.ApplyResultAsync(deviceId, result, Context.ConnectionAborted);
    }

    public async Task ReportLocationCommandResult(LocationCommandResultDto result)
    {
        var value = Context.User?.FindFirstValue(ParentalClaims.DeviceId);
        if (Guid.TryParse(value, out var deviceId))
            await _location.ApplyCommandResultAsync(deviceId, result, Context.ConnectionAborted);
    }

    private async Task<Device?> CurrentDeviceAsync()
    {
        var value = Context.User?.FindFirstValue(ParentalClaims.DeviceId);
        if (!Guid.TryParse(value, out var deviceId))
            return null;
        var device = await _db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && !d.IsRevoked);
        if (device is null) return null;
        var active = await _db.Families.AsNoTracking().AnyAsync(f => f.Id == device.FamilyId && f.Status == FamilyStatus.Active);
        return active ? device : null;
    }
}
