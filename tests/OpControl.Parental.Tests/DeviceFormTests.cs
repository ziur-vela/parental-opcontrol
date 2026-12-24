// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using Xunit;

namespace OpControl.Parental.Tests;

public class DeviceFormTests
{
    [Theory]
    [InlineData(DevicePlatform.Windows, DeviceFormFactor.Auto, DeviceFormFactor.Auto, BatteryPowerState.NoBattery, DeviceFormFactor.Desktop)]
    [InlineData(DevicePlatform.Windows, DeviceFormFactor.Auto, DeviceFormFactor.Auto, BatteryPowerState.OnBattery, DeviceFormFactor.Laptop)]
    [InlineData(DevicePlatform.Windows, DeviceFormFactor.Auto, DeviceFormFactor.Auto, null, DeviceFormFactor.Laptop)]
    [InlineData(DevicePlatform.Windows, DeviceFormFactor.Laptop, DeviceFormFactor.Auto, BatteryPowerState.NoBattery, DeviceFormFactor.Laptop)]
    [InlineData(DevicePlatform.Windows, DeviceFormFactor.Phone, DeviceFormFactor.Auto, null, DeviceFormFactor.Laptop)]
    [InlineData(DevicePlatform.Android, DeviceFormFactor.Auto, DeviceFormFactor.Auto, BatteryPowerState.OnBattery, DeviceFormFactor.Phone)]
    [InlineData(DevicePlatform.Android, DeviceFormFactor.Auto, DeviceFormFactor.Tablet, null, DeviceFormFactor.Tablet)]
    [InlineData(DevicePlatform.Android, DeviceFormFactor.Phone, DeviceFormFactor.Tablet, null, DeviceFormFactor.Phone)]
    [InlineData(DevicePlatform.Android, DeviceFormFactor.Desktop, DeviceFormFactor.Auto, null, DeviceFormFactor.Phone)]
    public void Choice_wins_then_detection_then_a_sensible_guess(DevicePlatform platform, DeviceFormFactor chosen,
        DeviceFormFactor detected, BatteryPowerState? battery, DeviceFormFactor expected) =>
        Assert.Equal(expected, DeviceForm.Resolve(platform, chosen, detected, battery));

    [Fact]
    public void Client_values_are_parsed_and_unknown_ones_ignored()
    {
        Assert.Equal(DeviceFormFactor.Tablet, DeviceForm.Parse(" Tablet "));
        Assert.Equal(DeviceFormFactor.Auto, DeviceForm.Parse("fridge"));
        Assert.Equal(DeviceFormFactor.Auto, DeviceForm.Parse(null));
        Assert.Equal(DevicePlatform.Android, DeviceForm.PlatformFor(DeviceFormFactor.Tablet));
        Assert.Equal(DevicePlatform.Windows, DeviceForm.PlatformFor(DeviceFormFactor.Desktop));
    }
}
