// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>One set of names and line icons for the device shapes, including the TV.</summary>
public static class DeviceFormView
{
    public static DeviceFormFactor Of(Device device) =>
        DeviceForm.Resolve(device.Platform, device.FormFactor, device.DetectedFormFactor, device.MetricsBatteryState);

    public static string CssClass(DeviceFormFactor form) => form.ToString().ToLowerInvariant();

    public static string LabelKey(DeviceFormFactor form) => form switch
    {
        DeviceFormFactor.Desktop => "Device.Icon.Desktop",
        DeviceFormFactor.Tablet => "Device.Icon.Tablet",
        DeviceFormFactor.Phone => "Device.Icon.Phone",
        DeviceFormFactor.Tv => "Device.Icon.Tv",
        _ => "Device.Icon.Laptop"
    };

    /// <summary>Path for a 24 by 24 outline icon.</summary>
    public static string IconPath(DeviceFormFactor form) => form switch
    {
        DeviceFormFactor.Desktop => "M3 4h18v12H3zM12 16v4M8 20.5h8",
        DeviceFormFactor.Tablet => "M6 3h12a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 18 21H6a1.5 1.5 0 0 1-1.500-1.500v-15A1.500 1.500 0 0 1 6 3zM10.500 18h3",
        DeviceFormFactor.Phone => "M9 2.500h6A1.500 1.500 0 0 1 16.500 4v16a1.500 1.500 0 0 1-1.500 1.500H9A1.500 1.500 0 0 1 7.500 20V4A1.500 1.500 0 0 1 9 2.500zM11 18.500h2",
        DeviceFormFactor.Tv => "M3 5h18v11H3zM8 20h8M12 16v4",
        _ => "M5 5h14v10H5zM5 15l-2.500 4h19L19 15"
    };
}
