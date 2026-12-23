// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

public static class DeviceDisplayName
{
    /// <summary>
    /// Collapses a leading word repeated by the maker/model pair, for example
    /// "Motorola Motorola Edge 20 Pro" becomes "Motorola Edge 20 Pro".
    /// </summary>
    public static string Clean(string? name)
    {
        var trimmed = name?.Trim() ?? "";
        if (trimmed.Length == 0) return trimmed;
        var parts = trimmed.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        var index = 0;
        while (index + 1 < parts.Length
               && string.Equals(parts[index], parts[index + 1], StringComparison.OrdinalIgnoreCase))
            index++;
        if (index == 0) return trimmed;
        return string.Join(" ", parts.Skip(index + 1).Prepend(parts[0]));
    }
}
