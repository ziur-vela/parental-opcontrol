// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.telecom.TelecomManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.storage.AppRepository
import java.time.Instant

class LockAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: LockOverlayController? = null
    private var lastForegroundPackage: String? = null
    private var lastPhonePackagesTime = 0L
    private var phonePackages: Set<String> = LockOverlayPolicy.KNOWN_PHONE_PACKAGES

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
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
        refreshPhonePackages()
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
        if (pkg != lastForegroundPackage) {
            lastForegroundPackage = pkg
            updateOverlay(forceReattach = true)
        }
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        checkAccessibilityTamperOnLeave()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        checkAccessibilityTamperOnLeave()
        handler.removeCallbacks(tickRunnable)
        scope.cancel()
        try { overlay?.hide() } catch (_: Exception) {
        }
        overlay = null
        super.onDestroy()
    }

    private fun checkAccessibilityTamperOnLeave() {
        try {
            if (AppRepository.setupCompleted() && AppRepository.isAccessibilityArmed() &&
                !DevicePermissions.isAccessibilityEnabled(applicationContext)
            ) {
                AppRepository.setAccessibilityArmed(false)
                AppRepository.enqueueTamper(
                    net.opcontrol.parental.storage.TamperEventDto(
                        "accessibility-disabled",
                        null,
                        Instant.now().toString()
                    )
                )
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
        val now = System.currentTimeMillis()
        if (now - lastPhonePackagesTime > 30_000L) refreshPhonePackages()
        val allowed = LockOverlayPolicy.isAllowedPackage(
            pkg,
            packageName,
            AppRepository.mainActivityVisible,
            phonePackages,
            AppRepository.deviceState.value
        )
        val shouldShow = result?.isLocked == true && interactive && !keyguardLocked && !allowed
        overlay?.render(result, pkg, shouldShow, forceReattach)
    }

    private fun currentForegroundPackage(): String? {
        if (AppRepository.mainActivityVisible) return packageName
        val rootPkg = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
        if (!rootPkg.isNullOrBlank() && rootPkg != packageName) return rootPkg
        return lastForegroundPackage
    }

    private fun refreshPhonePackages() {
        lastPhonePackagesTime = System.currentTimeMillis()
        val packages = LockOverlayPolicy.KNOWN_PHONE_PACKAGES.toMutableSet()
        try {
            val telecom = getSystemService(TelecomManager::class.java)
            telecom?.defaultDialerPackage?.let { if (it.isNotBlank()) packages.add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                telecom?.systemDialerPackage?.let { if (it.isNotBlank()) packages.add(it) }
            }
        } catch (_: Exception) {
        }
        phonePackages = packages
    }
}
