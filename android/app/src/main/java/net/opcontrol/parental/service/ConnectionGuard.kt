// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.opcontrol.parental.core.ConnectionGuardRules
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.sync.DeviceSyncManager
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android can close the app in the background. It brings the accessibility service and the website filter
 * back by itself, but not always the connection service, and then the device looks offline, misses what the
 * parent does and stops counting time. Those two services call this to put the connection back.
 */
object ConnectionGuard {
    private const val TAG = "OpControlGuard"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetching = AtomicBoolean(false)
    @Volatile private var lastCheckMs = -ConnectionGuardRules.CHECK_MS
    @Volatile private var lastStartMs = -ConnectionGuardRules.RESTART_GAP_MS
    @Volatile private var lastFetchMs = 0L

    fun tick(context: Context) {
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastCheckMs < ConnectionGuardRules.CHECK_MS) return
        lastCheckMs = nowMs
        val app = context.applicationContext
        AppRepository.init(app)
        val enrolled = AppRepository.isEnrolled()
        if (ConnectionGuardRules.shouldStart(enrolled, ConnectionService.isRunning, nowMs - lastStartMs)) {
            lastStartMs = nowMs
            try {
                Log.w(TAG, "The connection service is not running; starting it")
                ConnectionService.start(app)
            } catch (ex: Exception) {
                Log.w(TAG, "Android did not allow starting the connection service now", ex)
            }
        }
        val heartbeat = AppRepository.connection.value.lastHeartbeatUtc
        val quietMs = heartbeat?.let { Duration.between(it, Instant.now()).toMillis().coerceAtLeast(0L) }
        if (!ConnectionGuardRules.shouldFetch(enrolled, quietMs, nowMs - lastFetchMs)) return
        if (!fetching.compareAndSet(false, true)) return
        lastFetchMs = nowMs
        scope.launch {
            try {
                DeviceSyncManager.fetchState()
                DeviceSyncManager.syncAll()
            } catch (ex: Exception) {
                Log.w(TAG, "Direct state check failed", ex)
            } finally {
                fetching.set(false)
            }
        }
    }
}
