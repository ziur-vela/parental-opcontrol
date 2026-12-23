// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.SignalR;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job45PowerTests
{
    [Fact]
    public void Android_only_supports_screen_off()
    {
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Windows, DevicePowerAction.Restart));
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Windows, DevicePowerAction.PowerOff));
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Windows, DevicePowerAction.Sleep));
        Assert.True(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.ScreenOff));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.Restart));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.Sleep));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Android, DevicePowerAction.PowerOff));
        Assert.False(DevicePowerRules.Supports(DevicePlatform.Linux, DevicePowerAction.ScreenOff));
        Assert.True(DevicePowerRules.CanRequest(true, DevicePlatform.Android, DevicePowerAction.ScreenOff));
        Assert.False(DevicePowerRules.CanRequest(true, DevicePlatform.Android, DevicePowerAction.Restart));
        Assert.Equal(0, DevicePowerRules.ScreenOffNoticeSeconds);
        Assert.Equal(0, DevicePowerRules.NoticeSeconds(DevicePowerAction.ScreenOff, 300));
        Assert.Equal(5, DevicePowerRules.NoticeSeconds(DevicePowerAction.Sleep, 300));
        Assert.Equal(60, DevicePowerRules.NoticeSeconds(DevicePowerAction.Restart, 60));
    }

    [Fact]
    public async Task Screen_off_is_sent_to_a_phone_and_other_actions_are_rejected()
    {
        var services = new ServiceCollection();
        var database = "job45-power-" + Guid.NewGuid();
        services.AddDbContext<ParentalDbContext>(options => options.UseInMemoryDatabase(database));
        services.AddSingleton<DashboardEventBus>();
        services.AddLogging();
        var provider = services.BuildServiceProvider();
        var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        var events = scope.ServiceProvider.GetRequiredService<DashboardEventBus>();
        var family = new Family { Name = "Power" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var device = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            Platform = DevicePlatform.Android, NotifyOnline = false, NotifyOffline = false
        };
        db.AddRange(family, child, device);
        await db.SaveChangesAsync();
        var presence = new DevicePresenceService(provider.GetRequiredService<IServiceScopeFactory>(), events, NullLogger<DevicePresenceService>.Instance);
        var hub = new FakeHubContext();
        var service = new DevicePowerService(db, hub, presence, events, NullLogger<DevicePowerService>.Instance);
        await presence.ConnectedAsync(device);

        var unsupported = await Assert.ThrowsAsync<DevicePowerException>(() =>
            service.RequestAsync(family.Id, device.Id, Guid.NewGuid(), "Parent", DevicePowerAction.Restart, 60));
        Assert.Contains("screen off", unsupported.Message, StringComparison.OrdinalIgnoreCase);

        var command = await service.RequestAsync(family.Id, device.Id, Guid.NewGuid(), "Parent", DevicePowerAction.ScreenOff, 60);
        Assert.Equal(DevicePowerAction.ScreenOff, command.Action);
        Assert.Equal(0, command.NoticeSeconds);
        Assert.Contains(hub.FakeClients.Proxy.Sent, m => m.Method == DeviceHubMethods.PowerCommand);
        provider.Dispose();
    }

    private sealed class FakeClientProxy : IClientProxy
    {
        public List<(string Method, object?[] Args)> Sent { get; } = new();
        public Task SendCoreAsync(string method, object?[] args, CancellationToken cancellationToken = default)
        {
            Sent.Add((method, args));
            return Task.CompletedTask;
        }
    }

    private sealed class FakeHubClients : IHubClients
    {
        public FakeClientProxy Proxy { get; } = new();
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

    private sealed class FakeHubContext : IHubContext<ParentalHub>
    {
        public FakeHubClients FakeClients { get; } = new();
        public IHubClients Clients => FakeClients;
        public IGroupManager Groups => throw new NotSupportedException();
    }
}
