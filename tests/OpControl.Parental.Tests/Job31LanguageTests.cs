// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job31LanguageTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Device Phone { get; init; }
        public required LockService Locks { get; init; }
        public required LanguageService Languages { get; init; }

        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync(string familyLanguage)
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job31-language-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz", DefaultLanguage = familyLanguage };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.Add(phone);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        await db.SaveChangesAsync();
        var events = new DashboardEventBus();
        var protection = new EphemeralDataProtectionProvider();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var locks = new LockService(db, new NullHubContext(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        return new Harness
        {
            Db = db, Family = family, Phone = phone, Locks = locks,
            Languages = new LanguageService(db, locks)
        };
    }

    private static async Task<string?> StateLanguageAsync(Harness h)
    {
        var device = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        var state = await h.Locks.GetDeviceStateForDeviceAsync(device);
        return state.Language;
    }

    [Fact]
    public async Task Device_language_wins_over_family_default()
    {
        await using var h = await NewHarnessAsync("es-MX");
        Assert.Equal("es-MX", await StateLanguageAsync(h));

        await h.Languages.SetDeviceLanguageAsync(h.Family.Id, h.Phone.Id, "en");
        Assert.Equal("en", await StateLanguageAsync(h));
    }

    [Fact]
    public async Task Clearing_device_language_follows_family_again()
    {
        await using var h = await NewHarnessAsync("es-MX");
        await h.Languages.SetDeviceLanguageAsync(h.Family.Id, h.Phone.Id, "en");
        await h.Languages.SetDeviceLanguageAsync(h.Family.Id, h.Phone.Id, "");
        var device = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.Null(device.ClientLanguage);
        Assert.Equal("es-MX", await StateLanguageAsync(h));
    }

    [Fact]
    public async Task Blank_device_language_does_not_override_family_default()
    {
        await using var h = await NewHarnessAsync("es-MX");
        var device = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);
        device.ClientLanguage = "";
        await h.Db.SaveChangesAsync();
        Assert.Equal("es-MX", await StateLanguageAsync(h));
    }

    [Theory]
    [InlineData("", "en")]
    [InlineData("fr-FR", "en")]
    [InlineData("en", "en")]
    [InlineData("en-US", "en")]
    public async Task English_is_the_fallback_when_family_default_is_not_es(string familyLanguage, string expected)
    {
        await using var h = await NewHarnessAsync(familyLanguage);
        Assert.Equal(expected, await StateLanguageAsync(h));
    }

    [Fact]
    public async Task Setting_family_language_publishes_without_a_device_override()
    {
        await using var h = await NewHarnessAsync("en");
        Assert.Equal("en", await StateLanguageAsync(h));
        await h.Languages.SetFamilyLanguageAsync(h.Family.Id, "es-MX");
        Assert.Equal("es-MX", await StateLanguageAsync(h));

        await h.Languages.SetDeviceLanguageAsync(h.Family.Id, h.Phone.Id, "en");
        await h.Languages.SetFamilyLanguageAsync(h.Family.Id, "es-MX");
        Assert.Equal("en", await StateLanguageAsync(h));
    }
}
