// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import net.opcontrol.parental.R
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.ui.AppLanguage

/**
 * Location-type foreground service. On Android 14+ a location FGS cannot be
 * started from the background (SecurityException / while-in-use rule), so it is
 * started only from the visible activity (or from a notification action) on
 * those versions. On Android 10-13 it may also start from BootReceiver.
 */
class LocationForegroundService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppRepository.init(applicationContext)
        val report = try { DevicePermissions.locationReport(applicationContext) } catch (_: Exception) { null }
        if (!AppRepository.isEnrolled() || report == null || !report.foreground) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        return try {
            createChannel()
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            running = true
            START_STICKY
        } catch (ex: Exception) {
            Log.w(TAG, "Location foreground service could not start", ex)
            running = false
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {
            }
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.location_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val localized = AppLanguage.localizedContext(this, AppRepository.deviceState.value?.language)
        val launch = Intent(this, net.opcontrol.parental.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        val pending = android.app.PendingIntent.getActivity(this, 20, launch, pendingFlags)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized.getString(R.string.location_notification_title))
            .setContentText(localized.getString(R.string.location_notification_text))
            .setContentIntent(pending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val TAG = "OpControlLocationFgs"
        private const val CHANNEL_ID = "opcontrol_location"
        private const val NOTIFICATION_ID = 1004

        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            if (net.opcontrol.parental.core.TvMode.isTv(context.applicationContext)) return
            try {
                val intent = Intent(context.applicationContext, LocationForegroundService::class.java)
                context.applicationContext.startForegroundService(intent)
            } catch (ex: Exception) {
                Log.w(TAG, "Location foreground service start was refused", ex)
            }
        }

        fun stop(context: Context) {
            try {
                context.applicationContext.stopService(Intent(context.applicationContext, LocationForegroundService::class.java))
            } catch (_: Exception) {
            }
        }

        /**
         * Android 14+ only allows starting a location FGS while the app is visible.
         * Android 12-13 allow boot but not background start; Android 10-11 allow it.
         */
        fun ensureStartedIfAllowed(context: Context) {
            val app = context.applicationContext
            if (net.opcontrol.parental.core.TvMode.isTv(app)) return
            if (!AppRepository.isEnrolled()) return
            val report = try { DevicePermissions.locationReport(app) } catch (_: Exception) { return }
            if (!report.foreground) return
            val allowed = AppRepository.mainActivityVisible || Build.VERSION.SDK_INT <= Build.VERSION_CODES.R
            if (!allowed) return
            if (!running) start(app)
        }
    }
}
