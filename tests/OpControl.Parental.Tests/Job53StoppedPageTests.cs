// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Xunit;

namespace OpControl.Parental.Tests;

public class Job53StoppedPageTests
{
    private static string Server(params string[] parts)
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        var root = directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
        return File.ReadAllText(Path.Combine([root, "src", "OpControl.Parental.Server", .. parts]));
    }

    [Fact]
    public void Home_lists_do_not_use_times_or_names_as_identities()
    {
        // Two devices in different time zones start Bedtime at the same instant. Two equal keys stop the whole page.
        var home = Server("Components", "Pages", "Home.razor");
        Assert.DoesNotContain("@key=\"row.", home);
        Assert.Contains(".DistinctBy(row => (row.WhenUtc, row.Text))", home);
        Assert.DoesNotContain("@key=\"@($\"{ev.WhenUtc", Server("Components", "Pages", "Schedule.razor"));
    }

    [Fact]
    public void A_stopped_page_says_so_and_loads_again()
    {
        var app = Server("Components", "App.razor");
        Assert.Contains("id=\"blazor-error-ui\"", app);
        Assert.Contains("location.reload()", app);
    }
}
