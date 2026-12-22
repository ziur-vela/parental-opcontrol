// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.PolicyRules
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.UsageIntervalDto
import net.opcontrol.parental.ui.AppLanguage
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class UsageSampler(private val context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var sampleJob: Job? = null
    private var receiverRegistered = false
    private var lastSampleUtc: Instant? = null
    private var lastFlushUtc: Instant = Instant.now()
    private var lastEventQueryUtc: Instant? = null
    private var lastForegroundPackage: String? = null
    private val labelCache = mutableMapOf<String, String>()
    private val pending = LinkedHashMap<BucketKey, PendingInterval>()

    private data class BucketKey(
        val bucketUtc: Instant,
        val identity: String,
        val displayName: String,
        val active: Boolean,
        val countsTowardLimit: Boolean
    )

    private data class PendingInterval(val id: String, var seconds: Int)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> onScreenOn()
            }
        }
    }

    fun start() {
        if (sampleJob?.isActive == true) return
        registerScreenReceiver()
        lastSampleUtc = Instant.now()
        lastFlushUtc = Instant.now()
        sampleJob = scope.launch {
            while (isActive) {
                try {
                    sample()
                } catch (ex: Exception) {
                    Log.w(TAG, "Usage sample failed", ex)
                }
                delay(SAMPLE_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        sampleJob?.cancel()
        sampleJob = null
        unregisterScreenReceiver()
        try {
            synchronized(lock) { flushLocked(Instant.now(), includeCurrent = true) }
        } catch (_: Exception) {
        }
        DeviceSyncManager.kick()
        scope.cancel()
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(screenReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterScreenReceiver() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        receiverRegistered = false
    }

    private fun onScreenOff() {
        val now = Instant.now()
        synchronized(lock) {
            flushLocked(now, includeCurrent = true)
            lastSampleUtc = null
            lastFlushUtc = now
            lastEventQueryUtc = null
        }
        DeviceSyncManager.kick()
    }

    private fun onScreenOn() {
        synchronized(lock) {
            lastSampleUtc = Instant.now()
            lastEventQueryUtc = null
        }
    }

    private fun sample() {
        val now = Instant.now()
        val elapsed = synchronized(lock) {
            val last = lastSampleUtc
            lastSampleUtc = now
            if (last == null) 0 else Duration.between(last, now).seconds.coerceIn(1, 20).toInt()
        }
        val result = AppRepository.tickLock(now)
        val power = appContext.getSystemService(PowerManager::class.java)
        val keyguard = appContext.getSystemService(KeyguardManager::class.java)
        val interactive = power?.isInteractive ?: true
        val locked = keyguard?.isKeyguardLocked == true
        val sessionActive = interactive && !locked && result != null && !result.isLocked

        if (!sessionActive) {
            synchronized(lock) { flushLocked(now, includeCurrent = true) }
            return
        }
        if (elapsed <= 0) return

        val state = AppRepository.deviceState.value
        val overrideActive = result.activeOverride != LockOverrideKind.NONE
        val identity: String
        val display: String
        if (DevicePermissions.hasUsageAccess(appContext)) {
            val pkg = currentForegroundPackage(now)
            val automatedVisit = AppRepository.isAutomatedVisit(System.currentTimeMillis())
            if (!pkg.isNullOrBlank() && !automatedVisit) {
                identity = "android:$pkg"
                display = appLabel(pkg)
            } else {
                identity = ANDROID_DEVICE_IDENTITY
                display = deviceLabel()
            }
        } else {
            identity = ANDROID_DEVICE_IDENTITY
            display = deviceLabel()
        }
        val alwaysAllowed = PolicyRules.isAppAlwaysAllowed(state, identity)
        val counts = net.opcontrol.parental.core.LunaScreenTime.countsTowardLimit(alwaysAllowed, overrideActive)

        val nowFlush: Boolean
        synchronized(lock) {
            val key = BucketKey(now.truncatedTo(ChronoUnit.MINUTES), identity, display, true, counts)
            val existing = pending[key]
            if (existing != null) {
                existing.seconds += elapsed
            } else {
                pending[key] = PendingInterval(UUID.randomUUID().toString(), elapsed)
            }
            nowFlush = Duration.between(lastFlushUtc, now).seconds >= 60
            if (nowFlush) {
                flushLocked(now, includeCurrent = false)
                lastFlushUtc = now
            }
        }
        if (nowFlush) DeviceSyncManager.kick()
    }

    private fun flushLocked(now: Instant, includeCurrent: Boolean) {
        if (pending.isEmpty()) return
        val currentMinute = now.truncatedTo(ChronoUnit.MINUTES)
        val keys = pending.keys.filter { includeCurrent || it.bucketUtc.isBefore(currentMinute) }
        if (keys.isEmpty()) return
        val state = AppRepository.deviceState.value
        val toSend = mutableListOf<UsageIntervalDto>()
        for (key in keys) {
            val item = pending.remove(key) ?: continue
            if (item.seconds <= 0) continue
            val interval = UsageIntervalDto(
                id = item.id,
                appIdentity = key.identity,
                appDisplayName = key.displayName,
                startUtc = key.bucketUtc.toString(),
                durationSeconds = item.seconds,
                active = key.active,
                countsTowardLimit = key.countsTowardLimit
            )
            toSend.add(interval)
            if (interval.active) {
                val alwaysAllowed = PolicyRules.isAppAlwaysAllowed(state, interval.appIdentity)
                AppRepository.addLocalUsage(
                    interval.id,
                    interval.appIdentity,
                    interval.durationSeconds,
                    alwaysAllowed,
                    interval.countsTowardLimit && !alwaysAllowed,
                    interval.appDisplayName
                )
            }
        }
        for (interval in toSend) AppRepository.appendUsageInterval(interval)
    }

    private fun currentForegroundPackage(now: Instant): String? {
        val manager = appContext.getSystemService(UsageStatsManager::class.java) ?: return lastForegroundPackage
        val from = lastEventQueryUtc?.minusSeconds(2) ?: now.minusSeconds(600)
        lastEventQueryUtc = now
        try {
            val events = manager.queryEvents(from.toEpochMilli(), now.toEpochMilli())
            val event = UsageEvents.Event()
            var latest: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    val pkg = event.packageName
                    if (!pkg.isNullOrBlank()) latest = pkg
                }
            }
            if (latest != null) lastForegroundPackage = latest
            if (lastForegroundPackage == null) {
                val stats = manager.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    now.minusSeconds(24 * 3600).toEpochMilli(),
                    now.toEpochMilli()
                )
                lastForegroundPackage = stats?.maxByOrNull { it.lastTimeUsed }?.packageName
            }
        } catch (_: Exception) {
        }
        return lastForegroundPackage
    }

    private fun appLabel(packageName: String): String {
        synchronized(labelCache) {
            return labelCache.getOrPut(packageName) {
                try {
                    val pm = appContext.packageManager
                    val info = pm.getApplicationInfo(packageName, 0)
                    pm.getApplicationLabel(info).toString().ifBlank { packageName }
                } catch (_: Exception) {
                    packageName
                }
            }
        }
    }

    private fun deviceLabel(): String {
        val localized = AppLanguage.localizedContext(appContext, AppRepository.deviceState.value?.language)
        return localized.getString(R.string.usage_device_label)
    }

    companion object {
        private const val TAG = "OpControlUsage"
        private const val SAMPLE_INTERVAL_MS = 5_000L
        private const val ANDROID_DEVICE_IDENTITY = "android:device"
    }
}
