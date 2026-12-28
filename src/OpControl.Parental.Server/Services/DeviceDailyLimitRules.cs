// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>TV devices can keep their own daily limit, separate from the shared one.</summary>
public static class DeviceDailyLimitRules
{
    public static bool IsTv(Device device) => DeviceFormView.Of(device) == DeviceFormFactor.Tv;

    public static bool UsesOwn(Device device) => IsTv(device) && device.UsesOwnDailyLimit;
}
