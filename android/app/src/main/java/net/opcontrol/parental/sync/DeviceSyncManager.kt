// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.opcontrol.parental.core.PolicyRules
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.AppInventoryRequest
import net.opcontrol.parental.storage.BlockEventDto
import net.opcontrol.parental.storage.BlockEventRequest
import net.opcontrol.parental.storage.DeviceOverrideRequest
import net.opcontrol.parental.storage.LunaThemeRequest
import net.opcontrol.parental.storage.LocationBatchRequest
import net.opcontrol.parental.storage.LocationPointDto
import net.opcontrol.parental.storage.LocationStatusRequest
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.storage.TamperEventRequest
import net.opcontrol.parental.storage.UsageBatchRequest
import net.opcontrol.parental.storage.UsageIntervalDto
import net.opcontrol.parental.storage.VisitBatchRequest
import net.opcontrol.parental.storage.VisitEventDto

object DeviceSyncManager {
    private const val TAG = "OpControlSync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val gson = Gson()

    fun kick() {
        scope.launch { syncAll() }
    }

    fun pushTheme(theme: String) {
        scope.launch {
            try {
                post("api/device/luna/theme", LunaThemeRequest(theme))
            } catch (ex: Exception) {
                Log.w(TAG, "Theme sync failed", ex)
            }
        }
    }

    suspend fun syncAll() {
        mutex.withLock {
            try {
                syncOverrides()
            } catch (ex: Exception) {
                Log.w(TAG, "Override sync failed", ex)
            }
            try {
                syncUsage()
            } catch (ex: Exception) {
                Log.w(TAG, "Usage sync failed", ex)
            }
            try {
                syncTamper()
            } catch (ex: Exception) {
                Log.w(TAG, "Tamper sync failed", ex)
            }
            try {
                syncVisits()
            } catch (ex: Exception) {
                Log.w(TAG, "Visit sync failed", ex)
            }
            try {
                syncBlockEvents()
            } catch (ex: Exception) {
                Log.w(TAG, "Block event sync failed", ex)
            }
            try {
                syncInventory()
            } catch (ex: Exception) {
                Log.w(TAG, "Inventory sync failed", ex)
            }
            try {
                syncLocationPoints()
            } catch (ex: Exception) {
                Log.w(TAG, "Location point sync failed", ex)
            }
            try {
                syncLocationStatus()
            } catch (ex: Exception) {
                Log.w(TAG, "Location status sync failed", ex)
            }
            try {
                MessageRepository.sync()
            } catch (ex: Exception) {
                Log.w(TAG, "Message sync failed", ex)
            }
            try {
                syncTvConfig()
            } catch (ex: Exception) {
                Log.w(TAG, "TV config sync failed", ex)
            }
            try {
                syncTvApps()
            } catch (ex: Exception) {
                Log.w(TAG, "TV apps sync failed", ex)
            }
        }
    }

    /** The same state the live connection sends, asked for directly while that connection is down. */
    suspend fun fetchState(): Boolean {
        val enrollment = AppRepository.enrollment.value ?: return false
        var credential = AppRepository.currentCredential() ?: return false
        var response = DeviceApi.get(enrollment.serverUrl, credential, "api/device/state") ?: return false
        if (response.status == 401 && AppRepository.forceRefreshCredential()) {
            credential = AppRepository.currentCredential() ?: return false
            response = DeviceApi.get(enrollment.serverUrl, credential, "api/device/state") ?: return false
        }
        if (response.status !in 200..299) return false
        val state = gson.fromJson(response.body, net.opcontrol.parental.storage.DeviceStateDto::class.java) ?: return false
        if (state.childId.isNullOrBlank()) return false
        AppRepository.updateDeviceState(state)
        return true
    }

    private suspend fun post(path: String, body: Any): Boolean {
        val status = postStatus(path, body)
        if (status != null && status in 200..299) return true
        Log.w(TAG, "POST /$path failed with status $status")
        return false
    }

    private suspend fun postStatus(path: String, body: Any): Int? {
        val enrollment = AppRepository.enrollment.value ?: return null
        var credential = AppRepository.currentCredential() ?: return null
        var status = DeviceApi.post(enrollment.serverUrl, credential, path, body)
        if (status == 401) {
            if (AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return null
                status = DeviceApi.post(enrollment.serverUrl, credential, path, body)
            }
        }
        return status
    }

    private suspend fun syncTvConfig() {
        val context = AppRepository.appContext()
        val store = net.opcontrol.parental.tv.TvConfigStore(context)
        if (!store.hasPending()) return
        val config = store.load()
        val request = net.opcontrol.parental.storage.TvConfigSaveRequest(
            baseRevision = store.pendingBaseRevision(),
            configJson = net.opcontrol.parental.core.TvHomeConfigCodec.toJson(config)
        )
        val response = postResponse("api/device/tv/config", request) ?: return
        when (response.status) {
            in 200..299 -> {
                val envelope = try {
                    gson.fromJson(response.body, net.opcontrol.parental.storage.TvConfigEnvelopeDto::class.java)
                } catch (_: Exception) {
                    null
                }
                if (envelope != null) {
                    if (!store.applyServer(context, envelope)) store.clearPending()
                }
            }
            409 -> {
                val envelope = try {
                    val parsed = com.google.gson.JsonParser.parseString(response.body).asJsonObject
                    gson.fromJson(parsed.get("current"), net.opcontrol.parental.storage.TvConfigEnvelopeDto::class.java)
                } catch (_: Exception) {
                    null
                }
                if (envelope != null) store.applyServer(context, envelope) else store.clearPending()
            }
            400 -> store.clearPending()
        }
    }

    private suspend fun syncTvApps() {
        val context = AppRepository.appContext()
        if (!net.opcontrol.parental.core.TvMode.isTv(context)) return
        if (!TvAppsReporter.shouldSend(context)) return
        val prepared = TvAppsReporter.prepare(context)
        val status = postStatus("api/device/tv/apps", prepared.request)
        if (status != null && status in 200..299) TvAppsReporter.markSent(context, prepared)
    }

    private suspend fun postResponse(path: String, body: Any): net.opcontrol.parental.net.ApiResponse? {
        val enrollment = AppRepository.enrollment.value ?: return null
        var credential = AppRepository.currentCredential() ?: return null
        var response = net.opcontrol.parental.net.DeviceApi.postResponse(enrollment.serverUrl, credential, path, body)
        if (response?.status == 401) {
            if (AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return response
                response = net.opcontrol.parental.net.DeviceApi.postResponse(enrollment.serverUrl, credential, path, body)
            }
        }
        return response
    }

    private suspend fun syncLocationPoints() {
        val lines = AppRepository.readLocationLines()
        if (lines.isEmpty()) return
        val points = mutableListOf<LocationPointDto>()
        for (line in lines) {
            val point = try {
                gson.fromJson(line, LocationPointDto::class.java)
            } catch (_: Exception) {
                null
            }
            if (point != null && !point.clientId.isNullOrBlank()) points.add(point)
        }
        if (points.isEmpty()) {
            AppRepository.removeLocationLines(lines.size)
            return
        }
        val status = postStatus("api/device/location/points", LocationBatchRequest(points))
        if (status != null && (status in 200..299 || status == 400)) {
            AppRepository.removeLocationLines(lines.size)
        }
    }

    private suspend fun syncLocationStatus() {
        val line = AppRepository.readLocationStatusLine() ?: return
        val request = try {
            gson.fromJson(line, LocationStatusRequest::class.java)
        } catch (_: Exception) {
            null
        }
        if (request == null || request.permissionState.isNullOrBlank()) {
            AppRepository.clearLocationStatus()
            return
        }
        val status = postStatus("api/device/location/status", request)
        if (status != null && (status in 200..299 || status == 400)) {
            AppRepository.clearLocationStatus()
        }
    }

    private suspend fun syncOverrides() {
        val lines = AppRepository.readOverrideLines(500)
        if (lines.isEmpty()) return
        var sent = 0
        for (line in lines) {
            val request = try {
                gson.fromJson(line, DeviceOverrideRequest::class.java)
            } catch (_: Exception) {
                null
            }
            if (request == null) {
                sent++
                continue
            }
            val status = postStatus("api/device/override", request)
            if (status == null || status !in 200..299) {
                // An older server refuses lock-now and app time (400): keep the local record and drop it from the queue.
                if ((request.option == "lock-now" || request.option == AppRepository.APP_TIME_OPTION) && status == 400) {
                    sent++
                    continue
                }
                break
            }
            Log.i(TAG, "Override ${request.option} synced to server")
            sent++
        }
        AppRepository.removeOverrideLines(sent)
    }

    private suspend fun syncUsage() {
        val lines = AppRepository.readUsageLines(2000)
        if (lines.isEmpty()) return
        val intervals = mutableListOf<UsageIntervalDto>()
        var malformed = 0
        for (line in lines) {
            val interval = try {
                gson.fromJson(line, UsageIntervalDto::class.java)
            } catch (_: Exception) {
                null
            }
            if (interval == null) malformed++ else intervals.add(interval)
        }
        if (intervals.isEmpty()) {
            AppRepository.removeUsageLines(lines.size)
            return
        }

        val state = AppRepository.deviceState.value
        val dayStart = TimeUtils.parseServerInstant(state?.dailyLimit?.dayStartUtc)
        val dayEnd = TimeUtils.parseServerInstant(state?.dailyLimit?.dayEndUtc)
        for (interval in intervals) {
            if (!interval.active || interval.durationSeconds <= 0) continue
            val start = TimeUtils.parseServerInstant(interval.startUtc)
            if (dayStart != null && dayEnd != null && start != null &&
                (start.isBefore(dayStart) || !start.isBefore(dayEnd))
            ) {
                continue
            }
            val alwaysAllowed = PolicyRules.isAppAlwaysAllowed(state, interval.appIdentity)
            AppRepository.addLocalUsage(
                interval.id,
                interval.appIdentity,
                interval.durationSeconds,
                alwaysAllowed,
                interval.countsTowardLimit && !alwaysAllowed
            )
        }

        if (post("api/device/usage", UsageBatchRequest(intervals))) {
            AppRepository.removeUsageLines(lines.size)
        } else if (malformed > 0) {
            // Keep valid lines; malformed lines are discarded with the batch removal later.
        }
    }

    private suspend fun syncVisits() {
        val lines = AppRepository.readVisitLines(2000)
        if (lines.isEmpty()) return
        val visits = mutableListOf<VisitEventDto>()
        for (line in lines) {
            val visit = try {
                gson.fromJson(line, VisitEventDto::class.java)
            } catch (_: Exception) {
                null
            }
            if (visit != null && visit.domain.isNotBlank()) visits.add(visit)
        }
        if (visits.isEmpty()) {
            AppRepository.removeVisitLines(lines.size)
            return
        }
        if (post("api/device/visits", VisitBatchRequest(visits))) {
            AppRepository.removeVisitLines(lines.size)
        }
    }

    private suspend fun syncBlockEvents() {
        val lines = AppRepository.readBlockEventLines(500)
        if (lines.isEmpty()) return
        val events = mutableListOf<BlockEventDto>()
        for (line in lines) {
            val event = try {
                gson.fromJson(line, BlockEventDto::class.java)
            } catch (_: Exception) {
                null
            }
            if (event != null && event.identity.isNotBlank()) events.add(event)
        }
        if (events.isEmpty()) {
            AppRepository.removeBlockEventLines(lines.size)
            return
        }
        if (post("api/device/block-events", BlockEventRequest(events))) {
            AppRepository.removeBlockEventLines(lines.size)
        }
    }

    private suspend fun syncInventory() {
        val lines = AppRepository.readInventoryLines(20)
        if (lines.isEmpty()) return
        var sent = 0
        for (line in lines) {
            val request = try {
                gson.fromJson(line, AppInventoryRequest::class.java)
            } catch (_: Exception) {
                null
            }
            if (request == null) {
                sent++
                continue
            }
            if (!post("api/device/apps/inventory", request)) break
            sent++
        }
        AppRepository.removeInventoryLines(sent)
    }

    private suspend fun syncTamper() {
        val lines = AppRepository.readTamperLines(500)
        if (lines.isEmpty()) return
        val events = mutableListOf<TamperEventDto>()
        for (line in lines) {
            val event = try {
                gson.fromJson(line, TamperEventDto::class.java)
            } catch (_: Exception) {
                null
            }
            if (event != null) events.add(event)
        }
        if (events.isEmpty()) {
            AppRepository.removeTamperLines(lines.size)
            return
        }
        if (post("api/device/tamper", TamperEventRequest(events))) {
            AppRepository.removeTamperLines(lines.size)
        }
    }
}
