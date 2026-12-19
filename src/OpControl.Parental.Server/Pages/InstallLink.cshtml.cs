// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.Mvc.RazorPages;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Services;

namespace OpControl.Parental.Server.Pages;

public class InstallLinkModel : PageModel
{
    private readonly InstallService _installs;
    private readonly ReleaseCatalog _releases;

    public InstallLinkModel(InstallService installs, ReleaseCatalog releases)
    {
        _installs = installs;
        _releases = releases;
    }

    public string Token { get; private set; } = "";
    public InstallLinkStatusDto Status { get; private set; } = new("invalid", null, null, DateTime.MinValue);
    public bool IsPhone { get; private set; }
    public bool HasInstaller { get; private set; }
    public DevicePlatform Platform { get; private set; } = DevicePlatform.Windows;
    public bool HasApk { get; private set; }
    public string ServerUrl { get; private set; } = "";
    /// <summary>One-time enrollment code for a pending Android link (the Windows installer carries it in its file name instead).</summary>
    public string? AndroidCode { get; private set; }
    public string? ConnectUrl { get; private set; }

    public async Task OnGetAsync(string token)
    {
        Token = token;
        Status = await _installs.StatusAsync(token);
        var link = await _installs.FindAsync(token);
        Platform = link?.Platform ?? DevicePlatform.Windows;
        ServerUrl = _installs.BaseUrl;
        HasApk = _releases.CurrentApk() is not null;
        if (link is not null && Platform == DevicePlatform.Android && Status.Status == "pending")
        {
            AndroidCode = _installs.UnprotectCode(link);
            if (!string.IsNullOrWhiteSpace(AndroidCode))
                ConnectUrl = AndroidEnrollLink.Build(ServerUrl, AndroidCode);
        }
        var agent = Request.Headers.UserAgent.ToString();
        IsPhone = agent.Contains("Android", StringComparison.OrdinalIgnoreCase)
            || agent.Contains("iPhone", StringComparison.OrdinalIgnoreCase)
            || agent.Contains("iPad", StringComparison.OrdinalIgnoreCase)
            || agent.Contains("Mobile", StringComparison.OrdinalIgnoreCase);
        HasInstaller = _releases.Current()?.SetupPath is not null;
    }
}

/// <summary>Deep link that opens the Android app with the server and one-time code filled in.</summary>
public static class AndroidEnrollLink
{
    public const string Scheme = "opcontrolparental";

    public static string Build(string serverUrl, string code) =>
        $"{Scheme}://enroll?server={Uri.EscapeDataString(serverUrl)}&code={Uri.EscapeDataString(code)}";
}
