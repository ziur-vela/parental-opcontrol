// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Collections.Concurrent;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Configuration;
using OpControl.Parental.Contracts;

namespace OpControl.Parental.Server.Services.Luna;

/// <summary>
/// Staging-only simulated provider settings. The provider is available only when
/// Luna:AllowStagingProvider is true; production compose/.env files leave it unset.
/// </summary>
public sealed class LunaStagingOptions
{
    public const string AllowConfigurationKey = "Luna:AllowStagingProvider";
    public const string ReplyModeConfigurationKey = "Luna:StagingReplyMode";
    public const string TimeoutConfigurationKey = "Luna:StagingOperatorTimeoutSeconds";
    public const string OperatorTokenConfigurationKey = "Luna:StagingOperatorToken";

    public const string AutoMode = "auto";
    public const string OperatorMode = "operator";
    public const int DefaultOperatorTimeoutSeconds = 60;
    public const int ClientTimeoutBufferSeconds = 15;

    public bool AllowStagingProvider { get; init; }
    public string DefaultReplyMode { get; init; } = AutoMode;
    public int OperatorTimeoutSeconds { get; init; } = DefaultOperatorTimeoutSeconds;
    public string? OperatorToken { get; init; }

    public bool HasOperatorToken => !string.IsNullOrWhiteSpace(OperatorToken);

    public static LunaStagingOptions Disabled => new();

    public static LunaStagingOptions FromConfiguration(IConfiguration configuration)
    {
        var allow = configuration.GetValue<bool>(AllowConfigurationKey);
        var mode = ResolveReplyMode(configuration[ReplyModeConfigurationKey], AutoMode);
        var timeout = configuration.GetValue<int?>(TimeoutConfigurationKey) ?? DefaultOperatorTimeoutSeconds;
        timeout = Math.Clamp(timeout, 5, 600);
        return new LunaStagingOptions
        {
            AllowStagingProvider = allow,
            DefaultReplyMode = mode,
            OperatorTimeoutSeconds = timeout,
            OperatorToken = configuration[OperatorTokenConfigurationKey]?.Trim()
        };
    }

    public static string NormalizeReplyMode(string? mode) =>
        string.Equals(mode?.Trim(), OperatorMode, StringComparison.OrdinalIgnoreCase) ? OperatorMode : AutoMode;

    public static string ResolveReplyMode(string? perFamily, string? environmentDefault) =>
        string.IsNullOrWhiteSpace(perFamily)
            ? NormalizeReplyMode(environmentDefault)
            : NormalizeReplyMode(perFamily);

    public bool IsTokenValid(string? candidate)
    {
        if (!HasOperatorToken || string.IsNullOrWhiteSpace(candidate)) return false;
        var expected = Encoding.UTF8.GetBytes(OperatorToken!.Trim());
        var actual = Encoding.UTF8.GetBytes(candidate.Trim());
        return expected.Length == actual.Length && CryptographicOperations.FixedTimeEquals(expected, actual);
    }
}

public sealed record LunaStagingPendingMessage(
    Guid Id,
    Guid ChildId,
    string ChildName,
    Guid DeviceId,
    string DeviceName,
    string Text,
    DateTime ReceivedUtc);

/// <summary>In-memory pending queue for operator reply mode (singleton, staging only).</summary>
public sealed class LunaStagingOperator
{
    private sealed class Pending
    {
        public required LunaStagingPendingMessage Info { get; init; }
        public TaskCompletionSource<string?> Reply { get; } =
            new(TaskCreationOptions.RunContinuationsAsynchronously);
    }

    private readonly ConcurrentDictionary<Guid, Pending> _pending = new();
    private readonly ILogger<LunaStagingOperator>? _logger;

    public LunaStagingOperator(ILogger<LunaStagingOperator>? logger = null) => _logger = logger;

    public LunaStagingPendingMessage Enqueue(Guid childId, string childName, Guid deviceId, string deviceName, string text)
    {
        var info = new LunaStagingPendingMessage(Guid.NewGuid(), childId, childName ?? "", deviceId,
            deviceName ?? "", text, DateTime.UtcNow);
        _pending[info.Id] = new Pending { Info = info };
        _logger?.LogInformation("Luna staging pending message {Id} from child {ChildName} on {DeviceName}",
            info.Id, info.ChildName, info.DeviceName);
        return info;
    }

    public async Task<string?> WaitAsync(Guid id, TimeSpan timeout, CancellationToken ct)
    {
        if (!_pending.TryGetValue(id, out var entry)) return null;
        using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        timeoutCts.CancelAfter(timeout);
        try
        {
            return await entry.Reply.Task.WaitAsync(timeoutCts.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            _logger?.LogInformation("Luna staging pending message {Id} timed out waiting for an operator", id);
            return null;
        }
        finally
        {
            _pending.TryRemove(id, out _);
        }
    }

    public bool TryReply(Guid id, string text)
    {
        var value = (text ?? "").Trim();
        if (value.Length == 0) return false;
        if (!_pending.TryRemove(id, out var entry)) return false;
        _logger?.LogInformation("Luna staging operator replied to pending message {Id}", id);
        return entry.Reply.TrySetResult(value);
    }

    public IReadOnlyList<LunaStagingPendingMessage> List() =>
        _pending.Values.Select(p => p.Info).OrderBy(p => p.ReceivedUtc).ToList();
}

public static class LunaStagingOperatorAuth
{
    public static bool HasValidBearer(HttpContext context, LunaStagingOptions options)
    {
        if (!options.HasOperatorToken) return false;
        var header = context.Request.Headers.Authorization.ToString();
        if (!header.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase)) return false;
        return options.IsTokenValid(header["Bearer ".Length..]);
    }
}

public sealed class StagingStubModerator : ILunaModerator
{
    public const string UnsafeTrigger = "STAGING-UNSAFE";
    public const string AlertTrigger = "STAGING-ALERT";

    public Task<LunaModerationResult> ModerateAsync(string text, CancellationToken ct)
    {
        var value = text ?? "";
        if (value.Contains(UnsafeTrigger, StringComparison.OrdinalIgnoreCase))
        {
            return Task.FromResult(new LunaModerationResult(true, ["S11"],
                new Dictionary<string, double> { ["S11"] = 1.0 }));
        }
        if (value.Contains(AlertTrigger, StringComparison.OrdinalIgnoreCase))
        {
            return Task.FromResult(new LunaModerationResult(true, ["S12"],
                new Dictionary<string, double> { ["S12"] = 1.0 }));
        }
        return Task.FromResult(new LunaModerationResult(false, [], new Dictionary<string, double>()));
    }
}

public sealed class StagingStubChatProvider : ILunaChatProvider
{
    public const string ImageTrigger = "STAGING-IMAGE";
    public const string NoOperatorReplySuffix = " (no operator reply)";
    public const int ReplySnippetLength = 200;

    private readonly LunaStagingOptions _options;
    private readonly LunaStagingOperator _operator;

    public StagingStubChatProvider(LunaStagingOptions options, LunaStagingOperator operatorQueue)
    {
        _options = options;
        _operator = operatorQueue;
    }

    public string ProviderId => LunaChatProviders.Staging;

    public async Task<LunaChatResult> CompleteAsync(LunaProviderConfig config, LunaChatRequest request, CancellationToken ct)
    {
        var language = AppCulture.Normalize(request.Language);
        if (request.SystemPrompt == LunaPrompts.TitlePrompt)
            return new LunaChatResult(AppText.Get("Luna.Staging.Title", language), 0, 0);
        if (request.SystemPrompt.StartsWith(LunaPrompts.SummaryPrompt, StringComparison.Ordinal))
            return new LunaChatResult(AppText.Get("Luna.Staging.Summary", language), 0, 0);
        if (request.SystemPrompt.StartsWith(LunaPrompts.ProfilePrompt, StringComparison.Ordinal))
            return new LunaChatResult(AppText.Get("Luna.Staging.Profile", language), 0, 0);
        if (request.SystemPrompt.Contains("setup health check", StringComparison.Ordinal))
            return new LunaChatResult("OK", 0, 0);

        var message = request.Messages.LastOrDefault(m => m.Role == "user")?.Content ?? "";
        var snippet = message.Length <= ReplySnippetLength ? message : message[..ReplySnippetLength];
        var autoReply = AppText.Get("Luna.Staging.AutoReply", language, snippet);
        if (message.Contains(ImageTrigger, StringComparison.OrdinalIgnoreCase))
            autoReply += "\n\n[[bar 1/2]]";

        var mode = LunaStagingOptions.ResolveReplyMode(config.StagingReplyMode, _options.DefaultReplyMode);
        if (mode == LunaStagingOptions.OperatorMode && _options.AllowStagingProvider)
        {
            var pending = _operator.Enqueue(
                request.ChildId ?? Guid.Empty,
                request.ChildName ?? "",
                request.DeviceId ?? Guid.Empty,
                request.DeviceName ?? "",
                message);
            var reply = await _operator.WaitAsync(pending.Id,
                TimeSpan.FromSeconds(_options.OperatorTimeoutSeconds), ct).ConfigureAwait(false);
            if (!string.IsNullOrWhiteSpace(reply))
                return new LunaChatResult(reply, 0, 0);
            return new LunaChatResult(autoReply + NoOperatorReplySuffix, 0, 0);
        }
        return new LunaChatResult(autoReply, 0, 0);
    }
}

public static class LunaOperatorCli
{
    public static async Task<int> RunAsync(string[] args)
    {
        if (args.Length == 0 || args[0] is "help" or "--help" or "-h")
        {
            PrintUsage();
            return 0;
        }
        var token = Environment.GetEnvironmentVariable("Luna__StagingOperatorToken")
            ?? Environment.GetEnvironmentVariable("LUNA_OPERATOR_TOKEN") ?? "";
        var baseUrl = (Environment.GetEnvironmentVariable("LUNA_OPERATOR_URL") ?? "http://localhost:8080").TrimEnd('/');
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(30) };
        if (!string.IsNullOrWhiteSpace(token))
            http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", token);
        var command = args[0].Trim().ToLowerInvariant();
        try
        {
            if (command == "list")
            {
                var response = await http.GetAsync($"{baseUrl}/api/staging/luna/pending");
                var body = await response.Content.ReadAsStringAsync();
                if (!response.IsSuccessStatusCode)
                {
                    Console.Error.WriteLine($"Request failed: {(int)response.StatusCode} {body}");
                    return 1;
                }
                PrintPending(body);
                return 0;
            }
            if (command == "reply")
            {
                if (args.Length < 3)
                {
                    Console.Error.WriteLine("Usage: luna-operator reply <id> \"text\"");
                    return 2;
                }
                var id = args[1].Trim();
                var text = string.Join(" ", args.Skip(2));
                var response = await http.PostAsJsonAsync($"{baseUrl}/api/staging/luna/pending/{Uri.EscapeDataString(id)}/reply",
                    new { text });
                var body = await response.Content.ReadAsStringAsync();
                if (!response.IsSuccessStatusCode)
                {
                    Console.Error.WriteLine($"Request failed: {(int)response.StatusCode} {body}");
                    return 1;
                }
                Console.WriteLine(body);
                return 0;
            }
            PrintUsage();
            return 2;
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine(ex.Message);
            return 1;
        }
    }

    private static void PrintPending(string body)
    {
        using var document = JsonDocument.Parse(body);
        if (!document.RootElement.TryGetProperty("pending", out var pending) || pending.GetArrayLength() == 0)
        {
            Console.WriteLine("No pending messages.");
            return;
        }
        foreach (var item in pending.EnumerateArray())
        {
            var id = item.TryGetProperty("id", out var idNode) ? idNode.GetString() : "";
            var child = item.TryGetProperty("child", out var childNode) ? childNode.GetString() : "";
            var device = item.TryGetProperty("device", out var deviceNode) ? deviceNode.GetString() : "";
            var text = item.TryGetProperty("text", out var textNode) ? textNode.GetString() : "";
            var received = item.TryGetProperty("receivedUtc", out var receivedNode) ? receivedNode.GetString() : "";
            Console.WriteLine($"{id} | {received} | {child} / {device} | {text}");
        }
    }

    private static void PrintUsage()
    {
        Console.WriteLine("Usage:");
        Console.WriteLine("  luna-operator list");
        Console.WriteLine("  luna-operator reply <id> \"text\"");
        Console.WriteLine("Environment: Luna__StagingOperatorToken (required for the API), LUNA_OPERATOR_URL (default http://localhost:8080).");
    }
}
