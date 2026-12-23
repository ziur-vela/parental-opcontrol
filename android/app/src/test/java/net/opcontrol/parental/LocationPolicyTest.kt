// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LocationPermissionPolicy
import net.opcontrol.parental.core.LocationSamplingPolicy
import net.opcontrol.parental.core.OfflineQueuePolicy
import net.opcontrol.parental.core.RemovalScreen
import net.opcontrol.parental.core.TamperGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

class LocationPolicyTest {
    @Test
    fun permission_states_cover_denied_approximate_background_missing_and_granted() {
        val denied = LocationPermissionPolicy.classify(false, false, false, 34, true)
        assertEquals("denied", denied.permissionState)
        assertFalse(denied.foreground)
        assertFalse(denied.usable)
        assertFalse(denied.setupComplete)

        val approximate = LocationPermissionPolicy.classify(false, true, true, 34, true)
        assertEquals("approximate", approximate.permissionState)
        assertTrue(approximate.foreground)
        assertFalse(approximate.precise)
        assertTrue(approximate.usable)
        assertFalse(approximate.setupComplete)

        val backgroundMissing = LocationPermissionPolicy.classify(true, true, false, 34, true)
        assertEquals("background-missing", backgroundMissing.permissionState)
        assertTrue(backgroundMissing.foreground)
        assertFalse(backgroundMissing.background)
        assertFalse(backgroundMissing.usable)
        assertFalse(backgroundMissing.setupComplete)

        val granted = LocationPermissionPolicy.classify(true, true, true, 34, true)
        assertEquals("granted", granted.permissionState)
        assertTrue(granted.usable)
        assertTrue(granted.setupComplete)

        val disabled = LocationPermissionPolicy.classify(true, true, true, 34, false)
        assertEquals("granted", disabled.permissionState)
        assertFalse(disabled.usable)
        assertFalse(disabled.setupComplete)

        val android9 = LocationPermissionPolicy.classify(true, true, false, 28, true)
        assertEquals("granted", android9.permissionState)
        assertTrue(android9.background)
        assertTrue(android9.setupComplete)
    }

    @Test
    fun status_reporting_detects_downgrades() {
        val granted = LocationPermissionPolicy.classify(true, true, true, 34, true)
        val downgraded = LocationPermissionPolicy.classify(true, true, false, 34, true)
        val keyGranted = LocationPermissionPolicy.statusKey(granted, false)
        val keyDowngraded = LocationPermissionPolicy.statusKey(downgraded, false)
        assertTrue(LocationPermissionPolicy.shouldReport(null, keyGranted))
        assertFalse(LocationPermissionPolicy.shouldReport(keyGranted, keyGranted))
        assertTrue(LocationPermissionPolicy.shouldReport(keyGranted, keyDowngraded))
        assertTrue(LocationPermissionPolicy.shouldReport(keyDowngraded, LocationPermissionPolicy.statusKey(downgraded, true)))
    }

    @Test
    fun sampling_policy_saves_battery_when_still_and_caps_live_and_ring() {
        assertEquals(LocationSamplingPolicy.MOVING_INTERVAL_MS, LocationSamplingPolicy.sampleIntervalMs(true, false))
        assertEquals(LocationSamplingPolicy.STILL_INTERVAL_MS, LocationSamplingPolicy.sampleIntervalMs(false, false))
        assertEquals(LocationSamplingPolicy.LIVE_INTERVAL_MS, LocationSamplingPolicy.sampleIntervalMs(false, true))
        assertEquals(300_000L, LocationSamplingPolicy.MOVING_INTERVAL_MS)
        assertEquals(1_800_000L, LocationSamplingPolicy.STILL_INTERVAL_MS)
        assertTrue(LocationSamplingPolicy.LIVE_INTERVAL_MS in 5_000L..10_000L)
        assertTrue(LocationSamplingPolicy.isMoving(2.5f))
        assertFalse(LocationSamplingPolicy.isMoving(0.3f))
        assertFalse(LocationSamplingPolicy.isMoving(null))

        val started = 1_000_000L
        assertEquals(started + 600_000L, LocationSamplingPolicy.liveUntilMs(started))
        assertEquals(600_000L, LocationSamplingPolicy.liveRemainingMs(LocationSamplingPolicy.liveUntilMs(started), started))
        assertTrue(LocationSamplingPolicy.isLiveActive(LocationSamplingPolicy.liveUntilMs(started), started + 599_000L))
        assertFalse(LocationSamplingPolicy.isLiveActive(LocationSamplingPolicy.liveUntilMs(started), started + 600_000L))
        assertEquals(0L, LocationSamplingPolicy.liveRemainingMs(LocationSamplingPolicy.liveUntilMs(started), started + 999_000L))

        assertEquals(120_000L, LocationSamplingPolicy.ringRemainingMs(started, started))
        assertTrue(LocationSamplingPolicy.ringActive(started, started + 119_000L))
        assertFalse(LocationSamplingPolicy.ringActive(started, started + 120_000L))
    }

    @Test
    fun command_expiry_rejects_missing_past_now_and_accepts_future() {
        val now = Instant.parse("2026-12-23T12:00:00Z")
        assertFalse(LocationSamplingPolicy.isCommandExpired("2026-12-23T12:01:00Z", now))
        assertTrue(LocationSamplingPolicy.isCommandExpired("2026-12-23T11:59:59Z", now))
        assertTrue(LocationSamplingPolicy.isCommandExpired("2026-12-23T12:00:00Z", now))
        assertTrue(LocationSamplingPolicy.isCommandExpired(null, now))
        assertTrue(LocationSamplingPolicy.isCommandExpired("nonsense", now))
    }

    @Test
    fun offline_queue_drops_oldest_first_and_respects_the_cap() {
        val full = (1..LocationSamplingPolicy.MAX_OFFLINE_POINTS).toList()
        assertEquals(full, OfflineQueuePolicy.thinOldestFirst(full, LocationSamplingPolicy.MAX_OFFLINE_POINTS))
        val over = (1..LocationSamplingPolicy.MAX_OFFLINE_POINTS + 40).toList()
        val thinned = OfflineQueuePolicy.thinOldestFirst(over, LocationSamplingPolicy.MAX_OFFLINE_POINTS)
        assertEquals(LocationSamplingPolicy.MAX_OFFLINE_POINTS, thinned.size)
        assertEquals(41, thinned.first())
        assertEquals(LocationSamplingPolicy.MAX_OFFLINE_POINTS + 40, thinned.last())
        assertEquals(1, OfflineQueuePolicy.overflowBeforeAppend(LocationSamplingPolicy.MAX_OFFLINE_POINTS, LocationSamplingPolicy.MAX_OFFLINE_POINTS))
        assertEquals(3, OfflineQueuePolicy.overflowBeforeAppend(LocationSamplingPolicy.MAX_OFFLINE_POINTS + 2, LocationSamplingPolicy.MAX_OFFLINE_POINTS))
        assertEquals(0, OfflineQueuePolicy.overflowBeforeAppend(10, LocationSamplingPolicy.MAX_OFFLINE_POINTS))
    }

    @Test
    fun mock_locations_are_flagged_from_either_api() {
        assertTrue(LocationSamplingPolicy.isMock(true, false))
        assertTrue(LocationSamplingPolicy.isMock(false, true))
        assertTrue(LocationSamplingPolicy.isMock(true, true))
        assertFalse(LocationSamplingPolicy.isMock(false, false))
    }

    @Test
    fun tamper_guard_protects_our_location_permission_page_conservatively() {
        val labels = listOf("Parental OpControl")
        val english = TamperGuard.detect(
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity",
            listOf("Parental OpControl", "Location", "Allow all the time", "Don't allow"),
            "net.opcontrol.parental",
            labels
        )
        assertEquals(RemovalScreen.LOCATION_PERMISSION, english)
        val spanish = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.location.LocationPermissionActivity",
            listOf("Parental OpControl", "Ubicación", "Permitir todo el tiempo"),
            "net.opcontrol.parental",
            labels
        )
        assertEquals(RemovalScreen.LOCATION_PERMISSION, spanish)
        val otherApp = TamperGuard.detect(
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity",
            listOf("Camera", "Allow all the time"),
            "net.opcontrol.parental",
            labels
        )
        assertEquals(RemovalScreen.NONE, otherApp)
        val wifi = TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.wifi.WifiSettings",
            listOf("Wi-Fi", "Location"),
            "net.opcontrol.parental",
            labels
        )
        assertEquals(RemovalScreen.NONE, wifi)
        assertEquals(RemovalScreen.APP_INFO, TamperGuard.detect(
            "com.android.settings",
            "com.android.settings.applications.InstalledAppDetails",
            listOf("Parental OpControl", "Permissions"),
            "net.opcontrol.parental",
            labels
        ))
    }

    @Test
    fun source_wiring_has_location_permissions_and_services() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (permission in listOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.FOREGROUND_SERVICE_LOCATION"
        )) {
            assertTrue("missing $permission", manifest.contains(permission))
        }
        assertTrue(manifest.contains("service.LocationForegroundService"))
        assertTrue(manifest.contains("foregroundServiceType=\"location\""))
        assertTrue(manifest.contains("ui.RingActivity"))
        assertTrue(manifest.contains("service.RingActionReceiver"))
        assertTrue(manifest.contains("USE_FULL_SCREEN_INTENT"))

        val tracker = File("src/main/java/net/opcontrol/parental/sync/LocationTracker.kt").readText()
        assertTrue(tracker.contains("LocationManager.FUSED_PROVIDER"))
        assertTrue(tracker.contains("GPS_PROVIDER"))
        assertTrue(tracker.contains("NETWORK_PROVIDER"))
        assertFalse(tracker.contains("com.google.android.gms"))

        val connection = File("src/main/java/net/opcontrol/parental/service/ConnectionService.kt").readText()
        assertTrue(connection.contains("DeviceHubMethods.LocationCommand"))
        assertTrue(connection.contains("ReportLocationCommandResult"))
        assertTrue(connection.contains("isCommandExpired"))
        assertTrue(connection.contains("handleLocationCommand"))
        assertTrue(connection.contains("LocateNow") && connection.contains("StartLive") &&
            connection.contains("StopLive") && connection.contains("RingPhone") && connection.contains("StopRing"))

        val sync = File("src/main/java/net/opcontrol/parental/sync/DeviceSyncManager.kt").readText()
        assertTrue(sync.contains("api/device/location/points"))
        assertTrue(sync.contains("api/device/location/status"))
    }

    @Test
    fun setup_checklist_my_opcontrol_and_strings_cover_location() {
        val checklist = File("src/main/java/net/opcontrol/parental/ui/SetupChecklistScreen.kt").readText()
        assertTrue(checklist.contains("ACCESS_FINE_LOCATION"))
        assertTrue(checklist.contains("ACCESS_COARSE_LOCATION"))
        assertTrue(checklist.contains("ACCESS_BACKGROUND_LOCATION"))
        assertTrue(checklist.contains("setup_location_title"))
        assertTrue(checklist.contains("setup_location_background_title"))
        val myOpControl = File("src/main/java/net/opcontrol/parental/ui/MyOpControlScreen.kt").readText()
        assertTrue(myOpControl.contains("kid_location_visible"))
        assertTrue(myOpControl.contains("LocationVisibleCard"))
        assertTrue(myOpControl.contains("RulesTab(palette, state, setupStatus)"))
        val en = File("src/main/res/values/strings.xml").readText()
        val es = File("src/main/res/values-es/strings.xml").readText()
        for (key in listOf(
            "location_notification_title", "setup_location_title", "setup_location_background_title",
            "kid_location_visible", "kid_location_state_granted", "tamper_location_title",
            "ring_title", "ring_stop", "tamper_location_body"
        )) {
            assertTrue("EN missing $key", en.contains("name=\"$key\""))
            assertTrue("ES missing $key", es.contains("name=\"$key\""))
        }
        assertTrue(!en.contains("—"))
        assertTrue(!es.contains("—"))
    }
}
