// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

/// <summary>Small decisions shared by Home and its tests.</summary>
public static class HomeActionRules
{
    public const int MinBonusMinutes = 1;
    public const int MaxBonusMinutes = 1440;

    public static int? ParseCustomBonus(string? text)
    {
        if (!int.TryParse((text ?? "").Trim(), out var minutes)) return null;
        return minutes is >= MinBonusMinutes and <= MaxBonusMinutes ? minutes : null;
    }

    public static string SelectionValue(bool allSelected, Guid deviceId) =>
        allSelected ? "all" : deviceId.ToString();

    public static Guid ResolveSelection(string? saved, IReadOnlyCollection<Guid> deviceIds, Guid fallbackDeviceId, out bool allSelected)
    {
        allSelected = false;
        if (string.Equals(saved, "all", StringComparison.OrdinalIgnoreCase))
        {
            allSelected = true;
            return fallbackDeviceId;
        }
        if (Guid.TryParse(saved, out var savedId) && deviceIds.Contains(savedId)) return savedId;
        return fallbackDeviceId;
    }

    /// <summary>
    /// A PIN unlock or PIN bonus frees one device from the child's lock, but not from a lock set on that device.
    /// </summary>
    public static bool DeviceBlocked(bool childLocked, bool deviceLocked, DateTime? pinUnlockUntilUtc,
        DateTime? pinBonusUntilUtc, DateTime nowUtc) =>
        deviceLocked || (childLocked && !(pinUnlockUntilUtc > nowUtc) && !(pinBonusUntilUtc > nowUtc));

    public static bool FocusAvailable(bool childHasAndroid, bool allSelected, DevicePlatform? selectedPlatform) =>
        childHasAndroid && (allSelected || selectedPlatform == DevicePlatform.Android);
}
