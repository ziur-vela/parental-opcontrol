// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

public sealed class EnrollmentException(string message) : Exception(message);

public sealed class EnrollmentService
{
    private readonly ParentalDbContext _db;
    private readonly ILogger<EnrollmentService> _logger;

    public EnrollmentService(ParentalDbContext db, ILogger<EnrollmentService> logger)
    {
        _db = db;
        _logger = logger;
    }

    public async Task<(string Code, DateTime ExpiresUtc)> CreateCodeAsync(Guid familyId, Guid childId, Guid parentId, CancellationToken ct = default)
    {
        var childExists = await _db.Children.AnyAsync(c => c.Id == childId && c.FamilyId == familyId, ct);
        if (!childExists)
            throw new EnrollmentException(AppText.Get("Error.ChildNotFound"));

        var code = SecretToken.NewCode();
        var now = DateTime.UtcNow;
        _db.EnrollmentCodes.Add(new EnrollmentCode
        {
            FamilyId = familyId,
            ChildId = childId,
            CreatedByParentId = parentId,
            CodeHash = SecretToken.Hash(SecretToken.NormalizeCode(code)),
            CreatedUtc = now,
            ExpiresUtc = now.AddMinutes(15)
        });
        await _db.SaveChangesAsync(ct);
        return (code, now.AddMinutes(15));
    }

    public async Task<EnrollResponse> RedeemAsync(EnrollRequest request, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(request.Code))
            throw new EnrollmentException(AppText.Get("Error.EnrollmentCodeRequired"));
        if (string.IsNullOrWhiteSpace(request.DeviceName) || request.DeviceName.Length > 120)
            throw new EnrollmentException(AppText.Get("Error.DeviceNameRequired"));
        if (!Enum.IsDefined(request.Platform))
            throw new EnrollmentException(AppText.Get("Error.UnsupportedPlatform"));

        var normalized = SecretToken.NormalizeCode(request.Code);
        var hash = SecretToken.Hash(normalized);
        var now = DateTime.UtcNow;

        var code = await _db.EnrollmentCodes
            .FirstOrDefaultAsync(c => c.CodeHash == hash && c.UsedUtc == null && c.ExpiresUtc > now, ct)
            ?? throw new EnrollmentException(AppText.Get("Error.EnrollmentCodeInvalid"));

        var child = await _db.Children
            .FirstOrDefaultAsync(c => c.Id == code.ChildId && c.FamilyId == code.FamilyId, ct)
            ?? throw new EnrollmentException(AppText.Get("Error.ChildNotFoundShort"));

        var token = SecretToken.NewToken();
        var device = new Device
        {
            FamilyId = code.FamilyId,
            ChildId = code.ChildId,
            Name = request.DeviceName.Trim(),
            Platform = request.Platform,
            NotifyOffline = request.Platform == DevicePlatform.Android,
            OsVersion = request.OsVersion,
            TimeZoneId = TimeZoneResolver.ToIanaId(request.TimeZoneId),
            ReportedTimeZoneId = string.IsNullOrWhiteSpace(request.TimeZoneId) ? null : request.TimeZoneId!.Trim(),
            TimeZoneOverrideId = null,
            EnrolledUtc = now,
            LastSeenUtc = now,
            CredentialHash = SecretToken.Hash(token),
            CredentialIssuedUtc = now,
            CredentialExpiresUtc = now.AddDays(365)
        };

        code.UsedUtc = now;
        _db.Devices.Add(device);
        if (!string.IsNullOrWhiteSpace(request.OsAccountName))
        {
            _db.DeviceAccounts.Add(new DeviceAccount
            {
                FamilyId = code.FamilyId,
                DeviceId = device.Id,
                OsAccountName = request.OsAccountName!.Trim(),
                IsMonitored = true
            });
        }

        await _db.SaveChangesAsync(ct);

        var installLink = await _db.InstallLinks.FirstOrDefaultAsync(l => l.CodeHash == hash && l.UsedUtc == null, ct);
        if (installLink is not null)
        {
            installLink.UsedUtc = now;
            installLink.UsedDeviceId = device.Id;
            if (DeviceForm.Fits(device.Platform, installLink.FormFactor)) device.FormFactor = installLink.FormFactor;
            await _db.SaveChangesAsync(ct);
        }

        var lockState = await _db.LockStates.FirstOrDefaultAsync(s => s.ChildId == code.ChildId, ct);
        if (lockState is null)
        {
            lockState = new LockState { FamilyId = code.FamilyId, ChildId = code.ChildId, UpdatedUtc = DateTime.UtcNow };
            _db.LockStates.Add(lockState);
            await _db.SaveChangesAsync(ct);
        }
        var evaluated = LockEngine.Evaluate(new LockEngineInput(
            lockState.ManualLock, lockState.UnlockStartUtc, lockState.UnlockUntilUtc,
            lockState.BonusStartUtc, lockState.BonusUntilUtc, lockState.BonusMinutes,
            Array.Empty<ScheduleDto>(), null, DateTime.UtcNow, TimeZoneInfo.Utc));
        var state = new LockStateDto(
            lockState.ChildId, evaluated.IsLocked, lockState.ManualLock, lockState.UnlockUntilUtc,
            lockState.BonusUntilUtc, lockState.BonusMinutes, evaluated.EndsUtc, DateTime.UtcNow,
            LockService.LegacyReason(evaluated), evaluated.ScheduleName, evaluated.TimeUntilLockSeconds,
            evaluated.TimeUntilLockKind, evaluated.TimeUntilLockIsUsage, evaluated.NextLockAtUtc,
            evaluated.NextScheduleLockUtc, evaluated.NextScheduleName, evaluated.ActiveOverride,
            evaluated.ActiveOverrideStartUtc, evaluated.ActiveOverrideEndUtc, evaluated.LimitRemainingSeconds,
            evaluated.LimitMinutes, evaluated.UnlockedUntilUtc, evaluated.HasPill);

        _logger.LogInformation("Device {DeviceId} enrolled for child {ChildId} in family {FamilyId}", device.Id, child.Id, child.FamilyId);

        return new EnrollResponse(device.Id, device.ChildId, device.Name, token, device.CredentialExpiresUtc!.Value, state);
    }
}
