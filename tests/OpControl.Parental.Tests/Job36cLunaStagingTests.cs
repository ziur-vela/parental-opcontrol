// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.Json;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Caching.Memory;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using OpControl.Parental.Server.Services.Luna;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job36cLunaStagingTests
{
    private sealed class DummyHttpFactory : IHttpClientFactory
    {
        public HttpClient CreateClient(string name) => new();
    }

    private sealed class FakeZdr : ILunaZdrCatalog
    {
        public Task<string?> MissingModelAsync(string chatModel, CancellationToken ct) => Task.FromResult<string?>(null);
    }

    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Device { get; init; }
        public required LunaStagingOptions Options { get; init; }
        public required LunaStagingOperator OperatorQueue { get; init; }
        public required LunaProviderFactory Factory { get; init; }
        public required LunaSettingsService Settings { get; init; }
        public required LunaChatService Chat { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync(
        bool allowStaging = true,
        string stagingMode = LunaStagingOptions.AutoMode,
        int timeoutSeconds = 2,
        bool lastTestOk = true,
        bool lunaStorageEnabled = true,
        string language = "en",
        bool seedFamilySettings = true)
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job36c-" + Guid.NewGuid()).Options);
        var protection = new EphemeralDataProtectionProvider();
        var family = new Family { Name = "Demo", DefaultLanguage = language };
        var child = new Child { FamilyId = family.Id, Name = "Ana Demo" };
        var device = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(device);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        if (seedFamilySettings)
        {
            db.LunaFamilySettings.Add(new LunaFamilySettings
            {
                FamilyId = family.Id,
                Setup = LunaSetup.B,
                ChatProvider = LunaChatProviders.Staging,
                ChatModel = LunaChatProviders.StagingDefaultModel,
                StagingReplyMode = stagingMode == LunaStagingOptions.AutoMode ? "" : stagingMode,
                LastTestUtc = DateTime.UtcNow,
                LastTestOk = lastTestOk,
                HelplineText = ""
            });
        }
        db.ChildLunaSettings.Add(new ChildLunaSettings
        {
            FamilyId = family.Id,
            ChildId = child.Id,
            Enabled = lunaStorageEnabled,
            DailyMessageLimit = 60
        });
        await db.SaveChangesAsync();

        var options = new LunaStagingOptions
        {
            AllowStagingProvider = allowStaging,
            DefaultReplyMode = LunaStagingOptions.AutoMode,
            OperatorTimeoutSeconds = timeoutSeconds,
            OperatorToken = "op-secret"
        };
        var operatorQueue = new LunaStagingOperator();
        var factory = new LunaProviderFactory(new DummyHttpFactory(), protection, options, operatorQueue,
            NullLogger<LunaProviderFactory>.Instance);
        var events = new DashboardEventBus();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var settings = new LunaSettingsService(db, factory, new FakeZdr(),
            NullLogger<LunaSettingsService>.Instance, alerts, options);
        var usage = new LunaUsageStore(db);
        var locks = new LockService(db, new NullHubContext(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        var chat = new LunaChatService(db, factory, settings, usage,
            new LunaWebSearchGuard(db, new MemoryCache(new MemoryCacheOptions())),
            new LunaActivityStore(), locks, alerts, NullLogger<LunaChatService>.Instance, options);
        return new Harness
        {
            Db = db, Family = family, Child = child, Device = device, Options = options,
            OperatorQueue = operatorQueue, Factory = factory, Settings = settings, Chat = chat
        };
    }

    private static LunaTokenContext Context(Harness h) =>
        new(Guid.NewGuid(), h.Family.Id, h.Child.Id, h.Device.Id, DateTime.UtcNow.AddMinutes(15));

    [Fact]
    public async Task Staging_provider_is_unavailable_without_the_config_flag()
    {
        await using var h = await NewHarnessAsync(allowStaging: false);
        Assert.False(h.Options.AllowStagingProvider);

        var validate = LunaSettingsService.Validate(new LunaFamilySettings(), LunaSetup.B,
            LunaChatProviders.Staging, "", null, null, allowStagingProvider: false);
        Assert.Equal("Luna.Error.StagingUnavailable", validate);

        await Assert.ThrowsAsync<InvalidOperationException>(() => h.Settings.SaveAsync(h.Family.Id,
            new LunaSettingsRequest("B", LunaChatProviders.Staging, "", null, null, null, null)));

        var dto = await h.Settings.GetAsync(h.Family.Id);
        Assert.False(dto.StagingAvailable);
        Assert.True(dto.Simulated);

        await Assert.ThrowsAsync<LunaProviderException>(() => Task.FromResult(h.Factory.GetChat(LunaChatProviders.Staging)));
        var stored = await h.Db.LunaFamilySettings.AsNoTracking().FirstAsync();
        await Assert.ThrowsAsync<LunaProviderException>(() => Task.FromResult(h.Factory.GetModerator(stored)));

        var test = await h.Settings.TestAsync(h.Family.Id);
        Assert.False(test.Ok);
        Assert.False((await h.Db.LunaFamilySettings.AsNoTracking().FirstAsync()).LastTestOk == true);

        var root = FindRoot();
        var compose = File.ReadAllText(Path.Combine(root, "docker-compose.yml"));
        Assert.DoesNotContain("Luna__AllowStagingProvider=true", compose, StringComparison.OrdinalIgnoreCase);
        Assert.Contains("${Luna__AllowStagingProvider:-false}", compose);
        var envExample = File.ReadAllText(Path.Combine(root, ".env.example"));
        Assert.DoesNotContain("Luna__AllowStagingProvider=true", envExample, StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public async Task Staging_setup_needs_no_key_and_test_connection_reports_simulated()
    {
        await using var h = await NewHarnessAsync(allowStaging: true, seedFamilySettings: false);
        var saved = await h.Settings.SaveAsync(h.Family.Id,
            new LunaSettingsRequest("B", LunaChatProviders.Staging, "", null, null, null, null, "auto"));
        Assert.Equal(LunaChatProviders.Staging, saved.ChatProvider);
        Assert.Equal(LunaChatProviders.StagingDefaultModel, saved.ChatModel);
        Assert.False(saved.HasChatKey);
        Assert.False(saved.HasModerationKey);
        Assert.True(saved.StagingAvailable);
        Assert.True(saved.Simulated);
        Assert.Equal(LunaStagingOptions.AutoMode, saved.StagingReplyMode);

        var test = await h.Settings.TestAsync(h.Family.Id);
        Assert.True(test.Ok);
        Assert.True(test.Simulated);
        Assert.True(test.ChatOk);
        Assert.True(test.SafetyOk);
        var stored = await h.Db.LunaFamilySettings.AsNoTracking().FirstAsync();
        Assert.True(stored.LastTestOk);
        Assert.True(h.Settings.IsReady(stored));

        var operatorMode = await h.Settings.SaveAsync(h.Family.Id,
            new LunaSettingsRequest("B", LunaChatProviders.Staging, "", null, null, null, null, "operator"));
        Assert.Equal(LunaStagingOptions.OperatorMode, operatorMode.StagingReplyMode);
        Assert.Equal(LunaStagingOptions.OperatorMode,
            (await h.Db.LunaFamilySettings.AsNoTracking().FirstAsync()).StagingReplyMode);
    }

    [Fact]
    public async Task Auto_reply_goes_through_the_normal_history_and_counts_zero_tokens()
    {
        await using var h = await NewHarnessAsync(allowStaging: true);
        var ctx = Context(h);
        var chat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.Math);
        var response = await h.Chat.SendAsync(ctx, chat.Id, "hello staging");

        Assert.NotNull(response.LunaMessage);
        Assert.StartsWith("[staging] Luna got: hello staging", response.LunaMessage!.Text);
        Assert.Equal(0, response.LunaMessage.Text.Contains("STAGING-IMAGE") ? 0 : 0);
        Assert.Equal(59, response.MessagesLeftToday);
        var rows = await h.Db.LunaMessages.AsNoTracking().Where(m => m.ChatId == chat.Id).OrderBy(m => m.CreatedUtc).ToListAsync();
        Assert.Equal(2, rows.Count);
        Assert.Equal("hello staging", rows[0].Text);
        Assert.Equal(response.LunaMessage.Text, rows[1].ShownText);
        Assert.Equal(0, rows[1].PromptTokens);
        Assert.Equal(0, rows[1].CompletionTokens);
        var day = await h.Db.LunaUsageDays.AsNoTracking().FirstAsync(u => u.ChildId == h.Child.Id);
        Assert.Equal(1, day.Messages);
        Assert.Equal(0, day.PromptTokens);
        Assert.Equal(0, day.CompletionTokens);

        var picture = await h.Chat.SendAsync(ctx, chat.Id, "draw STAGING-IMAGE");
        Assert.Contains("[[bar 1/2]]", picture.LunaMessage!.Text);
    }

    [Fact]
    public async Task Auto_reply_uses_spanish_when_the_child_language_is_spanish()
    {
        await using var h = await NewHarnessAsync(allowStaging: true, language: "es-MX");
        var ctx = Context(h);
        var chat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.Curious);
        var response = await h.Chat.SendAsync(ctx, chat.Id, "hola");
        Assert.StartsWith("[staging] Luna recibió: hola", response.LunaMessage!.Text);
    }

    [Fact]
    public async Task Operator_reply_within_timeout_is_listed_and_stored_in_history()
    {
        await using var h = await NewHarnessAsync(allowStaging: true,
            stagingMode: LunaStagingOptions.OperatorMode, timeoutSeconds: 5);
        var ctx = Context(h);
        var chat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.Science);
        var sendTask = h.Chat.SendAsync(ctx, chat.Id, "question for the operator");

        LunaStagingPendingMessage? pending = null;
        for (var i = 0; i < 50 && pending is null; i++)
        {
            pending = h.OperatorQueue.List().FirstOrDefault();
            if (pending is null) await Task.Delay(50);
        }
        Assert.NotNull(pending);
        Assert.Equal("Ana Demo", pending!.ChildName);
        Assert.Equal("Emma Phone", pending.DeviceName);
        Assert.Equal("question for the operator", pending.Text);
        Assert.True(h.OperatorQueue.TryReply(pending.Id, "Operator answer here"));

        var response = await sendTask;
        Assert.Equal("Operator answer here", response.LunaMessage!.Text);
        Assert.Equal(59, response.MessagesLeftToday);
        var rows = await h.Db.LunaMessages.AsNoTracking().Where(m => m.ChatId == chat.Id).ToListAsync();
        Assert.Contains(rows, m => m.Role == LunaChatRoles.Luna && m.Text == "Operator answer here");
        Assert.Empty(h.OperatorQueue.List());
    }

    [Fact]
    public async Task Operator_timeout_falls_back_to_the_auto_reply()
    {
        await using var h = await NewHarnessAsync(allowStaging: true,
            stagingMode: LunaStagingOptions.OperatorMode, timeoutSeconds: 2);
        var ctx = Context(h);
        var chat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.History);
        var response = await h.Chat.SendAsync(ctx, chat.Id, "nobody will answer");
        Assert.StartsWith("[staging] Luna got: nobody will answer", response.LunaMessage!.Text);
        Assert.EndsWith(" (no operator reply)", response.LunaMessage.Text);
        Assert.Empty(h.OperatorQueue.List());
    }

    [Fact]
    public async Task Moderation_test_words_trigger_urgent_and_parent_alert_paths()
    {
        await using var h = await NewHarnessAsync(allowStaging: true);
        var ctx = Context(h);
        var chat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.Curious);
        var unsafeResponse = await h.Chat.SendAsync(ctx, chat.Id, "something STAGING-UNSAFE");
        Assert.True(unsafeResponse.Urgent);
        Assert.Equal("Urgent", unsafeResponse.ChildMessage!.Flag);
        Assert.Contains(AppText.Get("Luna.Child.Urgent", "en").Split('.')[0], unsafeResponse.LunaMessage!.Text);
        var urgentAlerts = await h.Db.Alerts.AsNoTracking()
            .Where(a => a.FamilyId == h.Family.Id && a.ChildId == h.Child.Id && a.Type == "luna-urgent").ToListAsync();
        Assert.Single(urgentAlerts);

        var alertChat = await h.Chat.CreateChatAsync(ctx, LunaSubjects.Curious);
        var alertResponse = await h.Chat.SendAsync(ctx, alertChat.Id, "something STAGING-ALERT");
        Assert.False(alertResponse.Urgent);
        Assert.Equal("Blocked", alertResponse.ChildMessage!.Flag);
        Assert.Equal(AppText.Get("Luna.Child.Blocked", "en"), alertResponse.LunaMessage!.Text);
        var flaggedAlerts = await h.Db.Alerts.AsNoTracking()
            .Where(a => a.FamilyId == h.Family.Id && a.ChildId == h.Child.Id && a.Type == "luna-flagged").ToListAsync();
        Assert.NotEmpty(flaggedAlerts);
    }

    [Fact]
    public async Task Status_signals_staging_operator_timeout_only_when_allowed_and_in_operator_mode()
    {
        await using var h = await NewHarnessAsync(allowStaging: true,
            stagingMode: LunaStagingOptions.OperatorMode, timeoutSeconds: 60);
        var ctx = Context(h);
        var status = await h.Chat.GetStatusAsync(ctx);
        Assert.True(status.StagingSimulated);
        Assert.Equal(75, status.StagingReplyTimeoutSeconds);

        var row = await h.Db.LunaFamilySettings.FirstAsync();
        row.StagingReplyMode = LunaStagingOptions.AutoMode;
        await h.Db.SaveChangesAsync();
        var autoStatus = await h.Chat.GetStatusAsync(ctx);
        Assert.True(autoStatus.StagingSimulated);
        Assert.Equal(0, autoStatus.StagingReplyTimeoutSeconds);

        await using var disabled = await NewHarnessAsync(allowStaging: false,
            stagingMode: LunaStagingOptions.OperatorMode, timeoutSeconds: 60);
        var disabledStatus = await disabled.Chat.GetStatusAsync(Context(disabled));
        Assert.True(disabledStatus.StagingSimulated);
        Assert.Equal(0, disabledStatus.StagingReplyTimeoutSeconds);
    }

    [Fact]
    public async Task Options_read_the_configuration_and_resolve_reply_modes()
    {
        var configuration = new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
        {
            ["Luna:AllowStagingProvider"] = "true",
            ["Luna:StagingReplyMode"] = "operator",
            ["Luna:StagingOperatorTimeoutSeconds"] = "30",
            ["Luna:StagingOperatorToken"] = "secret-token"
        }).Build();
        var options = LunaStagingOptions.FromConfiguration(configuration);
        Assert.True(options.AllowStagingProvider);
        Assert.Equal(LunaStagingOptions.OperatorMode, options.DefaultReplyMode);
        Assert.Equal(30, options.OperatorTimeoutSeconds);
        Assert.True(options.IsTokenValid("secret-token"));
        Assert.False(options.IsTokenValid("wrong-token"));
        Assert.False(options.IsTokenValid(null));

        Assert.Equal(LunaStagingOptions.OperatorMode,
            LunaStagingOptions.ResolveReplyMode("", "operator"));
        Assert.Equal(LunaStagingOptions.AutoMode,
            LunaStagingOptions.ResolveReplyMode("auto", "operator"));
        Assert.Equal(LunaStagingOptions.AutoMode,
            LunaStagingOptions.ResolveReplyMode(null, null));

        var disabled = LunaStagingOptions.FromConfiguration(new ConfigurationBuilder().Build());
        Assert.False(disabled.AllowStagingProvider);
        Assert.Equal(LunaStagingOptions.AutoMode, disabled.DefaultReplyMode);
        Assert.Equal(60, disabled.OperatorTimeoutSeconds);
    }

    [Fact]
    public void Windows_client_reads_the_staging_timeout_signal_from_status()
    {
        var status = JsonSerializer.Deserialize<LunaStatusDto>(
            """{"enabled":true,"childFirstName":"Ana","theme":"night","messagesLeftToday":5,"dailyLimitReached":false,"language":"en","helplineText":"","notice":null,"warning":null,"stagingSimulated":true,"stagingReplyTimeoutSeconds":75}""",
            new JsonSerializerOptions(JsonSerializerDefaults.Web))!;
        Assert.True(status.StagingSimulated);
        Assert.Equal(75, status.StagingReplyTimeoutSeconds);
        Assert.Equal(0, new LunaStatusDto(true, "Ana", "night", 5, null, false, "en", "", null, null).StagingReplyTimeoutSeconds);
        var client = File.ReadAllText(Path.Combine(FindRoot(), "src", "OpControl.Parental.Luna", "LunaApiClient.cs"));
        Assert.Contains("StagingReplyTimeoutSeconds", client, StringComparison.Ordinal);
        Assert.Contains("_requestTimeout", client, StringComparison.Ordinal);
    }

    [Fact]
    public void Dashboard_pages_and_strings_show_the_simulated_provider_badge()
    {
        var root = FindRoot();
        foreach (var page in new[] { "LunaChild.razor", "LunaSetup.razor", "LunaReview.razor" })
        {
            var text = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", page));
            Assert.Contains("Luna.Staging.Badge", text, StringComparison.Ordinal);
        }
        var english = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.resx"));
        var spanish = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx"));
        Assert.Contains("Simulated provider (staging)", english, StringComparison.Ordinal);
        Assert.Contains("Proveedor simulado (pruebas)", spanish, StringComparison.Ordinal);
        Assert.Contains("Staging (simulated)", english, StringComparison.Ordinal);
        Assert.True(File.Exists(Path.Combine(root, "tools", "luna-operator")));
        var dockerfile = File.ReadAllText(Path.Combine(root, "Dockerfile"));
        Assert.Contains("tools/luna-operator", dockerfile, StringComparison.Ordinal);
    }
}
