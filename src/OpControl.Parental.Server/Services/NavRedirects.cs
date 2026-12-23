// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

/// <summary>Old section URLs keep working after the dedicated Schedule, Permissions and Activity tabs.</summary>
public static class NavRedirects
{
    public static string? Resolve(string path, ParentPermissions permissions, bool isOwner)
    {
        var value = (path ?? "").TrimEnd('/').ToLowerInvariant();
        if (value.Length == 0) return null;
        bool Can(ParentPermissions bit) => isOwner || (permissions & bit) == bit;
        return value switch
        {
            "/schedule" => Can(ParentPermissions.SchedulesLimits) ? "/schedule"
                : Can(ParentPermissions.ViewReports) ? "/activity" : "/",
            "/schedules" => Can(ParentPermissions.SchedulesLimits) ? "/schedule"
                : Can(ParentPermissions.ViewReports) ? "/activity" : "/",
            "/screen-time" => Can(ParentPermissions.ViewReports) ? "/activity?view=screen-time" : "/",
            "/alerts" => Can(ParentPermissions.ViewReports) ? "/activity?filter=alerts" : "/",
            "/permissions" => Can(ParentPermissions.WebsiteRules) || Can(ParentPermissions.AppRules) ? "/permissions" : "/",
            "/family" => Can(ParentPermissions.Luna) ? "/children"
                : Can(ParentPermissions.ManageDevices) ? "/devices" : "/",
            "/live" or "/live-view" => Can(ParentPermissions.RemoteView) ? "/remote" : "/",
            _ => null
        };
    }

    /// <summary>Appends the original query string to a redirect target that may already have one.</summary>
    public static string AppendQuery(string target, string? queryString)
    {
        var query = (queryString ?? "").TrimStart('?');
        if (query.Length == 0) return target;
        return target.Contains('?') ? target + "&" + query : target + "?" + query;
    }
}
