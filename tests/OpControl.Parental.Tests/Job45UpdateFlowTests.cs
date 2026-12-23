// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Xunit;

namespace OpControl.Parental.Tests;

public class Job45UpdateFlowTests
{
    private static string Root()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    [Fact]
    public void Devices_page_shows_update_detail_and_play_protect_help_exists_in_both_languages()
    {
        var root = Root();
        var devices = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Devices.razor"));
        Assert.Contains("_updateDetails", devices, StringComparison.Ordinal);
        Assert.Contains("updateDetail", devices, StringComparison.Ordinal);
        Assert.Contains("Update: {0}", File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx")), StringComparison.Ordinal);
        var en = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx"));
        var es = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx"));
        foreach (var key in new[] { "Downloads.AndroidPlayProtectHelp", "UpdateStatus.waiting" })
        {
            Assert.Contains($"name=\"{key}\"", en, StringComparison.Ordinal);
            Assert.Contains($"name=\"{key}\"", es, StringComparison.Ordinal);
        }
        Assert.Contains("Scan app", en, StringComparison.Ordinal);
        Assert.Contains("Analizar app", es, StringComparison.Ordinal);
        var downloads = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Downloads.razor"));
        Assert.Contains("Downloads.AndroidPlayProtectHelp", downloads, StringComparison.Ordinal);
        var updateService = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Services", "UpdateService.cs"));
        Assert.Contains("\"waiting\"", updateService, StringComparison.Ordinal);
    }
}
