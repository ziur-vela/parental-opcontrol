// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;

namespace OpControl.Parental.Server.Services.Luna;

/// <summary>
/// Single source of truth for "the Luna setup is ready to be used".
/// A setup is ready when the last test passed and the selected provider has the
/// credentials its setup requires. The staging simulated provider needs no key
/// and is ready whenever the staging flag is enabled.
/// </summary>
public static class LunaReadiness
{
    public static bool IsReady(LunaFamilySettings? settings, bool allowStagingProvider)
    {
        if (settings is null || settings.LastTestOk != true) return false;
        return IsValid(settings.Setup, settings.ChatProvider, settings.ChatModel,
            !string.IsNullOrWhiteSpace(settings.ChatKeyProtected),
            !string.IsNullOrWhiteSpace(settings.ModerationKeyProtected),
            allowStagingProvider);
    }

    public static bool IsReady(LunaSettingsDto settings) =>
        settings.LastTestOk == true && IsValid(
            settings.Setup == "A" ? LunaSetup.A : LunaSetup.B,
            settings.ChatProvider,
            settings.ChatModel,
            settings.HasChatKey,
            settings.HasModerationKey,
            settings.StagingAvailable);

    public static bool IsValid(LunaSetup setup, string? chatProvider, string? chatModel,
        bool hasChatKey, bool hasModerationKey, bool allowStagingProvider)
    {
        var provider = (chatProvider ?? "").Trim();
        if (LunaChatProviders.IsStaging(provider))
            return allowStagingProvider;
        if (string.IsNullOrWhiteSpace(chatModel)) return false;
        if (!hasChatKey) return false;
        if (setup == LunaSetup.A)
            return string.Equals(provider, LunaChatProviders.OpenRouter, StringComparison.OrdinalIgnoreCase);
        if (string.Equals(provider, LunaChatProviders.OpenRouter, StringComparison.OrdinalIgnoreCase)) return false;
        if (!LunaChatProviders.All.Any(p => string.Equals(p, provider, StringComparison.OrdinalIgnoreCase))) return false;
        if (string.Equals(provider, LunaChatProviders.OpenAi, StringComparison.OrdinalIgnoreCase)) return true;
        return hasModerationKey;
    }
}
