// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Collections.Concurrent;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

public sealed record ChildChatRow(Guid Id, string Name, int Unread);

public sealed record MoreTimeCard(
    Guid MessageId,
    Guid ChildId,
    Guid? DeviceId,
    string? DeviceName,
    DateTime CreatedUtc);

public sealed record MoreTimeAnswerResult(
    Guid RequestMessageId,
    Guid ChildId,
    int? Minutes,
    Guid? DeviceId,
    string? DeviceName,
    bool AppliedToAllDevices,
    ChildMessageDto SentMessage);

public sealed class MoreTimeAnswerGate
{
    private readonly ConcurrentDictionary<Guid, byte> _inFlight = new();

    public bool TryEnter(Guid messageId) => _inFlight.TryAdd(messageId, 0);

    public void Exit(Guid messageId) => _inFlight.TryRemove(messageId, out _);
}

/// <summary>Rules for the panel's read state; a hidden tab or another child must never mark read.</summary>
public static class QuickChatReadPolicy
{
    public static bool CanMarkRead(bool panelOpen, Guid selectedChildId, Guid messageChildId, bool documentVisible) =>
        panelOpen && documentVisible && selectedChildId != Guid.Empty && selectedChildId == messageChildId;
}

public sealed class QuickChatService
{
    private readonly ParentalDbContext _db;
    private readonly MessageService _messages;
    private readonly LockService _locks;
    private readonly MoreTimeAnswerGate _gate;
    private readonly ILogger<QuickChatService> _logger;

    public QuickChatService(ParentalDbContext db, MessageService messages, LockService locks,
        MoreTimeAnswerGate gate, ILogger<QuickChatService>? logger = null)
    {
        _db = db;
        _messages = messages;
        _locks = locks;
        _gate = gate;
        _logger = logger ?? NullLogger<QuickChatService>.Instance;
    }

    public async Task<List<ChildChatRow>> GetChildrenAsync(Guid familyId, CancellationToken ct = default)
    {
        var children = await _db.Children.AsNoTracking()
            .Where(c => c.FamilyId == familyId)
            .OrderBy(c => c.CreatedUtc)
            .Select(c => new { c.Id, c.Name })
            .ToListAsync(ct);
        var counts = await _db.ChildMessages.AsNoTracking()
            .Where(m => m.FamilyId == familyId && m.Direction == MessageDirection.ChildToParent
                && m.ParentReadUtc == null && m.DeletedUtc == null)
            .GroupBy(m => m.ChildId)
            .Select(g => new { ChildId = g.Key, Count = g.Count() })
            .ToDictionaryAsync(row => row.ChildId, row => row.Count, ct);
        return children
            .Select(child => new ChildChatRow(child.Id, child.Name, counts.GetValueOrDefault(child.Id)))
            .ToList();
    }

    public async Task<MoreTimeCard?> GetMoreTimeCardAsync(Guid familyId, Guid childId,
        IReadOnlyList<ChildMessageDto> messages, DateTime? nowUtc = null, CancellationToken ct = default)
    {
        var request = MoreTimeRules.FindRequest(messages, nowUtc ?? DateTime.UtcNow);
        if (request is null) return null;
        string? deviceName = null;
        if (request.DeviceId is { } deviceId)
        {
            deviceName = await _db.Devices.AsNoTracking()
                .Where(d => d.Id == deviceId && d.FamilyId == familyId && d.ChildId == childId && !d.IsRevoked)
                .Select(d => d.Name)
                .FirstOrDefaultAsync(ct);
        }
        return new MoreTimeCard(request.MessageId, request.ChildId, request.DeviceId, deviceName, request.CreatedUtc);
    }

    public async Task<MoreTimeAnswerResult> AnswerMoreTimeAsync(FamilyAccess access, Guid childId,
        Guid messageId, int? minutes, CancellationToken ct = default)
    {
        access.Require(ParentPermissions.Messaging);
        if (minutes is not null)
            access.Require(ParentPermissions.LockUnlockBonus);
        if (!_gate.TryEnter(messageId))
            throw new InvalidOperationException(AppText.Get("Error.MoreTimeAlreadyAnswered"));
        try
        {
            var request = await _db.ChildMessages.AsNoTracking()
                .FirstOrDefaultAsync(m => m.Id == messageId && m.FamilyId == access.FamilyId
                    && m.ChildId == childId && m.DeletedUtc == null, ct)
                ?? throw new InvalidOperationException(AppText.Get("Error.MoreTimeAlreadyAnswered"));
            if (request.Direction != MessageDirection.ChildToParent || !MoreTimeRules.IsMoreTime(request.Text))
                throw new InvalidOperationException(AppText.Get("Error.MoreTimeAlreadyAnswered"));
            var now = DateTime.UtcNow;
            if (now - request.CreatedUtc > MoreTimeRules.MaxAge)
                throw new InvalidOperationException(AppText.Get("Error.MoreTimeAlreadyAnswered"));
            var answered = await _db.ChildMessages.AsNoTracking()
                .AnyAsync(m => m.FamilyId == access.FamilyId && m.ChildId == childId
                    && m.Direction == MessageDirection.ParentToChild && m.DeletedUtc == null
                    && m.CreatedUtc > request.CreatedUtc, ct);
            if (answered)
                throw new InvalidOperationException(AppText.Get("Error.MoreTimeAlreadyAnswered"));

            Device? targetDevice = null;
            if (request.DeviceId is { } deviceId)
            {
                targetDevice = await _db.Devices
                    .FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == access.FamilyId
                        && d.ChildId == childId && !d.IsRevoked, ct);
            }
            var language = await ResolveLanguageAsync(access.FamilyId, targetDevice, ct);

            if (minutes is { } requestedMinutes)
            {
                var bonusMinutes = Math.Clamp(requestedMinutes, 1, 1440);
                if (targetDevice is not null)
                    await _locks.ApplyDashboardDeviceBonusAsync(targetDevice, access.ParentId, bonusMinutes, ct);
                else
                    await _locks.ApplyAsync(access.FamilyId, childId, access.ParentId, LockAction.Bonus, bonusMinutes, ct);
                var text = AppText.Get("QuickChat.Message.MoreTime", language, bonusMinutes);
                var sent = await _messages.SendFromParentAsync(access.FamilyId, access.ParentId, childId,
                    new ParentMessageRequest(text, null, false, false, null), ct);
                _logger.LogInformation("Quick chat more-time answer {Minutes} min for child {ChildId} on device {DeviceId}",
                    bonusMinutes, childId, targetDevice?.Id);
                return new MoreTimeAnswerResult(messageId, childId, bonusMinutes, targetDevice?.Id,
                    targetDevice?.Name, targetDevice is null, sent);
            }

            var notNowText = AppText.Get("QuickChat.Message.NotNow", language);
            var notNowSent = await _messages.SendFromParentAsync(access.FamilyId, access.ParentId, childId,
                new ParentMessageRequest(notNowText, null, false, false, null), ct);
            return new MoreTimeAnswerResult(messageId, childId, null, targetDevice?.Id,
                targetDevice?.Name, false, notNowSent);
        }
        finally
        {
            _gate.Exit(messageId);
        }
    }

    private async Task<string> ResolveLanguageAsync(Guid familyId, Device? device, CancellationToken ct)
    {
        if (!string.IsNullOrWhiteSpace(device?.ClientLanguage))
            return AppCulture.Normalize(device.ClientLanguage);
        var familyLanguage = await _db.Families.AsNoTracking()
            .Where(f => f.Id == familyId)
            .Select(f => f.DefaultLanguage)
            .FirstOrDefaultAsync(ct);
        return string.IsNullOrWhiteSpace(familyLanguage)
            ? AppCulture.Normalize(System.Globalization.CultureInfo.CurrentCulture.Name)
            : AppCulture.Normalize(familyLanguage);
    }
}
