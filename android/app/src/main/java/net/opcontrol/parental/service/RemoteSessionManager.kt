// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import net.opcontrol.parental.R
import net.opcontrol.parental.core.RemoteCaptureKind
import net.opcontrol.parental.core.RemoteDenyReason
import net.opcontrol.parental.core.RemoteFrameSettings
import net.opcontrol.parental.core.RemoteNoticePolicy
import net.opcontrol.parental.core.RemoteProtectedFramePolicy
import net.opcontrol.parental.core.RemoteScreenBackoff
import net.opcontrol.parental.core.RemoteViewPolicy
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.RemoteCameraSwitchDto
import net.opcontrol.parental.storage.RemoteSessionCodec
import net.opcontrol.parental.storage.RemoteSessionRequestDto
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.RemoteCameraActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Job 43: relays screen or camera JPEG frames from the phone to the parent dashboard
 * over the existing device remote WebSocket. Parent-initiated only, 10 minutes max,
 * view only, nothing stored. Notices follow the parent dashboard device toggles sent
 * in the session request (ShowNotice / NoticeText).
 */
object RemoteSessionManager {
    private const val TAG = "OpControlRemoteView"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gson = Gson()
    private val lock = Any()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var current: ActiveSession? = null

    private class ActiveSession(
        val context: Context,
        val sessionId: String,
        val kind: RemoteCaptureKind,
        val showNotice: Boolean,
        val noticeText: String?,
        @Volatile var facing: String,
        val metered: Boolean,
        val settings: RemoteFrameSettings
    ) {
        val startedAtMs: Long = SystemClock.elapsedRealtime()
        val ended = AtomicBoolean(false)
        val backoff = RemoteScreenBackoff(settings.intervalMs)
        @Volatile var stopped: Boolean = false
        @Volatile var screenIntervalMs: Long = settings.intervalMs
        @Volatile var webSocket: WebSocket? = null
        @Volatile var bytesSent: Long = 0L
        @Volatile var lastProtectedNoticeMs: Long = 0L
        @Volatile var lastErrorNoticeMs: Long = 0L
        @Volatile var lastCameraFrameMs: Long = 0L
        @Volatile var cameraLaunchedMs: Long = 0L
        @Volatile var cameraActivity: Activity? = null
        @Volatile var camera: RemoteCameraCapture? = null
        @Volatile var facingGeneration: Int = 0
    }

    fun handleRequested(context: Context, request: RemoteSessionRequestDto) {
        val app = context.applicationContext
        val sessionId = request.sessionId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val kind = RemoteSessionCodec.kindOf(request) ?: return
        val enrollment = AppRepository.enrollment.value ?: return
        val credential = AppRepository.currentCredential() ?: return
        endCurrent(null)
        val state = AppRepository.deviceState.value
        val localized = AppLanguage.localizedContext(app, state?.language)
        val noticeText = RemoteNoticePolicy.text(
            request.showNotice,
            request.noticeText,
            localized.getString(R.string.remote_notice_default)
        )
        val metered = isMetered(app)
        val session = ActiveSession(
            context = app,
            sessionId = sessionId,
            kind = kind,
            showNotice = noticeText != null,
            noticeText = noticeText,
            facing = RemoteSessionCodec.facingOf(request),
            metered = metered,
            settings = RemoteViewPolicy.frameSettings(kind, metered)
        )
        synchronized(lock) { current = session }
        scope.launch {
            try {
                runSession(session, enrollment.serverUrl, credential)
            } catch (ex: Exception) {
                Log.w(TAG, "Remote session failed", ex)
                finish(session, message(session, R.string.remote_status_failed))
            }
        }
    }

    fun stop(context: Context, sessionId: String?) {
        val session = synchronized(lock) { current } ?: return
        if (sessionId != null && session.sessionId != sessionId) return
        finish(session, null)
    }

    /** Switch the lens during an active camera session without stopping the session. */
    fun switchCamera(context: Context, request: RemoteCameraSwitchDto) {
        val session = synchronized(lock) { current } ?: return
        val requestedSession = request.sessionId?.trim()?.takeIf { it.isNotEmpty() }
        if (requestedSession != null && requestedSession != session.sessionId) return
        if (session.kind != RemoteCaptureKind.CAMERA || session.stopped) return
        val facing = RemoteViewPolicy.normalizeFacing(request.cameraFacing)
        val generation = session.facingGeneration + 1
        session.facingGeneration = generation
        session.facing = facing
        val previous = session.camera
        session.camera = null
        try { previous?.close() } catch (_: Exception) { }
        session.lastCameraFrameMs = 0L
        if (session.cameraActivity == null) return
        scope.launch {
            delay(350)
            if (session.stopped || session.facingGeneration != generation) return@launch
            if (synchronized(lock) { current !== session }) return@launch
            if (session.camera != null) return@launch
            guardReason(session)?.let {
                finish(session, statusFor(session, it))
                return@launch
            }
            startCameraCapture(session)
        }
    }

    fun stopAll() {
        endCurrent(null)
    }

    private fun endCurrent(status: String?) {
        val session = synchronized(lock) { current }
        if (session != null) finish(session, status)
    }

    private suspend fun runSession(session: ActiveSession, serverUrl: String, credential: String) {
        val ws = openWebSocket(session, serverUrl, credential)
        if (ws == null) {
            finish(session, null)
            return
        }
        session.webSocket = ws
        val preflight = preflightMessage(session)
        if (preflight != null) {
            finish(session, preflight)
            return
        }
        session.noticeText?.let { text ->
            try { LockAccessibilityService.instance?.showRemoteNotice(text) } catch (_: Exception) {
            }
        }
        when (session.kind) {
            RemoteCaptureKind.SCREEN -> runScreenLoop(session)
            RemoteCaptureKind.CAMERA -> runCameraSession(session)
        }
    }

    private fun preflightMessage(session: ActiveSession): String? {
        guardReason(session)?.let { return statusFor(session, it) }
        val accessibility = LockAccessibilityService.instance
        return when (session.kind) {
            RemoteCaptureKind.SCREEN -> when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.R ->
                    message(session, R.string.remote_status_old_android)
                accessibility == null ->
                    message(session, R.string.remote_status_accessibility_off)
                else -> null
            }
            RemoteCaptureKind.CAMERA -> when {
                !hasCameraPermission(session.context) ->
                    message(session, R.string.remote_status_camera_permission)
                session.showNotice && accessibility == null ->
                    message(session, R.string.remote_status_accessibility_off)
                else -> null
            }
        }
    }

    private suspend fun runCameraSession(session: ActiveSession) {
        session.cameraLaunchedMs = SystemClock.elapsedRealtime()
        val launched = RemoteCameraActivity.openFromBackground(session.context, session.sessionId, session.facing)
        if (!launched) {
            finish(session, message(session, R.string.remote_status_camera_unavailable))
            return
        }
        while (currentCoroutineContext().isActive && !session.stopped) {
            if (RemoteViewPolicy.sessionExpired(SystemClock.elapsedRealtime() - session.startedAtMs)) {
                finish(session, message(session, R.string.remote_status_session_limit))
                return
            }
            guardReason(session)?.let {
                finish(session, statusFor(session, it))
                return
            }
            if (session.cameraActivity == null && session.camera == null &&
                SystemClock.elapsedRealtime() - session.cameraLaunchedMs > CAMERA_LAUNCH_TIMEOUT_MS
            ) {
                finish(session, message(session, R.string.remote_status_camera_unavailable))
                return
            }
            delay(250)
        }
    }

    private suspend fun runScreenLoop(session: ActiveSession) {
        val service = LockAccessibilityService.instance
        if (service == null) {
            finish(session, message(session, R.string.remote_status_accessibility_off))
            return
        }
        while (currentCoroutineContext().isActive && !session.stopped) {
            val started = SystemClock.elapsedRealtime()
            if (RemoteViewPolicy.sessionExpired(started - session.startedAtMs)) {
                finish(session, message(session, R.string.remote_status_session_limit))
                return
            }
            guardReason(session)?.let {
                finish(session, statusFor(session, it))
                return
            }
            when (val outcome = captureScreen(service)) {
                is RemoteScreenshotOutcome.Captured -> {
                    val bitmap = outcome.bitmap
                    try {
                        if (isLikelyProtected(bitmap)) {
                            val now = SystemClock.elapsedRealtime()
                            if (now - session.lastProtectedNoticeMs >= 2_000L) {
                                session.lastProtectedNoticeMs = now
                                sendStatus(session, message(session, R.string.remote_status_protected))
                            }
                        } else {
                            val jpeg = encodeJpeg(bitmap, session.settings.maxWidth, session.settings.jpegQuality)
                            if (jpeg.isNotEmpty()) {
                                if (!sendFrame(session, jpeg)) return
                            }
                        }
                    } finally {
                        try { bitmap.recycle() } catch (_: Exception) { }
                    }
                }
                RemoteScreenshotOutcome.IntervalTooShort -> {
                    session.screenIntervalMs = session.backoff.onIntervalTooShort()
                }
                RemoteScreenshotOutcome.Unsupported -> {
                    finish(session, message(session, R.string.remote_status_old_android))
                    return
                }
                is RemoteScreenshotOutcome.Failed -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now - session.lastErrorNoticeMs >= 5_000L) {
                        session.lastErrorNoticeMs = now
                        sendStatus(session, message(session, R.string.remote_status_capture_failed))
                    }
                }
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            delay((session.screenIntervalMs - elapsed).coerceAtLeast(50L))
        }
    }

    fun onCameraActivityCreated(activity: Activity, sessionId: String, facing: String) {
        val session = synchronized(lock) { current }
        if (session == null || session.sessionId != sessionId || session.kind != RemoteCaptureKind.CAMERA) {
            finishActivity(activity)
            return
        }
        if (session.stopped) {
            finishActivity(activity)
            return
        }
        session.cameraActivity = activity
        guardReason(session)?.let {
            finish(session, statusFor(session, it))
            return
        }
        startCameraCapture(session)
    }

    private fun startCameraCapture(session: ActiveSession) {
        val capture = RemoteCameraCapture(
            context = session.context,
            facing = session.facing,
            onFrame = { jpeg -> onCameraJpeg(session, jpeg) },
            onError = { error -> onCameraError(session, error) }
        )
        session.camera = capture
        capture.start()
    }

    fun onCameraActivityDestroyed(activity: Activity) {
        val session = synchronized(lock) { current } ?: return
        if (session.cameraActivity !== activity) return
        session.cameraActivity = null
        if (!session.stopped) finish(session, null)
    }

    private fun onCameraJpeg(session: ActiveSession, jpeg: ByteArray) {
        if (session.stopped) return
        val now = SystemClock.elapsedRealtime()
        if (session.lastCameraFrameMs > 0 && now - session.lastCameraFrameMs < session.settings.intervalMs) return
        session.lastCameraFrameMs = now
        val bitmap = try { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) } catch (_: Exception) { null } ?: return
        val encoded = try {
            encodeJpeg(bitmap, session.settings.maxWidth, session.settings.jpegQuality)
        } finally {
            try { bitmap.recycle() } catch (_: Exception) { }
        }
        if (encoded.isNotEmpty()) sendFrame(session, encoded)
    }

    private fun onCameraError(session: ActiveSession, error: RemoteCameraError) {
        val resId = when (error) {
            RemoteCameraError.IN_USE -> R.string.remote_status_camera_busy
            RemoteCameraError.NO_CAMERA -> R.string.remote_status_camera_unavailable
            RemoteCameraError.UNAVAILABLE -> R.string.remote_status_camera_unavailable
            RemoteCameraError.FAILED -> R.string.remote_status_camera_failed
        }
        finish(session, message(session, resId))
    }

    private fun guardReason(session: ActiveSession): RemoteDenyReason? {
        val ctx = session.context
        val interactive = ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val keyguard = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val fullLock = AppRepository.lockResult.value?.isLocked == true
        return RemoteViewPolicy.denyReason(session.kind, interactive, keyguard, fullLock)
    }

    private fun statusFor(session: ActiveSession, reason: RemoteDenyReason): String = when (reason) {
        RemoteDenyReason.PHONE_LOCKED_OR_ASLEEP -> message(session, R.string.remote_status_asleep)
        RemoteDenyReason.CAMERA_WHILE_LOCKED -> message(session, R.string.remote_status_camera_locked)
    }

    private fun sendStatus(session: ActiveSession, text: String) {
        if (session.stopped) return
        try {
            val payload = gson.toJson(mapOf("type" to "status", "message" to text))
            session.webSocket?.send(payload)
        } catch (_: Exception) {
        }
    }

    private fun sendFrame(session: ActiveSession, jpeg: ByteArray): Boolean {
        if (session.stopped) return false
        val ws = session.webSocket ?: return false
        if (RemoteViewPolicy.dataCapReached(session.metered, session.bytesSent + jpeg.size)) {
            finish(session, message(session, R.string.remote_status_data_limit))
            return false
        }
        val sent = try {
            ws.send(jpeg.toByteString())
        } catch (_: Exception) {
            false
        }
        if (!sent) {
            finish(session, null)
            return false
        }
        session.bytesSent += jpeg.size
        return true
    }

    private fun finish(session: ActiveSession, statusMessage: String?) {
        if (!session.ended.compareAndSet(false, true)) return
        session.stopped = true
        if (statusMessage != null) {
            try {
                val payload = gson.toJson(mapOf("type" to "status", "message" to statusMessage))
                session.webSocket?.send(payload)
            } catch (_: Exception) {
            }
        }
        try { session.webSocket?.close(1000, "session-ended") } catch (_: Exception) {
        }
        try { session.webSocket?.cancel() } catch (_: Exception) {
        }
        session.camera?.close()
        session.camera = null
        try { LockAccessibilityService.instance?.hideRemoteNotice() } catch (_: Exception) {
        }
        val activity = session.cameraActivity
        session.cameraActivity = null
        if (activity != null) finishActivity(activity)
        synchronized(lock) { if (current === session) current = null }
    }

    private fun finishActivity(activity: Activity) {
        mainHandler.post {
            try { activity.finish() } catch (_: Exception) {
            }
        }
    }

    private suspend fun openWebSocket(session: ActiveSession, serverUrl: String, credential: String): WebSocket? =
        suspendCancellableCoroutine { cont ->
            val url = buildWebSocketUrl(serverUrl, session.sessionId)
            if (url == null) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $credential")
                .build()
            var socket: WebSocket? = null
            socket = http.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (cont.isActive) cont.resume(webSocket) else webSocket.close(1000, null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w(TAG, "Remote relay socket failed", t)
                    if (cont.isActive) cont.resume(null)
                    else finish(session, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (cont.isActive) cont.resume(null)
                    else finish(session, null)
                }
            })
            cont.invokeOnCancellation {
                try { socket?.cancel() } catch (_: Exception) {
                }
            }
        }

    private fun buildWebSocketUrl(serverUrl: String, sessionId: String): String? {
        val trimmed = serverUrl.trim().trimEnd('/')
        val base = when {
            trimmed.startsWith("https://", ignoreCase = true) ->
                "wss://" + trimmed.substring("https://".length)
            trimmed.startsWith("http://", ignoreCase = true) ->
                "ws://" + trimmed.substring("http://".length)
            trimmed.startsWith("wss://", ignoreCase = true) || trimmed.startsWith("ws://", ignoreCase = true) ->
                trimmed
            else -> return null
        }
        return "$base/ws/device-remote/$sessionId"
    }

    private suspend fun captureScreen(service: LockAccessibilityService): RemoteScreenshotOutcome =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    service.captureScreenForRemote { outcome ->
                        if (cont.isActive) cont.resume(outcome)
                    }
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(RemoteScreenshotOutcome.Failed(-3))
                }
            }
        }

    private fun isLikelyProtected(bitmap: Bitmap): Boolean {
        val thumb = try {
            Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        } catch (_: Exception) {
            return false
        }
        val pixels = IntArray(16 * 16)
        return try {
            thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
            RemoteProtectedFramePolicy.isLikelyProtected(pixels)
        } catch (_: Exception) {
            false
        } finally {
            if (thumb !== bitmap) {
                try { thumb.recycle() } catch (_: Exception) { }
            }
        }
    }

    private fun encodeJpeg(bitmap: Bitmap, maxWidth: Int, quality: Int): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return ByteArray(0)
        val scaled = if (width > maxWidth) {
            val targetHeight = (height * (maxWidth.toDouble() / width)).roundToInt().coerceAtLeast(1)
            try {
                Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true)
            } catch (_: Exception) {
                bitmap
            }
        } else {
            bitmap
        }
        return try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        } catch (_: Exception) {
            ByteArray(0)
        } finally {
            if (scaled !== bitmap) {
                try { scaled.recycle() } catch (_: Exception) { }
            }
        }
    }

    private fun hasCameraPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun isMetered(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = manager.activeNetwork ?: return true
            val caps = manager.getNetworkCapabilities(network) ?: return true
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) {
            true
        }
    }

    private fun message(session: ActiveSession, resId: Int): String =
        try {
            AppLanguage.localizedContext(session.context, AppRepository.deviceState.value?.language)
                .getString(resId)
        } catch (_: Exception) {
            session.context.getString(resId)
        }

    private const val CAMERA_LAUNCH_TIMEOUT_MS = 4_000L
}
