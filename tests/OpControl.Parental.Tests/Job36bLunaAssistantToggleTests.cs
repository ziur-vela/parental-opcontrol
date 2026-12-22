// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using OpControl.Parental.Server.Services.Luna;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job36bLunaAssistantToggleTests
{
    private sealed class FakeProviders : ILunaProviderFactory
    {
        private readonly IDataProtector _protector;
        public FakeProviders(IDataProtectionProvider protection) =>
            _protector = protection.CreateProtector(LunaProviderFactory.KeyProtector);

        public ILunaChatProvider GetChat(string providerId) => throw new NotSupportedException();
        public ILunaModerator GetModerator(LunaFamilySettings settings) => throw new NotSupportedException();
        public string? ChatKey(LunaFamilySettings settings) => Unprotect(settings.ChatKeyProtected);
        public string? ModerationKey(LunaFamilySettings settings) =>
            Unprotect(settings.ModerationKeyProtected)
            ?? (settings.ChatProvider == LunaChatProviders.OpenAi ? ChatKey(settings) : null);
        public string? Protect(string? value) => string.IsNullOrWhiteSpace(value) ? null : _protector.Protect(value.Trim());
        private string? Unprotect(string? value)
        {
            if (string.IsNullOrWhiteSpace(value)) return null;
            try { return _protector.Unprotect(value); } catch { return null; }
        }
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
        public required Device Phone { get; init; }
        public required Guid ParentId { get; init; }
        public required LunaParentService Parent { get; init; }
        public required LockService Locks { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync(bool lunaEnabled = true, bool setupOk = true)
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job36b-" + Guid.NewGuid()).Options);
        var protection = new EphemeralDataProtectionProvider();
        var providers = new FakeProviders(protection);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var parentId = Guid.NewGuid();
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(phone);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        db.LunaFamilySettings.Add(new LunaFamilySettings
        {
            FamilyId = family.Id,
            Setup = LunaSetup.A,
            ChatProvider = LunaChatProviders.OpenRouter,
            ChatModel = "test/chat-model",
            ChatKeyProtected = providers.Protect("sk-test-1234"),
            LastTestUtc = DateTime.UtcNow,
            LastTestOk = setupOk,
            HelplineText = ""
        });
        db.ChildLunaSettings.Add(new ChildLunaSettings
        {
            FamilyId = family.Id,
            ChildId = child.Id,
            Enabled = lunaEnabled,
            DailyMessageLimit = 60
        });
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var settings = new LunaSettingsService(db, providers, new FakeZdr(), NullLogger<LunaSettingsService>.Instance, alerts);
        var usage = new LunaUsageStore(db);
        var parent = new LunaParentService(db, settings, usage);
        var locks = new LockService(db, new NullHubContext(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        return new Harness
        {
            Db = db, Family = family, Child = child, Phone = phone, ParentId = parentId,
            Parent = parent, Locks = locks
        };
    }

    private static Task<DeviceStateDto> StateForAsync(Harness h) =>
        h.Locks.GetDeviceStateForDeviceAsync(h.Phone);

    [Fact]
    public async Task Assistant_toggle_defaults_off_in_the_entity_dto_and_device_state()
    {
        await using var h = await NewHarnessAsync();
        var stored = await h.Db.ChildLunaSettings.AsNoTracking().FirstAsync();
        Assert.False(stored.AssistantEnabled);

        var child = await h.Parent.GetChildAsync(h.Family.Id, h.Child.Id);
        Assert.False(child.AssistantEnabled);
        var state = await StateForAsync(h);
        Assert.False(state.LunaAssistantEnabled);

        var empty = new DeviceStateDto(
            Guid.NewGuid(), "Emma", "Hendry", false, null, null, null, null,
            [], [], [], [], [], DateTime.UtcNow);
        Assert.False(empty.LunaAssistantEnabled);
        Assert.False(new ChildLunaDto(Guid.NewGuid(), true, null, null, null, 60, null, "night",
            true, false, 10, 0, 0, 0, null, 0m).AssistantEnabled);
    }

    [Fact]
    public async Task Turning_the_assistant_toggle_on_and_off_updates_dto_device_state_and_activity_log()
    {
        await using var h = await NewHarnessAsync();
        var on = await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 60, null, false, false, true, AssistantEnabled: true));
        Assert.True(on.AssistantEnabled);
        Assert.True((await h.Db.ChildLunaSettings.AsNoTracking().FirstAsync()).AssistantEnabled);
        Assert.True((await StateForAsync(h)).LunaAssistantEnabled);

        var history = await h.Db.RuleHistory.AsNoTracking()
            .Where(x => x.FamilyId == h.Family.Id && x.ChildId == h.Child.Id && x.RuleType == "luna-assistant")
            .OrderBy(x => x.ChangedUtc)
            .ToListAsync();
        Assert.Single(history);
        Assert.Equal(RuleAction.Allowed, history[0].Action);
        Assert.Equal(h.ParentId, history[0].ChangedByParentId);
        Assert.Equal("Emma", history[0].DisplayName);

        var off = await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 60, null, false, false, true, AssistantEnabled: false));
        Assert.False(off.AssistantEnabled);
        Assert.False((await StateForAsync(h)).LunaAssistantEnabled);
        var historyAfter = await h.Db.RuleHistory.AsNoTracking()
            .Where(x => x.FamilyId == h.Family.Id && x.ChildId == h.Child.Id && x.RuleType == "luna-assistant")
            .OrderBy(x => x.ChangedUtc)
            .ToListAsync();
        Assert.Equal(2, historyAfter.Count);
        Assert.Equal(RuleAction.Blocked, historyAfter[1].Action);
    }

    [Fact]
    public async Task Missing_toggle_in_older_requests_keeps_the_saved_value()
    {
        await using var h = await NewHarnessAsync();
        await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 60, null, false, false, true, AssistantEnabled: true));
        var kept = await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 60, null, false, false, true));
        Assert.True(kept.AssistantEnabled);
        var historyCount = await h.Db.RuleHistory.AsNoTracking()
            .CountAsync(x => x.RuleType == "luna-assistant");
        Assert.Equal(1, historyCount);
    }

    [Fact]
    public async Task Disabling_luna_clears_the_assistant_setting_and_logs_it()
    {
        await using var h = await NewHarnessAsync();
        await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(true, 60, null, false, false, true, AssistantEnabled: true));
        var disabled = await h.Parent.SaveChildAsync(h.Family.Id, h.ParentId, h.Child.Id,
            new ChildLunaRequest(false, 60, null, false, false, true, AssistantEnabled: true));
        Assert.False(disabled.AssistantEnabled);
        Assert.False((await h.Db.ChildLunaSettings.AsNoTracking().FirstAsync()).AssistantEnabled);
        var state = await StateForAsync(h);
        Assert.False(state.LunaEnabled);
        Assert.False(state.LunaAssistantEnabled);
        var history = await h.Db.RuleHistory.AsNoTracking()
            .Where(x => x.RuleType == "luna-assistant")
            .OrderBy(x => x.ChangedUtc)
            .ToListAsync();
        Assert.Equal(2, history.Count);
        Assert.Equal(RuleAction.Blocked, history[^1].Action);
    }

    [Fact]
    public async Task Device_state_hides_the_assistant_when_luna_setup_is_not_valid()
    {
        await using var h = await NewHarnessAsync(lunaEnabled: true, setupOk: false);
        var row = await h.Db.ChildLunaSettings.FirstAsync();
        row.AssistantEnabled = true;
        await h.Db.SaveChangesAsync();
        var state = await StateForAsync(h);
        Assert.False(state.LunaEnabled);
        Assert.False(state.LunaAssistantEnabled);
    }

    [Fact]
    public void Assistant_toggle_field_is_registered_in_the_ef_model()
    {
        var model = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job36b-model-" + Guid.NewGuid()).Options).Model;
        var entity = model.FindEntityType(typeof(ChildLunaSettings));
        Assert.NotNull(entity);
        Assert.NotNull(entity!.FindProperty(nameof(ChildLunaSettings.AssistantEnabled)));
    }
}
