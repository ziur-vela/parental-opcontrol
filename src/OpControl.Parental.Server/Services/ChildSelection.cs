// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services;

/// <summary>Remembers the child picked in the header across pages and requests.</summary>
public static class ChildSelection
{
    public const string CookieName = "ocp.child";

    public static Guid? Requested(HttpContext? context) =>
        Guid.TryParse(context?.Request.Cookies[CookieName], out var id) ? id : null;

    public static async Task<Guid> ResolveAsync(ParentalDbContext db, Guid familyId, HttpContext? context,
        Guid? requested = null, CancellationToken ct = default)
    {
        var ids = await db.Children.AsNoTracking()
            .Where(c => c.FamilyId == familyId)
            .OrderBy(c => c.CreatedUtc)
            .Select(c => c.Id)
            .ToListAsync(ct);
        if (ids.Count == 0) return Guid.Empty;
        if (requested is { } wanted && ids.Contains(wanted)) return wanted;
        if (Requested(context) is { } saved && ids.Contains(saved)) return saved;
        return ids[0];
    }

    public static Guid? Requested(HttpContext? context, string? queryValue)
    {
        if (Guid.TryParse(queryValue, out var id)) return id;
        return Requested(context);
    }
}
