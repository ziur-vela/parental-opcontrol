// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.telecom.TelecomManager
import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.opcontrol.parental.BuildConfig
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.InstallGateDecision
import net.opcontrol.parental.core.UpdateEvent
import net.opcontrol.parental.core.UpdateFailureReason
import net.opcontrol.parental.core.UpdateInstallGate
import net.opcontrol.parental.core.UpdateNetworkPolicy
import net.opcontrol.parental.core.UpdatePhase
import net.opcontrol.parental.core.UpdatePendingPolicy
import net.opcontrol.parental.core.UpdatePendingStep
import net.opcontrol.parental.core.UpdateInstallResultPolicy
import net.opcontrol.parental.core.UpdateStateMachine
import net.opcontrol.parental.core.UpdateVerification
import net.opcontrol.parental.core.UpdateVerificationResult
import net.opcontrol.parental.core.UpdateVersion
import net.opcontrol.parental.core.VersionCode
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.DeviceUpdateHealthRequest
import net.opcontrol.parental.storage.PendingAppUpdate
import net.opcontrol.parental.storage.UpdateInfoDto
import net.opcontrol.parental.storage.UpdateStore
import net.opcontrol.parental.ui.AppLanguage
import java.io.File
import java.security.MessageDigest

object UpdateManager {
    private const val TAG = "OpControlUpdate"
    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val QUIET_WAIT_MS = 60_000L
    private const val BUSY_WAIT_LIMIT_MS = 30L * 60 * 1000
    private const val PROMPT_TTL_MS = 30L * 60 * 1000
    private const val UPDATE_CHANNEL_ID = "app_updates"
    private const val UPDATE_NOTIFICATION_ID = 1010
    private const val UPDATE_TAP_NOTIFICATION_ID = 1011
    private const val ORPHAN_FILE_AGE_MS = 60L * 60L * 1000
    private const val UPDATE_DOWNLOAD_DIR = "updates"
    private const val MAX_DOWNLOAD_BYTES = 250L * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val tickMutex = Mutex()
    private val gson = Gson()

    private data class ApkInspection(
        val packageName: String?,
        val versionCode: Long,
        val certSha256: String?
    )

    fun onConnected(context: Context) {
        maybeCheckDue(context.applicationContext)
    }

    fun onTick(context: Context) {
        val app = context.applicationContext
        scope.launch {
            if (!tickMutex.tryLock()) return@launch
            try {
                tickPending(app)
            } catch (ex: Exception) {
                Log.w(TAG, "Update pending tick failed", ex)
            } finally {
                tickMutex.unlock()
            }
        }
    }

    fun maybeCheckDue(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        if (!AppRepository.isEnrolled()) return
        if (nowMs - UpdateStore.lastCheckMs(app) < CHECK_INTERVAL_MS) return
        launchCheck(app, force = false, parentRequested = false, infoHint = null)
    }

    fun onUpdateRequested(context: Context, info: UpdateInfoDto?) {
        val app = context.applicationContext
        launchCheck(app, force = true, parentRequested = true, infoHint = info)
    }

    private fun launchCheck(context: Context, force: Boolean, parentRequested: Boolean, infoHint: UpdateInfoDto?) {
        scope.launch {
            try {
                checkAndUpdate(context, force, parentRequested, infoHint)
            } catch (ex: Exception) {
                Log.w(TAG, "Update check failed", ex)
            }
        }
    }

    private suspend fun checkAndUpdate(
        context: Context,
        force: Boolean,
        parentRequested: Boolean,
        infoHint: UpdateInfoDto?
    ) = mutex.withLock {
        if (!AppRepository.isEnrolled()) return@withLock
        if (parentRequested) cleanupExistingPending(context)
        val enrolled = AppRepository.enrollment.value ?: return@withLock
        val serverUrl = enrolled.serverUrl
        var credential = AppRepository.currentCredential() ?: return@withLock
        UpdateStore.setLastCheckMs(context, System.currentTimeMillis())

        var info = infoHint
        if (info == null) {
            var response = DeviceApi.get(serverUrl, credential, "api/device/update")
            if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return@withLock
                response = DeviceApi.get(serverUrl, credential, "api/device/update")
            }
            val body = response?.body
            if (response == null || response.status !in 200..299 || body.isNullOrBlank()) return@withLock
            info = try {
                gson.fromJson(body, UpdateInfoDto::class.java)
            } catch (_: Exception) {
                null
            }
        }
        if (info == null) return@withLock

        val installedName = BuildConfig.VERSION_NAME
        val installedCode = installedVersionCode(context)
        val targetName = info.version?.trim().orEmpty()
        if (targetName.isEmpty()) return@withLock
        val targetCode = try { VersionCode.fromVersionName(targetName).toLong() } catch (_: Exception) { 0L }
        val hasNewerVersion = targetCode > installedCode || UpdateVersion.isNewer(targetName, installedName)
        val allowMetered = parentRequested || info.requested == true
        if (!hasNewerVersion && !(allowMetered && targetCode > installedCode)) {
            if (force) {
                postHealth(serverUrl, credential, installedName, null, "checking", "Already up to date")
            }
            return@withLock
        }

        var phase = UpdatePhase.IDLE
        fun advance(event: UpdateEvent) {
            phase = UpdateStateMachine.transition(phase, event) ?: phase
        }
        advance(UpdateEvent.CHECK_STARTED)
        postHealth(serverUrl, credential, targetName, installedName, "checking", null)

        val network = networkState(context)
        if (!UpdateNetworkPolicy.canDownload(network, allowMetered)) {
            Log.i(TAG, "Update $targetName available but waiting for an unmetered network")
            return@withLock
        }

        advance(UpdateEvent.DOWNLOAD_STARTED)
        postHealth(serverUrl, credential, targetName, installedName, "downloading", null)
        val file = apkFile(context, targetName)
        deleteQuiet(file)
        val downloadPath = info.downloadPath?.trim().orEmpty()
        if (downloadPath.isEmpty()) {
            postHealth(serverUrl, credential, targetName, installedName, "failed", "No download path in catalog")
            advance(UpdateEvent.DOWNLOAD_FAILED)
            return@withLock
        }
        var download = DeviceApi.download(serverUrl, credential, downloadPath, file)
        if (download?.status == 401 && AppRepository.forceRefreshCredential()) {
            credential = AppRepository.currentCredential() ?: return@withLock
            deleteQuiet(file)
            download = DeviceApi.download(serverUrl, credential, downloadPath, file)
        }
        if (download == null || download.status !in 200..299 || !file.exists() || file.length() <= 0L) {
            deleteQuiet(file)
            advance(UpdateEvent.DOWNLOAD_FAILED)
            postHealth(
                serverUrl, credential, targetName, installedName, "failed",
                "Download failed" + (download?.let { " (HTTP ${it.status})" } ?: "")
            )
            return@withLock
        }
        if (file.length() > MAX_DOWNLOAD_BYTES) {
            deleteQuiet(file)
            advance(UpdateEvent.DOWNLOAD_FAILED)
            postHealth(serverUrl, credential, targetName, installedName, "failed", "Download is too large")
            return@withLock
        }
        val expectedSize = info.sizeBytes ?: 0L
        if (expectedSize > 0L && file.length() != expectedSize) {
            deleteQuiet(file)
            advance(UpdateEvent.DOWNLOAD_FAILED)
            postHealth(
                serverUrl, credential, targetName, installedName, "failed",
                "Downloaded size ${file.length()} does not match $expectedSize"
            )
            return@withLock
        }

        advance(UpdateEvent.DOWNLOAD_COMPLETED)
        postHealth(serverUrl, credential, targetName, installedName, "verifying", null)
        val inspection = inspectApk(context, file)
        val verification = if (inspection == null) {
            UpdateVerificationResult.Failed(UpdateFailureReason.InvalidApk, "APK could not be read")
        } else {
            UpdateVerification.verify(
                expectedSha256 = info.sha256,
                actualSha256 = download.sha256,
                expectedPackage = context.packageName,
                actualPackage = inspection.packageName,
                installedVersionCode = installedCode,
                candidateVersionCode = inspection.versionCode,
                installedCertSha256 = installedCertificateSha256(context),
                candidateCertSha256 = inspection.certSha256
            )
        }
        if (verification is UpdateVerificationResult.Failed) {
            advance(UpdateEvent.VERIFICATION_FAILED)
            deleteQuiet(file)
            postHealth(
                serverUrl, credential, targetName, installedName, "failed",
                "${verification.reason.code}: ${verification.detail}"
            )
            return@withLock
        }

        if (!DevicePermissions.canRequestPackageInstalls(context)) {
            advance(UpdateEvent.VERIFICATION_FAILED)
            deleteQuiet(file)
            postHealth(
                serverUrl, credential, targetName, installedName, "failed",
                "Install permission (Allow app updates) is not granted"
            )
            return@withLock
        }

        val gateError = awaitInstallGate(context) { decision ->
            val detail = when (decision) {
                InstallGateDecision.WAIT_PREFERRED_QUIET -> UpdatePendingPolicy.QUIET_WAIT_DETAIL
                InstallGateDecision.WAIT_CHAT_OPEN -> "Waiting for the lock-screen chat to close"
                InstallGateDecision.WAIT_CALL_ACTIVE -> "Waiting for the phone call to end"
                else -> null
            }
            if (detail != null) {
                postHealth(serverUrl, credential, targetName, installedName, "waiting", detail)
            }
        }
        if (gateError != null) {
            deleteQuiet(file)
            postHealth(serverUrl, credential, targetName, installedName, "failed", gateError)
            return@withLock
        }

        advance(UpdateEvent.VERIFIED)
        UpdateStore.setPending(context, PendingAppUpdate(installedName, targetName, file.absolutePath))
        postHealth(serverUrl, credential, targetName, installedName, "installing", null)
        try {
            val sessionId = commitSession(context, file)
            UpdateStore.setCommitted(context, sessionId)
            advance(UpdateEvent.INSTALL_COMMITTED)
        } catch (ex: Exception) {
            Log.w(TAG, "Package installer session failed", ex)
            deleteQuiet(file)
            UpdateStore.clearPending(context)
            UpdateStore.setPromptActive(context, false)
            advance(UpdateEvent.INSTALL_FAILED)
            postHealth(
                serverUrl, credential, targetName, installedName, "failed",
                "Package installer error: ${ex.message ?: ex.javaClass.simpleName}"
            )
        }
    }

    private fun commitSession(context: Context, file: File): Int {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite("base.apk", 0, file.length()).use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
                session.fsync(output)
            }
            val resultIntent = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, sessionId, resultIntent, flags)
            session.commit(pending.intentSender)
            return sessionId
        } catch (ex: Exception) {
            try { session.abandon() } catch (_: Exception) {
            }
            throw ex
        } finally {
            try { session.close() } catch (_: Exception) {
            }
        }
    }

    private suspend fun awaitInstallGate(
        context: Context,
        onWait: suspend (InstallGateDecision) -> Unit = {}
    ): String? {
        val start = System.currentTimeMillis()
        var notifiedDecision: InstallGateDecision? = null
        while (true) {
            val power = context.getSystemService(PowerManager::class.java)
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            val gate = UpdateInstallGate.InstallGateContext(
                chatOpen = AppRepository.lockedChatVisible,
                callActive = isCallActive(context),
                screenInteractive = power?.isInteractive ?: true,
                keyguardLocked = keyguard?.isKeyguardLocked == true,
                lockOverlayActive = AppRepository.lockResult.value?.isLocked == true,
                waitedMs = System.currentTimeMillis() - start,
                preferQuietMs = QUIET_WAIT_MS
            )
            val decision = UpdateInstallGate.decide(gate)
            if (decision != InstallGateDecision.PROCEED && decision != notifiedDecision) {
                notifiedDecision = decision
                try {
                    onWait(decision)
                } catch (_: Exception) {
                }
            }
            when (decision) {
                InstallGateDecision.PROCEED -> return null
                InstallGateDecision.WAIT_CHAT_OPEN,
                InstallGateDecision.WAIT_CALL_ACTIVE -> {
                    if (System.currentTimeMillis() - start > BUSY_WAIT_LIMIT_MS) {
                        return "Update deferred: a lock screen chat is open or a call is active"
                    }
                    delay(5_000L)
                }
                InstallGateDecision.WAIT_PREFERRED_QUIET -> delay(2_000L)
            }
        }
    }

    private fun isCallActive(context: Context): Boolean {
        try {
            val telecom = context.getSystemService(TelecomManager::class.java)
            if (telecom?.isInCall == true) return true
        } catch (_: Exception) {
        }
        return try {
            val audio = context.getSystemService(AudioManager::class.java)
            val mode = audio?.mode ?: AudioManager.MODE_NORMAL
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
        } catch (_: Exception) {
            false
        }
    }

    fun handleInstallResult(context: Context, intent: Intent) {
        val app = context.applicationContext
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val pending = UpdateStore.pending(app)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = confirmationIntent(intent)
                UpdateStore.setPromptActive(app, true, PROMPT_TTL_MS)
                showUpdateReadyNotification(app, pending?.toVersion, confirmation)
                if (pending != null) {
                    scope.launch {
                        reportPending(app, pending, "waiting", "Waiting for the installer confirmation")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                UpdateStore.setPromptActive(app, false)
                cancelUpdateNotifications(app)
            }
            else -> {
                val reason = UpdateInstallResultPolicy.failureReason(status, message)
                val sessionId = UpdateStore.sessionId(app)
                UpdateStore.setPromptActive(app, false)
                UpdateStore.clearPending(app)
                pending?.let { deleteQuiet(File(it.filePath)) }
                abandonSession(app, sessionId)
                cancelUpdateNotifications(app)
                if (pending != null) {
                    scope.launch { reportPending(app, pending, "failed", reason) }
                }
                Log.w(TAG, "Install result failed (status $status): $reason")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmationIntent(intent: Intent): Intent? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
    } catch (_: Exception) {
        null
    }

    fun onPackageReplaced(context: Context) {
        val app = context.applicationContext
        AppRepository.init(app)
        val pending = UpdateStore.pending(app)
        val current = BuildConfig.VERSION_NAME
        UpdateStore.setPromptActive(app, false)
        cancelUpdateNotifications(app)
        if (pending == null) {
            cleanupOrphanFiles(app, preservePath = null)
            return
        }
        deleteQuiet(File(pending.filePath))
        UpdateStore.clearPending(app)
        cleanupOrphanFiles(app, preservePath = null)
        scope.launch {
            if (UpdateVersion.compare(current, pending.toVersion) >= 0) {
                reportHealth(app, current, pending.fromVersion, "updated", "Updated from ${pending.fromVersion} to $current")
            } else if (UpdateVersion.compare(current, pending.fromVersion) == 0) {
                reportHealth(app, current, pending.toVersion, "failed", "Update did not apply; still on ${pending.fromVersion}")
            }
        }
    }

    private suspend fun tickPending(context: Context) {
        val pending = UpdateStore.pending(context)
        if (pending == null) {
            if (!UpdateStore.isPromptActive(context)) cancelUpdateNotifications(context)
            cleanupOrphanFiles(context, preservePath = null)
            return
        }
        var committedAt = UpdateStore.committedAtMs(context)
        if (committedAt <= 0L) {
            committedAt = System.currentTimeMillis()
            UpdateStore.setCommittedAtMs(context, committedAt)
        }
        val step = UpdatePendingPolicy.nextStep(
            committedAt,
            System.currentTimeMillis(),
            UpdateStore.tapNotified(context)
        )
        when (step) {
            UpdatePendingStep.TIMEOUT -> {
                val sessionId = UpdateStore.sessionId(context)
                abandonSession(context, sessionId)
                UpdateStore.setPromptActive(context, false)
                UpdateStore.clearPending(context)
                cancelUpdateNotifications(context)
                deleteQuiet(File(pending.filePath))
                cleanupOrphanFiles(context, preservePath = null)
                reportPending(context, pending, "failed", UpdateInstallResultPolicy.timeoutReason())
                Log.w(TAG, "Update session timed out for ${pending.toVersion}")
            }
            UpdatePendingStep.NOTIFY_TAP -> {
                UpdateStore.setTapNotified(context, true)
                showPlayProtectNotification(context, pending)
                reportPending(context, pending, "waiting", UpdatePendingPolicy.PLAY_PROTECT_DETAIL)
            }
            UpdatePendingStep.NONE -> cleanupOrphanFiles(context, preservePath = pending.filePath)
        }
    }

    private fun cleanupExistingPending(context: Context) {
        val pending = UpdateStore.pending(context) ?: return
        val sessionId = UpdateStore.sessionId(context)
        UpdateStore.setPromptActive(context, false)
        UpdateStore.clearPending(context)
        abandonSession(context, sessionId)
        deleteQuiet(File(pending.filePath))
        cancelUpdateNotifications(context)
        cleanupOrphanFiles(context, preservePath = null)
    }

    private fun abandonSession(context: Context, sessionId: Int?) {
        if (sessionId == null || sessionId < 0) return
        try {
            val session = context.packageManager.packageInstaller.openSession(sessionId)
            try { session.abandon() } finally { try { session.close() } catch (_: Exception) { } }
        } catch (_: Exception) {
        }
    }

    private fun cleanupOrphanFiles(context: Context, preservePath: String?) {
        try {
            val dir = File(context.cacheDir, UPDATE_DOWNLOAD_DIR)
            if (!dir.exists()) return
            val cutoff = System.currentTimeMillis() - ORPHAN_FILE_AGE_MS
            dir.listFiles()?.forEach { file ->
                if (preservePath != null && file.absolutePath == preservePath) return@forEach
                if (file.isFile && file.lastModified() < cutoff) deleteQuiet(file)
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun reportPending(context: Context, pending: PendingAppUpdate, status: String, detail: String?) {
        reportHealth(context, pending.toVersion, pending.fromVersion, status, detail)
    }

    private suspend fun reportHealth(context: Context, version: String, previous: String?, status: String, detail: String?) {
        val enrolled = AppRepository.enrollment.value ?: return
        var credential = AppRepository.currentCredential() ?: return
        val body = DeviceUpdateHealthRequest(version, previous, status, detail)
        var response = DeviceApi.postResponse(enrolled.serverUrl, credential, "api/device/update/health", body)
        if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
            credential = AppRepository.currentCredential() ?: return
            response = DeviceApi.postResponse(enrolled.serverUrl, credential, "api/device/update/health", body)
        }
        if (response == null || response.status !in 200..299) {
            Log.w(TAG, "Update health $status report failed: ${response?.status}")
        }
    }

    private suspend fun postHealth(
        serverUrl: String,
        initialCredential: String,
        version: String,
        previous: String?,
        status: String,
        detail: String?
    ) {
        var credential = initialCredential
        val body = DeviceUpdateHealthRequest(version, previous, status, detail)
        var response = DeviceApi.postResponse(serverUrl, credential, "api/device/update/health", body)
        if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
            credential = AppRepository.currentCredential() ?: return
            response = DeviceApi.postResponse(serverUrl, credential, "api/device/update/health", body)
        }
        if (response == null || response.status !in 200..299) {
            Log.w(TAG, "Update health $status report failed: ${response?.status}")
        }
    }

    private fun showUpdateReadyNotification(context: Context, version: String?, confirmation: Intent?) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val localized = AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)
            ensureUpdateChannel(manager, localized)
            val contentIntent = if (confirmation != null) {
                PendingIntent.getActivity(
                    context,
                    UPDATE_NOTIFICATION_ID,
                    confirmation,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                val open = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                PendingIntent.getActivity(
                    context,
                    UPDATE_NOTIFICATION_ID,
                    open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            val text = if (version.isNullOrBlank()) {
                localized.getString(R.string.update_ready_body_generic)
            } else {
                localized.getString(R.string.update_ready_body, version)
            }
            val notification = Notification.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(localized.getString(R.string.update_ready_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            manager.notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (ex: Exception) {
            Log.w(TAG, "Could not post update ready notification", ex)
        }
    }

    private fun ensureUpdateChannel(manager: NotificationManager, localized: Context) {
        if (manager.getNotificationChannel(UPDATE_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            UPDATE_CHANNEL_ID,
            localized.getString(R.string.update_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(channel)
    }

    private fun showPlayProtectNotification(context: Context, pending: PendingAppUpdate) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val localized = AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)
            ensureUpdateChannel(manager, localized)
            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                context,
                UPDATE_TAP_NOTIFICATION_ID,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = localized.getString(R.string.update_play_protect_body, pending.toVersion)
            val notification = Notification.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(localized.getString(R.string.update_play_protect_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent)
                .build()
            manager.notify(UPDATE_TAP_NOTIFICATION_ID, notification)
        } catch (ex: Exception) {
            Log.w(TAG, "Could not post Play Protect notification", ex)
        }
    }

    private fun cancelUpdateNotification(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    private fun cancelUpdateNotifications(context: Context) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.cancel(UPDATE_NOTIFICATION_ID)
            manager?.cancel(UPDATE_TAP_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    private fun networkState(context: Context): UpdateNetworkPolicy.NetworkState {
        return try {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            val capabilities = network?.let { manager.getNetworkCapabilities(it) }
            val connected = capabilities != null &&
                (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            val unmetered = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
            UpdateNetworkPolicy.NetworkState(connected, unmetered)
        } catch (_: Exception) {
            UpdateNetworkPolicy.NetworkState(false, false)
        }
    }

    private fun apkFile(context: Context, version: String): File {
        val safe = version.replace(Regex("[^0-9A-Za-z._-]"), "_")
        return File(File(context.cacheDir, UPDATE_DOWNLOAD_DIR).apply { mkdirs() }, "OpControlParental-$safe.apk")
    }

    private fun installedVersionCode(context: Context): Long = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    } catch (_: Exception) {
        0L
    }

    private fun installedCertificateSha256(context: Context): String? = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signer = info.signingInfo?.apkContentsSigners?.firstOrNull()
            if (signer != null) return sha256Cert(signer.toByteArray())
        }
        @Suppress("DEPRECATION")
        val legacy = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        legacy.signatures?.firstOrNull()?.let { sha256Cert(it.toByteArray()) }
    } catch (_: Exception) {
        null
    }

    private fun inspectApk(context: Context, file: File): ApkInspection? = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            if (info != null) {
                val signer = info.signingInfo?.apkContentsSigners?.firstOrNull()
                if (signer != null) {
                    return ApkInspection(info.packageName, info.longVersionCode, sha256Cert(signer.toByteArray()))
                }
            }
        }
        @Suppress("DEPRECATION")
        val legacy = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
        if (legacy == null) null else {
            @Suppress("DEPRECATION")
            ApkInspection(
                legacy.packageName,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) legacy.longVersionCode
                else {
                    @Suppress("DEPRECATION")
                    legacy.versionCode.toLong()
                },
                legacy.signatures?.firstOrNull()?.let { sha256Cert(it.toByteArray()) }
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun sha256Cert(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun deleteQuiet(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }
}
