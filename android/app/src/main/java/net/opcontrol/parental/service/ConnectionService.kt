// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.microsoft.signalr.HubConnection
import com.microsoft.signalr.HubConnectionBuilder
import com.microsoft.signalr.HubConnectionState
import com.microsoft.signalr.TransportEnum
import io.reactivex.rxjava3.core.Single
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.opcontrol.parental.BuildConfig
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.ConnectionTiming
import net.opcontrol.parental.core.HeartbeatWatchdog
import net.opcontrol.parental.core.LocationSamplingPolicy
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockTimerPolicy
import net.opcontrol.parental.core.MetricsPolicy
import net.opcontrol.parental.core.PowerCommandPolicy
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.WatchdogAction
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.storage.ConnectionState
import net.opcontrol.parental.storage.DeviceHubMethods
import net.opcontrol.parental.storage.DevicePowerCommandDto
import net.opcontrol.parental.storage.DevicePowerResultDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.LocationCommandDto
import net.opcontrol.parental.storage.LocationCommandResultDto
import net.opcontrol.parental.storage.LocationStore
import net.opcontrol.parental.storage.RemoteCameraSwitchDto
import net.opcontrol.parental.storage.RemoteSessionRequestDto
import net.opcontrol.parental.storage.RemoteSessionStopRequestDto
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.storage.UpdateInfoDto
import net.opcontrol.parental.sync.AppInventoryReporter
import net.opcontrol.parental.sync.DeviceSyncManager
import net.opcontrol.parental.sync.LocationReporter
import net.opcontrol.parental.sync.LocationTracker
import net.opcontrol.parental.sync.MetricsReporter
import net.opcontrol.parental.sync.UsageSampler
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.tv.TvCrashAlerts
import net.opcontrol.parental.ui.MessageTexts
import net.opcontrol.parental.widget.MyOpControlWidgetProvider
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var watchdogJob: Job? = null
    private var tickerJob: Job? = null
    private var sampler: UsageSampler? = null
    @Volatile private var activeHub: HubConnection? = null
    private var warningDay: LocalDate? = null
    private val warnedThresholds = mutableSetOf<Int>()
    private var lastTamperCheck: Instant = Instant.EPOCH
    private var lastSyncKick: Instant = Instant.EPOCH
    private var lastInventoryCheck: Instant = Instant.EPOCH
    private var lastLocationStatusAt: Instant = Instant.EPOCH
    private var lastLocationServiceAttempt: Instant = Instant.EPOCH
    private var locationTracker: LocationTracker? = null
    private var lastUpdateCheck: Instant = Instant.EPOCH
    private var lastUpdateTick: Instant = Instant.EPOCH
    @Volatile private var metricsFastMode: Boolean = false
    @Volatile private var lastMetricsSentMs: Long = 0L
    private var packageReceiverRegistered = false
    private var networkCallbackRegistered = false
    private var lastNotificationSignature: String? = null
    private val powerJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                try {
                    DeviceSyncManager.kick()
                } catch (_: Exception) {
                }
            }
        }
    }
    private var lastNotificationMinute: Long = -1L
    private var lastInteractive: Boolean = true
    private var lastWidgetSignature: String? = null
    private var lastWidgetMinute: Long = -1L
    private var speaker: MessageSpeaker? = null

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            scope.launch {
                try {
                    AppInventoryReporter.checkAndQueue(applicationContext)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        AppRepository.init(applicationContext)
        createChannel()
        registerPackageReceiver()
        registerNetworkCallback()
        val tv = TvMode.isTv(applicationContext)
        if (tv) {
            try {
                TvCrashAlerts.sendIfPending(applicationContext)
            } catch (_: Exception) {
            }
        }
        if (!tv) speaker = MessageSpeaker(applicationContext)
        scope.launch {
            AppRepository.deviceState.collect { state ->
                try {
                    if (tv) LunaAssistantComponentSync.applyDecision(applicationContext, false, false)
                    else LunaAssistantComponentSync.apply(applicationContext, state)
                } catch (_: Exception) {
                }
            }
        }
        scope.launch {
            MessageRepository.thread.collect {
                try {
                    updateNotification()
                    if (!tv) MyOpControlWidgetProvider.updateAll(applicationContext)
                } catch (_: Exception) {
                }
            }
        }
        scope.launch {
            MessageRepository.incomingEvents.collect { message ->
                try {
                    if (!tv) onIncomingParentMessage(message)
                } catch (ex: Exception) {
                    Log.w(TAG, "Incoming message handling failed", ex)
                }
            }
        }
    }

    private fun registerPackageReceiver() {
        if (packageReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(packageReceiver, filter)
            }
            packageReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        try {
            val manager = getSystemService(ConnectivityManager::class.java) ?: return
            manager.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
        networkCallbackRegistered = false
    }

    private fun unregisterPackageReceiver() {
        if (!packageReceiverRegistered) return
        try {
            unregisterReceiver(packageReceiver)
        } catch (_: Exception) {
        }
        packageReceiverRegistered = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppRepository.init(applicationContext)
        val tv = TvMode.isTv(applicationContext)
        if (tv) {
            try {
                TvCrashAlerts.sendIfPending(applicationContext)
            } catch (_: Exception) {
            }
        }
        try {
            if (tv) LunaAssistantComponentSync.applyDecision(applicationContext, false, false)
            else LunaAssistantComponentSync.apply(applicationContext, AppRepository.deviceState.value)
        } catch (_: Exception) {
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        if (!AppRepository.isEnrolled()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loopJob?.isActive != true) {
            startLoops()
        }
        if (sampler == null) {
            sampler = UsageSampler(applicationContext).also { it.start() }
        }
        if (!tv) {
            if (locationTracker == null) {
                locationTracker = LocationTracker(applicationContext, scope) { point ->
                    AppRepository.appendLocationPoint(point)
                }
            }
            locationTracker?.start()
            try {
                LocationReporter.reportIfChanged(applicationContext)
                LocationForegroundService.ensureStartedIfAllowed(applicationContext)
            } catch (_: Exception) {
            }
        }
        if (tickerJob?.isActive != true) {
            tickerJob = scope.launch { runTicker() }
        }
        DnsVpnService.ensureStarted(applicationContext)
        DeviceSyncManager.kick()
        scope.launch {
            try {
                AppInventoryReporter.checkAndQueue(applicationContext)
            } catch (_: Exception) {
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        unregisterPackageReceiver()
        unregisterNetworkCallback()
        sampler?.stop()
        sampler = null
        locationTracker?.stop()
        locationTracker = null
        try { LocationForegroundService.stop(applicationContext) } catch (_: Exception) {
        }
        try { RemoteSessionManager.stopAll() } catch (_: Exception) {
        }
        tickerJob?.cancel()
        watchdogJob?.cancel()
        loopJob?.cancel()
        try { speaker?.shutdown() } catch (_: Exception) {
        }
        speaker = null
        scope.cancel()
        AppRepository.setConnection(ConnectionState.OFFLINE)
        super.onDestroy()
    }

    private suspend fun runTicker() {
        while (currentCoroutineContext().isActive) {
            val now = Instant.now()
            val result = AppRepository.tickLock(now)
            if (!TvMode.isTv(applicationContext)) checkWarnings(result)
            if (Duration.between(lastTamperCheck, now).seconds >= 5) {
                lastTamperCheck = now
                checkAccessibilityTamper(now)
                checkPrivateDnsTamper(now)
            }
            if (Duration.between(lastSyncKick, now).seconds >= 15) {
                lastSyncKick = now
                DnsVpnService.ensureStarted(applicationContext)
                DeviceSyncManager.kick()
            }
            if (Duration.between(lastUpdateCheck, now).seconds >= 60) {
                lastUpdateCheck = now
                try {
                    UpdateManager.maybeCheckDue(applicationContext)
                } catch (_: Exception) {
                }
            }
            if (Duration.between(lastUpdateTick, now).seconds >= 10) {
                lastUpdateTick = now
                try {
                    UpdateManager.onTick(applicationContext)
                } catch (_: Exception) {
                }
            }
            if (Duration.between(lastInventoryCheck, now).seconds >= 60) {
                lastInventoryCheck = now
                try {
                    AppInventoryReporter.checkAndQueue(applicationContext)
                } catch (_: Exception) {
                }
            }
            if (!TvMode.isTv(applicationContext) && Duration.between(lastLocationStatusAt, now).seconds >= 5) {
                lastLocationStatusAt = now
                checkLocationStatus(now)
            }
            if (!TvMode.isTv(applicationContext)) maybeUpdateTimerUi(now)
            delay(1000)
        }
    }

    private fun checkLocationStatus(now: Instant) {
        try {
            val report = LocationReporter.reportIfChanged(applicationContext)
            if (!report.foreground) {
                if (LocationForegroundService.running) LocationForegroundService.stop(applicationContext)
            } else if (Duration.between(lastLocationServiceAttempt, now).seconds >= 30) {
                lastLocationServiceAttempt = now
                LocationForegroundService.ensureStartedIfAllowed(applicationContext)
            }
            if (!LocationSamplingPolicy.isLiveActive(LocationStore.liveUntilMs(), System.currentTimeMillis()) &&
                LocationStore.liveUntilMs() > 0L
            ) {
                LocationStore.clearLive()
            }
        } catch (_: Exception) {
        }
    }

    private fun maybeUpdateTimerUi(now: Instant) {
        try {
            val minute = now.epochSecond / 60
            val state = AppRepository.deviceState.value
            val result = AppRepository.lockResult.value
            val power = getSystemService(PowerManager::class.java)
            val interactive = power?.isInteractive ?: true
            val thread = MessageRepository.thread.value
            val latest = thread.lastOrNull { it.deleted != true }
            val baseParts = listOf(
                state?.serverUtc, state?.language, state?.theme, state?.parentDisplayName,
                state?.dailyLimit?.enabled, state?.dailyLimit?.todayMinutes, state?.dailyLimit?.usedTodaySeconds,
                state?.dailyLimit?.dayStartUtc, state?.dailyLimit?.dayEndUtc,
                state?.bonusUntilUtc, state?.bonusMinutes, state?.bonusStartUtc,
                state?.devicePinBonusUntilUtc, state?.devicePinBonusMinutes, state?.devicePinBonusStartUtc,
                state?.deviceLockUntilUtc, state?.deviceLockKind, state?.lunaEnabled,
                result?.isLocked, result?.reason, result?.scheduleName, result?.endsUtc,
                result?.timeUntilLockKind,
                result?.limitMinutes, result?.nextLockAtUtc,
                result?.nextScheduleLockUtc, result?.nextScheduleName,
                result?.activeOverride, result?.activeOverrideStartUtc, result?.activeOverrideEndUtc,
                result?.hasPill,
                AppRepository.connection.value.state,
                MessageRepository.unreadCount(),
                latest?.id, latest?.text, latest?.senderName, latest?.createdUtc
            ).joinToString("|")
            val signature = "$baseParts|${result?.timeUntilLockSeconds}|${result?.limitRemainingSeconds}"
            val interactiveChanged = interactive != lastInteractive
            if (signature != lastNotificationSignature || minute != lastNotificationMinute || interactiveChanged) {
                lastNotificationSignature = signature
                lastNotificationMinute = minute
                lastInteractive = interactive
                updateNotification()
            }
            if (interactive && (baseParts != lastWidgetSignature || minute != lastWidgetMinute || interactiveChanged)) {
                lastWidgetSignature = baseParts
                lastWidgetMinute = minute
                MyOpControlWidgetProvider.updateAll(applicationContext)
            }
        } catch (_: Exception) {
        }
    }

    private fun checkWarnings(result: LockEngineResult?) {
        val today = LocalDate.now()
        if (today != warningDay) {
            warningDay = today
            warnedThresholds.clear()
        }
        if (result == null || !result.hasPill) return
        val seconds = result.timeUntilLockSeconds ?: return
        if (seconds <= 0) return
        val daily = result.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT
        val ctx = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        for (minutes in LockTimerPolicy.WARNING_MINUTES) {
            if (!LockTimerPolicy.isWarningDue(seconds, minutes)) continue
            if (!warnedThresholds.add(minutes)) continue
            val message = if (daily) {
                ctx.getString(
                    if (minutes == 1) R.string.lock_warning_minutes_one else R.string.lock_warning_minutes_many,
                    minutes
                )
            } else {
                ctx.getString(
                    if (minutes == 1) R.string.lock_warning_lock_one else R.string.lock_warning_lock_many,
                    minutes
                )
            }
            try {
                val launchIntent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)
                val notification = Notification.Builder(this, WARNING_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(ctx.getString(R.string.app_name))
                    .setContentText(message)
                    .setAutoCancel(true)
                    .setContentIntent(contentIntent)
                    .build()
                getSystemService(NotificationManager::class.java).notify(WARNING_NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
            break
        }
    }

    private fun checkAccessibilityTamper(now: Instant) {
        val enabled = DevicePermissions.isAccessibilityEnabled(applicationContext)
        if (!AppRepository.setupCompleted()) return
        if (enabled) {
            if (!AppRepository.isAccessibilityArmed()) AppRepository.setAccessibilityArmed(true)
        } else if (AppRepository.isAccessibilityArmed()) {
            AppRepository.setAccessibilityArmed(false)
            AppRepository.enqueueTamper(TamperEventDto("accessibility-disabled", null, now.toString()))
        }
    }

    private fun checkPrivateDnsTamper(now: Instant) {
        if (!AppRepository.setupCompleted()) return
        val previous = AppRepository.lastPrivateDnsHostname()
        val mode = DevicePermissions.privateDnsMode(applicationContext)
        if (mode == "off") {
            if (previous.isNotEmpty()) AppRepository.setLastPrivateDnsHostname("")
            return
        }
        val status = DevicePermissions.privateDnsStatus(applicationContext)
        if (!status.active) return
        val hostname = status.serverName?.takeIf { it.isNotBlank() }
        if (hostname.isNullOrBlank()) {
            if (previous.isNotEmpty()) AppRepository.setLastPrivateDnsHostname("")
            return
        }
        if (hostname != previous) {
            AppRepository.setLastPrivateDnsHostname(hostname)
            AppRepository.enqueueTamper(
                TamperEventDto("dns-settings-changed", "private-dns:$hostname", now.toString())
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startLoops() {
        val watchdog = HeartbeatWatchdog(Instant.now())
        loopJob = scope.launch { runConnectionLoop(watchdog) }
        watchdogJob = scope.launch {
            while (isActive) {
                delay(ConnectionTiming.WatchdogInterval.toMillis())
                when (watchdog.onWatchdogTick(Instant.now())) {
                    WatchdogAction.FreshWindow ->
                        Log.i(TAG, "Watchdog gap detected; giving the loop a fresh window")
                    WatchdogAction.Stalled -> {
                        Log.w(TAG, "Connection loop stalled; restarting the connection loop")
                        try { activeHub?.close() } catch (_: Exception) {}
                        loopJob?.cancel()
                        loopJob = scope.launch { runConnectionLoop(watchdog) }
                    }
                    WatchdogAction.Continue -> Unit
                }
            }
        }
    }

    private suspend fun runConnectionLoop(watchdog: HeartbeatWatchdog) {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            if (!AppRepository.isEnrolled()) {
                stopSelf()
                return
            }
            AppRepository.setConnection(ConnectionState.CONNECTING)
            val wasConnected = try {
                runConnectionOnce(watchdog)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Log.w(TAG, "Connection attempt failed", ex)
                false
            }

            if (wasConnected) {
                attempt = 0
                AppRepository.setConnection(ConnectionState.OFFLINE)
            } else {
                attempt++
                AppRepository.setConnection(ConnectionState.OFFLINE)
            }

            val delayMs = if (wasConnected) {
                ConnectionTiming.reconnectDelay(0).toMillis()
            } else {
                ConnectionTiming.reconnectDelay(attempt).toMillis()
            }
            if (delayMs > 0) delay(delayMs)
        }
    }

    private suspend fun runConnectionOnce(watchdog: HeartbeatWatchdog): Boolean {
        val enrollment = AppRepository.enrollment.value ?: return false
        AppRepository.refreshCredentialIfDue()

        val hub = HubConnectionBuilder.create("${enrollment.serverUrl}/hubs/device")
            .withTransport(TransportEnum.WEBSOCKETS)
            .withAccessTokenProvider(Single.fromCallable { AppRepository.currentCredential() ?: "" })
            .withServerTimeout(60_000)
            .withKeepAliveInterval(15_000)
            .build()

        if (TvMode.isTv(applicationContext)) {
            hub.on(DeviceHubMethods.TvConfigChanged, { envelope: net.opcontrol.parental.storage.TvConfigEnvelopeDto ->
                try {
                    net.opcontrol.parental.tv.TvConfigStore(applicationContext).applyServer(applicationContext, envelope)
                } catch (_: Exception) {
                }
            }, net.opcontrol.parental.storage.TvConfigEnvelopeDto::class.java)
        }
        hub.on(DeviceHubMethods.DeviceStateChanged, { state: DeviceStateDto ->
            AppRepository.updateDeviceState(state)
            updateNotification()
            if (!TvMode.isTv(applicationContext)) MyOpControlWidgetProvider.updateAll(applicationContext)
        }, DeviceStateDto::class.java)
        hub.on(DeviceHubMethods.MessageReceived, { message: ChildMessageDto ->
            if (!TvMode.isTv(applicationContext)) scope.launch {
                try {
                    MessageRepository.handleIncoming(message)
                } catch (ex: Exception) {
                    Log.w(TAG, "MessageReceived handling failed", ex)
                }
            }
        }, ChildMessageDto::class.java)
        hub.on(DeviceHubMethods.MessageStatusChanged, { message: ChildMessageDto ->
            if (!TvMode.isTv(applicationContext)) scope.launch {
                try {
                    MessageRepository.applyStatus(message)
                } catch (ex: Exception) {
                    Log.w(TAG, "MessageStatusChanged handling failed", ex)
                }
            }
        }, ChildMessageDto::class.java)
        hub.on(DeviceHubMethods.LocationCommand, { command: LocationCommandDto ->
            scope.launch {
                try {
                    handleLocationCommand(command)
                } catch (ex: Exception) {
                    Log.w(TAG, "LocationCommand handling failed", ex)
                }
            }
        }, LocationCommandDto::class.java)
        hub.on(DeviceHubMethods.RemoteSessionRequested, { request: RemoteSessionRequestDto ->
            scope.launch {
                try {
                    val tvCamera = TvMode.isTv(applicationContext) &&
                        net.opcontrol.parental.storage.RemoteSessionCodec.kindOf(request) ==
                        net.opcontrol.parental.core.RemoteCaptureKind.CAMERA
                    if (!tvCamera) RemoteSessionManager.handleRequested(applicationContext, request)
                } catch (ex: Exception) {
                    Log.w(TAG, "RemoteSessionRequested handling failed", ex)
                }
            }
        }, RemoteSessionRequestDto::class.java)
        hub.on(DeviceHubMethods.RemoteSessionStopped, { request: RemoteSessionStopRequestDto ->
            scope.launch {
                try {
                    RemoteSessionManager.stop(applicationContext, request.sessionId)
                } catch (ex: Exception) {
                    Log.w(TAG, "RemoteSessionStopped handling failed", ex)
                }
            }
        }, RemoteSessionStopRequestDto::class.java)
        hub.on(DeviceHubMethods.RemoteCameraSwitch, { request: RemoteCameraSwitchDto ->
            try {
                RemoteSessionManager.switchCamera(applicationContext, request)
            } catch (ex: Exception) {
                Log.w(TAG, "RemoteCameraSwitch handling failed", ex)
            }
        }, RemoteCameraSwitchDto::class.java)
        hub.on(DeviceHubMethods.UpdateRequested, { info: UpdateInfoDto ->
            scope.launch {
                try {
                    UpdateManager.onUpdateRequested(applicationContext, info)
                } catch (ex: Exception) {
                    Log.w(TAG, "UpdateRequested handling failed", ex)
                }
            }
        }, UpdateInfoDto::class.java)
        hub.on(DeviceHubMethods.MetricsModeChanged, { fast: java.lang.Boolean? ->
            metricsFastMode = fast == true
        }, java.lang.Boolean::class.java)
        hub.on(DeviceHubMethods.PowerCommand, { command: DevicePowerCommandDto ->
            scope.launch {
                try {
                    handleDevicePowerCommand(command)
                } catch (ex: Exception) {
                    Log.w(TAG, "PowerCommand handling failed", ex)
                }
            }
        }, DevicePowerCommandDto::class.java)
        hub.on(DeviceHubMethods.PowerCancel, { commandId: String? ->
            if (!commandId.isNullOrBlank()) {
                powerJobs.remove(commandId)?.cancel()
            }
        }, String::class.java)
        hub.onClosed { Log.i(TAG, "Hub connection closed") }
        activeHub = hub

        var connected = false
        try {
            hub.start()
                .timeout(60, TimeUnit.SECONDS)
                .blockingAwait()
            connected = true
            val now = Instant.now()
            watchdog.onConnected(now)
            AppRepository.setConnection(ConnectionState.ONLINE, now)
            Log.i(TAG, "Connected to hub as device ${enrollment.deviceId}")
            DeviceSyncManager.kick()
            try {
                maybeReportMetrics(hub)
            } catch (ex: Exception) {
                Log.w(TAG, "Initial metrics report failed", ex)
            }
            try {
                UpdateManager.onConnected(applicationContext)
            } catch (ex: Exception) {
                Log.w(TAG, "Update check after connect failed", ex)
            }
        } catch (ex: Exception) {
            if (ex is CancellationException) throw ex
            Log.w(TAG, "Hub connection failed", ex)
            closeHub(hub)
            return false
        }

        try {
            while (currentCoroutineContext().isActive) {
                delay(ConnectionTiming.HeartbeatInterval.toMillis())
                val tick = Instant.now()
                watchdog.onLoopTick(tick)

                if (hub.connectionState == HubConnectionState.CONNECTED) {
                    try {
                        hub.invoke(
                            DeviceHubMethods.Heartbeat,
                            Instant.now().toString(),
                            TimeZone.getDefault().id,
                            BuildConfig.VERSION_NAME
                        )
                            .timeout(ConnectionTiming.StepTimeout.seconds, TimeUnit.SECONDS)
                            .blockingAwait()
                        val beat = Instant.now()
                        watchdog.onHeartbeatSuccess(beat)
                        AppRepository.setConnection(ConnectionState.ONLINE, beat)
                        try {
                            maybeReportMetrics(hub)
                        } catch (ex: Exception) {
                            if (ex is CancellationException) throw ex
                            Log.w(TAG, "Metrics report failed", ex)
                        }
                    } catch (ex: Exception) {
                        if (ex is CancellationException) throw ex
                        Log.w(TAG, "Heartbeat failed or timed out", ex)
                    }
                }

                AppRepository.refreshCredentialIfDue()

                if (hub.connectionState == HubConnectionState.DISCONNECTED) {
                    Log.w(TAG, "Hub is disconnected; cycling connection")
                    break
                }

                val now = Instant.now()
                if (watchdog.isHeartbeatStale(now)) {
                    Log.w(TAG, "No successful heartbeat for 2 minutes; cycling connection")
                    break
                }
            }
        } finally {
            AppRepository.setConnection(ConnectionState.OFFLINE)
            closeHub(hub)
        }
        return true
    }

    private fun closeHub(hub: HubConnection) {
        if (activeHub === hub) activeHub = null
        try {
            hub.stop().timeout(10, TimeUnit.SECONDS).blockingAwait()
        } catch (ex: Exception) {
            Log.w(TAG, "Hub stop did not finish cleanly", ex)
        }
        try {
            hub.close()
        } catch (_: Exception) {
        }
    }

    private suspend fun handleDevicePowerCommand(command: DevicePowerCommandDto) {
        val id = command.id?.takeIf { it.isNotBlank() } ?: return
        val action = command.action ?: -1
        val tv = TvMode.isTv(applicationContext)
        val unsupported = PowerCommandPolicy.unsupportedReason(command.action, tv)
        if (unsupported != null) {
            reportPowerResult(id, action, PowerCommandPolicy.STATUS_FAILED, unsupported)
            return
        }
        reportPowerResult(id, action, PowerCommandPolicy.STATUS_ACCEPTED, null)
        val job = scope.launch {
            try {
                val runAt = TimeUtils.parseServerInstant(command.runAtUtc)
                val delayMs = runAt?.let { Duration.between(Instant.now(), it).toMillis() } ?: 0L
                if (delayMs > 0L) delay(delayMs)
                val (ok, detail) = if (tv && action == PowerCommandPolicy.ACTION_RESTART) restartTv() else turnScreenOff()
                reportPowerResult(
                    id,
                    action,
                    if (ok) PowerCommandPolicy.STATUS_DONE else PowerCommandPolicy.STATUS_FAILED,
                    detail
                )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                reportPowerResult(id, action, PowerCommandPolicy.STATUS_FAILED, ex.message ?: "Screen off failed")
            } finally {
                powerJobs.remove(id)
            }
        }
        powerJobs[id] = job
    }

    private fun restartTv(): Pair<Boolean, String?> {
        try {
            val dpm = getSystemService(DevicePolicyManager::class.java)
            if (dpm?.isDeviceOwnerApp(packageName) == true) {
                val admin = ComponentName(applicationContext, ParentalDeviceAdminReceiver::class.java)
                dpm.reboot(admin)
                return true to null
            }
        } catch (_: Exception) {
        }
        try {
            val power = getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val method = power?.javaClass?.getMethod("reboot", String::class.java)
            method?.invoke(power, "Restart requested by a parent")
            return true to null
        } catch (_: Exception) {
        }
        return false to PowerCommandPolicy.failureDetail(PowerCommandPolicy.ACTION_RESTART, true)
    }

    private fun turnScreenOff(): Pair<Boolean, String?> {
        if (DevicePermissions.isDeviceAdminActive(applicationContext)) {
            try {
                val manager = getSystemService(DevicePolicyManager::class.java)
                val component = ComponentName(applicationContext, ParentalDeviceAdminReceiver::class.java)
                manager?.lockNow()
                return true to null
            } catch (_: Exception) {
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val service = LockAccessibilityService.instance
                if (service != null && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) {
                    return true to null
                }
            } catch (_: Exception) {
            }
        }
        return false to PowerCommandPolicy.failureDetail(PowerCommandPolicy.ACTION_SCREEN_OFF)
    }

    private suspend fun reportPowerResult(id: String, action: Int, status: Int, detail: String?) {
        val hub = activeHub ?: return
        if (hub.connectionState != HubConnectionState.CONNECTED) return
        try {
            hub.invoke(
                DeviceHubMethods.ReportPowerResult,
                DevicePowerResultDto(id, action, status, detail, Instant.now().toString())
            ).timeout(10, TimeUnit.SECONDS).blockingAwait()
        } catch (ex: Exception) {
            Log.w(TAG, "Could not report power result for ${PowerCommandPolicy.actionName(action)}=$status", ex)
        }
    }

    private suspend fun maybeReportMetrics(hub: HubConnection) {
        if (hub.connectionState != HubConnectionState.CONNECTED) return
        val nowMs = System.currentTimeMillis()
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!MetricsPolicy.isDue(nowMs, lastMetricsSentMs, metricsFastMode, interactive)) return
        val metrics = try {
            MetricsReporter.collect(applicationContext)
        } catch (ex: Exception) {
            Log.w(TAG, "Metrics collector failed", ex)
            return
        }
        hub.invoke(DeviceHubMethods.ReportMetrics, metrics)
            .timeout(10, TimeUnit.SECONDS)
            .blockingAwait()
        lastMetricsSentMs = nowMs
    }

    private suspend fun handleLocationCommand(command: LocationCommandDto) {
        val id = command.id ?: return
        val kind = command.kind ?: return
        if (TvMode.isTv(applicationContext)) {
            reportLocationCommand(id, kind, "failed", "not-available-on-tv")
            return
        }
        if (LocationSamplingPolicy.isCommandExpired(command.expiresUtc, Instant.now())) {
            Log.i(TAG, "Ignoring expired location command $kind")
            return
        }
        when (kind) {
            "LocateNow" -> {
                reportLocationCommand(id, kind, "accepted", "locating")
                val fix = locationTracker?.locateNow()
                if (fix != null) {
                    reportLocationCommand(id, kind, "answered", if (fix.fresh) "fresh" else "last-known")
                } else {
                    reportLocationCommand(id, kind, "failed", "no-location")
                }
            }
            "StartLive" -> {
                val duration = (command.durationSeconds ?: 600).coerceIn(1, 600)
                LocationStore.setLiveUntil(System.currentTimeMillis() + duration * 1000L)
                reportLocationCommand(id, kind, "accepted", null)
                locationTracker?.start()
            }
            "StopLive" -> {
                LocationStore.clearLive()
                reportLocationCommand(id, kind, "answered", null)
            }
            "RingPhone" -> {
                RingController.start(applicationContext)
                reportLocationCommand(id, kind, "answered", null)
            }
            "StopRing" -> {
                RingController.stop(applicationContext)
                reportLocationCommand(id, kind, "answered", null)
            }
        }
    }

    private suspend fun reportLocationCommand(id: String, kind: String, status: String, detail: String?) {
        val hub = activeHub ?: return
        if (hub.connectionState != HubConnectionState.CONNECTED) return
        try {
            hub.invoke(
                DeviceHubMethods.ReportLocationCommandResult,
                LocationCommandResultDto(id, kind, status, detail, Instant.now().toString())
            ).timeout(10, TimeUnit.SECONDS).blockingAwait()
        } catch (ex: Exception) {
            Log.w(TAG, "Could not report location command $kind=$status", ex)
        }
    }

    private suspend fun onIncomingParentMessage(message: ChildMessageDto) {
        if (TvMode.isTv(applicationContext)) return
        if (message.deleted == true || !net.opcontrol.parental.core.MessageRules.isParentMessage(message)) return
        val keyguard = getSystemService(KeyguardManager::class.java)
        val keyguardLocked = keyguard?.isKeyguardLocked == true
        val lockActive = AppRepository.lockResult.value?.isLocked == true
        val chatVisible = AppRepository.lockedChatVisible
        val speakAloud = message.speakAloud == true
        val speakText = speakAloud.let { if (it) MessageTexts.body(applicationContext, message) else "" }
        val language = AppRepository.deviceState.value?.language

        if (chatVisible) {
            if (speakAloud) speaker?.speak(speakText, language)
            return
        }
        if (lockActive && !keyguardLocked) {
            // The accessibility lock overlay shows the preview card (Got it / Reply).
            if (speakAloud) speaker?.speak(speakText, language)
            return
        }
        MessageNotifier.showIncoming(applicationContext, message)
        val id = message.id
        if (!keyguardLocked && !id.isNullOrBlank()) {
            MessageRepository.markSeen(id)
        }
        if (speakAloud) speaker?.speak(speakText, language)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        MessageNotifier.ensureChannel(applicationContext)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
        val warningChannel = NotificationChannel(
            WARNING_CHANNEL_ID,
            localized.getString(R.string.warning_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        manager.createNotificationChannel(warningChannel)
    }

    private fun updateNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
        DnsVpnService.refreshNotification()
    }

    private fun buildNotification(): Notification {
        val state = AppRepository.deviceState.value
        val result = AppRepository.lockResult.value
        val localized = AppLanguage.localizedContext(this, state?.language)
        val prefs = TimerPrefs(this)
        val content = TimerPresentationBuilder.build(localized, state, result, prefs)
        val palette = net.opcontrol.parental.core.LunaThemes.from(content.theme)
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(this, 1, openIntent, pendingFlags)
        val messageIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TAB, "messages")
        }
        val messagePending = PendingIntent.getActivity(this, 2, messageIntent, pendingFlags)

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(palette.accent)
            .setContentTitle(if (content.hasData) content.title else localized.getString(R.string.notification_title))
            .setContentText(if (content.hasData) content.notificationText else localized.getString(R.string.notification_text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (content.hasData) {
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    localized.getString(R.string.pill_open),
                    openPending
                ).build()
            )
            val unread = MessageRepository.unreadCount()
            val messageLabel = if (unread > 0) {
                localized.getString(R.string.kid_tray_messages_unread, unread.toString())
            } else {
                localized.getString(R.string.kid_message_parents)
            }
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    messageLabel,
                    messagePending
                ).build()
            )
            content.progressPercent?.let { percent ->
                builder.setProgress(100, percent, false)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "OpControlConnection"
        private const val CHANNEL_ID = "opcontrol_connection"
        private const val WARNING_CHANNEL_ID = "opcontrol_alerts"
        private const val NOTIFICATION_ID = 1001
        private const val WARNING_NOTIFICATION_ID = 1002
        const val EXTRA_TAB = "opcontrol_tab"

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, ConnectionService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ConnectionService::class.java))
        }
    }
}
