// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Contracts;

public enum LunaSetup
{
    A = 0,
    B = 1
}

public enum LunaMessageFlag
{
    None = 0,
    Blocked = 1,
    ReplyBlocked = 2,
    Urgent = 3,
    Declined = 4,
    TopicFlagged = 5
}

public enum LunaMoreRequestStatus
{
    Pending = 0,
    Granted = 1,
    Dismissed = 2
}

public static class LunaSubjects
{
    public const string Math = "math";
    public const string Science = "science";
    public const string History = "history";
    public const string Dictionary = "dictionary";
    public const string Languages = "languages";
    public const string Curious = "curious";

    /// <summary>Game Ask Luna chats shown to parents. Not a home subject tile.</summary>
    public const string Games = "games";

    public static readonly string[] All = [Math, Science, History, Dictionary, Languages, Curious];

    public static bool IsValid(string? subject) =>
        !string.IsNullOrWhiteSpace(subject) && All.Contains(subject.Trim().ToLowerInvariant());

    public static string Normalize(string subject) => subject.Trim().ToLowerInvariant();
}

public static class LunaThemes
{
    public const string Night = "night";
    public const string Gray = "gray";

    public static bool IsValid(string? theme) =>
        string.Equals(theme, Night, StringComparison.OrdinalIgnoreCase)
        || string.Equals(theme, Gray, StringComparison.OrdinalIgnoreCase);

    public static string Normalize(string? theme) =>
        string.Equals(theme, Gray, StringComparison.OrdinalIgnoreCase) ? Gray : Night;

    public static string Toggle(string? theme) => Normalize(theme) == Gray ? Night : Gray;
}

public static class LunaChatRoles
{
    public const string Child = "child";
    public const string Luna = "luna";
}

public static class LunaChatProviders
{
    public const string OpenAi = "openai";
    public const string Anthropic = "anthropic";
    public const string Gemini = "gemini";
    public const string DeepSeek = "deepseek";
    public const string OpenRouter = "openrouter";
    public const string Staging = "staging-stub";
    public const string StagingDefaultModel = "staging-simulated";

    public static readonly string[] All = [OpenAi, Anthropic, Gemini, DeepSeek, OpenRouter];

    public static bool IsValid(string? provider) =>
        !string.IsNullOrWhiteSpace(provider) && All.Contains(provider.Trim().ToLowerInvariant());

    public static bool IsStaging(string? provider) =>
        string.Equals(provider?.Trim(), Staging, StringComparison.OrdinalIgnoreCase);

    public static string Normalize(string provider) => provider.Trim().ToLowerInvariant();
}

public static class LunaRemovePlaceholder
{
    public const string Text = "[a message was removed by the safety filter]";
}

public sealed record LunaSettingsDto(
    string Setup,
    string ChatProvider,
    string ChatModel,
    bool HasChatKey,
    string? ChatKeyLast4,
    bool HasModerationKey,
    string? ModerationKeyLast4,
    DateTime? LastTestUtc,
    bool? LastTestOk,
    string? LastTestError,
    int? MonthlyTokenCap,
    string HelplineText,
    bool Simulated = false,
    bool StagingAvailable = false,
    string StagingReplyMode = "auto",
    int StagingOperatorTimeoutSeconds = 60);

public sealed record LunaSettingsRequest(
    string Setup,
    string ChatProvider,
    string ChatModel,
    string? ChatKey,
    string? ModerationKey,
    int? MonthlyTokenCap,
    string? HelplineText,
    string? StagingReplyMode = null);

public sealed record LunaTestResult(bool Ok, string? Error, bool ChatOk = false, bool SafetyOk = false, bool ZdrOk = false, bool Simulated = false);

public sealed record ChildLunaDto(
    Guid ChildId,
    bool Enabled,
    Guid? EnabledByParentId,
    DateTime? EnabledUtc,
    DateTime? UnderThirteenAcknowledgedUtc,
    int DailyMessageLimit,
    string? ExtraInstructions,
    string Theme,
    bool SetupValid,
    bool RequiresUnderThirteenAcknowledgement,
    int MessagesLeftToday,
    int ExtraAllowedToday,
    int MonthlyPromptTokens,
    int MonthlyCompletionTokens,
    int? MonthlyTokenCap,
    decimal ApproxCostUsd,
    bool WebSearchEnabled = false,
    bool WebSearchAvailable = true,
    bool GamesEnabled = true,
    LunaGamesSummaryDto? GamesThisWeek = null,
    bool AssistantEnabled = false);

public sealed record ChildLunaRequest(
    bool Enabled,
    int? DailyMessageLimit,
    string? ExtraInstructions,
    bool UnderThirteenAcknowledged,
    bool WebSearchEnabled = false,
    bool GamesEnabled = true,
    bool? AssistantEnabled = null);

public sealed record LunaStatusDto(
    bool Enabled,
    string ChildFirstName,
    string Theme,
    int MessagesLeftToday,
    DateTime? CooldownUntilUtc,
    bool DailyLimitReached,
    string Language,
    string HelplineText,
    string? Notice,
    string? Warning,
    Guid? ChildId = null,
    bool GamesEnabled = true,
    bool StagingSimulated = false,
    int StagingReplyTimeoutSeconds = 0);

public sealed record LunaChatDto(
    Guid Id,
    string Subject,
    string Title,
    bool TitleSetByChild,
    bool HiddenByChild,
    DateTime CreatedUtc,
    DateTime LastMessageUtc);

/// <summary>A page Luna cited while answering. Only sources that passed the child's filters are sent.</summary>
public sealed record LunaSourceDto(string Url, string Title, string Site);

public sealed record LunaActivityDto(string State);

public sealed record LunaChildMessageDto(
    Guid Id,
    Guid ChatId,
    string Role,
    string Text,
    DateTime CreatedUtc,
    string Flag,
    IReadOnlyList<LunaSourceDto>? Sources = null);

public sealed record LunaParentMessageDto(
    Guid Id,
    Guid ChatId,
    string Role,
    string Text,
    string ShownText,
    DateTime CreatedUtc,
    string Flag,
    string? FlagCategories,
    string? FlagScores,
    DateTime? ReviewedUtc,
    Guid? ReviewedByParentId,
    bool MarkedFine,
    int PromptTokens,
    int CompletionTokens,
    string? WebQuery = null,
    IReadOnlyList<LunaSourceDto>? WebSources = null);

public sealed record LunaParentChatDto(
    LunaChatDto Chat,
    IReadOnlyList<LunaParentMessageDto> Messages);

public sealed record LunaMessageResponse(
    Guid ChatId,
    LunaChildMessageDto ChildMessage,
    LunaChildMessageDto? LunaMessage,
    int MessagesLeftToday,
    bool LimitReached,
    bool Cooldown,
    bool Urgent,
    string? Notice,
    string? Warning);

public sealed record LunaCreateChatRequest(string Subject);

public sealed record LunaUpdateChatRequest(string? Title, bool? Hidden);

public sealed record LunaMessageRequest(string Text);

public sealed record LunaThemeRequest(string Theme);

public sealed record LunaGrantExtraRequest(int Amount);

public sealed record LunaReviewRequest(bool MarkedFine);

public sealed record LunaProfileDto(Guid ChildId, string Text, DateTime UpdatedUtc, string? UpdatedBy);

public sealed record LunaProfileRequest(string Text);

public sealed record LunaMoreRequestDto(
    Guid Id,
    Guid ChildId,
    DateTime CreatedUtc,
    string Status,
    int? GrantedAmount,
    Guid? HandledBy);

public sealed record LunaUsageDto(
    int PromptTokens,
    int CompletionTokens,
    int TotalTokens,
    decimal ApproxCostUsd,
    int? MonthlyTokenCap,
    bool CapReached,
    int WebSearches = 0,
    decimal WebSearchCostUsd = 0m);

public sealed record LunaGameResultRequest(
    string Game,
    string Mode,
    string Level,
    string Result,
    int Score,
    int DurationSeconds);

public sealed record LunaGameResultDto(
    Guid Id,
    string Game,
    string Mode,
    string Level,
    string Result,
    int Score,
    int DurationSeconds,
    DateTime CreatedUtc);

public sealed record LunaGamesSummaryDto(
    int Played,
    int Wins,
    int Losses,
    int Draws,
    int Minutes);

public sealed record LunaGameAskRequest(string Text, string Game, string StateSummary, Guid? ChatId = null);

public sealed record LunaGameAskResponse(string Text, bool Refused, string? Notice, Guid? ChatId = null);

public sealed record LunaStagingReplyRequest(string? Text);
