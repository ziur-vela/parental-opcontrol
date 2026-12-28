// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LocationSamplingPolicy
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.RingActivity

/** Loud alarm-stream ring with max 2 minutes, a Stop notification and volume restore. */
object RingController {
    const val ACTION_STOP_RING = "net.opcontrol.parental.action.STOP_RING"
    const val ACTION_RING_STOPPED = "net.opcontrol.parental.action.RING_STOPPED"
    private const val TAG = "OpControlRing"
    private const val CHANNEL_ID = "opcontrol_ring"
    private const val NOTIFICATION_ID = 1005

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var previousAlarmVolume: Int = -1
    private var stopRunnable: Runnable? = null

    @Volatile
    var isRinging: Boolean = false
        private set

    @Volatile
    var startedAtMs: Long = 0L
        private set

    fun start(context: Context) {
        val app = context.applicationContext
        if (net.opcontrol.parental.core.TvMode.isTv(app)) return
        handler.post { startOnMain(app) }
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        handler.post { stopOnMain(app) }
    }

    private fun startOnMain(app: Context) {
        if (isRinging) stopOnMain(app)
        val manager = app.getSystemService(AudioManager::class.java)
        audioManager = manager
        try {
            if (manager != null) {
                previousAlarmVolume = manager.getStreamVolume(AudioManager.STREAM_ALARM)
                manager.setStreamVolume(
                    AudioManager.STREAM_ALARM,
                    manager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                    0
                )
            }
        } catch (_: Exception) {
        }
        try {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val media = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(app, uri)
                isLooping = true
                prepare()
                start()
            }
            player = media
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .build()
                manager?.requestAudioFocus(request)
                focusRequest = request
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Ringtone could not start", ex)
        }
        startedAtMs = System.currentTimeMillis()
        isRinging = true
        showNotification(app)
        val runnable = Runnable { stopOnMain(app) }
        stopRunnable = runnable
        handler.postDelayed(runnable, LocationSamplingPolicy.RING_MAX_MS)
    }

    private fun stopOnMain(app: Context) {
        if (!isRinging && player == null) return
        stopRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        if (previousAlarmVolume >= 0) {
            try {
                audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, previousAlarmVolume, 0)
            } catch (_: Exception) {
            }
            previousAlarmVolume = -1
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { request -> try { audioManager?.abandonAudioFocusRequest(request) } catch (_: Exception) {
            } }
        }
        focusRequest = null
        isRinging = false
        try {
            app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        try {
            app.sendBroadcast(Intent(ACTION_RING_STOPPED).setPackage(app.packageName))
        } catch (_: Exception) {
        }
    }

    private fun showNotification(app: Context) {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        val localized = AppLanguage.localizedContext(app, AppRepository.deviceState.value?.language)
        try {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    localized.getString(R.string.ring_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                )
                channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                channel.setSound(null, null)
                channel.enableVibration(true)
                try {
                    if (manager.isNotificationPolicyAccessGranted) channel.setBypassDnd(true)
                } catch (_: Exception) {
                }
                manager.createNotificationChannel(channel)
            }
        } catch (_: Exception) {
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopIntent = Intent(app, RingActionReceiver::class.java).setAction(ACTION_STOP_RING)
        val stopPending = PendingIntent.getBroadcast(app, 30, stopIntent, pendingFlags)
        val fullIntent = Intent(app, RingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val fullPending = PendingIntent.getActivity(app, 31, fullIntent, pendingFlags)
        val builder = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized.getString(R.string.ring_title))
            .setContentText(localized.getString(R.string.ring_body))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullPending)
            .setFullScreenIntent(fullPending, true)
            .addAction(Notification.Action.Builder(null, localized.getString(R.string.ring_stop), stopPending).build())
        try {
            manager.notify(NOTIFICATION_ID, builder.build())
        } catch (ex: Exception) {
            Log.w(TAG, "Ring notification failed", ex)
        }
    }
}
