// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System;
using System.IO;
using System.Linq;
using Xunit;

namespace OpControl.Parental.Tests;

public class HeadlessUiCollectionGuardTests
{
    /// <summary>
    /// Headless Avalonia sessions share one in-process app. A test class that starts one outside the
    /// "Headless UI" collection runs in parallel with the others and causes cross-thread failures and hangs.
    /// </summary>
    [Fact]
    public void Every_headless_ui_test_file_is_in_the_shared_collection()
    {
        var dir = Path.Combine(FindRoot(), "tests", "OpControl.Parental.Tests");
        var offenders = Directory.EnumerateFiles(dir, "*.cs")
            .Where(path => !path.EndsWith("UiHarness.cs", StringComparison.Ordinal))
            .Where(path => !Path.GetFileName(path).Equals(nameof(HeadlessUiCollectionGuardTests) + ".cs", StringComparison.Ordinal))
            .Where(path => File.ReadAllText(path).Contains("HeadlessUnitTestSession", StringComparison.Ordinal))
            .Where(path => !File.ReadAllText(path).Contains("[Collection(HeadlessUiCollection.Name)]", StringComparison.Ordinal))
            .Select(Path.GetFileName)
            .ToList();
        Assert.Empty(offenders);
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }
}
