// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

/// <summary>Old section URLs keep working after the School tab mapping.</summary>
public static class NavRedirects
{
    public static string? Resolve(string path, ParentPermissions permissions, bool isOwner)
    {
        var value = (path ?? "").TrimEnd('/').ToLowerInvariant();
        if (value.Length == 0) return null;
        bool Can(ParentPermissions bit) => isOwner || (permissions & bit) == bit;
        return value switch
        {
            "/schedule" => Can(ParentPermissions.SchedulesLimits) ? "/schedules"
                : Can(ParentPermissions.ViewReports) ? "/screen-time" : "/",
            "/permissions" => Can(ParentPermissions.WebsiteRules) ? "/websites"
                : Can(ParentPermissions.AppRules) ? "/apps" : "/",
            "/family" => Can(ParentPermissions.Luna) ? "/children"
                : Can(ParentPermissions.ManageDevices) ? "/devices" : "/",
            "/live" or "/live-view" => Can(ParentPermissions.RemoteView) ? "/remote" : "/",
            _ => null
        };
    }
}
