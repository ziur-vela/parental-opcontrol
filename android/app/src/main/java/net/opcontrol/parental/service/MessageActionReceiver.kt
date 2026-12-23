// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.opcontrol.parental.R
import net.opcontrol.parental.core.MessageSendError
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.ui.AppLanguage

class MessageActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        try {
            AppRepository.init(appContext)
        } catch (_: Exception) {
        }
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                when (intent.action) {
                    MessageNotifier.ACTION_ACK -> handleAck(appContext, intent)
                    MessageNotifier.ACTION_REPLY -> handleReply(appContext, intent)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    pending.finish()
                } catch (_: Exception) {
                }
                scope.cancel()
            }
        }
    }

    private suspend fun handleAck(context: Context, intent: Intent) {
        val id = intent.getStringExtra(MessageNotifier.EXTRA_MESSAGE_ID) ?: return
        val requireAck = intent.getBooleanExtra(MessageNotifier.EXTRA_REQUIRE_ACK, true)
        if (requireAck) {
            MessageRepository.markAcknowledged(id)
        } else {
            MessageRepository.markSeen(id)
        }
        MessageNotifier.cancel(context)
    }

    private suspend fun handleReply(context: Context, intent: Intent) {
        val messageId = intent.getStringExtra(MessageNotifier.EXTRA_MESSAGE_ID)
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(MessageNotifier.REPLY_KEY)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (text.isEmpty()) {
            MessageNotifier.cancel(context)
            return
        }
        if (messageId != null) MessageRepository.markSeen(messageId)
        val result = MessageRepository.send(text)
        val localized = AppLanguage.localizedContext(context, AppRepository.deviceState.value?.language)
        val feedback = when {
            result.ok -> localized.getString(R.string.msg_sent)
            result.queued -> localized.getString(R.string.msg_queued)
            result.error == MessageSendError.RATE_LIMITED ->
                localized.getString(R.string.msg_rate_limited, result.retryAfterMinutes ?: 1)
            result.error == MessageSendError.REJECTED -> localized.getString(R.string.msg_send_failed_hint)
            else -> localized.getString(R.string.msg_send_failed)
        }
        MessageNotifier.cancel(context)
        Handler(Looper.getMainLooper()).post {
            try {
                Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }
}
