// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.core.LockedChatPolicy
import net.opcontrol.parental.core.LockOverlayPolicy
import net.opcontrol.parental.core.MessageOutboxQueue
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.MessageTimeline
import net.opcontrol.parental.core.MessageUiStatus
import net.opcontrol.parental.core.MessageSendError
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.DeviceMessageRequest
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class Job39ParentChatTest {
    private val gson = Gson()
    private val now = Instant.parse("2026-12-22T18:00:00Z")

    private fun parentMessage(
        id: String,
        text: String,
        created: Instant = now,
        seen: Instant? = null,
        delivered: Instant? = null,
        acknowledged: Instant? = null,
        requireAck: Boolean = false
    ) = ChildMessageDto(
        id = id,
        direction = MessageRules.PARENT_TO_CHILD,
        senderName = "Mom",
        text = text,
        createdUtc = created.toString(),
        deliveredUtc = delivered?.toString(),
        seenUtc = seen?.toString(),
        acknowledgedUtc = acknowledged?.toString(),
        requireAck = requireAck,
        deleted = false
    )

    private fun ownMessage(
        id: String,
        text: String,
        created: Instant = now,
        delivered: Instant? = null,
        parentRead: Instant? = null
    ) = ChildMessageDto(
        id = id,
        direction = MessageRules.CHILD_TO_PARENT,
        senderName = "Emma",
        text = text,
        createdUtc = created.toString(),
        deliveredUtc = delivered?.toString(),
        parentReadUtc = parentRead?.toString(),
        deleted = false
    )

    @Test
    fun contract_json_parses_thread_messages_and_serializes_device_request() {
        val json = """
            [
              {
                "id":"11111111-1111-1111-1111-111111111111",
                "childId":"22222222-2222-2222-2222-222222222222",
                "deviceId":"33333333-3333-3333-3333-333333333333",
                "direction":0,
                "senderParentId":"44444444-4444-4444-4444-444444444444",
                "senderName":"Mom",
                "text":"Time to wrap up",
                "preset":"wrap-up",
                "speakAloud":true,
                "requireAck":true,
                "createdUtc":"2026-12-22T17:50:00Z",
                "deliveredUtc":null,
                "seenUtc":null,
                "acknowledgedUtc":null,
                "parentReadUtc":null,
                "status":0,
                "deleted":false
              }
            ]
        """.trimIndent()
        val list = gson.fromJson(json, Array<ChildMessageDto>::class.java).toList()
        val message = list.single()
        assertNotNull(message)
        assertEquals("11111111-1111-1111-1111-111111111111", message.id)
        assertEquals(0, message.direction)
        assertEquals("Mom", message.senderName)
        assertEquals("wrap-up", message.preset)
        assertEquals(true, message.speakAloud)
        assertEquals(true, message.requireAck)
        assertTrue(MessageRules.isParentMessage(message))
        assertFalse(MessageRules.isOwnMessage(message))

        val request = gson.toJson(
            DeviceMessageRequest(
                text = "Can I have more time?",
                preset = null,
                clientMessageId = "55555555-5555-5555-5555-555555555555"
            )
        )
        assertTrue(request.contains("\"text\":\"Can I have more time?\""))
        assertTrue(request.contains("\"clientMessageId\":\"55555555-5555-5555-5555-555555555555\""))
        assertFalse(request.contains("\"preset\""))
    }

    @Test
    fun status_transitions_match_windows_rules_for_own_and_parent_messages() {
        assertEquals(MessageUiStatus.SENT, MessageRules.forDisplay(ownMessage("a", "hi")))
        assertEquals(MessageUiStatus.DELIVERED, MessageRules.forDisplay(ownMessage("a", "hi", delivered = now)))
        assertEquals(MessageUiStatus.READ, MessageRules.forDisplay(ownMessage("a", "hi", delivered = now, parentRead = now)))
        assertEquals("✓", MessageRules.icon(MessageUiStatus.SENT))
        assertEquals("✓✓", MessageRules.icon(MessageUiStatus.DELIVERED))
        assertEquals("✓✓", MessageRules.icon(MessageUiStatus.READ))

        assertEquals(MessageUiStatus.SENT, MessageRules.forDisplay(parentMessage("b", "hello")))
        assertEquals(MessageUiStatus.DELIVERED, MessageRules.forDisplay(parentMessage("b", "hello", delivered = now)))
        assertEquals(MessageUiStatus.READ, MessageRules.forDisplay(parentMessage("b", "hello", seen = now)))
        assertEquals(MessageUiStatus.READ, MessageRules.forDisplay(parentMessage("b", "hello", acknowledged = now)))
        assertEquals("Messages.Status.Delivered", MessageRules.labelKey(MessageUiStatus.DELIVERED))
        assertEquals("Messages.Status.Read", MessageRules.labelKey(MessageUiStatus.READ))

        val pending = MessageRules.forDisplay(parentMessage("c", "queued"), net.opcontrol.parental.core.MessageOutboxItem(
            clientMessageId = "local-1", text = "queued", createdUtc = now.toString(), pending = true
        ))
        assertEquals(MessageUiStatus.PENDING, pending)
        assertEquals("◷", MessageRules.icon(MessageUiStatus.PENDING))

        val failed = MessageRules.forDisplay(parentMessage("d", "failed"), net.opcontrol.parental.core.MessageOutboxItem(
            clientMessageId = "local-2", text = "failed", createdUtc = now.toString(), pending = false, failed = true
        ))
        assertEquals(MessageUiStatus.FAILED, failed)
        assertEquals("!", MessageRules.icon(MessageUiStatus.FAILED))
    }

    @Test
    fun offline_outbox_dedupes_by_client_message_id_and_supports_retry() {
        val queue = MessageOutboxQueue()
        val first = queue.enqueue("cid-1", "Can I have more time?", now.toString())
        val duplicate = queue.enqueue("cid-1", "Can I have more time?", now.plusSeconds(5).toString())
        assertEquals(first, duplicate)
        assertEquals(1, queue.all().size)
        assertEquals(1, queue.pendingItems().size)

        queue.markFailed("cid-1")
        assertEquals(1, queue.failedItems().size)
        assertTrue(queue.pendingItems().isEmpty())
        queue.retry("cid-1")
        assertTrue(queue.failedItems().isEmpty())
        assertEquals(1, queue.pendingItems().size)

        // Simulate server accepting the retried message with the same ClientMessageId.
        val server = ownMessage("server-1", "Can I have more time?", created = now)
        queue.remove("cid-1")
        assertTrue(queue.isEmpty())
        val thread = MessageRules.upsert(emptyList(), server)
        val timeline = MessageTimeline.build(thread, queue.all())
        assertEquals(1, timeline.size)
        assertEquals("server:server-1", timeline.single().key)
        assertEquals(MessageUiStatus.SENT, timeline.single().status)

        // A duplicate server response upserts by id instead of duplicating the row.
        val upserted = MessageRules.upsert(thread, server.copy(deliveredUtc = now.toString()))
        assertEquals(1, upserted.size)
        assertEquals(MessageUiStatus.DELIVERED, MessageRules.forDisplay(upserted.single()))
    }

    @Test
    fun timeline_merges_local_pending_messages_without_duplicating_server_rows() {
        val parent = parentMessage("p1", "Hello", created = now.minusSeconds(60))
        val local = net.opcontrol.parental.core.MessageOutboxItem(
            clientMessageId = "local-1",
            text = "On my way",
            createdUtc = now.toString(),
            pending = true
        )
        val timeline = MessageTimeline.build(listOf(parent), listOf(local))
        assertEquals(2, timeline.size)
        assertFalse(timeline[0].own)
        assertEquals(MessageUiStatus.SENT, timeline[0].status)
        assertTrue(timeline[1].own)
        assertEquals(MessageUiStatus.PENDING, timeline[1].status)

        val sameClientIdServer = ChildMessageDto(
            id = "local-1",
            direction = MessageRules.CHILD_TO_PARENT,
            text = "On my way",
            createdUtc = now.toString(),
            deleted = false
        )
        val timeline2 = MessageTimeline.build(listOf(parent, sameClientIdServer), listOf(local))
        assertEquals(2, timeline2.size)
        assertEquals(1, timeline2.count { it.text == "On my way" })
    }

    @Test
    fun unread_count_only_counts_unseen_non_deleted_parent_messages() {
        val thread = listOf(
            parentMessage("1", "unseen"),
            parentMessage("2", "seen", seen = now),
            parentMessage("3", "deleted", seen = null).copy(deleted = true),
            ownMessage("4", "my reply")
        )
        assertEquals(1, MessageRules.unreadCount(thread))
        assertEquals(0, MessageRules.unreadCount(emptyList()))
    }

    @Test
    fun rate_limit_and_text_validation_match_windows_limits() {
        assertEquals(MessageSendError.EMPTY_INPUT, MessageRules.validateText("   "))
        assertEquals(MessageSendError.TOO_LONG, MessageRules.validateText("x".repeat(501)))
        assertNull(MessageRules.validateText("x".repeat(500)))

        val times = (0 until 10).map { now.minusSeconds(60L * it) }
        val minutes = MessageRules.rateLimitMinutes(times, now)
        assertNotNull(minutes)
        assertTrue(minutes!! >= 1)
        assertNull(MessageRules.rateLimitMinutes(times.take(9), now))
        // Old messages outside the 10 minute window do not count.
        val old = (0 until 12).map { now.minusSeconds(900L + it) }
        assertNull(MessageRules.rateLimitMinutes(old, now))
    }

    @Test
    fun locked_chat_foreground_policy_allows_only_our_chat_activity() {
        val ours = "net.opcontrol.parental"
        assertTrue(LockedChatPolicy.overlayStepsAsideFor(ours, ours, chatActivityVisible = true))
        assertFalse(LockedChatPolicy.overlayStepsAsideFor(ours, ours, chatActivityVisible = false))
        assertFalse(LockedChatPolicy.overlayStepsAsideFor("com.android.launcher3", ours, chatActivityVisible = true))
        assertFalse(LockedChatPolicy.overlayStepsAsideFor("com.android.systemui", ours, chatActivityVisible = true))
        assertFalse(LockedChatPolicy.overlayStepsAsideFor("com.example.game", ours, chatActivityVisible = true))
        assertFalse(LockedChatPolicy.overlayStepsAsideFor(null, ours, chatActivityVisible = true))

        assertFalse(LockedChatPolicy.shouldBringOverlayBack(ours, ours, chatActivityVisible = true, lockActive = true))
        assertTrue(LockedChatPolicy.shouldBringOverlayBack("com.android.launcher3", ours, chatActivityVisible = true, lockActive = true))
        assertTrue(LockedChatPolicy.shouldBringOverlayBack("com.android.systemui", ours, chatActivityVisible = true, lockActive = true))
        assertTrue(LockedChatPolicy.shouldBringOverlayBack(ours, ours, chatActivityVisible = false, lockActive = true))
        assertFalse(LockedChatPolicy.shouldBringOverlayBack("com.android.launcher3", ours, chatActivityVisible = true, lockActive = false))

        // Existing overlay allow policy also accepts our chat when explicitly marked visible.
        val state = DeviceStateDto()
        assertTrue(LockOverlayPolicy.isAllowedPackage(
            ours, ours, mainActivityVisible = false, phonePackages = emptySet(), state = state,
            lockedChatVisible = true
        ))
        assertFalse(LockOverlayPolicy.isAllowedPackage(
            "com.example.game", ours, mainActivityVisible = false, phonePackages = emptySet(), state = state,
            lockedChatVisible = true
        ))
    }
}
