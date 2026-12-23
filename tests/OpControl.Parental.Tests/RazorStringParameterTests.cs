// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.RegularExpressions;
using Xunit;

namespace OpControl.Parental.Tests;

public class RazorStringParameterTests
{
    // Razor passes Param="_field" to a string parameter as literal text, so the
    // chat fell back to UTC. String parameters need Param="@_field".
    [Fact]
    public void Message_thread_time_zone_is_bound_to_the_field_not_literal_text()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "src", "OpControl.Parental.Server")))
            dir = dir.Parent;
        Assert.NotNull(dir);
        var root = Path.Combine(dir!.FullName, "src", "OpControl.Parental.Server", "Components");
        var bad = Directory.EnumerateFiles(root, "*.razor", SearchOption.AllDirectories)
            .Where(f => Regex.IsMatch(File.ReadAllText(f), "\\bTimeZoneId=\"_"))
            .Select(Path.GetFileName)
            .ToList();
        Assert.Empty(bad);
    }
}
