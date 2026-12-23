// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import net.opcontrol.parental.R
import net.opcontrol.parental.core.MessageUiStatus
import net.opcontrol.parental.storage.ChildMessageDto

object MessageTexts {
    fun body(context: Context, message: ChildMessageDto): String {
        val preset = message.preset?.trim()?.lowercase()
        val key = when (preset) {
            "dinner" -> R.string.msg_preset_dinner
            "wrap-up" -> R.string.msg_preset_wrapup
            "come-find-me" -> R.string.msg_preset_come_find_me
            else -> null
        }
        if (key != null) return context.getString(key)
        return message.text.orEmpty()
    }

    fun bodyText(context: Context, text: String?, preset: String?): String {
        val key = when (preset?.trim()?.lowercase()) {
            "dinner" -> R.string.msg_preset_dinner
            "wrap-up" -> R.string.msg_preset_wrapup
            "come-find-me" -> R.string.msg_preset_come_find_me
            else -> null
        }
        if (key != null) return context.getString(key)
        return text.orEmpty()
    }

    fun sender(context: Context, message: ChildMessageDto): String =
        message.senderName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.msg_sender_fallback)

    fun statusLabelRes(status: MessageUiStatus): Int = when (status) {
        MessageUiStatus.PENDING -> R.string.msg_status_pending
        MessageUiStatus.FAILED -> R.string.msg_status_failed
        MessageUiStatus.DELIVERED -> R.string.msg_status_delivered
        MessageUiStatus.READ -> R.string.msg_status_read
        MessageUiStatus.SENT -> R.string.msg_status_sent
    }
}
