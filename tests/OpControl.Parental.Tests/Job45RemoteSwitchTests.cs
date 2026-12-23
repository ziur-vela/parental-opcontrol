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

public class Job45RemoteSwitchTests
{
    [Fact]
    public async Task Camera_switch_sends_hub_message_only_for_camera_sessions()
    {
        var services = new ServiceCollection();
        var database = "job45-switch-" + Guid.NewGuid();
        services.AddDbContext<ParentalDbContext>(o => o.UseInMemoryDatabase(database));
        services.AddLogging();
        var provider = services.BuildServiceProvider();
        using var scope = provider.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var device = new Device { FamilyId = family.Id, ChildId = child.Id, Name = "Phone", Platform = DevicePlatform.Android, NotifyOnline = false, NotifyOffline = false };
        db.AddRange(family, child, device);
        var camera = new RemoteSession { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, Kind = RemoteSessionKind.Camera, Status = RemoteSessionStatus.Active };
        var screen = new RemoteSession { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, Kind = RemoteSessionKind.Screen, Status = RemoteSessionStatus.Active };
        db.RemoteSessions.AddRange(camera, screen);
        await db.SaveChangesAsync();

        var registry = new RemoteSessionRegistry(provider.GetRequiredService<IServiceScopeFactory>(), NullLogger<RemoteSessionRegistry>.Instance);
        registry.Ensure(camera.Id, DateTime.UtcNow.AddMinutes(5));
        registry.Ensure(screen.Id, DateTime.UtcNow.AddMinutes(5));
        var hub = new FakeHubContext();
        var consent = new CameraConsentService(db);
        var service = new RemoteSessionService(db, hub, registry, consent, NullLogger<RemoteSessionService>.Instance);

        Assert.True(await service.SwitchCameraAsync(camera.Id, family.Id, "back"));
        var sent = Assert.Single(hub.FakeClients.Proxy.Sent, m => m.Method == DeviceHubMethods.RemoteCameraSwitch);
        var payload = Assert.IsType<RemoteCameraSwitchRequest>(sent.Args[0]);
        Assert.Equal(camera.Id, payload.SessionId);
        Assert.Equal("back", payload.CameraFacing);

        Assert.False(await service.SwitchCameraAsync(screen.Id, family.Id, "back"));
        Assert.False(await service.SwitchCameraAsync(Guid.NewGuid(), family.Id, "back"));
        provider.Dispose();
    }

    [Fact]
    public void Remote_page_and_script_wire_in_session_camera_switch()
    {
        var root = FindRoot();
        var razor = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Components", "Pages", "Remote.razor"));
        Assert.Contains("ocpRemote.switchCamera", razor, StringComparison.Ordinal);
        Assert.Contains("_activeKind", razor, StringComparison.Ordinal);
        var js = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "wwwroot", "js", "remote.js"));
        Assert.Contains("switchCamera(facing)", js, StringComparison.Ordinal);
        Assert.Contains("/camera'", js, StringComparison.Ordinal);
        var program = File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Server", "Program.cs"));
        Assert.Contains("/api/remote/sessions/{sessionId:guid}/camera", program, StringComparison.Ordinal);
        Assert.Contains("RemoteCameraSwitch", File.ReadAllText(Path.Combine(root, "src", "OpControl.Parental.Contracts", "Contracts.cs")), StringComparison.Ordinal);
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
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
