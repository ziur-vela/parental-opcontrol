// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Caching.Memory;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using OpControl.Parental.Server.Services.Luna;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job37LunaFixesTests
{
    private sealed class DummyHttpFactory : IHttpClientFactory
    {
        public HttpClient CreateClient(string name) => new();
    }

    private sealed class FakeZdr : ILunaZdrCatalog
    {
        public Task<string?> MissingModelAsync(string chatModel, CancellationToken ct) => Task.FromResult<string?>(null);
    }

    private sealed class RecordingHub : IHubContext<ParentalHub>
    {
        public List<(string Group, string Method, object?[] Args)> Sent { get; } = [];
        public IHubClients Clients { get; }
        public IGroupManager Groups { get; } = new NoopGroups();

        public RecordingHub() => Clients = new RecordingClients(this);
    }

    private sealed class RecordingClients : IHubClients
    {
        private readonly RecordingHub _hub;
        public RecordingClients(RecordingHub hub) => _hub = hub;
        public IClientProxy All => new NoopProxy();
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => new NoopProxy();
        public IClientProxy Client(string connectionId) => new NoopProxy();
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => new NoopProxy();
        public IClientProxy Group(string groupName) => new RecordingProxy(_hub, groupName);
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => new NoopProxy();
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => new NoopProxy();
        public IClientProxy User(string userId) => new NoopProxy();
        public IClientProxy Users(IReadOnlyList<string> userIds) => new NoopProxy();
    }

    private sealed class RecordingProxy : IClientProxy
    {
        private readonly RecordingHub _hub;
        private readonly string _group;
        public RecordingProxy(RecordingHub hub, string group) { _hub = hub; _group = group; }
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default)
        {
            _hub.Sent.Add((_group, method, args));
            return Task.CompletedTask;
        }
    }

    private sealed class NoopProxy : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
    }

    private sealed class NoopGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) => Task.CompletedTask;
    }

    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Child SecondChild { get; init; }
        public required Device Phone { get; init; }
        public required Device Tablet { get; init; }
        public required Device Laptop { get; init; }
        public required Guid ParentId { get; init; }
        public required LunaStagingOptions Options { get; init; }
        public required LunaProviderFactory Factory { get; init; }
        public required RecordingHub Hub { get; init; }
        public required LockService Locks { get; init; }
        public required LunaSettingsService Settings { get; init; }
        public required LunaParentService Parent { get; init; }
        public required LunaChatService Chat { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync(
        bool allowStaging = true,
        bool familyReady = true,
        string chatProvider = LunaChatProviders.Staging,
        LunaSetup setup = LunaSetup.B,
        bool moderationKey = false)
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job37-" + Guid.NewGuid()).Options);
        var protection = new EphemeralDataProtectionProvider();
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma", DateOfBirth = new DateOnly(2012, 5, 1) };
        var secondChild = new Child { FamilyId = family.Id, Name = "Leo", DateOfBirth = new DateOnly(2013, 6, 2) };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var tablet = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Tablet",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var laptop = new Device
        {
            FamilyId = family.Id, ChildId = secondChild.Id, Name = "Laptop",
            Platform = DevicePlatform.Windows, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.AddRange(child, secondChild);
        db.Devices.AddRange(phone, tablet, laptop);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = secondChild.Id });
        db.ChildLunaSettings.Add(new ChildLunaSettings
        {
            FamilyId = family.Id, ChildId = child.Id, Enabled = true, DailyMessageLimit = 60
        });
        db.ChildLunaSettings.Add(new ChildLunaSettings
        {
            FamilyId = family.Id, ChildId = secondChild.Id, Enabled = true, DailyMessageLimit = 60
        });
        await db.SaveChangesAsync();

        var options = new LunaStagingOptions
        {
            AllowStagingProvider = allowStaging,
            DefaultReplyMode = LunaStagingOptions.AutoMode,
            OperatorTimeoutSeconds = 2,
            OperatorToken = "op-secret"
        };
        var factory = new LunaProviderFactory(new DummyHttpFactory(), protection, options,
            new LunaStagingOperator(), NullLogger<LunaProviderFactory>.Instance);
        string? chatKey = null;
        if (setup == LunaSetup.A || chatProvider == LunaChatProviders.OpenRouter)
            chatKey = "sk-test-chat";
        else if (chatProvider == LunaChatProviders.OpenAi)
            chatKey = "sk-test-chat";
        var familyLuna = new LunaFamilySettings
        {
            FamilyId = family.Id,
            Setup = setup,
            ChatProvider = chatProvider,
            ChatModel = chatProvider == LunaChatProviders.Staging
                ? LunaChatProviders.StagingDefaultModel
                : "test/model",
            ChatKeyProtected = chatKey is null ? null : factory.Protect(chatKey),
            ModerationKeyProtected = moderationKey
                ? factory.Protect("sk-test-moderation")
                : null,
            LastTestUtc = DateTime.UtcNow,
            LastTestOk = familyReady,
            HelplineText = ""
        };
        db.LunaFamilySettings.Add(familyLuna);
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var hub = new RecordingHub();
        var locks = new LockService(db, hub, events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance, options);
        var settings = new LunaSettingsService(db, factory, new FakeZdr(),
            NullLogger<LunaSettingsService>.Instance, alerts, options, locks);
        var usage = new LunaUsageStore(db);
        var parent = new LunaParentService(db, settings, usage, locks);
        var chat = new LunaChatService(db, factory, settings, usage,
            new LunaWebSearchGuard(db, new MemoryCache(new MemoryCacheOptions())),
            new LunaActivityStore(), locks, alerts, NullLogger<LunaChatService>.Instance, options);
        return new Harness
        {
            Db = db, Family = family, Child = child, SecondChild = secondChild,
            Phone = phone, Tablet = tablet, Laptop = laptop, ParentId = Guid.NewGuid(),
            Options = options, Factory = factory, Hub = hub, Locks = locks, Settings = settings, Parent = parent, Chat = chat
        };
    }

    private static LunaTokenContext Context(Harness h) =>
        new(Guid.NewGuid(), h.Family.Id, h.Child.Id, h.Phone.Id, DateTime.UtcNow.AddMinutes(15));

    private static List<DeviceStateDto> States(Harness h, string? group = null) =>
        h.Hub.Sent
            .Where(s => s.Method == DeviceHubMethods.DeviceStateChanged)
            .Where(s => group is null || s.Group == group)
            .Select(s => (DeviceStateDto)s.Args[0]!)
            .ToList();

    [Fact]
    public async Task Child_luna_save_pushes_fresh_device_state_to_every_device_of_the_child()
    {
        await using var h = await NewHarnessAsync();
        h.Hub.Sent.Clear();

        await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 45, "Be kind", false, false, true, AssistantEnabled: true));

        var phone = States(h, DeviceGroups.Device(h.Phone.Id));
        var tablet = States(h, DeviceGroups.Device(h.Tablet.Id));
        Assert.Single(phone);
        Assert.Single(tablet);
        Assert.Empty(States(h, DeviceGroups.Device(h.Laptop.Id)));
        Assert.True(phone[0].LunaEnabled);
        Assert.True(phone[0].LunaAssistantEnabled);
        Assert.True(tablet[0].LunaEnabled);
        Assert.True(tablet[0].LunaAssistantEnabled);
        Assert.Equal(h.Child.Id, phone[0].ChildId);

        h.Hub.Sent.Clear();
        await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 45, "Be kind", false, false, true, AssistantEnabled: false));
        Assert.Single(States(h, DeviceGroups.Device(h.Phone.Id)));
        Assert.Single(States(h, DeviceGroups.Device(h.Tablet.Id)));
        Assert.False(States(h, DeviceGroups.Device(h.Phone.Id))[0].LunaAssistantEnabled);
    }

    [Fact]
    public async Task Family_luna_setup_save_and_test_push_state_to_all_children_devices()
    {
        await using var h = await NewHarnessAsync(familyReady: false);
        h.Hub.Sent.Clear();

        await h.Settings.SaveAsync(h.Family.Id,
            new LunaSettingsRequest("B", LunaChatProviders.Staging, "", null, null, null, null, "auto"));

        Assert.Equal(3, States(h).Count);
        Assert.Contains(States(h), s => s.ChildId == h.Child.Id && s.LunaEnabled == false);
        Assert.Contains(States(h), s => s.ChildId == h.SecondChild.Id && s.LunaEnabled == false);
        Assert.Contains(h.Hub.Sent, s => s.Group == DeviceGroups.Device(h.Phone.Id));
        Assert.Contains(h.Hub.Sent, s => s.Group == DeviceGroups.Device(h.Tablet.Id));
        Assert.Contains(h.Hub.Sent, s => s.Group == DeviceGroups.Device(h.Laptop.Id));

        h.Hub.Sent.Clear();
        var result = await h.Settings.TestAsync(h.Family.Id);
        Assert.True(result.Ok);
        Assert.Equal(3, States(h).Count);
        Assert.All(States(h), s => Assert.True(s.LunaEnabled));
        Assert.All(States(h), s => Assert.False(s.LunaAssistantEnabled));
        Assert.Contains(States(h), s => s.ChildId == h.SecondChild.Id && s.LunaEnabled);
    }

    [Fact]
    public async Task Staging_stub_without_key_is_ready_only_when_the_staging_flag_is_on()
    {
        await using var h = await NewHarnessAsync(allowStaging: true);
        var family = await h.Db.LunaFamilySettings.AsNoTracking().FirstAsync();
        Assert.False(string.IsNullOrWhiteSpace(family.ChatModel));

        // Simulate the phone-testing state: staging stub, no key at all, flag on, test passed.
        Assert.Null(family.ChatKeyProtected);
        Assert.True(h.Settings.IsReady(family));
        Assert.True(await h.Settings.IsReadyAsync(h.Family.Id));
        var dto = await h.Settings.GetAsync(h.Family.Id);
        Assert.True(LunaReadiness.IsReady(dto));
        var state = await h.Locks.GetDeviceStateForDeviceAsync(h.Phone);
        Assert.True(state.LunaEnabled);
        var status = await h.Chat.GetStatusAsync(Context(h));
        Assert.True(status.Enabled);

        await using var off = await NewHarnessAsync(allowStaging: false);
        var offFamily = await off.Db.LunaFamilySettings.AsNoTracking().FirstAsync();
        Assert.Null(offFamily.ChatKeyProtected);
        Assert.False(off.Settings.IsReady(offFamily));
        Assert.False(await off.Settings.IsReadyAsync(off.Family.Id));
        var offDto = await off.Settings.GetAsync(off.Family.Id);
        Assert.False(LunaReadiness.IsReady(offDto));
        Assert.False((await off.Locks.GetDeviceStateForDeviceAsync(off.Phone)).LunaEnabled);
        Assert.False((await off.Parent.GetChildAsync(off.Family.Id, off.Child.Id)).SetupValid);
        Assert.False((await off.Chat.GetStatusAsync(Context(off))).Enabled);
    }

    [Fact]
    public async Task Staging_stub_readiness_does_not_require_a_chat_model()
    {
        await using var h = await NewHarnessAsync(allowStaging: true);
        var family = await h.Db.LunaFamilySettings.FirstAsync();
        family.ChatModel = "";
        await h.Db.SaveChangesAsync();
        Assert.True(h.Settings.IsReady(family));
    }

    [Fact]
    public async Task Real_provider_without_its_key_is_never_ready()
    {
        await using var h = await NewHarnessAsync(
            allowStaging: false, chatProvider: LunaChatProviders.Anthropic,
            setup: LunaSetup.B, moderationKey: false, familyReady: true);
        var family = await h.Db.LunaFamilySettings.FirstAsync();
        family.ChatKeyProtected = null;
        await h.Db.SaveChangesAsync();

        Assert.False(h.Settings.IsReady(family));
        Assert.False((await h.Settings.GetAsync(h.Family.Id)).HasChatKey);
        var dto = await h.Settings.GetAsync(h.Family.Id);
        Assert.False(LunaReadiness.IsReady(dto));
        Assert.False((await h.Locks.GetDeviceStateForDeviceAsync(h.Phone)).LunaEnabled);

        family.ChatKeyProtected = h.Factory.Protect("sk-test-chat");
        family.ModerationKeyProtected = null;
        await h.Db.SaveChangesAsync();
        Assert.False(h.Settings.IsReady(family));
        Assert.False(LunaReadiness.IsValid(LunaSetup.B, LunaChatProviders.Anthropic, "test/model",
            hasChatKey: true, hasModerationKey: false, allowStagingProvider: false));

        family.ModerationKeyProtected = h.Factory.Protect("sk-test-moderation");
        await h.Db.SaveChangesAsync();
        Assert.True(h.Settings.IsReady(family));
        Assert.True((await h.Locks.GetDeviceStateForDeviceAsync(h.Phone)).LunaEnabled);

        Assert.False(LunaReadiness.IsValid(LunaSetup.A, LunaChatProviders.OpenRouter, "test/model",
            hasChatKey: false, hasModerationKey: false, allowStagingProvider: false));
        Assert.True(LunaReadiness.IsValid(LunaSetup.A, LunaChatProviders.OpenRouter, "test/model",
            hasChatKey: true, hasModerationKey: false, allowStagingProvider: false));
        Assert.False(LunaReadiness.IsValid(LunaSetup.B, LunaChatProviders.OpenAi, "test/model",
            hasChatKey: false, hasModerationKey: true, allowStagingProvider: false));
        Assert.True(LunaReadiness.IsValid(LunaSetup.B, LunaChatProviders.OpenAi, "test/model",
            hasChatKey: true, hasModerationKey: false, allowStagingProvider: false));
        Assert.False(LunaReadiness.IsValid(LunaSetup.B, LunaChatProviders.Staging, "",
            hasChatKey: false, hasModerationKey: false, allowStagingProvider: false));
        Assert.True(LunaReadiness.IsValid(LunaSetup.B, LunaChatProviders.Staging, "",
            hasChatKey: false, hasModerationKey: false, allowStagingProvider: true));
    }

    [Fact]
    public async Task Setup_dto_readiness_matches_the_server_rule_for_staging_and_real_providers()
    {
        await using var h = await NewHarnessAsync(allowStaging: true);
        var staging = await h.Settings.GetAsync(h.Family.Id);
        Assert.True(staging.Simulated);
        Assert.False(staging.HasChatKey);
        Assert.True(LunaReadiness.IsReady(staging));
        Assert.False(LunaReadiness.IsReady(staging with { StagingAvailable = false }));
        Assert.False(LunaReadiness.IsReady(staging with { LastTestOk = false }));

        await using var real = await NewHarnessAsync(
            allowStaging: false, chatProvider: LunaChatProviders.OpenRouter,
            setup: LunaSetup.A, familyReady: true);
        var ready = await real.Settings.GetAsync(real.Family.Id);
        Assert.True(ready.HasChatKey);
        Assert.True(LunaReadiness.IsReady(ready));
        Assert.False(LunaReadiness.IsReady(ready with { HasChatKey = false }));
        Assert.False(LunaReadiness.IsReady(ready with { LastTestOk = null }));
    }
}
