// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.TelecomManager
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.WindowInsets
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.AppBlockDecision
import net.opcontrol.parental.core.AppBlockReason
import net.opcontrol.parental.core.AppBlockRules
import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.core.AutomatedVisitGuard
import net.opcontrol.parental.core.BlockEnforcementEngine
import net.opcontrol.parental.core.CallLockPolicy
import net.opcontrol.parental.core.CallStateSource
import net.opcontrol.parental.core.CallStateTracker
import net.opcontrol.parental.core.DisplayMetricsInfo
import net.opcontrol.parental.core.EnforcementSnapshot
import net.opcontrol.parental.core.FullScreenDetector
import net.opcontrol.parental.core.FullScreenInput
import net.opcontrol.parental.core.FullScreenResult
import net.opcontrol.parental.core.SystemBarWindow
import net.opcontrol.parental.core.ScreenBounds
import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.core.LockedChatPolicy
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.NeverBlocked
import net.opcontrol.parental.core.RemovalScreen
import net.opcontrol.parental.core.TamperGuard
import net.opcontrol.parental.core.UpdateInstallScreenPolicy
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.BlockEventDto
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.core.TvAppBlockResult
import net.opcontrol.parental.core.TvLockKeyRouter
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TvRunningAppPolicy
import net.opcontrol.parental.core.TvSettingsGuard
import net.opcontrol.parental.core.TvGuardInput
import net.opcontrol.parental.storage.UpdateStore
import net.opcontrol.parental.tv.TvConfigStore
import net.opcontrol.parental.tv.TvCrashAlerts
import net.opcontrol.parental.tv.TvCrashGuardStore
import net.opcontrol.parental.tv.TvHomeActivity
import net.opcontrol.parental.tv.TvInstalledApps
import net.opcontrol.parental.tv.TvLockContent
import net.opcontrol.parental.tv.TvLockContentFactory
import net.opcontrol.parental.tv.TvLockScreenView
import net.opcontrol.parental.tv.TvMainScreen
import net.opcontrol.parental.tv.TvSettingsAllowance
import net.opcontrol.parental.sync.AppInventoryReporter
import net.opcontrol.parental.sync.DeviceSyncManager
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.MessageTexts
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class LockAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LockOverlayController? = null
    private var blockOverlay: BlockOverlayController? = null
    private var pendingBlockAction: (() -> Unit)? = null
    private var timerPill: TimerPillController? = null
    private var remoteNotice: RemoteNoticeController? = null
    private var callMonitor: CallStateMonitor? = null
    private var callTracker: CallStateTracker? = null
    private var audioFocus: AudioFocusSuppressor? = null
    private var forceStop: ForceStopAutomation? = null
    private var deviceOwner: DeviceOwnerEnforcer? = null
    private val engine = BlockEnforcementEngine()
    private val automatedVisitGuard = AutomatedVisitGuard()
    private var lastForegroundPackage: String? = null
    private var lastPhonePackagesTime = 0L
    private var phonePackages: Set<String> = LockOverlayPolicy.KNOWN_PHONE_PACKAGES
    private var homePackages: Set<String> = emptySet()
    private var imePackages: Set<String> = emptySet()
    private var tamperScreen: RemovalScreen = RemovalScreen.NONE
    private var lastTamperReportKey: String? = null
    private var lastInstallerClassName: String = ""
    private val lastInstallerTexts = ArrayList<String>()
    @Volatile private var updateAllowedScreen = false
    private var lastBlockedIdentity: String? = null
    private var fallbackBlockedPackage: String? = null
    private var tamperFallbackVisible = false
    private var lastForceStopKind: BlockOverlayKind = BlockOverlayKind.APP_BLOCKED
    private var lastForceStopLabel: String? = null
    private var lastFullscreenLogged: Boolean? = null
    private var lastFullscreenSource: String? = null
    private var pendingPreview: ChildMessageDto? = null
    private var tvLockView: TvLockScreenView? = null
    private var tvLockWindowAdded = false
    private var tvLastLockContent: TvLockContent? = null
    private var tvGuardHomeLaunchers: Set<String> = emptySet()
    private var tvGuardIme: Set<String> = emptySet()
    private var tvGuardLastClosedPkg: String? = null
    private var tvGuardLastClosedMs: Long = 0L
    private var tvWindowPkg: String? = null
    private var tvWindowClass: String? = null
    private var tvSettingsSeenMs = 0L
    private var tvSettingsReturnedMs = 0L
    private var tvOverlayIsGlobal = false
    private var tvBlockedPackage: String? = null
    private var tvBlockedEventKey: String? = null
    private var tvBlockSuppressPkg: String? = null
    private var tvBlockSuppressUntilMs: Long = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                ConnectionGuard.tick(applicationContext)
                callTracker?.refresh()
                AppRepository.tickLock(Instant.now())
                updateOverlay(forceReattach = false)
                updateTimerPill()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppRepository.init(applicationContext)
        instance = this
        if (TvMode.isTv(applicationContext)) {
            try {
                LunaAssistantComponentSync.applyDecision(applicationContext, false, false)
            } catch (_: Exception) {
            }
            audioFocus = AudioFocusSuppressor(this)
            refreshPackages()
            tvGuardHomeLaunchers = TvInstalledApps.allHomeLauncherPackages(applicationContext)
            tvGuardIme = TvInstalledApps.imePackages(applicationContext)
            try {
                TvCrashAlerts.sendIfPending(applicationContext)
            } catch (_: Exception) {
            }
            scope.launch {
                AppRepository.lockResult.collect {
                    updateOverlay(forceReattach = false)
                }
            }
            handler.post(tickRunnable)
            return
        }
        overlay = LockOverlayController(
            this,
            onOpenMessages = { prefill -> LockedChatLauncher.openFromOverlay(applicationContext, prefill) },
            onPreviewShown = { id ->
                scope.launch {
                    try {
                        MessageRepository.markSeen(id)
                    } catch (_: Exception) {
                    }
                }
            },
            onPreviewAck = { id ->
                pendingPreview = null
                scope.launch {
                    try {
                        MessageRepository.markAcknowledged(id)
                    } catch (_: Exception) {
                    }
                }
                handler.post { updateOverlay(forceReattach = true) }
            },
            onPreviewReply = { id ->
                pendingPreview = null
                scope.launch {
                    try {
                        MessageRepository.markSeen(id)
                    } catch (_: Exception) {
                    }
                }
                LockedChatLauncher.openFromOverlay(applicationContext, null)
                handler.post { updateOverlay(forceReattach = true) }
            }
        )
        blockOverlay = BlockOverlayController(
            this,
            onHome = { afterForceStop { leaveBlockScreen() } },
            onAskParent = {
                afterForceStop {
                    leaveBlockScreen()
                    LockedChatLauncher.openMessagesFromOverlay(applicationContext)
                }
            }
        )
        timerPill = TimerPillController(this)
        remoteNotice = RemoteNoticeController(this)
        audioFocus = AudioFocusSuppressor(this)
        deviceOwner = DeviceOwnerEnforcer(this)
        forceStop = ForceStopAutomation(this, automatedVisitGuard) { pkg, success ->
            handler.postDelayed({
                try {
                    if (!success && currentForegroundPackage() == pkg && isStillBlocked(pkg)) {
                        fallbackBlockedPackage = pkg
                        blockOverlay?.render(
                            lastForceStopKind,
                            lastForceStopLabel,
                            shouldShow = true,
                            forceReattach = true
                        )
                    } else {
                        fallbackBlockedPackage = null
                        blockOverlay?.render(
                            lastForceStopKind,
                            lastForceStopLabel,
                            shouldShow = true,
                            forceReattach = true,
                            autoHideMs = BRIEF_OVERLAY_MS
                        )
                    }
                    updateOverlay(forceReattach = true)
                } catch (_: Exception) {
                }
                pendingBlockAction?.let { action ->
                    pendingBlockAction = null
                    action()
                }
            }, FORCE_STOP_FINISH_MS)
        }
        ensureBlockedChannel()
        callTracker = CallStateTracker(CallStateSource {
            callMonitor?.currentStatus() ?: net.opcontrol.parental.core.CallStatus.IDLE
        })
        callMonitor = CallStateMonitor(this) { status ->
            callTracker?.update(status)
            handler.post {
                // A call always wins over the blocked-app screen.
                if (status != net.opcontrol.parental.core.CallStatus.IDLE) blockOverlay?.hide()
                updateOverlay(forceReattach = false)
            }
        }
        callMonitor?.start()
        callTracker?.refresh()
        refreshPackages()
        scope.launch {
            AppRepository.lockResult.collect {
                updateOverlay(forceReattach = false)
                updateTimerPill()
            }
        }
        scope.launch {
            AppRepository.mainActivityVisibleFlow.collect {
                updateOverlay(forceReattach = false)
                updateTimerPill()
            }
        }
        scope.launch {
            AppRepository.lockedChatVisibleFlow.collect {
                updateOverlay(forceReattach = true)
                updateTimerPill()
            }
        }
        scope.launch {
            MessageRepository.thread.collect {
                updateOverlay(forceReattach = false)
            }
        }
        scope.launch {
            MessageRepository.incomingEvents.collect { message ->
                try {
                    handleIncomingMessage(message)
                } catch (_: Exception) {
                }
            }
        }
        handler.post(tickRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (automatedVisitGuard.isActive(System.currentTimeMillis())) return
        val pkg = event.packageName?.toString()
        if (pkg.isNullOrBlank()) return
        if (TvMode.isTv(applicationContext)) {
            var launcherWindowChanged = false
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                val windowClass = event.className?.toString()
                launcherWindowChanged = pkg == TvSettingsGuard.GOOGLE_TV_LAUNCHER && windowClass != tvWindowClass
                tvWindowPkg = pkg
                tvWindowClass = windowClass
            }
            if (pkg != lastForegroundPackage || launcherWindowChanged) {
                lastForegroundPackage = pkg
                handler.post { updateOverlay(forceReattach = true) }
            }
            return
        }
        val ownActivityVisible = AppRepository.mainActivityVisible ||
            AppRepository.lockedChatVisible ||
            AppRepository.otherOwnActivityVisible
        val ownOverlayEvent = pkg == packageName && !ownActivityVisible
        if (ownOverlayEvent) return
        if (pkg in TamperGuard.WATCHED_PACKAGES) {
            checkTamperWindow(event, pkg)
        } else if (pkg == packageName && ownActivityVisible) {
            tamperScreen = RemovalScreen.NONE
            lastTamperReportKey = null
            updateAllowedScreen = false
        } else if (pkg !in TamperGuard.WATCHED_PACKAGES) {
            tamperScreen = RemovalScreen.NONE
            lastTamperReportKey = null
            updateAllowedScreen = false
            lastInstallerTexts.clear()
            lastInstallerClassName = ""
        }
        if (pkg != lastForegroundPackage) {
            lastForegroundPackage = pkg
            updateOverlay(forceReattach = true)
            updateTimerPill()
        }
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: Intent?): Boolean {
        checkAccessibilityTamperOnLeave()
        detachTvLockOverlay()
        if (instance === this) instance = null
        try { remoteNotice?.hide() } catch (_: Exception) {
        }
        return super.onUnbind(intent)
    }

    fun showRemoteNotice(text: String) {
        handler.post { try { remoteNotice?.show(text) } catch (_: Exception) { } }
    }

    fun hideRemoteNotice() {
        handler.post { try { remoteNotice?.hide() } catch (_: Exception) { } }
    }

    fun captureScreenForRemote(callback: (RemoteScreenshotOutcome) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(RemoteScreenshotOutcome.Unsupported)
            return
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    var bitmap: Bitmap? = null
                    try {
                        val hardware = result.hardwareBuffer
                        val colorSpace = result.colorSpace
                        bitmap = Bitmap.wrapHardwareBuffer(hardware, colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false)
                        hardware.close()
                    } catch (_: Exception) {
                        bitmap = null
                    }
                    if (bitmap != null) callback(RemoteScreenshotOutcome.Captured(bitmap))
                    else callback(RemoteScreenshotOutcome.Failed(-1))
                }

                override fun onFailure(errorCode: Int) {
                    if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        callback(RemoteScreenshotOutcome.IntervalTooShort)
                    } else {
                        callback(RemoteScreenshotOutcome.Failed(errorCode))
                    }
                }
            })
        } catch (_: Exception) {
            callback(RemoteScreenshotOutcome.Failed(-2))
        }
    }

    override fun onDestroy() {
        checkAccessibilityTamperOnLeave()
        handler.removeCallbacks(tickRunnable)
        try { forceStop?.cancel() } catch (_: Exception) {
        }
        try { audioFocus?.release() } catch (_: Exception) {
        }
        try { MediaControlBridge.updateTargets(null, false, emptySet()) } catch (_: Exception) {
        }
        scope.cancel()
        try { callMonitor?.stop() } catch (_: Exception) {
        }
        callMonitor = null
        try { overlay?.hide() } catch (_: Exception) {
        }
        try { blockOverlay?.hide() } catch (_: Exception) {
        }
        try { timerPill?.destroy() } catch (_: Exception) {
        }
        try { remoteNotice?.hide() } catch (_: Exception) {
        }
        detachTvLockOverlay()
        if (instance === this) instance = null
        overlay = null
        blockOverlay = null
        timerPill = null
        remoteNotice = null
        super.onDestroy()
    }

    private fun checkAccessibilityTamperOnLeave() {
        try {
            if (AppRepository.setupCompleted() && AppRepository.isAccessibilityArmed() &&
                !DevicePermissions.isAccessibilityEnabled(applicationContext)
            ) {
                AppRepository.setAccessibilityArmed(false)
                AppRepository.enqueueTamper(TamperEventDto("accessibility-disabled", null, Instant.now().toString()))
            }
        } catch (_: Exception) {
        }
    }

    private fun checkTamperWindow(event: AccessibilityEvent, pkg: String) {
        if (automatedVisitGuard.isActive(System.currentTimeMillis())) return
        val className = event.className?.toString()
            ?: try { rootInActiveWindow?.className?.toString() } catch (_: Exception) { null }
            ?: ""
        val texts = collectWindowTexts(event)
        if (pkg in UpdateInstallScreenPolicy.INSTALLER_PACKAGES) {
            lastInstallerClassName = className
            lastInstallerTexts.clear()
            lastInstallerTexts.addAll(texts)
        }
        val labels = updateAppLabels()
        if (UpdateStore.isUpdateAwaitingUser(applicationContext) &&
            UpdateInstallScreenPolicy.isAllowedUpdateScreen(true, pkg, className, texts, packageName, labels)
        ) {
            updateAllowedScreen = true
            tamperScreen = RemovalScreen.NONE
            lastTamperReportKey = null
            return
        }
        updateAllowedScreen = false
        val detected = TamperGuard.detect(pkg, className, texts, packageName, labels)
        val screen = TamperGuard.effective(detected, pkg, AppRepository.setupCompleted())
        tamperScreen = screen
        if (screen == RemovalScreen.NONE) {
            lastTamperReportKey = null
            return
        }
        val key = "${screen.name}|$pkg"
        if (lastTamperReportKey != key) {
            lastTamperReportKey = key
            if (AppRepository.isEnrolled()) {
                val tamperKind = if (screen == RemovalScreen.LOCATION_PERMISSION) "location-permission-changed" else "uninstall-attempted"
                AppRepository.enqueueTamper(
                    TamperEventDto(tamperKind, screen.detail, Instant.now().toString())
                )
            }
        }
        updateOverlay(forceReattach = true)
    }

    private fun updateAppLabels(): List<String> = listOf(
        try { getString(R.string.app_name) } catch (_: Exception) { "Parental OpControl" },
        AppInventoryReporter.appLabel(this, packageName)
    )

    /**
     * The lock overlay and the tamper guard allow exactly the system installer confirmation
     * screen for our own package while an update prompt is active, and nothing else.
     */
    private fun evaluateUpdateAllowed(foregroundPackage: String?, chatVisible: Boolean): Boolean {
        if (chatVisible) return false
        if (!UpdateStore.isUpdateAwaitingUser(applicationContext)) {
            updateAllowedScreen = false
            return false
        }
        val allowedPackages = UpdateInstallScreenPolicy.PLAY_PROTECT_PACKAGES
        val installerPackage = foregroundPackage?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it in allowedPackages }
            ?: lastForegroundPackage?.trim()?.lowercase(Locale.ROOT)
                ?.takeIf { it in allowedPackages }
            ?: return false
        val root = try { rootInActiveWindow } catch (_: Exception) { null }
        val rootPackage = root?.packageName?.toString()?.lowercase(Locale.ROOT)
        val className: String
        val texts: List<String>
        if (root != null && rootPackage == installerPackage) {
            className = try { root.className?.toString() } catch (_: Exception) { null } ?: lastInstallerClassName
            val collected = ArrayList<String>()
            try { collectNodeTexts(root, collected, 0) } catch (_: Exception) {
            }
            texts = if (collected.isEmpty()) lastInstallerTexts.toList() else collected
        } else {
            className = lastInstallerClassName
            texts = lastInstallerTexts.toList()
        }
        val allowed = UpdateInstallScreenPolicy.isAllowedUpdateScreen(
            true, installerPackage, className, texts, packageName, updateAppLabels()
        )
        updateAllowedScreen = allowed
        return allowed
    }

    private fun collectWindowTexts(event: AccessibilityEvent): List<String> {
        val texts = ArrayList<String>()
        try {
            event.text?.forEach { value -> value?.toString()?.let { if (it.isNotBlank()) texts.add(it) } }
            event.contentDescription?.toString()?.let { if (it.isNotBlank()) texts.add(it) }
        } catch (_: Exception) {
        }
        try {
            val root = rootInActiveWindow
            if (root != null) collectNodeTexts(root, texts, 0)
        } catch (_: Exception) {
        }
        return texts
    }

    private fun collectNodeTexts(node: AccessibilityNodeInfo, texts: MutableList<String>, depth: Int) {
        if (depth > 40 || texts.size > 300) return
        try {
            node.text?.toString()?.let { if (it.isNotBlank()) texts.add(it) }
            node.contentDescription?.toString()?.let { if (it.isNotBlank()) texts.add(it) }
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                collectNodeTexts(child, texts, depth + 1)
            }
        } catch (_: Exception) {
        }
    }

    private fun updateOverlay(forceReattach: Boolean) {
        if (TvMode.isTv(applicationContext)) {
            updateTvOverlay(forceReattach)
            return
        }
        val nowMs = System.currentTimeMillis()
        if (automatedVisitGuard.isActive(nowMs)) return
        val result = AppRepository.lockResult.value
        if (result?.isLocked != true) pendingPreview = null
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        val interactive = power?.isInteractive ?: true
        val keyguardLocked = keyguard?.isKeyguardLocked == true
        val pkg = currentForegroundPackage()
        if (nowMs - lastPhonePackagesTime > 30_000L) refreshPackages()
        val now = Instant.now()
        val state = AppRepository.adjustedDeviceState(now)
        val neverBlockedFn: (String) -> Boolean = { candidate ->
            NeverBlocked.isNeverBlocked(candidate, packageName, phonePackages, homePackages, imePackages)
        }
        val updateInstallAllowed = evaluateUpdateAllowed(pkg, chatVisible = AppRepository.lockedChatVisible)
        val tamperNow = tamperScreen != RemovalScreen.NONE && AppRepository.isEnrolled() && !updateInstallAllowed
        val chatVisible = AppRepository.lockedChatVisible
        val allowed = if (chatVisible) {
            LockedChatPolicy.overlayStepsAsideFor(pkg, packageName, true)
        } else {
            LockOverlayPolicy.isAllowedPackage(
                pkg,
                packageName,
                AppRepository.mainActivityVisible,
                phonePackages,
                AppRepository.deviceState.value,
                imePackages
            ) || updateInstallAllowed
        }
        val callStatus = callTracker?.status() ?: net.opcontrol.parental.core.CallStatus.IDLE
        val callStepsAside = CallLockPolicy.shouldStepAside(callStatus, pkg, phonePackages)
        val lockRequested = result?.isLocked == true && interactive && !keyguardLocked && !allowed && !callStepsAside
        val shouldShowLock = lockRequested && !tamperNow

        val decision: AppBlockDecision = if (!tamperNow && !shouldShowLock && !pkg.isNullOrBlank()) {
            AppBlockRules.evaluate(state, pkg, now, ZoneId.systemDefault(), neverBlockedFn)
        } else {
            AppBlockDecision.ALLOWED
        }
        val blockedPkg = if (decision.blocked) pkg else null
        val forceStopEnabled = AppRepository.deviceState.value?.forceStopBlockedApps != false
        val snapshot = EnforcementSnapshot(
            nowMs = nowMs,
            fullLockVisible = shouldShowLock,
            foregroundPackage = pkg,
            blockedPackage = if (!tamperNow && !shouldShowLock) blockedPkg else null,
            blockedReason = decision.reason,
            tamperScreen = if (tamperNow) tamperScreen else RemovalScreen.NONE,
            forceStopEnabled = forceStopEnabled,
            deviceOwner = deviceOwner?.isDeviceOwner() == true,
            mediaControlAvailable = MediaControlBridge.isAvailable(),
            ourPackage = packageName,
            neverBlocked = neverBlockedFn,
            stillBlocked = { candidate ->
                AppBlockRules.evaluate(state, candidate, now, ZoneId.systemDefault(), neverBlockedFn).blocked
            }
        )
        val actions = engine.evaluate(snapshot)

        if (actions.suspendPackages.isNotEmpty()) {
            actions.suspendPackages.forEach { deviceOwner?.suspendPackage(it) }
        }
        if (actions.unsuspendPackages.isNotEmpty()) {
            actions.unsuspendPackages.forEach { deviceOwner?.unsuspendPackage(it) }
        }
        if (actions.requestAudioFocus) audioFocus?.request()
        if (actions.pauseAllMedia) MediaControlBridge.pauseAll(phonePackages)
        actions.pauseBlockedMedia?.let { MediaControlBridge.pausePackage(it, phonePackages) }
        MediaControlBridge.updateTargets(
            blockedPackage = if (!tamperNow && !shouldShowLock) blockedPkg else null,
            lockActive = shouldShowLock,
            phonePackages = phonePackages
        )

        val tamperLabel = if (tamperScreen == RemovalScreen.LOCATION_PERMISSION) "location" else null
        if (actions.tamperNotification) showBlockedNotification(BlockOverlayKind.TAMPER, tamperLabel)
        if (actions.tamperBack) {
            val ok = performSafely(GLOBAL_ACTION_BACK)
            if (!ok) tamperFallbackVisible = true
            handler.postDelayed({ updateOverlay(forceReattach = true) }, TAMPER_BACK_RECHECK_MS)
        }
        if (actions.tamperHome) {
            performSafely(GLOBAL_ACTION_HOME)
            if (actions.tamperBriefOverlay) {
                tamperFallbackVisible = false
                blockOverlay?.render(
                    BlockOverlayKind.TAMPER,
                    tamperLabel,
                    shouldShow = true,
                    forceReattach = true,
                    autoHideMs = BRIEF_OVERLAY_MS
                )
            }
        }
        if (actions.tamperFallbackOverlay) tamperFallbackVisible = true
        if (tamperNow && tamperFallbackVisible) {
            blockOverlay?.render(BlockOverlayKind.TAMPER, tamperLabel, shouldShow = true, forceReattach = forceReattach)
        } else if (!tamperNow && !actions.tamperBriefOverlay && tamperFallbackVisible) {
            tamperFallbackVisible = false
            blockOverlay?.render(BlockOverlayKind.TAMPER, null, shouldShow = false)
        }

        if (shouldShowLock) {
            blockOverlay?.render(BlockOverlayKind.APP_BLOCKED, null, shouldShow = false)
            fallbackBlockedPackage = null
            lastBlockedIdentity = null
            overlay?.render(
                result,
                pkg,
                shouldShow = true,
                forceReattach = forceReattach,
                unreadMessages = MessageRepository.unreadCount(),
                previewMessage = pendingPreview
            )
            return
        }
        overlay?.render(result, pkg, shouldShow = false, forceReattach = forceReattach)
        if (tamperNow) return

        if (blockedPkg == null) {
            fallbackBlockedPackage = null
            lastBlockedIdentity = null
            return
        }
        val label = AppInventoryReporter.appLabel(this, blockedPkg)
        blockOverlay?.blockedPackage = blockedPkg
        val kind = if (decision.reason == AppBlockReason.TIME_LIMIT) {
            BlockOverlayKind.TIME_LIMIT
        } else {
            BlockOverlayKind.APP_BLOCKED
        }
        val identity = AppIdentity.forPackage(blockedPkg)
        if (lastBlockedIdentity != identity) {
            lastBlockedIdentity = identity
            AppRepository.appendBlockEvent(
                BlockEventDto(
                    ruleType = "app",
                    identity = identity,
                    displayName = label,
                    occurredUtc = now.toString()
                )
            )
            DeviceSyncManager.kick()
        }
        if (actions.showBlockedNotification) showBlockedNotification(kind, label)
        if (actions.leaveBlockedApp) {
            val backOk = performSafely(GLOBAL_ACTION_BACK)
            val homeOk = performSafely(GLOBAL_ACTION_HOME)
            if (!backOk && !homeOk) {
                fallbackBlockedPackage = blockedPkg
                blockOverlay?.render(kind, label, shouldShow = true, forceReattach = true)
            } else {
                if (actions.showBriefOverlay) {
                    blockOverlay?.render(
                        kind,
                        label,
                        shouldShow = true,
                        forceReattach = true,
                        autoHideMs = BRIEF_OVERLAY_MS
                    )
                }
                handler.postDelayed({ verifyLeftBlocked(blockedPkg, kind, label) }, LEFT_VERIFY_MS)
            }
        }
        if (actions.startForceStop != null) {
            startForceStopAutomation(actions.startForceStop, kind, label)
        } else if (fallbackBlockedPackage == blockedPkg) {
            blockOverlay?.render(kind, label, shouldShow = true, forceReattach = forceReattach)
        }
    }

    /** The app is still being closed behind the screen: run the tapped button once that ends. */
    private fun afterForceStop(action: () -> Unit) {
        if (forceStop?.isRunning() == true) pendingBlockAction = action else action()
    }

    private fun leaveBlockScreen() {
        performSafely(GLOBAL_ACTION_HOME)
        blockOverlay?.hide()
    }

    private fun verifyLeftBlocked(blockedPkg: String, kind: BlockOverlayKind, label: String?) {
        try {
            if (automatedVisitGuard.isActive(System.currentTimeMillis())) return
            if (forceStop?.isRunning() == true) return
            if (currentForegroundPackage() != blockedPkg) return
            val now = Instant.now()
            val state = AppRepository.adjustedDeviceState(now)
            val decision = AppBlockRules.evaluate(state, blockedPkg, now, ZoneId.systemDefault()) { candidate ->
                NeverBlocked.isNeverBlocked(candidate, packageName, phonePackages, homePackages, imePackages)
            }
            if (decision.blocked) {
                fallbackBlockedPackage = blockedPkg
                blockOverlay?.render(kind, label, shouldShow = true, forceReattach = true)
            }
        } catch (_: Exception) {
        }
    }

    private fun isStillBlocked(pkg: String): Boolean {
        val now = Instant.now()
        val state = AppRepository.adjustedDeviceState(now)
        return AppBlockRules.evaluate(state, pkg, now, ZoneId.systemDefault()) { candidate ->
            NeverBlocked.isNeverBlocked(candidate, packageName, phonePackages, homePackages, imePackages)
        }.blocked
    }

    private fun startForceStopAutomation(pkg: String, kind: BlockOverlayKind, label: String?) {
        if (forceStop?.isRunning() == true) return
        fallbackBlockedPackage = null
        lastForceStopKind = kind
        lastForceStopLabel = label
        blockOverlay?.render(kind, label, shouldShow = true, forceReattach = true)
        forceStop?.start(pkg)
    }

    private fun ensureBlockedChannel() {
        try {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
            val channel = NotificationChannel(
                BLOCKED_CHANNEL_ID,
                localized.getString(R.string.blocked_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        } catch (_: Exception) {
        }
    }

    private fun showBlockedNotification(kind: BlockOverlayKind, label: String?) {
        try {
            ensureBlockedChannel()
            val ctx = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
            val text = when (kind) {
                BlockOverlayKind.APP_BLOCKED -> ctx.getString(R.string.app_blocked_title)
                BlockOverlayKind.TIME_LIMIT -> ctx.getString(
                    R.string.app_time_limit_title,
                    label?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.app_unknown_name)
                )
                BlockOverlayKind.TAMPER -> if (label == "location") {
                    ctx.getString(R.string.tamper_location_title)
                } else {
                    ctx.getString(R.string.tamper_remove_title)
                }
            }
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val contentIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingFlags)
            val notification = Notification.Builder(this, BLOCKED_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.app_name))
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            getSystemService(NotificationManager::class.java)?.notify(BLOCKED_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }

    private fun performSafely(action: Int): Boolean {
        return try {
            performGlobalAction(action)
        } catch (_: Exception) {
            false
        }
    }

    private fun handleIncomingMessage(message: ChildMessageDto) {
        if (message.deleted == true || !MessageRules.isParentMessage(message)) return
        val locked = AppRepository.lockResult.value?.isLocked == true
        val chatVisible = AppRepository.lockedChatVisible
        if (locked && !chatVisible) {
            pendingPreview = message
            updateOverlay(forceReattach = true)
            return
        }
        if (!locked) {
            val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
            val text = localized.getString(R.string.msg_from_parent, MessageTexts.sender(localized, message))
            timerPill?.showMessage(text)
        }
    }

    private fun updateTimerPill() {
        try {
            if (TvMode.isTv(applicationContext)) return
            if (automatedVisitGuard.isActive(System.currentTimeMillis())) return
            val result = AppRepository.lockResult.value
            val state = AppRepository.deviceState.value
            val foreground = currentForegroundPackage()
            val home = foreground != null && foreground in homePackages
            val fullscreen = detectFullscreenState()
            if (lastFullscreenLogged != fullscreen.fullscreen || lastFullscreenSource != fullscreen.source) {
                lastFullscreenLogged = fullscreen.fullscreen
                lastFullscreenSource = fullscreen.source
                Log.d(FULLSCREEN_TAG, "fullscreen=${fullscreen.fullscreen} source=${fullscreen.source}")
            }
            timerPill?.update(
                result = result,
                state = state,
                foregroundIsHome = home,
                fullscreen = fullscreen.fullscreen
            )
        } catch (_: Exception) {
        }
    }

    private fun detectFullscreenState(): FullScreenResult {
        return try {
            val wm = getSystemService(WindowManager::class.java)
            val (width, height) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                dm.widthPixels to dm.heightPixels
            }
            val display = DisplayMetricsInfo(width, height, statusBarHeight(), navigationBarHeight())
            val appWindows = ArrayList<AccessibilityWindowInfo>()
            val barWindows = ArrayList<SystemBarWindow>()
            var activeApp: AccessibilityWindowInfo? = null
            try {
                val all = windows ?: emptyList()
                for (window in all) {
                    when (window.type) {
                        AccessibilityWindowInfo.TYPE_APPLICATION -> {
                            val bounds = Rect()
                            window.getBoundsInScreen(bounds)
                            if (bounds.width() > 0 && bounds.height() > 0) appWindows.add(window)
                            if (window.isActive) activeApp = window
                        }
                        AccessibilityWindowInfo.TYPE_SYSTEM -> {
                            val bounds = Rect()
                            window.getBoundsInScreen(bounds)
                            barWindows.add(
                                SystemBarWindow(
                                    bounds = ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                    visible = bounds.width() > 1 && bounds.height() > 1
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (activeApp == null) {
                activeApp = appWindows.firstOrNull { window ->
                    try { window.root?.packageName?.toString() == currentForegroundPackage() } catch (_: Exception) { false }
                } ?: appWindows.firstOrNull()
            }
            val appBounds = activeApp?.let { window ->
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                } else {
                    null
                }
            } ?: rootInActiveWindow?.let { root ->
                val bounds = Rect()
                try { root.getBoundsInScreen(bounds) } catch (_: Exception) { return@let null }
                if (bounds.width() > 0 && bounds.height() > 0) {
                    ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                } else {
                    null
                }
            }
            val multiWindow = appWindows.size > 1
            FullScreenDetector.evaluate(
                FullScreenInput(
                    display = display,
                    activeAppBounds = appBounds,
                    applicationWindowCount = appWindows.size,
                    multiWindow = multiWindow,
                    systemBarWindows = barWindows,
                    statusBarInsetsVisible = timerPill?.statusBarInsetsVisible()
                )
            )
        } catch (_: Exception) {
            FullScreenResult(false, "error")
        }
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun navigationBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun currentForegroundPackage(): String? {
        if (AppRepository.mainActivityVisible ||
            AppRepository.lockedChatVisible ||
            AppRepository.otherOwnActivityVisible
        ) return packageName
        val rootPkg = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
        if (!rootPkg.isNullOrBlank()) return rootPkg
        lastForegroundPackage?.takeIf { it.isNotBlank() }?.let { return it }
        return foregroundFromUsageStats()
    }

    private fun foregroundFromUsageStats(): String? {
        if (!DevicePermissions.hasUsageAccess(applicationContext)) return null
        return try {
            val manager = getSystemService(UsageStatsManager::class.java) ?: return null
            val now = System.currentTimeMillis()
            val events = manager.queryEvents(now - 15_000L, now)
            val event = UsageEvents.Event()
            var latest: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    val pkg = event.packageName
                    if (!pkg.isNullOrBlank()) latest = pkg
                }
            }
            latest
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshPackages() {
        lastPhonePackagesTime = System.currentTimeMillis()
        val phones = LockOverlayPolicy.KNOWN_PHONE_PACKAGES.toMutableSet()
        try {
            val telecom = getSystemService(TelecomManager::class.java)
            telecom?.defaultDialerPackage?.let { if (it.isNotBlank()) phones.add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                telecom?.systemDialerPackage?.let { if (it.isNotBlank()) phones.add(it) }
            }
        } catch (_: Exception) {
        }
        phonePackages = phones
        homePackages = try {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
        imePackages = try {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun tvGuardInput(pkg: String?): TvGuardInput {
        val app = applicationContext
        val nowMs = System.currentTimeMillis()
        val config = TvConfigStore(app).load()
        val homeApps = config.apps.map { it.packageName.lowercase() }.toSet()
        val mainScreenActive = config.mainScreenChosen && TvMainScreen.isEnabled(app)
        return TvGuardInput(
            packageName = pkg,
            ourPackage = packageName,
            tvMode = true,
            enrolled = AppRepository.isEnrolled(),
            crashGuardActive = TvCrashGuardStore(app).load().tripped,
            mainScreenActive = mainScreenActive,
            settingsPermitUntilMs = TvSettingsAllowance.permitUntil(app),
            nowMs = nowMs,
            homeApps = homeApps,
            imePackages = tvGuardIme,
            homeLauncherPackages = tvGuardHomeLaunchers,
            windowClass = tvWindowClass.takeIf { tvWindowPkg == pkg },
            cameFromSettings = nowMs - tvSettingsSeenMs < TV_SETTINGS_RETURN_MS && nowMs - tvSettingsReturnedMs > TV_SETTINGS_RETURN_GAP_MS
        )
    }

    private fun updateTvOverlay(forceReattach: Boolean) {
        val app = applicationContext
        val now = Instant.now()
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastPhonePackagesTime > 30_000L) {
            refreshPackages()
            tvGuardHomeLaunchers = TvInstalledApps.allHomeLauncherPackages(app)
            tvGuardIme = TvInstalledApps.imePackages(app)
        }
        val pkg = currentForegroundPackage()
        // Only while our TV screen is the chosen main screen: close settings, installers,
        // Play Store and foreign launchers and show Home.
        val decision = TvSettingsGuard.decide(tvGuardInput(pkg))
        if (decision.closeAndShowHome) {
            if (pkg != tvGuardLastClosedPkg || nowMs - tvGuardLastClosedMs > 2_000L) {
                tvGuardLastClosedPkg = pkg
                tvGuardLastClosedMs = nowMs
                if (decision.returnToSettings) {
                    tvSettingsReturnedMs = nowMs
                    returnToTvSettings(app)
                } else {
                    goToTvHome(app)
                }
            }
        } else {
            tvGuardLastClosedPkg = null
            if (decision.reason == "settings-permit" || decision.reason == "settings-permit-google-window") {
                tvSettingsSeenMs = nowMs
            } else if (decision.reason == "our-package") {
                tvSettingsSeenMs = 0L
            }
        }

        val result = AppRepository.lockResult.value
        val state = AppRepository.adjustedDeviceState(now)
        val power = getSystemService(PowerManager::class.java)
        val interactive = power?.isInteractive ?: true
        val locked = result?.isLocked == true
        if (locked && interactive && result != null) {
            val content = TvLockContentFactory.forGlobalLock(this, state, result, now)
            if (showOrUpdateTvOverlay(content, isGlobal = true, blockedPackage = null, onBack = null, onOverride = {
                detachTvLockOverlay()
                handler.post { updateOverlay(forceReattach = true) }
            })) {
                // overlay is up
            }
            holdTvMediaPaused()
            return
        }
        // Keep an already open blocked-app screen up until Back or a parent override.
        if (tvBlockedPackage != null && tvLockView != null && !tvOverlayIsGlobal) {
            tvLockView?.updateClock(
                net.opcontrol.parental.core.TvClockText.format(
                    now.toEpochMilli(),
                    android.text.format.DateFormat.is24HourFormat(this)
                )
            )
            holdTvMediaPaused()
            return
        }
        val block = if (interactive && !pkg.isNullOrBlank() && !pkg.equals(packageName, ignoreCase = true)) {
            TvRunningAppPolicy.evaluate(
                state = state,
                packageName = pkg,
                nowUtc = now,
                zone = ZoneId.systemDefault(),
                ourPackage = packageName,
                imePackages = tvGuardIme,
                homePackages = tvGuardHomeLaunchers
            )
        } else {
            TvAppBlockResult(false)
        }
        val suppressed = pkg != null && pkg.equals(tvBlockSuppressPkg, ignoreCase = true) && nowMs < tvBlockSuppressUntilMs
        if (interactive && block.blocked && !pkg.isNullOrBlank() && !suppressed) {
            val tile = block.tile ?: net.opcontrol.parental.core.TvTileInfo(
                state = when (block.reason) {
                    AppBlockReason.TIME_LIMIT -> net.opcontrol.parental.core.TvTileState.USED_UP
                    AppBlockReason.RULE -> if (block.scheduleName != null) net.opcontrol.parental.core.TvTileState.SCHEDULED
                    else net.opcontrol.parental.core.TvTileState.BLOCKED
                    null -> net.opcontrol.parental.core.TvTileState.BLOCKED
                },
                scheduleName = block.scheduleName
            )
            val label = TvInstalledApps.label(app, pkg)
            val content = TvLockContentFactory.forBlockedApp(this, state, pkg, label, tile, now)
            val opened = showOrUpdateTvOverlay(
                content = content,
                isGlobal = false,
                blockedPackage = pkg,
                blockedApp = net.opcontrol.parental.tv.TvBlockedApp(
                    pkg, label, net.opcontrol.parental.core.TvAppUnlock.endsUtc(tile, now, ZoneId.systemDefault())
                ),
                onBack = {
                    tvBlockSuppressPkg = pkg
                    tvBlockSuppressUntilMs = System.currentTimeMillis() + 1_500L
                    detachTvLockOverlay()
                    goToTvHome(app)
                    true
                },
                onOverride = {
                    tvBlockSuppressPkg = pkg
                    tvBlockSuppressUntilMs = System.currentTimeMillis() + 1_500L
                    detachTvLockOverlay()
                    openTvApp(app, pkg)
                    handler.post { updateOverlay(forceReattach = true) }
                }
            )
            if (opened) {
                val eventKey = "$pkg|${block.reason}|${block.scheduleName.orEmpty()}"
                if (tvBlockedEventKey != eventKey) {
                    tvBlockedEventKey = eventKey
                    AppRepository.appendBlockEvent(
                        BlockEventDto(
                            ruleType = "app",
                            identity = AppIdentity.forPackage(pkg),
                            displayName = label,
                            occurredUtc = now.toString()
                        )
                    )
                    try {
                        DeviceSyncManager.kick()
                    } catch (_: Exception) {
                    }
                }
                // Leave the blocked app behind the overlay. No Force stop automation on TV.
                goToTvHome(app)
                holdTvMediaPaused()
            }
            return
        }
        if (tvLockView != null) detachTvLockOverlay()
        tvBlockedEventKey = null
        try {
            audioFocus?.abandon()
        } catch (_: Exception) {
        }
    }

    /** Only the TV configuration of this service receives keys; phones never do. */
    override fun onKeyEvent(event: android.view.KeyEvent?): Boolean {
        val key = event ?: return false
        if (key.keyCode != net.opcontrol.parental.core.TvHomeKey.KEYCODE_HOME) return false
        val app = applicationContext
        if (!TvMode.isTv(app) || !AppRepository.isEnrolled()) return false
        val action = net.opcontrol.parental.core.TvHomeKey.decide(
            keyCode = key.keyCode,
            isUp = key.action == android.view.KeyEvent.ACTION_UP,
            mainScreenActive = TvConfigStore(app).load().mainScreenChosen && TvMainScreen.isEnabled(app),
            crashGuardTripped = TvCrashGuardStore(app).load().tripped
        )
        return when (action) {
            net.opcontrol.parental.core.TvHomeKeyAction.PASS -> false
            net.opcontrol.parental.core.TvHomeKeyAction.CONSUME -> true
            net.opcontrol.parental.core.TvHomeKeyAction.SHOW_HOME -> {
                handler.post { goToTvHome(app) }
                true
            }
        }
    }

    /** Brings the open settings task back with whatever was on top of it, such as Google's PIN window. */
    private fun returnToTvSettings(app: android.content.Context) {
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setClassName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
                .setPackage("com.android.tv.settings")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Exception) {
            goToTvHome(app)
        }
    }

    /**
     * Opens our screen directly. Asking Android for Home as well would let the maker's launcher
     * come back on top of it.
     */
    private fun goToTvHome(app: android.content.Context) {
        try {
            startActivity(Intent(app, TvHomeActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (_: Exception) {
            performSafely(GLOBAL_ACTION_HOME)
        }
    }

    private fun openTvApp(app: android.content.Context, packageName: String) {
        val intent = TvInstalledApps.launchIntent(app, packageName) ?: return goToTvHome(app)
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            goToTvHome(app)
        }
    }

    private fun holdTvMediaPaused() {
        try {
            audioFocus?.request()
        } catch (_: Exception) {
        }
        try {
            MediaControlBridge.pauseAll(phonePackages)
        } catch (_: Exception) {
        }
    }

    private fun showOrUpdateTvOverlay(
        content: TvLockContent,
        isGlobal: Boolean,
        blockedPackage: String?,
        onBack: (() -> Boolean)?,
        blockedApp: net.opcontrol.parental.tv.TvBlockedApp? = null,
        onOverride: () -> Unit
    ): Boolean {
        val switching = tvLockView == null ||
            tvOverlayIsGlobal != isGlobal ||
            (blockedPackage != null && tvBlockedPackage != blockedPackage)
        if (!switching) {
            tvLockView?.updateContent(content)
            tvLastLockContent = content
            return true
        }
        detachTvLockOverlay()
        val view = TvLockScreenView(this)
        view.setOnBackAtLocked(onBack)
        view.show(
            content,
            hashProvider = { AppRepository.deviceState.value?.overridePinHash },
            app = blockedApp,
            onOverrideApplied = onOverride
        )
        return try {
            val wm = getSystemService(WindowManager::class.java)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                title = if (isGlobal) "OpControl TV lock" else "OpControl TV blocked app"
            }
            wm?.addView(view, params)
            view.setSecureModeListener { secure ->
                try {
                    val current = view.layoutParams as? WindowManager.LayoutParams ?: return@setSecureModeListener
                    val flags = if (secure) {
                        current.flags or WindowManager.LayoutParams.FLAG_SECURE
                    } else {
                        current.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    }
                    if (flags != current.flags) {
                        current.flags = flags
                        wm?.updateViewLayout(view, current)
                    }
                } catch (_: Exception) {
                }
            }
            tvLockView = view
            tvLockWindowAdded = true
            tvLastLockContent = content
            tvOverlayIsGlobal = isGlobal
            tvBlockedPackage = blockedPackage
            view.requestFocus()
            view.postDelayed({ view.requestFocus() }, 120)
            true
        } catch (_: Exception) {
            view.releaseBitmaps()
            false
        }
    }

    private fun detachTvLockOverlay() {
        val view = tvLockView ?: return
        tvLockView = null
        tvLastLockContent = null
        tvOverlayIsGlobal = false
        tvBlockedPackage = null
        if (tvLockWindowAdded) {
            try {
                getSystemService(WindowManager::class.java)?.removeView(view)
            } catch (_: Exception) {
            }
        }
        tvLockWindowAdded = false
        try {
            view.releaseBitmaps()
        } catch (_: Exception) {
        }
    }

    companion object {
        @Volatile
        var instance: LockAccessibilityService? = null
            private set
        private const val BLOCKED_CHANNEL_ID = "blocked_apps"
        private const val BLOCKED_NOTIFICATION_ID = 2001
        /** Long enough to read the blocked screen and reach its buttons. */
        private const val BRIEF_OVERLAY_MS = 8_000L
        private const val LEFT_VERIFY_MS = 900L
        private const val TV_SETTINGS_RETURN_MS = 5_000L
        private const val TV_SETTINGS_RETURN_GAP_MS = 10_000L
        private const val TAMPER_BACK_RECHECK_MS = 400L
        private const val FORCE_STOP_FINISH_MS = 350L
        private const val FULLSCREEN_TAG = "OpControlPill"
    }
}
