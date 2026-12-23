// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.ChildMessageDto
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

enum class MessageUiStatus { PENDING, FAILED, SENT, DELIVERED, READ }

enum class MessageSendError { EMPTY_INPUT, TOO_LONG, RATE_LIMITED, SEND_FAILED, REJECTED }

data class MessageSendResult(
    val ok: Boolean,
    val queued: Boolean = false,
    val error: MessageSendError? = null,
    val retryAfterMinutes: Int? = null,
    val message: ChildMessageDto? = null
)

data class MessageOutboxItem(
    val clientMessageId: String,
    val text: String,
    val createdUtc: String,
    val pending: Boolean = true,
    val failed: Boolean = false
)

data class MessageStatusAction(
    val messageId: String,
    val kind: String
)

data class MessageTimelineRow(
    val key: String,
    val message: ChildMessageDto? = null,
    val outbox: MessageOutboxItem? = null,
    val own: Boolean,
    val createdUtc: String? = null,
    val status: MessageUiStatus = MessageUiStatus.SENT,
    val text: String = "",
    val senderName: String? = null,
    val requireAck: Boolean = false,
    val acknowledged: Boolean = false,
    val preset: String? = null
)

object MessageRules {
    const val PARENT_TO_CHILD = 0
    const val CHILD_TO_PARENT = 1
    const val MAX_TEXT_LENGTH = 500
    const val RATE_LIMIT_COUNT = 10
    const val RATE_LIMIT_WINDOW_SECONDS = 600L
    val PRESET_KEYS = setOf("dinner", "wrap-up", "come-find-me")

    fun isParentMessage(message: ChildMessageDto): Boolean =
        (message.direction ?: PARENT_TO_CHILD) == PARENT_TO_CHILD

    fun isOwnMessage(message: ChildMessageDto): Boolean =
        (message.direction ?: PARENT_TO_CHILD) == CHILD_TO_PARENT

    fun forDisplay(message: ChildMessageDto, outbox: MessageOutboxItem? = null): MessageUiStatus {
        if (outbox?.failed == true) return MessageUiStatus.FAILED
        if (outbox != null) return MessageUiStatus.PENDING
        if (isOwnMessage(message)) {
            return when {
                message.parentReadUtc != null -> MessageUiStatus.READ
                message.deliveredUtc != null -> MessageUiStatus.DELIVERED
                else -> MessageUiStatus.SENT
            }
        }
        return when {
            message.acknowledgedUtc != null || message.seenUtc != null -> MessageUiStatus.READ
            message.deliveredUtc != null -> MessageUiStatus.DELIVERED
            else -> MessageUiStatus.SENT
        }
    }

    fun labelKey(status: MessageUiStatus): String = when (status) {
        MessageUiStatus.PENDING -> "Messages.Status.Pending"
        MessageUiStatus.FAILED -> "Messages.Status.Failed"
        MessageUiStatus.DELIVERED -> "Messages.Status.Delivered"
        MessageUiStatus.READ -> "Messages.Status.Read"
        MessageUiStatus.SENT -> "Messages.Status.Sent"
    }

    fun icon(status: MessageUiStatus): String = when (status) {
        MessageUiStatus.PENDING -> "◷"
        MessageUiStatus.FAILED -> "!"
        MessageUiStatus.DELIVERED -> "✓✓"
        MessageUiStatus.READ -> "✓✓"
        MessageUiStatus.SENT -> "✓"
    }

    fun unreadCount(thread: List<ChildMessageDto>): Int = thread.count { message ->
        isParentMessage(message) && message.seenUtc == null && message.deleted != true
    }

    fun validateText(value: String?): MessageSendError? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return MessageSendError.EMPTY_INPUT
        if (text.length > MAX_TEXT_LENGTH) return MessageSendError.TOO_LONG
        return null
    }

    fun pruneSendTimes(sendTimes: List<Instant>, now: Instant): List<Instant> {
        val cutoff = now.minusSeconds(RATE_LIMIT_WINDOW_SECONDS)
        return sendTimes.filter { !it.isBefore(cutoff) }
    }

    fun rateLimitMinutes(sendTimes: List<Instant>, now: Instant): Int? {
        val recent = pruneSendTimes(sendTimes, now).sorted()
        if (recent.size < RATE_LIMIT_COUNT) return null
        val oldest = recent[recent.size - RATE_LIMIT_COUNT]
        val remaining = Duration.between(now, oldest.plusSeconds(RATE_LIMIT_WINDOW_SECONDS)).seconds
        return maxOf(1, ceil(remaining.coerceAtLeast(1).toDouble() / 60.0).toInt())
    }

    fun normalizeThread(messages: Iterable<ChildMessageDto>): List<ChildMessageDto> =
        messages.filter { it.deleted != true }
            .sortedWith(compareBy<ChildMessageDto>({ parseSortInstant(it.createdUtc) }, { it.id.orEmpty() }))

    fun upsert(thread: List<ChildMessageDto>, message: ChildMessageDto): List<ChildMessageDto> {
        val id = message.id
        if (message.deleted == true) {
            return thread.filter { message.id == null || it.id != id }
        }
        if (id == null) return normalizeThread(thread + message)
        val index = thread.indexOfFirst { it.id == id }
        val next = thread.toMutableList()
        if (index >= 0) next[index] = message else next.add(message)
        return normalizeThread(next)
    }

    fun statusActionKindDelivered(): String = "delivered"
    fun statusActionKindSeen(): String = "seen"
    fun statusActionKindAck(): String = "ack"

    private fun parseSortInstant(value: String?): Instant =
        TimeUtils.parseServerInstant(value) ?: Instant.EPOCH
}

object MessageTimeline {
    fun build(thread: List<ChildMessageDto>, outbox: List<MessageOutboxItem>): List<MessageTimelineRow> {
        val rows = ArrayList<MessageTimelineRow>(thread.size + outbox.size)
        val outboxById = outbox.associateBy { it.clientMessageId }
        for (message in thread) {
            val id = message.id.orEmpty()
            val local = outboxById[id]
            val own = MessageRules.isOwnMessage(message)
            rows.add(
                MessageTimelineRow(
                    key = "server:$id",
                    message = message,
                    outbox = local,
                    own = own,
                    createdUtc = message.createdUtc,
                    status = MessageRules.forDisplay(message, local),
                    text = message.text.orEmpty(),
                    senderName = message.senderName,
                    requireAck = message.requireAck == true,
                    acknowledged = message.acknowledgedUtc != null,
                    preset = message.preset
                )
            )
        }
        for (item in outbox) {
            if (thread.any { it.id == item.clientMessageId }) continue
            rows.add(
                MessageTimelineRow(
                    key = "local:${item.clientMessageId}",
                    message = null,
                    outbox = item,
                    own = true,
                    createdUtc = item.createdUtc,
                    status = MessageRules.forDisplay(
                        ChildMessageDto(
                            id = item.clientMessageId,
                            direction = MessageRules.CHILD_TO_PARENT,
                            createdUtc = item.createdUtc
                        ),
                        item
                    ),
                    text = item.text
                )
            )
        }
        return rows.sortedWith(compareBy<MessageTimelineRow>(
            { TimeUtils.parseServerInstant(it.createdUtc) ?: Instant.EPOCH },
            { it.key }
        ))
    }
}

/** In-memory outbox queue with ClientMessageId dedupe; persisted by the repository layer. */
class MessageOutboxQueue(initial: List<MessageOutboxItem> = emptyList()) {
    private val items = initial.toMutableList()

    fun all(): List<MessageOutboxItem> = items.toList()

    fun enqueue(clientMessageId: String, text: String, createdUtc: String): MessageOutboxItem {
        val existing = items.firstOrNull { it.clientMessageId == clientMessageId }
        if (existing != null) return existing
        val entry = MessageOutboxItem(clientMessageId, text, createdUtc, pending = true, failed = false)
        items.add(entry)
        return entry
    }

    fun markFailed(clientMessageId: String) {
        val index = items.indexOfFirst { it.clientMessageId == clientMessageId }
        if (index >= 0) {
            items[index] = items[index].copy(pending = false, failed = true)
        }
    }

    fun retry(clientMessageId: String) {
        val index = items.indexOfFirst { it.clientMessageId == clientMessageId }
        if (index >= 0) {
            items[index] = items[index].copy(pending = true, failed = false)
        }
    }

    fun remove(clientMessageId: String) {
        items.removeAll { it.clientMessageId == clientMessageId }
    }

    fun pendingItems(): List<MessageOutboxItem> = items.filter { it.pending && !it.failed }

    fun failedItems(): List<MessageOutboxItem> = items.filter { it.failed }

    fun isEmpty(): Boolean = items.isEmpty()
}

object LockedChatPolicy {
    /** True only while our dedicated locked-chat activity is the visible foreground. */
    fun overlayStepsAsideFor(packageName: String?, ourPackage: String, chatActivityVisible: Boolean): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty() || !chatActivityVisible) return false
        return pkg.equals(ourPackage, ignoreCase = true)
    }

    /** Anything other than the exact chat activity brings the lock overlay back. */
    fun shouldBringOverlayBack(
        packageName: String?,
        ourPackage: String,
        chatActivityVisible: Boolean,
        lockActive: Boolean
    ): Boolean = lockActive && !overlayStepsAsideFor(packageName, ourPackage, chatActivityVisible)
}
