// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class RemoteCaptureKind {
    SCREEN,
    CAMERA
}

data class RemoteFrameSettings(
    val intervalMs: Long,
    val maxWidth: Int,
    val jpegQuality: Int
)

enum class RemoteDenyReason {
    PHONE_LOCKED_OR_ASLEEP,
    CAMERA_WHILE_LOCKED
}

/** Pure rules for the Android screen/camera viewer (Job 43). */
object RemoteViewPolicy {
    const val MAX_SESSION_SECONDS = 600
    const val MOBILE_DATA_CAP_BYTES = 25 * 1000 * 1000
    const val DEFAULT_SCREEN_INTERVAL_MS = 500L
    const val MAX_SCREEN_INTERVAL_MS = 2_000L
    const val SCREEN_INTERVAL_STEP_MS = 250L

    fun frameSettings(kind: RemoteCaptureKind, metered: Boolean): RemoteFrameSettings = when {
        metered -> RemoteFrameSettings(intervalMs = 1_000L, maxWidth = 480, jpegQuality = 50)
        kind == RemoteCaptureKind.SCREEN -> RemoteFrameSettings(
            intervalMs = DEFAULT_SCREEN_INTERVAL_MS,
            maxWidth = 640,
            jpegQuality = 60
        )
        else -> RemoteFrameSettings(intervalMs = 200L, maxWidth = 640, jpegQuality = 62)
    }

    fun sessionExpired(elapsedMs: Long): Boolean = elapsedMs >= MAX_SESSION_SECONDS * 1_000L

    fun dataCapReached(metered: Boolean, bytesSent: Long): Boolean =
        metered && bytesSent >= MOBILE_DATA_CAP_BYTES

    fun denyReason(
        kind: RemoteCaptureKind,
        interactive: Boolean,
        keyguardLocked: Boolean,
        fullLockActive: Boolean
    ): RemoteDenyReason? = when {
        !interactive || keyguardLocked -> RemoteDenyReason.PHONE_LOCKED_OR_ASLEEP
        kind == RemoteCaptureKind.CAMERA && fullLockActive -> RemoteDenyReason.CAMERA_WHILE_LOCKED
        else -> null
    }

    fun kindFromWire(value: Int?): RemoteCaptureKind? = when (value) {
        0 -> RemoteCaptureKind.SCREEN
        1 -> RemoteCaptureKind.CAMERA
        else -> null
    }

    fun kindFromName(value: String?): RemoteCaptureKind? = when (value?.trim()?.lowercase()) {
        "screen" -> RemoteCaptureKind.SCREEN
        "camera" -> RemoteCaptureKind.CAMERA
        else -> null
    }

    fun normalizeFacing(value: String?): String =
        if (value?.trim()?.lowercase() == "back") "back" else "front"
}

object RemoteNoticePolicy {
    fun text(showNotice: Boolean, noticeText: String?, fallback: String): String? {
        if (!showNotice) return null
        return noticeText?.trim()?.takeIf { it.isNotEmpty() } ?: fallback
    }
}

/** A capture that is entirely near-black is how Android returns FLAG_SECURE windows. */
object RemoteProtectedFramePolicy {
    fun isLikelyProtected(samples: IntArray): Boolean {
        if (samples.isEmpty()) return false
        return samples.all { pixel ->
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            red <= 8 && green <= 8 && blue <= 8
        }
    }
}

/**
 * Accessibility takeScreenshot is rate-limited by the system. When the system answers
 * "interval too short" we widen our own interval by a step, up to the maximum.
 */
class RemoteScreenBackoff(initialIntervalMs: Long = RemoteViewPolicy.DEFAULT_SCREEN_INTERVAL_MS) {
    var intervalMs: Long = initialIntervalMs.coerceIn(50L, RemoteViewPolicy.MAX_SCREEN_INTERVAL_MS)
        private set

    fun onIntervalTooShort(): Long {
        intervalMs = (intervalMs + RemoteViewPolicy.SCREEN_INTERVAL_STEP_MS)
            .coerceAtMost(RemoteViewPolicy.MAX_SCREEN_INTERVAL_MS)
        return intervalMs
    }
}
