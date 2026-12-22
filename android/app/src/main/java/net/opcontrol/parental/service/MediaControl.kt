// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.ComponentName as AndroidComponentName
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import net.opcontrol.parental.core.MediaPausePolicy

object MediaControlBridge {
    interface Controller {
        fun updateTargets(blockedPackage: String?, lockActive: Boolean, phonePackages: Set<String>)
        fun pausePackage(packageName: String, phonePackages: Set<String>): Boolean
        fun pauseAll(phonePackages: Set<String>): Boolean
    }

    @Volatile
    private var controller: Controller? = null

    fun attach(controller: Controller) {
        this.controller = controller
    }

    fun detach(controller: Controller) {
        if (this.controller === controller) this.controller = null
    }

    fun isAvailable(): Boolean = controller != null

    fun updateTargets(blockedPackage: String?, lockActive: Boolean, phonePackages: Set<String>) {
        controller?.updateTargets(blockedPackage, lockActive, phonePackages)
    }

    fun pausePackage(packageName: String, phonePackages: Set<String>): Boolean =
        controller?.pausePackage(packageName, phonePackages) ?: false

    fun pauseAll(phonePackages: Set<String>): Boolean =
        controller?.pauseAll(phonePackages) ?: false
}

/**
 * Optional notification listener that lets us pause media sessions of blocked
 * packages (and all non-call sessions while the full lock overlay is up).
 */
class MediaControlListenerService : NotificationListenerService(), MediaControlBridge.Controller {
    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = HashMap<String, Pair<MediaController, MediaController.Callback>>()
    private var sessionManager: MediaSessionManager? = null
    @Volatile
    private var blockedPackage: String? = null
    @Volatile
    private var lockActive: Boolean = false
    @Volatile
    private var lastPhonePackages: Set<String> = emptySet()
    @Volatile
    private var connected: Boolean = false

    private val listenerComponent: AndroidComponentName
        get() = AndroidComponentName(this, MediaControlListenerService::class.java)

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        sessionManager = getSystemService(MediaSessionManager::class.java)
        MediaControlBridge.attach(this)
        scanAndPause()
    }

    override fun onListenerDisconnected() {
        connected = false
        MediaControlBridge.detach(this)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        connected = false
        MediaControlBridge.detach(this)
        unregisterAll()
        super.onDestroy()
    }

    override fun updateTargets(blockedPackage: String?, lockActive: Boolean, phonePackages: Set<String>) {
        this.blockedPackage = blockedPackage
        this.lockActive = lockActive
        this.lastPhonePackages = phonePackages
        if (blockedPackage != null || lockActive) scanAndPause()
    }

    override fun pausePackage(packageName: String, phonePackages: Set<String>): Boolean {
        lastPhonePackages = phonePackages
        return pauseMatching(onlyPackage = packageName)
    }

    override fun pauseAll(phonePackages: Set<String>): Boolean {
        lastPhonePackages = phonePackages
        return pauseMatching(onlyPackage = null, forceAll = true)
    }

    private fun activeControllers(): List<MediaController> {
        if (!connected) return emptyList()
        return try {
            val manager = sessionManager ?: getSystemService(MediaSessionManager::class.java) ?: return emptyList()
            sessionManager = manager
            manager.getActiveSessions(listenerComponent)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun scanAndPause(): Boolean = pauseMatching(onlyPackage = null)

    private fun pauseMatching(onlyPackage: String?, forceAll: Boolean = false): Boolean {
        val controllers = activeControllers()
        if (controllers.isEmpty()) return false
        var paused = false
        val liveTokens = HashSet<String>()
        for (controller in controllers) {
            val key = controller.sessionToken?.toString() ?: continue
            liveTokens.add(key)
            if (!callbacks.containsKey(key)) {
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        val pkg = controller.packageName
                        if (MediaPausePolicy.shouldPause(pkg, blockedPackage, lockActive, lastPhonePackages)) {
                            maybePause(controller, state)
                        }
                    }

                    override fun onSessionDestroyed() {
                        callbacks.remove(key)
                    }
                }
                callbacks[key] = controller to callback
                try {
                    controller.registerCallback(callback, handler)
                } catch (_: Exception) {
                    callbacks.remove(key)
                }
            }
            val pkg = controller.packageName
            val matches = when {
                forceAll -> MediaPausePolicy.shouldPause(pkg, null, true, lastPhonePackages)
                onlyPackage != null -> MediaPausePolicy.shouldPause(pkg, onlyPackage, false, lastPhonePackages)
                else -> MediaPausePolicy.shouldPause(pkg, blockedPackage, lockActive, lastPhonePackages)
            }
            if (matches && maybePause(controller, controller.playbackState)) paused = true
        }
        val stale = callbacks.keys.filter { it !in liveTokens }
        for (key in stale) {
            val entry = callbacks.remove(key) ?: continue
            try {
                entry.first.unregisterCallback(entry.second)
            } catch (_: Exception) {
            }
        }
        return paused
    }

    private fun maybePause(controller: MediaController, state: PlaybackState?): Boolean {
        val status = state?.state ?: return false
        if (status != PlaybackState.STATE_PLAYING && status != PlaybackState.STATE_BUFFERING) return false
        return try {
            controller.transportControls?.pause()
            true
        } catch (_: Exception) {
            try {
                controller.transportControls?.stop()
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun unregisterAll() {
        for (entry in callbacks.values) {
            try {
                entry.first.unregisterCallback(entry.second)
            } catch (_: Exception) {
            }
        }
        callbacks.clear()
    }
}
