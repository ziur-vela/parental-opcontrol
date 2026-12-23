// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import net.opcontrol.parental.core.LocationSamplingPolicy
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.service.LocationForegroundService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.LocationPointDto
import net.opcontrol.parental.storage.LocationStore
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class LocatedFix(val point: LocationPointDto, val fresh: Boolean)

/**
 * Platform LocationManager sampler. No Google Play services: uses the fused
 * provider when the platform has it, otherwise GPS and network providers.
 */
class LocationTracker(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPoint: (LocationPointDto) -> Unit
) {
    private val appContext = context.applicationContext
    private val locationManager: LocationManager?
        get() = try { appContext.getSystemService(LocationManager::class.java) } catch (_: Exception) { null }
    private var job: Job? = null
    @Volatile private var lastUploadedTimeMs: Long = 0L

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun runLoop() {
        var nextSampleAtMs = 0L
        while (scope.isActive) {
            try {
                if (!AppRepository.isEnrolled()) {
                    delay(5_000)
                    continue
                }
                val now = System.currentTimeMillis()
                val liveUntil = LocationStore.liveUntilMs()
                val live = LocationSamplingPolicy.isLiveActive(liveUntil, now)
                if (!live && liveUntil > 0L) LocationStore.clearLive()
                val report = DevicePermissions.locationReport(appContext)
                val canUse = report.foreground && report.locationEnabled &&
                    (report.background || AppRepository.mainActivityVisible || LocationForegroundService.running)
                if (!canUse) {
                    delay(5_000)
                    continue
                }
                if (!live && now < nextSampleAtMs) {
                    delay(minOf(1_000L, nextSampleAtMs - now))
                    continue
                }
                val startedAt = System.currentTimeMillis()
                val fresh = freshFix(if (live) 8_000L else 20_000L)
                val fix = fresh ?: bestLastKnown()
                var moving = false
                if (fix != null) {
                    moving = LocationSamplingPolicy.isMoving(fix.speed)
                    val fixTime = if (fix.time > 0L) fix.time else System.currentTimeMillis()
                    if (fresh != null || fixTime > lastUploadedTimeMs) {
                        val point = pointFromLocation(fix)
                        lastUploadedTimeMs = maxOf(lastUploadedTimeMs, fixTime)
                        onPoint(point)
                        DeviceSyncManager.kick()
                    }
                }
                val finished = System.currentTimeMillis()
                val liveNow = LocationSamplingPolicy.isLiveActive(LocationStore.liveUntilMs(), finished)
                val interval = LocationSamplingPolicy.sampleIntervalMs(moving, liveNow)
                val elapsed = finished - startedAt
                nextSampleAtMs = finished + (interval - elapsed).coerceAtLeast(1_000L)
                delay(if (liveNow) 1_000L else minOf(1_000L, nextSampleAtMs - finished).coerceAtLeast(200L))
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Log.w(TAG, "Location sampling failed", ex)
                delay(5_000)
            }
        }
    }

    /** Fresh fix up to 30 s, then the best recent fix marked with its own age. */
    suspend fun locateNow(): LocatedFix? {
        val fresh = freshFix(LocationSamplingPolicy.LOCATE_TIMEOUT_MS)
        if (fresh != null) {
            val point = pointFromLocation(fresh)
            lastUploadedTimeMs = maxOf(lastUploadedTimeMs, fresh.time)
            onPoint(point)
            DeviceSyncManager.kick()
            return LocatedFix(point, true)
        }
        val recent = bestLastKnown()
        if (recent != null) {
            val point = pointFromLocation(recent)
            lastUploadedTimeMs = maxOf(lastUploadedTimeMs, recent.time)
            onPoint(point)
            DeviceSyncManager.kick()
            return LocatedFix(point, false)
        }
        val cached = LocationStore.lastFix()
        if (cached != null) {
            val point = cached.copy(clientId = UUID.randomUUID().toString())
            onPoint(point)
            DeviceSyncManager.kick()
            return LocatedFix(point, false)
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun candidateProviders(): List<String> {
        val lm = locationManager ?: return emptyList()
        val all = try { lm.allProviders } catch (_: Exception) { emptyList() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && all.contains(LocationManager.FUSED_PROVIDER)) {
            return listOf(LocationManager.FUSED_PROVIDER)
        }
        val result = mutableListOf<String>()
        try {
            if (all.contains(LocationManager.GPS_PROVIDER) && lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                result.add(LocationManager.GPS_PROVIDER)
            if (all.contains(LocationManager.NETWORK_PROVIDER) && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                result.add(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
        }
        return result
    }

    @SuppressLint("MissingPermission")
    private suspend fun freshFix(timeoutMs: Long): Location? {
        val lm = locationManager ?: return null
        val providers = candidateProviders()
        if (providers.isEmpty()) return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val settled = AtomicBoolean(false)
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!settled.compareAndSet(false, true)) return
                        try { lm.removeUpdates(this) } catch (_: Exception) {
                        }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
                    }

                    override fun onProviderEnabled(provider: String) {
                    }

                    override fun onProviderDisabled(provider: String) {
                    }
                }
                val requested = mutableListOf<String>()
                try {
                    for (provider in providers) {
                        try {
                            lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                            requested.add(provider)
                        } catch (_: SecurityException) {
                        } catch (_: IllegalArgumentException) {
                        }
                    }
                } catch (_: SecurityException) {
                }
                if (requested.isEmpty()) {
                    if (settled.compareAndSet(false, true) && continuation.isActive) continuation.resume(null)
                    return@suspendCancellableCoroutine
                }
                continuation.invokeOnCancellation {
                    if (settled.compareAndSet(false, true)) {
                        try { lm.removeUpdates(listener) } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnown(): Location? {
        val lm = locationManager ?: return null
        var best: Location? = null
        val providers = try { lm.allProviders } catch (_: Exception) { emptyList() }
        for (provider in providers) {
            val location = try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } ?: continue
            best = betterLocation(best, location)
        }
        return best
    }

    private fun betterLocation(current: Location?, candidate: Location): Location {
        if (current == null) return candidate
        val timeDelta = candidate.time - current.time
        if (timeDelta > 60_000L) return candidate
        if (timeDelta < -60_000L) return current
        return if (candidate.accuracy < current.accuracy) candidate else current
    }

    @Suppress("DEPRECATION")
    private fun pointFromLocation(location: Location): LocationPointDto {
        val nowMs = System.currentTimeMillis()
        val timeMs = if (location.time > 0L && location.time <= nowMs + 60_000L) location.time else nowMs
        val mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            location.isFromMockProvider
        }
        val battery = batteryState()
        val provider = try { location.provider } catch (_: Exception) { null }
        val source = when (provider?.lowercase()) {
            "fused" -> "fused"
            "gps" -> "gps"
            "network" -> "network"
            "passive" -> "passive"
            else -> "unknown"
        }
        return LocationPointDto(
            clientId = UUID.randomUUID().toString(),
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else 100.0,
            recordedUtc = Instant.ofEpochMilli(timeMs).toString(),
            speedMps = if (location.hasSpeed()) location.speed.toDouble() else null,
            batteryPercent = battery.first,
            charging = battery.second,
            source = source,
            isMock = mock
        )
    }

    private fun batteryState(): Pair<Int?, Boolean?> {
        return try {
            val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val percent = if (level >= 0 && scale > 0) level * 100 / scale else null
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
                BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
                else -> null
            }
            percent to charging
        } catch (_: Exception) {
            null to null
        }
    }

    companion object {
        private const val TAG = "OpControlLocation"
    }
}
