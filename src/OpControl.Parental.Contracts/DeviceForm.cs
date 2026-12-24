// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

/// <summary>What the device looks like. Auto means nobody chose and it is worked out.</summary>
public enum DeviceFormFactor
{
    Auto = 0,
    Desktop = 1,
    Laptop = 2,
    Tablet = 3,
    Phone = 4
}

public static class DeviceForm
{
    /// <summary>The shapes a parent can pick for a platform.</summary>
    public static IReadOnlyList<DeviceFormFactor> Choices(DevicePlatform platform) =>
        platform == DevicePlatform.Android
            ? [DeviceFormFactor.Phone, DeviceFormFactor.Tablet]
            : [DeviceFormFactor.Desktop, DeviceFormFactor.Laptop, DeviceFormFactor.Tablet];

    public static bool Fits(DevicePlatform platform, DeviceFormFactor form) => Choices(platform).Contains(form);

    public static DevicePlatform PlatformFor(DeviceFormFactor form) =>
        form is DeviceFormFactor.Phone or DeviceFormFactor.Tablet ? DevicePlatform.Android : DevicePlatform.Windows;

    /// <summary>
    /// The parent's choice wins, then what the client reported, then a guess: Android is a phone and a computer
    /// without a battery is a desktop PC.
    /// </summary>
    public static DeviceFormFactor Resolve(DevicePlatform platform, DeviceFormFactor chosen, DeviceFormFactor detected,
        BatteryPowerState? battery)
    {
        if (Fits(platform, chosen)) return chosen;
        if (Fits(platform, detected)) return detected;
        if (platform == DevicePlatform.Android) return DeviceFormFactor.Phone;
        return battery == BatteryPowerState.NoBattery ? DeviceFormFactor.Desktop : DeviceFormFactor.Laptop;
    }

    public static DeviceFormFactor Parse(string? value) => value?.Trim().ToLowerInvariant() switch
    {
        "desktop" => DeviceFormFactor.Desktop,
        "laptop" => DeviceFormFactor.Laptop,
        "tablet" => DeviceFormFactor.Tablet,
        "phone" => DeviceFormFactor.Phone,
        _ => DeviceFormFactor.Auto
    };
}
