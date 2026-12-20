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
import net.opcontrol.parental.storage.DeviceOverrideRequest
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.storage.TamperEventRequest
import net.opcontrol.parental.storage.UsageBatchRequest
import net.opcontrol.parental.storage.UsageIntervalDto

object DeviceSyncManager {
    private const val TAG = "OpControlSync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val gson = Gson()

    fun kick() {
        scope.launch { syncAll() }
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
        }
    }

    private suspend fun post(path: String, body: Any): Boolean {
        val enrollment = AppRepository.enrollment.value ?: return false
        var credential = AppRepository.currentCredential() ?: return false
        var status = DeviceApi.post(enrollment.serverUrl, credential, path, body)
        if (status == 401) {
            if (AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return false
                status = DeviceApi.post(enrollment.serverUrl, credential, path, body)
            }
        }
        if (status != null && status in 200..299) return true
        Log.w(TAG, "POST /$path failed with status $status")
        return false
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
            if (!post("api/device/override", request)) break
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
