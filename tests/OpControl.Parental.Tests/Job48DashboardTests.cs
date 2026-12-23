// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job48DashboardTests
{
    private static string Root()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    [Theory]
    [InlineData("Motorola Motorola Edge 20 Pro", "Motorola Edge 20 Pro")]
    [InlineData("Motorola motorola Edge 20 Pro", "Motorola Edge 20 Pro")]
    [InlineData("Motorola Motorola Motorola Edge", "Motorola Edge")]
    [InlineData("Motorola Edge 20 Pro", "Motorola Edge 20 Pro")]
    [InlineData("ZIUR-X1-LAPTOP", "ZIUR-X1-LAPTOP")]
    [InlineData("  Emma Phone  ", "Emma Phone")]
    [InlineData("", "")]
    public void Device_name_does_not_repeat_the_duplicated_maker(string input, string expected) =>
        Assert.Equal(expected, DeviceDisplayName.Clean(input));

    [Fact]
    public void Dashboard_shows_the_real_temperature_gauge_with_source_and_honest_unavailable_text()
    {
        var root = Root();
        var razor = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.Contains("DeviceTemperaturePolicy.IsHot(metrics.ThermalStatus, tempCelsius, metrics.TemperatureSource)", razor);
        Assert.Contains("@TemperatureValue(tempCelsius)", razor);
        Assert.Contains("@TemperatureCaption(metrics.TemperatureSource, tempHot)", razor);
        Assert.Contains("Devices.TemperatureUnavailable", razor);
        Assert.Contains("Devices.TempSourceProcessor", razor);
        Assert.Contains("Devices.TempSourceSystem", razor);
        Assert.Contains("Devices.TempSourceBattery", razor);
        Assert.Contains("Devices.TempSourceDisk", razor);
        Assert.Contains("Devices.GpuUsage", razor);
        Assert.Contains("metrics.CpuPercent is { } cpuPercent", razor);
        Assert.Contains("DeviceDisplayName.Clean(device.Name)", razor);
        Assert.Contains("DeviceDisplayName.Clean(item.Name)", razor);
        Assert.Contains("device.Platform == DevicePlatform.Windows && _reduceMicrosoft.TryGetValue", razor);
        var temperatureBlockStart = razor.IndexOf("metrics.TemperatureCelsius is", StringComparison.Ordinal);
        var temperatureBlockEnd = razor.IndexOf("device-uptime", temperatureBlockStart, StringComparison.Ordinal);
        Assert.True(temperatureBlockStart > 0 && temperatureBlockEnd > temperatureBlockStart);
        var temperatureBlock = razor[temperatureBlockStart..temperatureBlockEnd];
        Assert.DoesNotContain("Common.ComingSoon", temperatureBlock);
        Assert.DoesNotContain("Percent=\"0\"", temperatureBlock);
        Assert.Contains("°C", razor);
    }

    [Fact]
    public void Temperature_and_gpu_dashboard_texts_exist_in_both_languages()
    {
        var root = Root();
        var en = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx"));
        var es = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx"));
        foreach (var key in new[]
                 {
                     "Devices.TempSourceProcessor", "Devices.TempSourceSystem", "Devices.TempSourceBattery",
                     "Devices.TempSourceDisk", "Devices.TemperatureUnavailable", "Devices.TemperatureHot",
                     "Devices.GpuUsage", "Devices.WarningTemperature", "Devices.WarningPeakCelsius",
                     "Devices.WarningPeakThermalStatus", "Alert.DeviceWarning.TemperatureDetail"
                 })
        {
            Assert.Contains($"name=\"{key}\"", en, StringComparison.Ordinal);
            Assert.Contains($"name=\"{key}\"", es, StringComparison.Ordinal);
        }
        Assert.Contains("<value>Processor</value>", en, StringComparison.Ordinal);
        Assert.Contains("<value>Procesador</value>", es, StringComparison.Ordinal);
        Assert.Contains("<value>Not available on this device</value>", en, StringComparison.Ordinal);
        Assert.Contains("<value>No disponible en este dispositivo</value>", es, StringComparison.Ordinal);
        Assert.Contains("<value>GPU use: {0}%</value>", en, StringComparison.Ordinal);
        Assert.Contains("<value>Uso de GPU: {0}%</value>", es, StringComparison.Ordinal);
    }

    [Fact]
    public void Razor_string_parameters_use_the_at_prefix()
    {
        var root = Root();
        var razor = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.DoesNotContain("Caption=\"_", razor, StringComparison.Ordinal);
        Assert.DoesNotContain("Label=\"_", razor, StringComparison.Ordinal);
    }
}
