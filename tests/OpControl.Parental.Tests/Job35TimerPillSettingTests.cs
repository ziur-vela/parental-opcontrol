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
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class Job35TimerPillSettingTests
{
    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required Device Phone { get; init; }
        public required Device SecondPhone { get; init; }
        public required LockService Locks { get; init; }
        public ValueTask DisposeAsync() => Db.DisposeAsync();
    }

    private static EmailRenderer NewRenderer() =>
        new(Options.Create(new EmailOptions { LogoUrl = "https://parental.opcontrol.net/brand/email-lockup.png" }),
            new ConfigurationBuilder().AddInMemoryCollection(new Dictionary<string, string?>
            {
                ["PublicBaseUrl"] = "https://parental.opcontrol.net"
            }).Build());

    private static async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job35-pill-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        var second = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Tablet",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.Add(family);
        db.Children.Add(child);
        db.Devices.AddRange(phone, second);
        db.LockStates.Add(new LockState { FamilyId = family.Id, ChildId = child.Id });
        await db.SaveChangesAsync();

        var events = new DashboardEventBus();
        var protection = new EphemeralDataProtectionProvider();
        var alerts = new AlertService(db, events, protection,
            new EmailSender(db, protection, NewRenderer(), Options.Create(new EmailOptions()), NullLogger<EmailSender>.Instance),
            NewRenderer(), NullLogger<AlertService>.Instance);
        var locks = new LockService(db, new NullHubContext(), events, new RuleService(db, alerts),
            new UsageService(db, alerts), alerts, NullLogger<LockService>.Instance);
        return new Harness { Db = db, Family = family, Child = child, Phone = phone, SecondPhone = second, Locks = locks };
    }

    private static async Task<DeviceStateDto> StateForAsync(Harness h, Device device) =>
        await h.Locks.GetDeviceStateForDeviceAsync(
            await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == device.Id));

    [Fact]
    public async Task Timer_pill_policy_defaults_on_and_is_sent_in_device_state()
    {
        await using var h = await NewHarnessAsync();
        var stored = await h.Db.Devices.AsNoTracking().FirstAsync(d => d.Id == h.Phone.Id);
        Assert.Equal(TimerPillPolicies.On, stored.TimerPillOnPhones);

        var state = await StateForAsync(h, h.Phone);
        Assert.Equal(TimerPillPolicies.On, state.TimerPillOnPhones);
    }

    [Fact]
    public async Task Timer_pill_policy_is_per_device_and_normalizes_values()
    {
        await using var h = await NewHarnessAsync();
        var phone = await h.Db.Devices.FirstAsync(d => d.Id == h.Phone.Id);
        phone.TimerPillOnPhones = "home";
        await h.Db.SaveChangesAsync();

        var phoneState = await StateForAsync(h, h.Phone);
        var tabletState = await StateForAsync(h, h.SecondPhone);
        Assert.Equal(TimerPillPolicies.HomeOnly, phoneState.TimerPillOnPhones);
        Assert.Equal(TimerPillPolicies.On, tabletState.TimerPillOnPhones);
        Assert.Equal(TimerPillPolicies.Off, TimerPillPolicies.Normalize("off"));
        Assert.Equal(TimerPillPolicies.On, TimerPillPolicies.Normalize("something-else"));
    }

    [Fact]
    public void Device_state_contract_field_is_trailing_and_defaults_to_on()
    {
        var dto = new DeviceStateDto(
            Guid.NewGuid(), "Emma", "Hendry", false, null, null, null, null,
            [], [], [], [], [], DateTime.UtcNow);
        Assert.Equal(TimerPillPolicies.On, dto.TimerPillOnPhones);

        var home = dto with { TimerPillOnPhones = TimerPillPolicies.HomeOnly };
        Assert.Equal(TimerPillPolicies.HomeOnly, home.TimerPillOnPhones);
    }

    [Fact]
    public void Timer_pill_model_property_is_registered()
    {
        var model = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job35-model-" + Guid.NewGuid()).Options).Model;
        var device = model.FindEntityType(typeof(Device));
        Assert.NotNull(device);
        var property = device!.FindProperty(nameof(Device.TimerPillOnPhones));
        Assert.NotNull(property);
    }
}
