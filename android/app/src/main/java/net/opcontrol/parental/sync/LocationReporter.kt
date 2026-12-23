// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import net.opcontrol.parental.core.LocationPermissionPolicy
import net.opcontrol.parental.core.LocationPermissionReport
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.LocationStatusRequest
import net.opcontrol.parental.storage.LocationStore
import java.time.Instant

/** Builds and queues the phone's location permission/status report whenever it changes. */
object LocationReporter {
    fun buildStatus(context: Context): Pair<LocationStatusRequest, LocationPermissionReport> {
        val report = DevicePermissions.locationReport(context.applicationContext)
        val mock = LocationStore.lastFix()?.isMock == true
        val request = LocationStatusRequest(
            permissionState = report.permissionState,
            locationEnabled = report.locationEnabled,
            isMock = mock,
            occurredUtc = Instant.now().toString()
        )
        return request to report
    }

    fun reportIfChanged(context: Context, force: Boolean = false): LocationPermissionReport {
        val app = context.applicationContext
        val (request, report) = buildStatus(app)
        val key = LocationPermissionPolicy.statusKey(report, request.isMock)
        if (force || LocationPermissionPolicy.shouldReport(LocationStore.lastStatusKey(), key)) {
            LocationStore.setLastStatusKey(key)
            AppRepository.appendLocationStatus(request)
            DeviceSyncManager.kick()
        }
        return report
    }
}
