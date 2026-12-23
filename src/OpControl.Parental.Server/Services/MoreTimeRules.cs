// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Reflection;
using System.Text.Json;
using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services;

public sealed record MoreTimeRequest(Guid MessageId, Guid ChildId, Guid? DeviceId, DateTime CreatedUtc);

/// <summary>
/// Finds the newest unanswered "Can I have more time?" quick reply and matches it
/// against the exact EN and es-MX texts shipped in the child apps' localization files.
/// </summary>
public static class MoreTimeRules
{
    public const string QuickReplyKey = "Client.Messages.Quick.MoreTime";
    public static readonly TimeSpan MaxAge = TimeSpan.FromHours(2);

    private static readonly Lazy<IReadOnlyList<string>> Texts = new(LoadTexts);

    public static IReadOnlyList<string> QuickReplyTexts => Texts.Value;

    public static bool IsMoreTime(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return false;
        var value = text.Trim();
        foreach (var known in Texts.Value)
            if (string.Equals(value, known, StringComparison.OrdinalIgnoreCase))
                return true;
        return false;
    }

    public static MoreTimeRequest? FindRequest(IReadOnlyList<ChildMessageDto>? messages, DateTime nowUtc)
    {
        if (messages is null || messages.Count == 0) return null;
        var active = messages
            .Where(message => !message.Deleted)
            .OrderBy(message => message.CreatedUtc)
            .ToList();

        var lastChildIndex = -1;
        for (var index = active.Count - 1; index >= 0; index--)
        {
            if (active[index].Direction == MessageDirection.ChildToParent)
            {
                lastChildIndex = index;
                break;
            }
        }
        if (lastChildIndex < 0) return null;

        var request = active[lastChildIndex];
        if (!IsMoreTime(request.Text)) return null;
        if (nowUtc - request.CreatedUtc > MaxAge) return null;

        for (var index = lastChildIndex + 1; index < active.Count; index++)
            if (active[index].Direction == MessageDirection.ParentToChild)
                return null;

        return new MoreTimeRequest(request.Id, request.ChildId, request.DeviceId, request.CreatedUtc);
    }

    private static IReadOnlyList<string> LoadTexts()
    {
        var texts = new List<string>();
        var assembly = typeof(MoreTimeRules).Assembly;
        foreach (var language in new[] { "en", "es-MX" })
        {
            var value = ReadKey(assembly, $"OpControl.Parental.Server.QuickReply.{language}.json");
            if (!string.IsNullOrWhiteSpace(value) && !texts.Contains(value.Trim(), StringComparer.OrdinalIgnoreCase))
                texts.Add(value.Trim());
        }
        if (texts.Count == 0)
        {
            texts.Add("Can I have more time?");
            texts.Add("¿Puedo tener más tiempo?");
        }
        return texts;
    }

    private static string? ReadKey(Assembly assembly, string resourceName)
    {
        try
        {
            using var stream = assembly.GetManifestResourceStream(resourceName);
            if (stream is null) return null;
            using var document = JsonDocument.Parse(stream);
            return document.RootElement.TryGetProperty(QuickReplyKey, out var value)
                ? value.GetString()
                : null;
        }
        catch
        {
            return null;
        }
    }
}
