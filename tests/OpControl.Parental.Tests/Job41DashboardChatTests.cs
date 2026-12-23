// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Text.Json;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job41DashboardChatTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Child SecondChild { get; init; }
        public required ParentUser Parent { get; init; }
        public required Device Phone { get; init; }
        public required Device Pc { get; init; }
        public required MessageService Messages { get; init; }
        public required LockService Locks { get; init; }
        public required MoreTimeAnswerGate Gate { get; init; }
        public required QuickChatService Quick { get; init; }

        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static AlertService NewAlerts(ParentalDbContext db, DashboardEventBus events)
    {
        var protection = new EphemeralDataProtectionProvider();
        return new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
    }

    private static MessageService NewMessages(ParentalDbContext db, DashboardEventBus events)
    {
        var protection = new EphemeralDataProtectionProvider();
        return new MessageService(db, new NullHubContext(), events,
            NewAlerts(db, events),
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<MessageService>.Instance);
    }

    private static async Task<Harness> NewHarnessAsync(string language = "en")
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job41-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz", DefaultLanguage = language };
        var child = new Child
        {
            FamilyId = family.Id, Name = "Emma",
            CreatedUtc = new DateTime(2026, 1, 1, 0, 0, 0, DateTimeKind.Utc)
        };
        var secondChild = new Child
        {
            FamilyId = family.Id, Name = "Leo",
            CreatedUtc = new DateTime(2026, 1, 2, 0, 0, 0, DateTimeKind.Utc)
        };
        var parent = new ParentUser
        {
            FamilyId = family.Id,
            DisplayName = "Hendry",
            UserName = "hendry-" + Guid.NewGuid().ToString("N") + "@example.test",
            Email = "hendry-" + Guid.NewGuid().ToString("N") + "@example.test"
        };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Motorola edge 20 pro",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var pc = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "DEMO-PC",
            Platform = DevicePlatform.Windows, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.AddRange(child, secondChild);
        db.Users.Add(parent);
        db.Devices.AddRange(phone, pc);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var alerts = NewAlerts(db, events);
        var messages = NewMessages(db, events);
        var locks = new LockService(db, new NullHubContext(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        var gate = new MoreTimeAnswerGate();
        var quick = new QuickChatService(db, messages, locks, gate);
        return new Harness
        {
            Db = db, Family = family, Child = child, SecondChild = secondChild, Parent = parent,
            Phone = phone, Pc = pc, Messages = messages, Locks = locks, Gate = gate, Quick = quick
        };
    }

    private static FamilyAccess Access(Harness h, ParentPermissions permissions, bool owner = false) =>
        new(h.Parent.Id, h.Family.Id, h.Parent.DisplayName,
            owner ? FamilyRole.Owner : FamilyRole.Parent,
            owner ? ParentPermissions.All : permissions, false, FamilyStatus.Active);

    private static ChildMessageDto Dto(string text, DateTime createdUtc, MessageDirection direction,
        Guid childId, Guid? deviceId = null, bool deleted = false) =>
        new(Guid.NewGuid(), childId, deviceId, direction,
            direction == MessageDirection.ParentToChild ? Guid.NewGuid() : null,
            direction == MessageDirection.ParentToChild ? "Hendry" : "Emma",
            text, null, false, false, createdUtc, null, null, null, null,
            MessageStatus.Sent, deleted);

    [Fact]
    public async Task Permission_checks_guard_messaging_and_more_time_bonus()
    {
        await using var h = await NewHarnessAsync();
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("Can I have more time?"));
        var request = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();

        var noMessaging = Access(h, ParentPermissions.LockUnlockBonus);
        await Assert.ThrowsAsync<PermissionDeniedException>(() =>
            h.Quick.AnswerMoreTimeAsync(noMessaging, h.Child.Id, request.Id, null));
        Assert.DoesNotContain(await h.Db.ChildMessages.AsNoTracking().ToListAsync(),
            m => m.Direction == MessageDirection.ParentToChild);

        var messagingOnly = Access(h, ParentPermissions.Messaging);
        await Assert.ThrowsAsync<PermissionDeniedException>(() =>
            h.Quick.AnswerMoreTimeAsync(messagingOnly, h.Child.Id, request.Id, 15));
        Assert.DoesNotContain(await h.Db.ChildMessages.AsNoTracking().ToListAsync(),
            m => m.Direction == MessageDirection.ParentToChild);
        Assert.Null((await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id)).PinBonusUntilUtc);
    }

    [Fact]
    public async Task Unread_counts_are_per_child()
    {
        await using var h = await NewHarnessAsync();
        var first = await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("one"));
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("two"));
        await h.Messages.SendFromChildAsync(new Device
        {
            Id = Guid.NewGuid(), FamilyId = h.Family.Id, ChildId = h.SecondChild.Id, Name = "Leo tablet",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        }, new DeviceMessageRequest("three"));

        var rows = await h.Quick.GetChildrenAsync(h.Family.Id);
        Assert.Equal(2, rows.Count);
        Assert.Equal(2, rows.Single(r => r.Id == h.Child.Id).Unread);
        Assert.Equal(1, rows.Single(r => r.Id == h.SecondChild.Id).Unread);
        Assert.Equal(3, await h.Messages.UnreadCountAsync(h.Family.Id));

        await h.Messages.MarkParentReadAsync(h.Family.Id, h.Child.Id, h.Parent.Id);
        rows = await h.Quick.GetChildrenAsync(h.Family.Id);
        Assert.Equal(0, rows.Single(r => r.Id == h.Child.Id).Unread);
        Assert.Equal(1, rows.Single(r => r.Id == h.SecondChild.Id).Unread);
        Assert.Equal(1, await h.Messages.UnreadCountAsync(h.Family.Id));
    }

    [Fact]
    public void More_time_detection_matches_the_localization_files_in_both_languages()
    {
        var root = FindRoot();
        using var en = JsonDocument.Parse(File.ReadAllText(
            Path.Combine(root, "src", "OpControl.Parental.Localization", "en.json")));
        using var es = JsonDocument.Parse(File.ReadAllText(
            Path.Combine(root, "src", "OpControl.Parental.Localization", "es-MX.json")));
        var enText = en.RootElement.GetProperty(MoreTimeRules.QuickReplyKey).GetString()!;
        var esText = es.RootElement.GetProperty(MoreTimeRules.QuickReplyKey).GetString()!;

        Assert.Contains(enText, MoreTimeRules.QuickReplyTexts);
        Assert.Contains(esText, MoreTimeRules.QuickReplyTexts);
        Assert.True(MoreTimeRules.IsMoreTime("  " + enText.ToUpperInvariant() + "  "));
        Assert.True(MoreTimeRules.IsMoreTime("  " + esText + "  "));
        Assert.False(MoreTimeRules.IsMoreTime("Can I have more time please?"));
        Assert.False(MoreTimeRules.IsMoreTime("more time"));
        Assert.False(MoreTimeRules.IsMoreTime("¿Puedo tener más tiempo? por favor"));
        Assert.False(MoreTimeRules.IsMoreTime("I finished my homework"));
        Assert.False(MoreTimeRules.IsMoreTime(""));
    }

    [Fact]
    public async Task More_time_card_is_only_for_the_newest_unanswered_message_under_two_hours()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        var child = h.Child.Id;
        var device = h.Phone.Id;

        var fresh = new List<ChildMessageDto>
        {
            Dto("Can I have more time?", now.AddMinutes(-10), MessageDirection.ChildToParent, child, device)
        };
        var card = await h.Quick.GetMoreTimeCardAsync(h.Family.Id, child, fresh, now);
        Assert.NotNull(card);
        Assert.Equal(fresh[0].Id, card!.MessageId);
        Assert.Equal("Motorola edge 20 pro", card.DeviceName);

        var old = new List<ChildMessageDto>
        {
            Dto("Can I have more time?", now.AddHours(-2).AddMinutes(-1), MessageDirection.ChildToParent, child, device)
        };
        Assert.Null(await h.Quick.GetMoreTimeCardAsync(h.Family.Id, child, old, now));

        var answered = new List<ChildMessageDto>
        {
            Dto("Can I have more time?", now.AddMinutes(-10), MessageDirection.ChildToParent, child, device),
            Dto("Yes", now.AddMinutes(-5), MessageDirection.ParentToChild, child)
        };
        Assert.Null(await h.Quick.GetMoreTimeCardAsync(h.Family.Id, child, answered, now));

        var newerChild = new List<ChildMessageDto>
        {
            Dto("Can I have more time?", now.AddMinutes(-20), MessageDirection.ChildToParent, child, device),
            Dto("Are you there?", now.AddMinutes(-5), MessageDirection.ChildToParent, child, device)
        };
        Assert.Null(await h.Quick.GetMoreTimeCardAsync(h.Family.Id, child, newerChild, now));

        var askedAgain = new List<ChildMessageDto>
        {
            Dto("Can I have more time?", now.AddMinutes(-20), MessageDirection.ChildToParent, child, device),
            Dto("No", now.AddMinutes(-15), MessageDirection.ParentToChild, child),
            Dto("Can I have more time?", now.AddMinutes(-2), MessageDirection.ChildToParent, child, device)
        };
        var again = await h.Quick.GetMoreTimeCardAsync(h.Family.Id, child, askedAgain, now);
        Assert.NotNull(again);
        Assert.Equal(askedAgain[2].Id, again!.MessageId);
    }

    [Fact]
    public async Task Bonus_applies_only_to_the_device_that_sent_the_request()
    {
        await using var h = await NewHarnessAsync();
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("Can I have more time?"));
        var request = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();
        var card = await h.Quick.GetMoreTimeCardAsync(h.Family.Id, h.Child.Id,
            await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id));
        Assert.Equal("Motorola edge 20 pro", card!.DeviceName);

        var result = await h.Quick.AnswerMoreTimeAsync(Access(h, ParentPermissions.All, owner: true),
            h.Child.Id, request.Id, 15);

        Assert.Equal(15, result.Minutes);
        Assert.Equal("Motorola edge 20 pro", result.DeviceName);
        Assert.False(result.AppliedToAllDevices);
        Assert.Equal("I gave you 15 more minutes.", result.SentMessage.Text);

        var phone = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var pc = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Pc.Id);
        Assert.NotNull(phone.PinBonusUntilUtc);
        Assert.InRange(phone.PinBonusUntilUtc!.Value, DateTime.UtcNow.AddMinutes(14), DateTime.UtcNow.AddMinutes(16));
        Assert.Equal(15, phone.PinBonusMinutes);
        Assert.Null(pc.PinBonusUntilUtc);
        Assert.Null(pc.PinBonusMinutes);
        var state = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.Null(state.BonusUntilUtc);
        Assert.Null(state.BonusMinutes);

        var parentMessages = await h.Db.ChildMessages.AsNoTracking()
            .Where(m => m.Direction == MessageDirection.ParentToChild).ToListAsync();
        Assert.Single(parentMessages);
        var audit = await h.Db.OverrideEvents.AsNoTracking().SingleAsync(e => e.Option == "dashboard-bonus-device");
        Assert.Equal(h.Phone.Id, audit.DeviceId);
        Assert.Equal(15, audit.Minutes);
    }

    [Fact]
    public async Task Unknown_device_falls_back_to_the_home_plus_15_behavior()
    {
        await using var h = await NewHarnessAsync();
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("Can I have more time?"));
        var request = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();
        var phoneRow = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);
        phoneRow.IsRevoked = true;
        await h.Db.SaveChangesAsync();

        var result = await h.Quick.AnswerMoreTimeAsync(Access(h, ParentPermissions.All, owner: true),
            h.Child.Id, request.Id, 30);

        Assert.True(result.AppliedToAllDevices);
        Assert.Null(result.DeviceName);
        Assert.Equal("I gave you 30 more minutes.", result.SentMessage.Text);
        var state = await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id);
        Assert.NotNull(state.BonusUntilUtc);
        Assert.Equal(30, state.BonusMinutes);
        var audit = await h.Db.OverrideEvents.AsNoTracking().SingleAsync(e => e.Option == "dashboard-bonus");
        Assert.Equal(30, audit.Minutes);
    }

    [Fact]
    public async Task Not_now_and_es_MX_messages_are_normal_parent_messages()
    {
        await using var h = await NewHarnessAsync("es-MX");
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("¿Puedo tener más tiempo?"));
        var first = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();
        var notNow = await h.Quick.AnswerMoreTimeAsync(Access(h, ParentPermissions.Messaging),
            h.Child.Id, first.Id, null);
        Assert.Null(notNow.Minutes);
        Assert.Equal("Ahora no.", notNow.SentMessage.Text);
        Assert.Null((await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id)).PinBonusUntilUtc);
        Assert.Equal(0, (await h.Db.LockStates.AsNoTracking().FirstAsync(s => s.ChildId == h.Child.Id)).BonusMinutes ?? 0);

        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("¿Puedo tener más tiempo?"));
        var second = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();
        var bonus = await h.Quick.AnswerMoreTimeAsync(Access(h, ParentPermissions.All, owner: true),
            h.Child.Id, second.Id, 30);
        Assert.Equal("Te di 30 minutos más.", bonus.SentMessage.Text);
        Assert.Equal(30, (await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id)).PinBonusMinutes);
    }

    [Fact]
    public async Task Double_answers_are_guarded_for_double_clicks_and_two_parents()
    {
        await using var h = await NewHarnessAsync();
        await h.Messages.SendFromChildAsync(h.Phone, new DeviceMessageRequest("Can I have more time?"));
        var request = (await h.Messages.GetThreadAsync(h.Family.Id, h.Child.Id)).Last();
        var owner = Access(h, ParentPermissions.All, owner: true);

        var first = await h.Quick.AnswerMoreTimeAsync(owner, h.Child.Id, request.Id, 15);
        Assert.Equal(15, first.Minutes);
        var phoneAfterFirst = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var untilAfterFirst = phoneAfterFirst.PinBonusUntilUtc;

        await Assert.ThrowsAsync<InvalidOperationException>(() =>
            h.Quick.AnswerMoreTimeAsync(owner, h.Child.Id, request.Id, 15));
        var phoneAfterSecond = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.Equal(15, phoneAfterSecond.PinBonusMinutes);
        Assert.Equal(untilAfterFirst, phoneAfterSecond.PinBonusUntilUtc);
        Assert.Single(await h.Db.ChildMessages.AsNoTracking()
            .Where(m => m.Direction == MessageDirection.ParentToChild).ToListAsync());

        var id = Guid.NewGuid();
        Assert.True(h.Gate.TryEnter(id));
        Assert.False(h.Gate.TryEnter(id));
        h.Gate.Exit(id);
        Assert.True(h.Gate.TryEnter(id));
        h.Gate.Exit(id);
    }

    [Theory]
    [InlineData(true, true, true, true)]
    [InlineData(true, false, true, false)]
    [InlineData(true, true, false, false)]
    [InlineData(false, true, true, false)]
    public void Read_policy_never_marks_read_when_hidden_or_on_another_child(
        bool panelOpen, bool visible, bool sameChild, bool expected)
    {
        var selected = Guid.NewGuid();
        var child = sameChild ? selected : Guid.NewGuid();
        Assert.Equal(expected, QuickChatReadPolicy.CanMarkRead(panelOpen, selected, child, visible));
    }

    [Fact]
    public async Task Source_wiring_covers_layout_home_components_js_css_and_strings()
    {
        var root = FindRoot();
        string Read(params string[] parts) => File.ReadAllText(Path.Combine(new[] { root }.Concat(parts).ToArray()));

        var layout = Read("src", "OpControl.Parental.Server", "Components", "Layout", "MainLayout.razor");
        Assert.Contains("QuickChatHost", layout, StringComparison.Ordinal);
        Assert.Contains("prerender: false", layout, StringComparison.Ordinal);

        var host = Read("src", "OpControl.Parental.Server", "Components", "Shared", "QuickChatHost.razor");
        Assert.Contains("role=\"dialog\"", host, StringComparison.Ordinal);
        Assert.Contains("aria-modal=\"true\"", host, StringComparison.Ordinal);
        Assert.Contains("Escape", host, StringComparison.Ordinal);
        Assert.Contains("ParentPermissions.Messaging", host, StringComparison.Ordinal);
        Assert.Contains("ParentPermissions.LockUnlockBonus", host, StringComparison.Ordinal);
        Assert.Contains("MessageComposer", host, StringComparison.Ordinal);
        Assert.Contains("QuickChatService", host, StringComparison.Ordinal);
        Assert.Contains("Events.MessageChanged", host, StringComparison.Ordinal);
        Assert.Contains("OpenFullPage", host, StringComparison.Ordinal);

        var thread = Read("src", "OpControl.Parental.Server", "Components", "Shared", "MessageThread.razor");
        Assert.Contains("aria-live=\"polite\"", thread, StringComparison.Ordinal);
        Assert.Contains("MessageDayGrouping", thread, StringComparison.Ordinal);
        Assert.Contains("MessageStatusRules", thread, StringComparison.Ordinal);
        Assert.Contains("MathText.ToHtml", thread, StringComparison.Ordinal);

        var messages = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Messages.razor");
        Assert.Contains("<MessageThread", messages, StringComparison.Ordinal);

        var home = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor");
        Assert.Contains("OpenQuickChatAsync", home, StringComparison.Ordinal);
        Assert.Contains("_unreadMessage", home, StringComparison.Ordinal);
        Assert.Contains("AnswerMoreTimeAsync", home, StringComparison.Ordinal);
        Assert.Contains("ocpQuickChatOpen", home, StringComparison.Ordinal);

        var js = Read("src", "OpControl.Parental.Server", "wwwroot", "js", "app.js");
        Assert.Contains("ocpQuickChatOpen", js, StringComparison.Ordinal);
        Assert.Contains("ocpQuickChatIsVisible", js, StringComparison.Ordinal);
        Assert.Contains("visibilitychange", js, StringComparison.Ordinal);
        Assert.Contains("ocpDraftGet", js, StringComparison.Ordinal);

        var css = Read("src", "OpControl.Parental.Server", "wwwroot", "css", "parental.css");
        Assert.Contains(".qc-panel", css, StringComparison.Ordinal);
        Assert.Contains("@media (max-width: 700px)", css, StringComparison.Ordinal);
        Assert.Contains("min-height: 44px", css, StringComparison.Ordinal);
        Assert.Contains("prefers-reduced-motion", css, StringComparison.Ordinal);

        var en = Read("src", "OpControl.Parental.Server", "Resources", "AppStrings.resx");
        var es = Read("src", "OpControl.Parental.Server", "Resources", "AppStrings.es-MX.resx");
        foreach (var key in new[]
                 {
                     "QuickChat.OpenFullPage", "QuickChat.Close", "QuickChat.MoreTime.Card",
                     "QuickChat.MoreTime.Gave", "QuickChat.MoreTime.NotNow",
                     "QuickChat.Message.MoreTime", "QuickChat.Message.NotNow",
                     "Error.MoreTimeAlreadyAnswered", "Activity.Option.DashboardBonusDevice"
                 })
        {
            Assert.Contains($"name=\"{key}\"", en, StringComparison.Ordinal);
            Assert.Contains($"name=\"{key}\"", es, StringComparison.Ordinal);
        }
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private sealed class NullHubContext : IHubContext<ParentalHub>
    {
        public IHubClients Clients { get; } = new NullClients();
        public IGroupManager Groups { get; } = new NullGroups();
    }

    private sealed class NullClients : IHubClients
    {
        private static readonly IClientProxy Proxy = new NullProxy();
        public IClientProxy All => Proxy;
        public IClientProxy AllExcept(IReadOnlyList<string> excludedConnectionIds) => Proxy;
        public IClientProxy Client(string connectionId) => Proxy;
        public IClientProxy Clients(IReadOnlyList<string> connectionIds) => Proxy;
        public IClientProxy Group(string groupName) => Proxy;
        public IClientProxy GroupExcept(string groupName, IReadOnlyList<string> excludedConnectionIds) => Proxy;
        public IClientProxy Groups(IReadOnlyList<string> groupNames) => Proxy;
        public IClientProxy User(string userId) => Proxy;
        public IClientProxy Users(IReadOnlyList<string> userIds) => Proxy;
    }

    private sealed class NullProxy : IClientProxy
    {
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
    }

    private sealed class NullGroups : IGroupManager
    {
        public Task AddToGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
        public Task RemoveFromGroupAsync(string connectionId, string groupName, CancellationToken cancellationToken = default) =>
            Task.CompletedTask;
    }
}
