// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Xml.Linq;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job43RemoteViewTests
{
    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static string ReadString(string resource, string key)
    {
        var path = Path.Combine(FindRoot(), "src", "OpControl.Parental.Server", "Resources", resource);
        var document = XDocument.Load(path);
        return document.Root!.Elements("data")
            .First(e => (string)e.Attribute("name")! == key)
            .Element("value")?.Value ?? "";
    }

    [Fact]
    public void Camera_consent_is_version_2_with_phone_clause()
    {
        Assert.Equal(2, CameraConsentService.CurrentVersion);
        var english = ReadString("AppStrings.resx", "Consent.Text");
        var spanish = ReadString("AppStrings.es-MX.resx", "Consent.Text");
        Assert.Contains("(v2)", english);
        Assert.Contains("green camera indicator", english);
        Assert.Contains("phone is locked or asleep", english);
        Assert.Contains("(v2)", spanish);
        Assert.Contains("indicador verde", spanish);
        Assert.Contains("bloquea", spanish);
    }

    [Fact]
    public void Remote_page_mentions_phone_indicator_and_protected_screens_in_both_languages()
    {
        Assert.Contains("green camera indicator", ReadString("AppStrings.resx", "Remote.Subtitle"));
        Assert.Contains("indicador verde", ReadString("AppStrings.es-MX.resx", "Remote.Subtitle"));
        Assert.False(string.IsNullOrWhiteSpace(ReadString("AppStrings.resx", "Remote.CameraFront")));
        Assert.False(string.IsNullOrWhiteSpace(ReadString("AppStrings.resx", "Remote.CameraBack")));
        Assert.False(string.IsNullOrWhiteSpace(ReadString("AppStrings.es-MX.resx", "Remote.CameraFront")));
        Assert.False(string.IsNullOrWhiteSpace(ReadString("AppStrings.es-MX.resx", "Remote.CameraBack")));
    }

    [Fact]
    public void Remote_session_contract_has_optional_camera_facing()
    {
        var sessionId = Guid.NewGuid();
        var request = new RemoteSessionRequest(sessionId, Guid.NewGuid(), Guid.NewGuid(), RemoteSessionKind.Camera);
        Assert.Null(request.CameraFacing);
        var back = request with { CameraFacing = "back" };
        Assert.Equal("back", back.CameraFacing);
    }

    [Fact]
    public void Remote_page_script_sends_consent_version_and_facing()
    {
        var script = File.ReadAllText(Path.Combine(FindRoot(), "src", "OpControl.Parental.Server", "wwwroot", "js", "remote.js"));
        Assert.Contains("consentVersion", script);
        Assert.Contains("facing: facing || 'front'", script);
        Assert.DoesNotContain("version: 1", script);
    }
}
