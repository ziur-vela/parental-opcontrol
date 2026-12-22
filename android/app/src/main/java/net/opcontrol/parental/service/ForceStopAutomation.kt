// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import net.opcontrol.parental.core.AutomatedVisitGuard
import net.opcontrol.parental.core.ForceStopUiPolicy
import net.opcontrol.parental.storage.AppRepository
import java.time.Instant

/**
 * Best-effort force stop through the accessibility service: opens the blocked
 * app's App info page under our overlay, taps Force stop and confirms, then
 * goes home. Time-boxed and silent on failure.
 */
class ForceStopAutomation(
    private val service: AccessibilityService,
    private val guard: AutomatedVisitGuard,
    private val onFinished: (packageName: String, success: Boolean) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var targetPackage: String? = null
    private var deadlineMs = 0L
    private var clickedAtMs = 0L
    private var state = State.IDLE

    private enum class State { IDLE, SEEK_FORCE_STOP, SEEK_CONFIRM }

    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                poll()
            } catch (_: Exception) {
            }
        }
    }

    fun start(packageName: String) {
        if (state != State.IDLE) return
        val now = System.currentTimeMillis()
        targetPackage = packageName
        guard.begin(packageName, now)
        AppRepository.beginAutomatedVisit(packageName, now)
        deadlineMs = now + TIMEOUT_MS
        clickedAtMs = 0L
        state = State.SEEK_FORCE_STOP
        val opened = try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            service.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
        if (!opened) {
            finish(packageName, false)
            return
        }
        handler.postDelayed(pollRunnable, POLL_MS)
    }

    fun isRunning(): Boolean = state != State.IDLE

    fun cancel() {
        val pkg = targetPackage ?: return
        finish(pkg, false)
    }

    private fun poll() {
        if (state == State.IDLE) return
        val pkg = targetPackage ?: return
        val now = System.currentTimeMillis()
        if (now > deadlineMs) {
            finish(pkg, false)
            return
        }
        when (state) {
            State.SEEK_FORCE_STOP -> {
                if (clickForceStop()) {
                    state = State.SEEK_CONFIRM
                    clickedAtMs = now
                }
            }
            State.SEEK_CONFIRM -> {
                if (clickConfirm()) {
                    finish(pkg, true)
                    return
                }
                if (clickedAtMs > 0 && now - clickedAtMs >= CONFIRM_GRACE_MS) {
                    finish(pkg, true)
                    return
                }
            }
            State.IDLE -> return
        }
        handler.postDelayed(pollRunnable, POLL_MS)
    }

    private fun clickForceStop(): Boolean {
        for (root in candidateRoots()) {
            findNode(root, matchId = true, confirm = false)?.let { if (clickNode(it)) return true }
        }
        for (root in candidateRoots()) {
            findNode(root, matchId = false, confirm = false)?.let { if (clickNode(it)) return true }
        }
        return false
    }

    private fun clickConfirm(): Boolean {
        for (root in candidateRoots()) {
            findNode(root, matchId = true, confirm = true)?.let { if (clickNode(it)) return true }
        }
        for (root in candidateRoots()) {
            findNode(root, matchId = false, confirm = true)?.let { if (clickNode(it)) return true }
        }
        return false
    }

    private fun candidateRoots(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            for (window in service.windows) {
                val root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg == service.packageName) continue
                roots.add(root)
            }
        } catch (_: Exception) {
        }
        if (roots.isEmpty()) {
            try {
                val root = service.rootInActiveWindow
                if (root != null && root.packageName?.toString() != service.packageName) {
                    roots.add(root)
                }
            } catch (_: Exception) {
            }
        }
        return roots
    }

    private fun findNode(root: AccessibilityNodeInfo, matchId: Boolean, confirm: Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            val resourceId = try { node.viewIdResourceName } catch (_: Exception) { null }?.trim().orEmpty()
            val text = try { node.text?.toString() } catch (_: Exception) { null }
            val isForceStopId = resourceId.equals(ForceStopUiPolicy.FORCE_STOP_RESOURCE_ID, ignoreCase = true) ||
                resourceId.endsWith(":id/force_stop_button", ignoreCase = true)
            val matched = when {
                matchId && confirm -> resourceId.equals(ForceStopUiPolicy.CONFIRM_RESOURCE_ID, ignoreCase = true)
                matchId -> isForceStopId
                confirm -> !isForceStopId && ForceStopUiPolicy.isConfirmButton(null, text)
                else -> ForceStopUiPolicy.isForceStopButton(null, text)
            }
            if (matched) return node
            try {
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index) ?: continue
                    queue.add(child)
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 4) {
            try {
                if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                if (current.isEnabled && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            } catch (_: Exception) {
            }
            current = try { current.parent } catch (_: Exception) { null }
            depth++
        }
        return false
    }

    private fun finish(pkg: String, success: Boolean) {
        if (state == State.IDLE) return
        state = State.IDLE
        handler.removeCallbacks(pollRunnable)
        guard.end()
        AppRepository.endAutomatedVisit()
        targetPackage = null
        try {
            AppRepository.recordForceStopResult(pkg, success, Instant.now())
        } catch (_: Exception) {
        }
        try {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        } catch (_: Exception) {
        }
        onFinished(pkg, success)
    }

    companion object {
        private const val TIMEOUT_MS = 4_000L
        private const val POLL_MS = 250L
        private const val CONFIRM_GRACE_MS = 1_000L
        private const val MAX_NODES = 400
    }
}
