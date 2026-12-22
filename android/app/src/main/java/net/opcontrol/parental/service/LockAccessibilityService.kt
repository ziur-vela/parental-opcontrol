// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.opcontrol.parental.core.AppBlockReason
import net.opcontrol.parental.core.AppBlockRules
import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.core.CallLockPolicy
import net.opcontrol.parental.core.CallStateSource
import net.opcontrol.parental.core.CallStateTracker
import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.core.NeverBlocked
import net.opcontrol.parental.core.RemovalScreen
import net.opcontrol.parental.core.TamperGuard
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.BlockEventDto
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.sync.AppInventoryReporter
import net.opcontrol.parental.sync.DeviceSyncManager
import java.time.Instant
import java.time.ZoneId

class LockAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LockOverlayController? = null
    private var blockOverlay: BlockOverlayController? = null
    private var callMonitor: CallStateMonitor? = null
    private var callTracker: CallStateTracker? = null
    private var lastForegroundPackage: String? = null
    private var lastPhonePackagesTime = 0L
    private var phonePackages: Set<String> = LockOverlayPolicy.KNOWN_PHONE_PACKAGES
    private var homePackages: Set<String> = emptySet()
    private var imePackages: Set<String> = emptySet()
    private var tamperScreen: RemovalScreen = RemovalScreen.NONE
    private var lastTamperReportKey: String? = null
    private var lastBlockedIdentity: String? = null

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                callTracker?.refresh()
                AppRepository.tickLock(Instant.now())
                updateOverlay(forceReattach = false)
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppRepository.init(applicationContext)
        overlay = LockOverlayController(this)
        blockOverlay = BlockOverlayController(this) {
            try {
                performGlobalAction(GLOBAL_ACTION_HOME)
            } catch (_: Exception) {
            }
        }
        callTracker = CallStateTracker(CallStateSource {
            callMonitor?.currentStatus() ?: net.opcontrol.parental.core.CallStatus.IDLE
        })
        callMonitor = CallStateMonitor(this) { status ->
            callTracker?.update(status)
            handler.post { updateOverlay(forceReattach = false) }
        }
        callMonitor?.start()
        callTracker?.refresh()
        refreshPackages()
        scope.launch {
            AppRepository.lockResult.collect {
                updateOverlay(forceReattach = false)
            }
        }
        scope.launch {
            AppRepository.mainActivityVisibleFlow.collect {
                updateOverlay(forceReattach = false)
            }
        }
        handler.post(tickRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (pkg.isNullOrBlank()) return
        val ownOverlayEvent = pkg == packageName && !AppRepository.mainActivityVisible
        if (ownOverlayEvent) return
        if (pkg in TamperGuard.WATCHED_PACKAGES) {
            checkTamperWindow(event, pkg)
        } else if (pkg == packageName && AppRepository.mainActivityVisible) {
            tamperScreen = RemovalScreen.NONE
            lastTamperReportKey = null
        } else if (pkg !in TamperGuard.WATCHED_PACKAGES) {
            tamperScreen = RemovalScreen.NONE
            lastTamperReportKey = null
        }
        if (pkg != lastForegroundPackage) {
            lastForegroundPackage = pkg
            updateOverlay(forceReattach = true)
        }
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: Intent?): Boolean {
        checkAccessibilityTamperOnLeave()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        checkAccessibilityTamperOnLeave()
        handler.removeCallbacks(tickRunnable)
        scope.cancel()
        try { callMonitor?.stop() } catch (_: Exception) {
        }
        callMonitor = null
        try { overlay?.hide() } catch (_: Exception) {
        }
        try { blockOverlay?.hide() } catch (_: Exception) {
        }
        overlay = null
        blockOverlay = null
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
        val className = event.className?.toString()
            ?: try { rootInActiveWindow?.className?.toString() } catch (_: Exception) { null }
            ?: ""
        val texts = collectWindowTexts(event)
        val labels = listOf(
            try { getString(net.opcontrol.parental.R.string.app_name) } catch (_: Exception) { "Parental OpControl" },
            AppInventoryReporter.appLabel(this, packageName)
        )
        val detected = TamperGuard.detect(pkg, className, texts, packageName, labels)
        val screen = if (detected == RemovalScreen.APP_INFO && !AppRepository.setupCompleted()) {
            RemovalScreen.NONE
        } else {
            detected
        }
        tamperScreen = screen
        if (screen == RemovalScreen.NONE) {
            lastTamperReportKey = null
            return
        }
        val key = "${screen.name}|$pkg"
        if (lastTamperReportKey != key) {
            lastTamperReportKey = key
            if (AppRepository.isEnrolled()) {
                AppRepository.enqueueTamper(
                    TamperEventDto("uninstall-attempted", screen.detail, Instant.now().toString())
                )
            }
        }
        updateOverlay(forceReattach = true)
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
        val result = AppRepository.lockResult.value
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        val interactive = power?.isInteractive ?: true
        val keyguardLocked = keyguard?.isKeyguardLocked == true
        val pkg = currentForegroundPackage()
        val nowMillis = System.currentTimeMillis()
        if (nowMillis - lastPhonePackagesTime > 30_000L) refreshPackages()

        if (tamperScreen != RemovalScreen.NONE && AppRepository.isEnrolled()) {
            overlay?.render(result, pkg, shouldShow = false, forceReattach = forceReattach)
            blockOverlay?.render(BlockOverlayKind.TAMPER, null, shouldShow = true, forceReattach = forceReattach)
            lastBlockedIdentity = null
            return
        }

        val allowed = LockOverlayPolicy.isAllowedPackage(
            pkg,
            packageName,
            AppRepository.mainActivityVisible,
            phonePackages,
            AppRepository.deviceState.value,
            imePackages
        )
        val callStatus = callTracker?.status() ?: net.opcontrol.parental.core.CallStatus.IDLE
        val callStepsAside = CallLockPolicy.shouldStepAside(callStatus, pkg, phonePackages)
        val shouldShow = result?.isLocked == true && interactive && !keyguardLocked && !allowed && !callStepsAside
        if (shouldShow) {
            blockOverlay?.render(BlockOverlayKind.APP_BLOCKED, null, shouldShow = false)
            overlay?.render(result, pkg, true, forceReattach)
            lastBlockedIdentity = null
            return
        }
        overlay?.render(result, pkg, false, forceReattach)

        val now = Instant.now()
        val state = AppRepository.adjustedDeviceState(now)
        val decision = AppBlockRules.evaluate(
            state,
            pkg,
            now,
            ZoneId.systemDefault()
        ) { candidate ->
            NeverBlocked.isNeverBlocked(candidate, packageName, phonePackages, homePackages, imePackages)
        }
        if (decision.blocked && !pkg.isNullOrBlank()) {
            val label = AppInventoryReporter.appLabel(this, pkg)
            val kind = if (decision.reason == AppBlockReason.TIME_LIMIT) {
                BlockOverlayKind.TIME_LIMIT
            } else {
                BlockOverlayKind.APP_BLOCKED
            }
            blockOverlay?.render(kind, label, shouldShow = true, forceReattach = forceReattach)
            val identity = AppIdentity.forPackage(pkg)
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
        } else {
            blockOverlay?.render(BlockOverlayKind.APP_BLOCKED, null, shouldShow = false)
            lastBlockedIdentity = null
        }
    }

    private fun currentForegroundPackage(): String? {
        if (AppRepository.mainActivityVisible) return packageName
        val rootPkg = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
        if (!rootPkg.isNullOrBlank() && rootPkg != packageName) return rootPkg
        lastForegroundPackage?.takeIf { it.isNotBlank() && it != packageName }?.let { return it }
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
}
