// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.DataProtection;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job42LocationTests
{
    private sealed class NoScopes : IServiceScopeFactory
    {
        public IServiceScope CreateScope() => throw new NotSupportedException();
    }

    private sealed class Harness : IAsyncDisposable
    {
        public required ParentalDbContext Db { get; init; }
        public required Family Family { get; init; }
        public required Child Child { get; init; }
        public required ParentUser Parent { get; init; }
        public required Device Phone { get; init; }
        public required Device Pc { get; init; }
        public required Family OtherFamily { get; init; }
        public required Child OtherChild { get; init; }
        public required Device OtherPhone { get; init; }
        public required LocationService Location { get; init; }
        public required AlertService Alerts { get; init; }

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

    private static async Task<Harness> NewHarnessAsync()
    {
        var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase("job42-" + Guid.NewGuid()).Options);
        var family = new Family { Name = "Ruiz" };
        var child = new Child { FamilyId = family.Id, Name = "Emma" };
        var parent = new ParentUser
        {
            FamilyId = family.Id,
            DisplayName = "Hendry",
            UserName = "hendry-" + Guid.NewGuid().ToString("N") + "@example.test",
            Email = "hendry-" + Guid.NewGuid().ToString("N") + "@example.test",
            RoleInFamily = FamilyRole.Owner
        };
        var phone = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma's phone",
            Platform = DevicePlatform.Android, TimeZoneId = "America/Hermosillo"
        };
        var pc = new Device
        {
            FamilyId = family.Id, ChildId = child.Id, Name = "Emma's PC",
            Platform = DevicePlatform.Windows, TimeZoneId = "America/Hermosillo"
        };
        var otherFamily = new Family { Name = "Other" };
        var otherChild = new Child { FamilyId = otherFamily.Id, Name = "Leo" };
        var otherPhone = new Device
        {
            FamilyId = otherFamily.Id, ChildId = otherChild.Id, Name = "Leo's phone",
            Platform = DevicePlatform.Android, TimeZoneId = "UTC"
        };
        db.Families.AddRange(family, otherFamily);
        db.Children.AddRange(child, otherChild);
        db.Users.Add(parent);
        db.Devices.AddRange(phone, pc, otherPhone);
        await db.SaveChangesAsync();
        var events = new DashboardEventBus();
        var alerts = NewAlerts(db, events);
        var presence = new DevicePresenceService(new NoScopes(), events, NullLogger<DevicePresenceService>.Instance);
        var location = new LocationService(db, new NullHubContext(), alerts, events, presence, NullLogger<LocationService>.Instance);
        return new Harness
        {
            Db = db, Family = family, Child = child, Parent = parent, Phone = phone, Pc = pc,
            OtherFamily = otherFamily, OtherChild = otherChild, OtherPhone = otherPhone,
            Location = location, Alerts = alerts
        };
    }

    private static LocationPointDto Point(string id, double lat, double lon, DateTime recordedUtc,
        double accuracy = 10, double? speed = null, int? battery = null, bool? charging = null,
        bool mock = false, string source = "gps") =>
        new(id, lat, lon, accuracy, recordedUtc, speed, battery, charging, source, mock);

    private static LocationBatchRequest Batch(params LocationPointDto[] points) => new(points);

    [Fact]
    public void Location_permission_flag_is_additive_and_in_all()
    {
        Assert.Equal(1024, (int)ParentPermissions.Location);
        Assert.True(ParentPermissions.All.HasFlag(ParentPermissions.Location));
        Assert.True(((ParentPermissions)1023 & ParentPermissions.Location) == 0);
        Assert.Equal("Permission.Location", OpControl.Parental.Server.Auth.ParentalPolicies.Location);
        var legacy = (ParentPermissions)1023;
        Assert.False(legacy.HasFlag(ParentPermissions.Location));
    }

    [Fact]
    public void Point_validation_rejects_impossible_values_and_far_future_times()
    {
        var now = new DateTime(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc);
        Assert.Null(LocationRules.ValidatePoint(Point("a", 29.07, -110.95, now.AddMinutes(-1)), now));
        Assert.Equal("latitude", LocationRules.ValidatePoint(Point("a", 91, 0, now), now));
        Assert.Equal("longitude", LocationRules.ValidatePoint(Point("a", 0, -181, now), now));
        Assert.Equal("accuracy", LocationRules.ValidatePoint(Point("a", 29, -110, now, accuracy: -1), now));
        Assert.Equal("accuracy", LocationRules.ValidatePoint(Point("a", 29, -110, now, accuracy: 9000), now));
        Assert.Equal("speed", LocationRules.ValidatePoint(Point("a", 29, -110, now, speed: 400), now));
        Assert.Equal("battery", LocationRules.ValidatePoint(Point("a", 29, -110, now, battery: 101), now));
        Assert.Equal("future", LocationRules.ValidatePoint(Point("a", 29, -110, now.AddMinutes(6)), now));
        Assert.Equal("too-old", LocationRules.ValidatePoint(Point("a", 29, -110, now.AddDays(-31)), now));
        Assert.Equal("client-id", LocationRules.ValidatePoint(Point("", 29, -110, now), now));
        Assert.Null(LocationRules.ValidatePoint(Point("old", 29, -110, now.AddDays(-2)), now));
    }

    [Fact]
    public void Hysteresis_needs_two_points_or_clearly_outside_and_ignores_bad_accuracy()
    {
        var ignored = LocationRules.EvaluatePlace(false, null, 0, 10, accuracyMeters: 200, radiusMeters: 150);
        Assert.True(ignored.Ignored);
        Assert.Equal(PlaceTransition.None, ignored.Transition);

        var pending = LocationRules.EvaluatePlace(false, null, 0, 100, accuracyMeters: 80, radiusMeters: 150);
        Assert.Equal(PlaceTransition.None, pending.Transition);
        Assert.Equal("inside", pending.CandidateKind);
        var arrived = LocationRules.EvaluatePlace(false, "inside", 1, 100, accuracyMeters: 80, radiusMeters: 150);
        Assert.Equal(PlaceTransition.Arrived, arrived.Transition);
        Assert.True(arrived.Inside);

        var clearlyInside = LocationRules.EvaluatePlace(false, null, 0, 30, accuracyMeters: 20, radiusMeters: 150);
        Assert.Equal(PlaceTransition.Arrived, clearlyInside.Transition);

        var edge = LocationRules.EvaluatePlace(true, null, 0, 170, accuracyMeters: 80, radiusMeters: 150);
        Assert.Equal(PlaceTransition.None, edge.Transition);
        Assert.Equal("outside", edge.CandidateKind);
        var edgeBack = LocationRules.EvaluatePlace(true, "outside", 1, 140, accuracyMeters: 80, radiusMeters: 150);
        Assert.Equal(PlaceTransition.None, edgeBack.Transition);
        Assert.Null(edgeBack.CandidateKind);

        var left = LocationRules.EvaluatePlace(true, "outside", 1, 170, accuracyMeters: 80, radiusMeters: 150);
        Assert.Equal(PlaceTransition.Left, left.Transition);

        var clearlyOutside = LocationRules.EvaluatePlace(true, null, 0, 400, accuracyMeters: 30, radiusMeters: 150);
        Assert.Equal(PlaceTransition.Left, clearlyOutside.Transition);
    }

    [Fact]
    public async Task Batch_upload_is_idempotent_and_updates_last_known()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        var first = Point("p1", 29.07, -110.95, now.AddMinutes(-2));
        var second = Point("p2", 29.08, -110.94, now.AddMinutes(-1), speed: 4, battery: 80, charging: false);
        var result = await h.Location.ProcessBatchAsync(h.Phone, Batch(first, second));
        Assert.Equal(2, result.Accepted);
        Assert.Equal(0, result.Duplicates);
        Assert.Equal(2, await h.Db.LocationPoints.CountAsync());

        var again = await h.Location.ProcessBatchAsync(h.Phone, Batch(first, second));
        Assert.Equal(0, again.Accepted);
        Assert.Equal(2, again.Duplicates);
        Assert.Equal(2, await h.Db.LocationPoints.CountAsync());

        var extra = Point("p3", 29.09, -110.93, now);
        var mix = await h.Location.ProcessBatchAsync(h.Phone, Batch(second, extra));
        Assert.Equal(1, mix.Accepted);
        Assert.Equal(1, mix.Duplicates);

        var setting = await h.Db.DeviceLocationSettings.AsNoTracking().SingleAsync(s => s.DeviceId == h.Phone.Id);
        Assert.Equal(29.09, setting.LastLatitude);
        Assert.Equal(-110.93, setting.LastLongitude);
        Assert.Equal(80, setting.LastBatteryPercent);
    }

    [Fact]
    public async Task Batch_limits_and_phone_only_rules_are_enforced()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await Assert.ThrowsAsync<LocationValidationException>(() =>
            h.Location.ProcessBatchAsync(h.Pc, Batch(Point("a", 29, -110, now))));
        var tooMany = Enumerable.Range(0, LocationRules.MaxPointsPerBatch + 1)
            .Select(i => Point("p" + i, 29, -110, now)).ToArray();
        await Assert.ThrowsAsync<LocationValidationException>(() =>
            h.Location.ProcessBatchAsync(h.Phone, Batch(tooMany)));
        await Assert.ThrowsAsync<LocationValidationException>(() =>
            h.Location.ProcessBatchAsync(h.Phone, Batch(Point("bad", 29, -110, now.AddMinutes(10)))));
        Assert.Equal(0, await h.Db.LocationPoints.CountAsync());
    }

    [Fact]
    public async Task Everything_is_scoped_to_the_family()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await h.Location.ProcessBatchAsync(h.OtherPhone, Batch(Point("other1", 10, 10, now)));
        var other = await h.Db.LocationPoints.AsNoTracking().SingleAsync();
        Assert.Equal(h.OtherFamily.Id, other.FamilyId);
        Assert.Equal(h.OtherChild.Id, other.ChildId);

        await Assert.ThrowsAsync<LocationException>(() =>
            h.Location.SavePlaceAsync(h.Family.Id, h.OtherChild.Id, h.Parent.Id, null, "Home", "home", 29, -110, 150, true, true));
        var place = await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29, -110, 150, true, true);
        await Assert.ThrowsAsync<LocationException>(() =>
            h.Location.DeletePlaceAsync(h.OtherFamily.Id, h.OtherChild.Id, place.Id));
        var clamped = await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, place.Id, "Home", "home", 29, -110, 5000, true, true);
        Assert.Equal(LocationRules.MaxPlaceRadiusMeters, clamped.RadiusMeters);
        Assert.Single(await h.Location.GetPlacesAsync(h.Family.Id, h.Child.Id));
        Assert.Empty(await h.Location.GetPlacesAsync(h.OtherFamily.Id, h.OtherChild.Id));

        await Assert.ThrowsAsync<LocationException>(() =>
            h.Location.RequestCommandAsync(h.OtherFamily.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow));
        await Assert.ThrowsAsync<LocationException>(() =>
            h.Location.RequestCommandAsync(h.Family.Id, h.Pc.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow));
        var command = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow);
        Assert.Equal(h.Family.Id, command.FamilyId);
        Assert.Single(await h.Location.GetCommandsAsync(h.Family.Id, h.Child.Id, h.Phone.Id));
        Assert.Empty(await h.Location.GetCommandsAsync(h.OtherFamily.Id, h.OtherChild.Id, h.Phone.Id));
    }

    [Fact]
    public async Task Place_events_and_alerts_are_produced_for_fresh_points_and_not_for_late_ones()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        var place = await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "School", "school", 29.07, -110.95, 200, true, true);
        var fresh = await h.Location.ProcessBatchAsync(h.Phone, Batch(
            Point("s1", 29.0701, -110.9501, now.AddSeconds(-20), accuracy: 15),
            Point("s2", 29.0702, -110.9502, now.AddSeconds(-10), accuracy: 15)));
        Assert.Equal(2, fresh.Accepted);
        var placeEvent = await h.Db.LocationPlaceEvents.AsNoTracking().SingleAsync();
        Assert.Equal("arrived", placeEvent.Kind);
        Assert.True(placeEvent.AlertSent);
        var alert = await h.Db.Alerts.AsNoTracking().SingleAsync(a => a.Type == "location-arrived");
        Assert.DoesNotContain("29.070", alert.Detail);
        Assert.DoesNotContain("110.95", alert.Detail);
        Assert.DoesNotContain("-110", alert.ArgsJson ?? "");
        Assert.Contains("School", alert.Title);
        Assert.Equal(place.Id, placeEvent.PlaceId);

        // A late offline batch two hours old creates the event with its real time but no push alert.
        var lateTime = now.AddHours(-2);
        var otherPhone = h.OtherPhone;
        var otherPlace = await h.Location.SavePlaceAsync(h.OtherFamily.Id, h.OtherChild.Id, h.Parent.Id, null, "Home", "home", 10.0, 10.0, 200, true, true);
        await h.Location.ProcessBatchAsync(otherPhone, Batch(
            Point("o1", 10.00135, 10.0, lateTime.AddMinutes(-2), accuracy: 60),
            Point("o2", 10.00145, 10.0, lateTime, accuracy: 60)));
        var lateEvent = await h.Db.LocationPlaceEvents.AsNoTracking().SingleAsync(e => e.DeviceId == otherPhone.Id);
        Assert.Equal("arrived", lateEvent.Kind);
        Assert.False(lateEvent.AlertSent);
        Assert.Equal(lateTime, lateEvent.OccurredUtc);
        Assert.DoesNotContain(await h.Db.Alerts.AsNoTracking().ToListAsync(), a => a.Type == "location-arrived" && a.DeviceId == otherPhone.Id);
        Assert.Equal(otherPlace.Id, lateEvent.PlaceId);
    }

    [Fact]
    public async Task Low_battery_alerts_once_per_discharge_and_never_includes_coordinates()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29.07, -110.95, 200, true, true);
        await h.Location.ProcessBatchAsync(h.Phone, Batch(Point("b1", 29.0701, -110.9501, now.AddMinutes(-2), battery: 10, charging: false)));
        await h.Location.ProcessBatchAsync(h.Phone, Batch(Point("b2", 29.0701, -110.9501, now.AddMinutes(-1), battery: 8, charging: false)));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "location-low-battery"));
        var alert = await h.Db.Alerts.AsNoTracking().FirstAsync(a => a.Type == "location-low-battery");
        Assert.Contains("Home", alert.Detail);
        Assert.DoesNotContain("29.07", alert.Detail);
        Assert.DoesNotContain("110.95", alert.ArgsJson ?? "");

        await h.Location.ProcessBatchAsync(h.Phone, Batch(Point("b3", 29.0701, -110.9501, now, battery: 60, charging: true)));
        await h.Location.ProcessBatchAsync(h.Phone, Batch(Point("b4", 29.0701, -110.9501, now.AddSeconds(5), battery: 10, charging: false)));
        Assert.Equal(2, await h.Db.Alerts.CountAsync(a => a.Type == "location-low-battery"));
    }

    [Fact]
    public async Task Status_reports_raise_off_permission_and_restore_alerts_without_duplicates()
    {
        await using var h = await NewHarnessAsync();
        await h.Location.ProcessStatusAsync(h.Phone, new LocationStatusRequest("background-missing", true));
        await h.Location.ProcessStatusAsync(h.Phone, new LocationStatusRequest("background-missing", true));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "location-permission"));
        Assert.Equal(1, await h.Db.ClientTamperEvents.CountAsync(e => e.Kind == "location-permission-changed" && e.Detail == "background-missing"));

        await h.Location.ProcessStatusAsync(h.Phone, new LocationStatusRequest("granted", true));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "location-restored"));
        await h.Location.ProcessStatusAsync(h.Phone, new LocationStatusRequest("granted", false));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "location-off"));
        await h.Location.ProcessStatusAsync(h.Phone, new LocationStatusRequest("approximate", true));
        Assert.Equal(2, await h.Db.Alerts.CountAsync(a => a.Type == "location-permission"));
    }

    [Fact]
    public async Task Mock_locations_are_flagged_to_the_parent_and_do_not_trigger_place_events()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29.07, -110.95, 200, true, true);
        await h.Location.ProcessBatchAsync(h.Phone, Batch(
            Point("m1", 29.0701, -110.9501, now.AddSeconds(-20), mock: true),
            Point("m2", 29.0702, -110.9502, now.AddSeconds(-10), mock: true)));
        Assert.Equal(1, await h.Db.Alerts.CountAsync(a => a.Type == "location-mock"));
        Assert.Empty(await h.Db.LocationPlaceEvents.AsNoTracking().ToListAsync());
        var setting = await h.Db.DeviceLocationSettings.AsNoTracking().SingleAsync();
        Assert.True(setting.IsMock);
    }

    [Fact]
    public async Task Commands_expire_and_never_run_late()
    {
        await using var h = await NewHarnessAsync();
        var locate = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow);
        Assert.Equal(LocationCommandStatus.Pending, locate.Status);
        Assert.True(locate.ExpiresUtc <= DateTime.UtcNow.AddSeconds(61));
        var duplicate = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow);
        Assert.Equal(locate.Id, duplicate.Id);

        var ring = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.RingPhone);
        Assert.True(ring.ExpiresUtc > DateTime.UtcNow.AddMinutes(9));

        var expiredAt = locate.ExpiresUtc.AddSeconds(1);
        var count = await h.Location.SweepCommandsAsync(expiredAt);
        Assert.Equal(1, count);
        var expired = await h.Db.LocationCommands.AsNoTracking().FirstAsync(c => c.Id == locate.Id);
        Assert.Equal(LocationCommandStatus.Expired, expired.Status);
        var pendingOnConnect = await h.Location.GetPendingOnConnectAsync(h.Phone);
        Assert.DoesNotContain(pendingOnConnect, c => c.Id == locate.Id);

        // A result arriving after expiry is ignored.
        await h.Location.ApplyCommandResultAsync(h.Phone.Id, new LocationCommandResultDto(locate.Id, LocationCommandKinds.LocateNow, "answered", null, DateTime.UtcNow));
        var still = await h.Db.LocationCommands.AsNoTracking().FirstAsync(c => c.Id == locate.Id);
        Assert.Equal(LocationCommandStatus.Expired, still.Status);
    }

    [Fact]
    public async Task Live_commands_record_acceptance_and_stop()
    {
        await using var h = await NewHarnessAsync();
        var start = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.StartLive);
        Assert.True(start.ExpiresUtc <= DateTime.UtcNow.AddSeconds(61));
        await h.Location.ApplyCommandResultAsync(h.Phone.Id, new LocationCommandResultDto(start.Id, LocationCommandKinds.StartLive, "accepted", null, DateTime.UtcNow));
        var accepted = await h.Db.LocationCommands.AsNoTracking().FirstAsync(c => c.Id == start.Id);
        Assert.Equal(LocationCommandStatus.Accepted, accepted.Status);
        Assert.NotNull(accepted.LiveUntilUtc);
        Assert.NotNull(await h.Location.GetLiveUntilUtcAsync(h.Phone.Id, DateTime.UtcNow));
        Assert.Null(await h.Location.GetLiveUntilUtcAsync(h.Phone.Id, DateTime.UtcNow.AddMinutes(11)));

        var stop = await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.StopLive);
        await h.Location.ApplyCommandResultAsync(h.Phone.Id, new LocationCommandResultDto(stop.Id, LocationCommandKinds.StopLive, "answered", null, DateTime.UtcNow));
        Assert.Null(await h.Location.GetLiveUntilUtcAsync(h.Phone.Id, DateTime.UtcNow));
    }

    [Fact]
    public async Task Retention_purge_keeps_the_configured_window_and_off_keeps_only_the_last_position()
    {
        await using var h = await NewHarnessAsync();
        var now = new DateTime(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc);
        await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29.07, -110.95, 200, true, true);
        await h.Location.ProcessBatchAsync(h.Phone, Batch(
            Point("old1", 29.07, -110.95, now.AddDays(-20)),
            Point("old2", 29.07, -110.95, now.AddDays(-10)),
            Point("new1", 29.07, -110.95, now.AddDays(-1)),
            Point("new2", 29.07, -110.95, now.AddHours(-1))));
        await h.Location.SaveHistoryDaysAsync(h.Family.Id, 7);
        var removed = await h.Location.PurgeFamilyAsync(h.Family.Id, now);
        Assert.Equal(2, removed);
        var remaining = await h.Db.LocationPoints.AsNoTracking().OrderBy(p => p.RecordedUtc).Select(p => p.ClientId).ToListAsync();
        Assert.Equal(["new1", "new2"], remaining);
        await Assert.ThrowsAsync<LocationException>(() => h.Location.SaveHistoryDaysAsync(h.Family.Id, 14));

        await h.Location.SaveHistoryDaysAsync(h.Family.Id, 0);
        await h.Location.PurgeFamilyAsync(h.Family.Id, now);
        var lastOnly = await h.Db.LocationPoints.AsNoTracking().Select(p => p.ClientId).ToListAsync();
        Assert.Equal(["new2"], lastOnly);
        Assert.Empty(await h.Db.LocationPlaceEvents.AsNoTracking().ToListAsync());
    }

    [Fact]
    public async Task Delete_history_clears_points_events_states_and_last_known_but_keeps_places()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29.07, -110.95, 200, true, true);
        await h.Location.ProcessBatchAsync(h.Phone, Batch(
            Point("d1", 29.0701, -110.9501, now.AddSeconds(-20)),
            Point("d2", 29.0702, -110.9502, now.AddSeconds(-10))));
        Assert.Single(await h.Db.LocationPlaceEvents.AsNoTracking().ToListAsync());
        var removed = await h.Location.DeleteHistoryAsync(h.Family.Id);
        Assert.Equal(2, removed);
        Assert.Empty(await h.Db.LocationPoints.AsNoTracking().ToListAsync());
        Assert.Empty(await h.Db.LocationPlaceEvents.AsNoTracking().ToListAsync());
        Assert.Empty(await h.Db.LocationPlaceStates.AsNoTracking().ToListAsync());
        var setting = await h.Db.DeviceLocationSettings.AsNoTracking().SingleAsync();
        Assert.Null(setting.LastLatitude);
        Assert.Null(setting.LastRecordedUtc);
        Assert.Single(await h.Location.GetPlacesAsync(h.Family.Id, h.Child.Id));
    }

    [Fact]
    public async Task Location_rows_leave_with_the_child_and_device_helpers()
    {
        await using var h = await NewHarnessAsync();
        var now = DateTime.UtcNow;
        await h.Location.SavePlaceAsync(h.Family.Id, h.Child.Id, h.Parent.Id, null, "Home", "home", 29.07, -110.95, 200, true, true);
        await h.Location.ProcessBatchAsync(h.Phone, Batch(
            Point("e1", 29.0701, -110.9501, now.AddSeconds(-20)),
            Point("e2", 29.0702, -110.9502, now.AddSeconds(-10))));
        await h.Location.RequestCommandAsync(h.Family.Id, h.Phone.Id, h.Parent.Id, "Hendry", LocationCommandKinds.LocateNow);
        await h.Location.DeleteForDeviceAsync(h.Phone.Id);
        Assert.Empty(await h.Db.LocationPoints.AsNoTracking().Where(p => p.DeviceId == h.Phone.Id).ToListAsync());
        Assert.Empty(await h.Db.LocationPlaceEvents.AsNoTracking().Where(e => e.DeviceId == h.Phone.Id).ToListAsync());
        Assert.Empty(await h.Db.DeviceLocationSettings.AsNoTracking().Where(s => s.DeviceId == h.Phone.Id).ToListAsync());
        Assert.Empty(await h.Db.LocationCommands.AsNoTracking().Where(c => c.DeviceId == h.Phone.Id).ToListAsync());
        Assert.Single(await h.Location.GetPlacesAsync(h.Family.Id, h.Child.Id));

        await h.Location.ProcessBatchAsync(h.Phone, Batch(Point("e3", 29.0701, -110.9501, now)));
        await h.Location.DeleteForChildAsync(h.Family.Id, h.Child.Id);
        Assert.Empty(await h.Db.LocationPoints.AsNoTracking().Where(p => p.ChildId == h.Child.Id).ToListAsync());
        Assert.Empty(await h.Db.LocationPlaces.AsNoTracking().Where(p => p.ChildId == h.Child.Id).ToListAsync());
    }

    [Fact]
    public void Stale_wording_thresholds_and_age_buckets()
    {
        var now = new DateTime(2026, 12, 23, 12, 0, 0, DateTimeKind.Utc);
        Assert.True(LocationRules.IsStale(null, now));
        Assert.False(LocationRules.IsStale(now.AddMinutes(-9), now));
        Assert.True(LocationRules.IsStale(now.AddMinutes(-11), now));
        Assert.Equal("now", LocationRules.AgeBucket(TimeSpan.FromSeconds(30)));
        Assert.Equal("minutes", LocationRules.AgeBucket(TimeSpan.FromMinutes(2)));
        Assert.Equal(2, LocationRules.AgeAmount(TimeSpan.FromMinutes(2)));
        Assert.Equal("hours", LocationRules.AgeBucket(TimeSpan.FromHours(3)));
        Assert.Equal(3, LocationRules.AgeAmount(TimeSpan.FromHours(3)));
        Assert.Equal("days", LocationRules.AgeBucket(TimeSpan.FromDays(2)));
        Assert.Equal(2, LocationRules.AgeAmount(TimeSpan.FromDays(2)));
        Assert.True(LocationRules.IsMoving(2.0));
        Assert.False(LocationRules.IsMoving(0.2));
    }

    private static string Root()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }

    private static string Read(params string[] parts) =>
        File.ReadAllText(Path.Combine(new[] { Root() }.Concat(parts).ToArray()));

    [Fact]
    public async Task Map_style_urls_are_a_server_setting_with_defaults_and_validation()
    {
        await using var h = await NewHarnessAsync();
        var defaults = await h.Location.GetMapStylesAsync();
        Assert.Equal(LocationMapDefaults.DarkStyleUrl, defaults.DarkUrl);
        Assert.Equal(LocationMapDefaults.LightStyleUrl, defaults.LightUrl);
        await h.Location.SaveMapStylesAsync("https://maps.example.test/dark.json", "https://maps.example.test/light.json");
        var saved = await h.Location.GetMapStylesAsync();
        Assert.Equal("https://maps.example.test/dark.json", saved.DarkUrl);
        Assert.Equal("https://maps.example.test/light.json", saved.LightUrl);
        await Assert.ThrowsAsync<LocationException>(() => h.Location.SaveMapStylesAsync("javascript:alert(1)", ""));
        await Assert.ThrowsAsync<LocationException>(() => h.Location.SaveMapStylesAsync("not a url", ""));
    }

    [Fact]
    public void Location_page_and_nav_are_wired_with_the_location_permission()
    {
        var nav = Read("src", "OpControl.Parental.Server", "Components", "Shared", "SchoolNav.razor");
        Assert.Contains("ParentPermissions.Location", nav);
        Assert.Contains("\"/location\"", nav);
        Assert.Contains("Nav.Location", nav);

        var page = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Location.razor");
        Assert.Contains("@page \"/location\"", page);
        Assert.Contains("ParentPermissions.Location", page);
        Assert.Contains("ocpLocationInit", page);
        Assert.Contains("LocateNow", page);
        Assert.Contains("StartLive", page);
        Assert.Contains("RingPhone", page);
        Assert.Contains("Location.DeleteHistoryConfirm", page);
        Assert.Contains("Location.HistoryOff", page);
        Assert.Contains("Location.OpenInMaps", page);
        Assert.DoesNotContain("unpkg", page);
        Assert.DoesNotContain("cdn.", page);
    }

    [Fact]
    public void Map_code_is_local_and_loaded_only_by_the_location_page()
    {
        var script = Read("src", "OpControl.Parental.Server", "wwwroot", "js", "location.js");
        Assert.Contains("/vendor/maplibre/maplibre-gl.js", script);
        Assert.Contains("/vendor/maplibre/maplibre-gl.css", script);
        Assert.Contains("AttributionControl", script);
        Assert.Contains("t-light", script);
        var app = Read("src", "OpControl.Parental.Server", "Components", "App.razor");
        // The small bridge is on every page; the map library itself is only fetched by the Location page.
        Assert.Contains("/js/location.js", app);
        Assert.DoesNotContain("maplibre", app);
        var vendor = Path.Combine(Root(), "src", "OpControl.Parental.Server", "wwwroot", "vendor", "maplibre");
        Assert.True(new FileInfo(Path.Combine(vendor, "maplibre-gl.js")).Length > 100_000);
        Assert.True(File.Exists(Path.Combine(vendor, "maplibre-gl.css")));
        Assert.True(File.Exists(Path.Combine(vendor, "LICENSE.txt")));
        var notices = Read("THIRD-PARTY-NOTICES.md");
        Assert.Contains("MapLibre GL JS", notices);
    }

    [Fact]
    public void Home_has_a_small_location_summary_with_the_permission()
    {
        var home = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Home.razor");
        Assert.Contains("_canLocation", home);
        Assert.Contains("ParentPermissions.Location", home);
        Assert.Contains("href=\"/location\"", home);
        Assert.Contains("LocationRules.IsStale", home);
        Assert.Contains("Location.AtPlace", home);
        Assert.Contains("Location.LastKnownAgo", home);
        var location = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Location.razor");
        Assert.Contains("Location.AlertArrive", location);
        Assert.Contains("Location.AlertLeave", location);
        Assert.Contains("Location.UseCurrentPosition", location);
        Assert.Contains("Location.PreviousDay", location);
        Assert.Contains("Location.NextDay", location);
    }

    [Fact]
    public void Team_page_lists_the_location_permission()
    {
        var team = Read("src", "OpControl.Parental.Server", "Components", "Pages", "Team.razor");
        Assert.Contains("ParentPermissions.Location", team);
        Assert.Contains("Team.Perm.Location", team);
    }
}
