// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class FamilyMembersTests
{
    private static ParentalDbContext NewDb() => new(new DbContextOptionsBuilder<ParentalDbContext>()
        .UseInMemoryDatabase("members-" + Guid.NewGuid()).Options);

    [Fact]
    public async Task A_child_is_added_with_its_lock_and_limits_and_names_are_checked()
    {
        await using var db = NewDb();
        var family = new Family { Name = "Family" };
        db.Families.Add(family);
        await db.SaveChangesAsync();
        var service = new FamilyMembersService(db);

        var child = await service.AddChildAsync(family.Id, "  Leo ", new DateOnly(2018, 7, 5));
        Assert.Equal("Leo", child.Name);
        Assert.False((await db.LockStates.SingleAsync(x => x.ChildId == child.Id)).ManualLock);
        Assert.Equal(1, await db.ScreenTimeLimits.CountAsync(x => x.ChildId == child.Id));
        var taken = await Assert.ThrowsAsync<InvalidOperationException>(() => service.AddChildAsync(family.Id, "leo", null));
        Assert.Contains("leo", taken.Message);
        await Assert.ThrowsAsync<InvalidOperationException>(() => service.AddChildAsync(family.Id, "  ", null));
        await Assert.ThrowsAsync<InvalidOperationException>(() => service.AddChildAsync(family.Id, "Ana", DateOnly.FromDateTime(DateTime.UtcNow.AddDays(3))));
        Assert.Equal(1, await db.Children.CountAsync());
    }

    [Fact]
    public async Task A_removed_device_loses_access_and_its_apps_but_keeps_its_history()
    {
        await using var db = NewDb();
        var family = new Family { Name = "Family" };
        var child = new Child { FamilyId = family.Id, Name = "Child" };
        var token = SecretToken.NewToken();
        var device = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "OLD-LAPTOP",
            CredentialHash = SecretToken.Hash(token), CredentialExpiresUtc = DateTime.UtcNow.AddDays(5)
        };
        db.AddRange(family, child, device,
            new InstalledApp { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, Identity = "win32:a.exe", DisplayName = "A", IsNew = true },
            new UsageInterval { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, AppIdentity = "win32:a.exe", StartUtc = DateTime.UtcNow, DurationSeconds = 60 });
        await db.SaveChangesAsync();
        Assert.NotNull(await new DeviceAuthService(db).ValidateAsync(token, default));
        var service = new FamilyMembersService(db);

        await Assert.ThrowsAsync<InvalidOperationException>(() => service.RemoveDeviceAsync(Guid.NewGuid(), device.Id, null));
        await service.RemoveDeviceAsync(family.Id, device.Id, null);

        Assert.Null(await new DeviceAuthService(db).ValidateAsync(token, default));
        Assert.NotNull((await db.InstalledApps.SingleAsync()).RemovedUtc);
        Assert.Equal(1, await db.UsageIntervals.CountAsync());
        Assert.Equal("device-removed", (await db.OverrideEvents.SingleAsync()).Option);
        await Assert.ThrowsAsync<InvalidOperationException>(() => service.RemoveDeviceAsync(family.Id, device.Id, null));
    }

    [Fact]
    public async Task A_device_removed_by_mistake_comes_back_with_the_same_access_and_apps()
    {
        await using var db = NewDb();
        var family = new Family { Name = "Family" };
        var child = new Child { FamilyId = family.Id, Name = "Child" };
        var token = SecretToken.NewToken();
        var device = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Phone",
            CredentialHash = SecretToken.Hash(token), CredentialExpiresUtc = DateTime.UtcNow.AddDays(5)
        };
        db.AddRange(family, child, device,
            new InstalledApp { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, Identity = "android:kept", DisplayName = "Kept" },
            new InstalledApp { FamilyId = family.Id, ChildId = child.Id, DeviceId = device.Id, Identity = "android:old", DisplayName = "Old", RemovedUtc = DateTime.UtcNow.AddDays(-9) });
        await db.SaveChangesAsync();
        var service = new FamilyMembersService(db);
        Assert.Empty(await service.RecentlyRemovedAsync(family.Id));
        await Assert.ThrowsAsync<InvalidOperationException>(() => service.RestoreDeviceAsync(family.Id, device.Id, null));

        await service.RemoveDeviceAsync(family.Id, device.Id, null);
        Assert.Equal(device.Id, (await service.RecentlyRemovedAsync(family.Id)).Single().Device.Id);
        Assert.Empty(await service.RecentlyRemovedAsync(Guid.NewGuid()));
        await Assert.ThrowsAsync<InvalidOperationException>(() => service.RestoreDeviceAsync(Guid.NewGuid(), device.Id, null));
        await service.RestoreDeviceAsync(family.Id, device.Id, null);

        Assert.NotNull(await new DeviceAuthService(db).ValidateAsync(token, default));
        Assert.Empty(await service.RecentlyRemovedAsync(family.Id));
        Assert.Null((await db.InstalledApps.SingleAsync(a => a.Identity == "android:kept")).RemovedUtc);
        Assert.NotNull((await db.InstalledApps.SingleAsync(a => a.Identity == "android:old")).RemovedUtc);
    }
}
