// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.MessageTexts

object MessageNotifier {
    private const val TAG = "OpControlMessages"
    const val MESSAGE_CHANNEL_ID = "opcontrol_messages"
    const val MESSAGE_NOTIFICATION_ID = 1003
    const val REPLY_KEY = "opcontrol_reply_text"
    const val EXTRA_MESSAGE_ID = "oc_message_id"
    const val EXTRA_REQUIRE_ACK = "oc_message_require_ack"
    const val ACTION_ACK = "net.opcontrol.parental.action.MESSAGE_ACK"
    const val ACTION_REPLY = "net.opcontrol.parental.action.MESSAGE_REPLY"

    fun ensureChannel(context: Context) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(MESSAGE_CHANNEL_ID) != null) return
            val localized = AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)
            val channel = NotificationChannel(
                MESSAGE_CHANNEL_ID,
                localized.getString(R.string.msg_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = localized.getString(R.string.msg_subtitle)
                enableVibration(true)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        } catch (ex: Exception) {
            Log.w(TAG, "Could not create message channel", ex)
        }
    }

    fun showIncoming(context: Context, message: ChildMessageDto) {
        val id = message.id ?: return
        ensureChannel(context)
        val localized = AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)
        val sender = MessageTexts.sender(localized, message)
        val title = localized.getString(R.string.msg_from_parent, sender)
        val body = MessageTexts.body(localized, message)
        val theme = TimerPrefs(context).effectiveTheme()
        val accent = LunaThemes.from(theme).accent

        val contentIntent = PendingIntent.getActivity(
            context,
            3,
            LockedChatLauncher.intent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val ackIntent = Intent(context, MessageActionReceiver::class.java).apply {
            action = ACTION_ACK
            putExtra(EXTRA_MESSAGE_ID, id)
            putExtra(EXTRA_REQUIRE_ACK, message.requireAck == true)
        }
        val ackPending = PendingIntent.getBroadcast(
            context,
            4,
            ackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val replyIntent = Intent(context, MessageActionReceiver::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_MESSAGE_ID, id)
        }
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val replyPending = PendingIntent.getBroadcast(
            context,
            5,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        )
        val remoteInput = RemoteInput.Builder(REPLY_KEY)
            .setLabel(localized.getString(R.string.msg_reply))
            .build()
        val replyAction = Notification.Action.Builder(
            null,
            localized.getString(R.string.msg_reply),
            replyPending
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()
        val gotItAction = Notification.Action.Builder(
            null,
            localized.getString(R.string.msg_got_it),
            ackPending
        ).build()

        val createdMs = TimeUtils.parseServerInstant(message.createdUtc)?.toEpochMilli() ?: System.currentTimeMillis()
        val builder = Notification.Builder(context, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accent)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setWhen(createdMs)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(contentIntent)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(gotItAction)
            .addAction(replyAction)

        val publicVersion = Notification.Builder(context, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(localized.getString(R.string.msg_popup_title))
            .setContentIntent(contentIntent)
            .build()
        builder.setPublicVersion(publicVersion)

        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(MESSAGE_NOTIFICATION_ID, builder.build())
        } catch (ex: Exception) {
            Log.w(TAG, "Could not show message notification", ex)
        }
    }

    fun cancel(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(MESSAGE_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
