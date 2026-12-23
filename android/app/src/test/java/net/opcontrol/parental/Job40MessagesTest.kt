// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.MessageJson
import net.opcontrol.parental.core.MessageOutboxItem
import net.opcontrol.parental.core.MessageOutboxQueue
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.MessageTimeline
import net.opcontrol.parental.core.MessageUiStatus
import net.opcontrol.parental.storage.ChildMessageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class Job40MessagesTest {
    private val now = Instant.parse("2026-12-22T18:00:00Z")

    private fun ownMessage(
        id: String,
        text: String,
        created: Instant = now,
        delivered: Instant? = null,
        parentRead: Instant? = null,
        clientMessageId: String? = null
    ) = ChildMessageDto(
        id = id,
        direction = MessageRules.CHILD_TO_PARENT,
        senderName = "Emma",
        text = text,
        createdUtc = created.toString(),
        deliveredUtc = delivered?.toString(),
        parentReadUtc = parentRead?.toString(),
        deleted = false,
        clientMessageId = clientMessageId
    )

    private fun parentMessage(id: String, text: String, created: Instant = now) = ChildMessageDto(
        id = id,
        direction = MessageRules.PARENT_TO_CHILD,
        senderName = "Mom",
        text = text,
        createdUtc = created.toString(),
        deleted = false
    )

    private fun outboxItem(
        clientId: String,
        text: String,
        created: Instant = now,
        pending: Boolean = true,
        failed: Boolean = false
    ) = MessageOutboxItem(
        clientMessageId = clientId,
        text = text,
        createdUtc = created.toString(),
        pending = pending,
        failed = failed
    )

    @Test
    fun http_message_json_with_string_enums_parses_like_the_device_endpoints_return() {
        val single = """
            {
              "id":"11111111-1111-1111-1111-111111111111",
              "childId":"22222222-2222-2222-2222-222222222222",
              "deviceId":"33333333-3333-3333-3333-333333333333",
              "direction":"ChildToParent",
              "senderParentId":null,
              "senderName":"Emma",
              "text":"hello",
              "preset":null,
              "speakAloud":false,
              "requireAck":false,
              "createdUtc":"2026-12-22T17:59:59Z",
              "deliveredUtc":null,
              "seenUtc":null,
              "acknowledgedUtc":null,
              "parentReadUtc":"2026-12-22T18:00:05Z",
              "status":"Seen",
              "deleted":false,
              "deliveredBy":null,
              "seenBy":null,
              "acknowledgedBy":null,
              "parentDeliveredBy":null,
              "parentReadBy":null
            }
        """.trimIndent()
        val dto = MessageJson.decodeDto(single)
        assertNotNull(dto)
        assertEquals("11111111-1111-1111-1111-111111111111", dto!!.id)
        assertEquals(MessageRules.CHILD_TO_PARENT, dto.direction)
        assertEquals(2, dto.status)
        assertEquals("hello", dto.text)
        assertTrue(MessageRules.isOwnMessage(dto))

        val listJson = """
            [
              {"id":"a","direction":"ParentToChild","status":"Delivered","text":"hi","createdUtc":"2026-12-22T17:00:00Z","deleted":false},
              {"id":"b","direction":1,"status":0,"text":"ok","createdUtc":"2026-12-22T17:01:00Z","deleted":false}
            ]
        """.trimIndent()
        val list = MessageJson.decodeList(listJson)
        assertNotNull(list)
        assertEquals(2, list!!.size)
        assertEquals(MessageRules.PARENT_TO_CHILD, list[0].direction)
        assertEquals(1, list[0].status)
        assertEquals(MessageRules.CHILD_TO_PARENT, list[1].direction)
        assertEquals(0, list[1].status)

        assertNull(MessageJson.decodeDto("not json"))
        assertNull(MessageJson.decodeList("{\"id\":\"x\"}"))
    }

    @Test
    fun lost_reply_does_not_show_a_duplicate_pending_row() {
        val server = ownMessage("server-1", "hello", created = now, parentRead = now.plusSeconds(4))
        val local = outboxItem("cid-1", "hello", created = now)
        val timeline = MessageTimeline.build(listOf(server), listOf(local))
        assertEquals(1, timeline.size)
        assertEquals("server:server-1", timeline.single().key)
        assertEquals(MessageUiStatus.READ, timeline.single().status)
    }

    @Test
    fun outbox_item_sent_later_matches_server_message_created_at_send_time() {
        val queuedAt = Instant.parse("2026-12-22T10:00:00Z")
        val sentAt = Instant.parse("2026-12-22T11:00:00Z")
        val server = ownMessage("server-1", "hello", created = sentAt)
        val local = outboxItem("cid-1", "hello", created = queuedAt)
        val timeline = MessageTimeline.build(listOf(server), listOf(local))
        assertEquals(1, timeline.size)
        assertEquals("server:server-1", timeline.single().key)
    }

    @Test
    fun identical_pending_messages_consume_server_rows_one_to_one() {
        val first = outboxItem("cid-1", "hello", created = now)
        val second = outboxItem("cid-2", "hello", created = now.plusSeconds(5))
        val oneServer = MessageTimeline.build(listOf(ownMessage("server-1", "hello", created = now)), listOf(first, second))
        assertEquals(2, oneServer.size)
        assertEquals(1, oneServer.count { it.outbox != null && it.status == MessageUiStatus.PENDING })

        val twoServers = MessageTimeline.build(
            listOf(
                ownMessage("server-1", "hello", created = now.plusSeconds(1)),
                ownMessage("server-2", "hello", created = now.plusSeconds(6))
            ),
            listOf(first, second)
        )
        assertEquals(2, twoServers.size)
        assertEquals(0, twoServers.count { it.outbox != null })
    }

    @Test
    fun parent_message_or_older_server_message_never_hides_pending_outbox() {
        val local = outboxItem("cid-1", "hello", created = now)
        val parentOnly = MessageTimeline.build(listOf(parentMessage("p-1", "hello", created = now)), listOf(local))
        assertEquals(2, parentOnly.size)
        assertEquals(1, parentOnly.count { it.status == MessageUiStatus.PENDING })

        val olderServer = ownMessage("server-old", "hello", created = now.minusSeconds(600))
        val withOlder = MessageTimeline.build(listOf(olderServer), listOf(local))
        assertEquals(2, withOlder.size)
        assertEquals(1, withOlder.count { it.status == MessageUiStatus.PENDING })
    }

    @Test
    fun failed_outbox_item_is_not_hidden_by_text_heuristic() {
        val local = outboxItem("cid-1", "hello", created = now, pending = false, failed = true)
        val timeline = MessageTimeline.build(listOf(ownMessage("server-1", "hello", created = now)), listOf(local))
        assertEquals(2, timeline.size)
        assertEquals(1, timeline.count { it.status == MessageUiStatus.FAILED })
    }

    @Test
    fun authoritative_reconcile_removes_confirmed_items_only() {
        val directById = outboxItem("server-1", "hello", created = now)
        val directByField = outboxItem("cid-2", "hello", created = now)
        val pending = outboxItem("cid-3", "hello", created = now)
        val thread = listOf(
            ownMessage("server-1", "hello", created = now),
            ownMessage("server-2", "hello", created = now, clientMessageId = "cid-2")
        )
        val remaining = MessageRules.reconcileOutbox(thread, listOf(directById, directByField, pending))
        assertEquals(listOf("cid-3"), remaining.map { it.clientMessageId })
        assertTrue(MessageRules.reconcileOutbox(emptyList(), listOf(pending)).size == 1)
        assertTrue(MessageRules.reconcileOutbox(thread, emptyList()).isEmpty())
    }

    @Test
    fun stuck_outbox_items_from_previous_version_clear_after_repost_returns_existing_message() {
        val queue = MessageOutboxQueue(listOf(outboxItem("cid-stuck", "hello", created = now.minusSeconds(120))))
        val pending = queue.pendingItems()
        assertEquals(1, pending.size)
        // Re-post with the same ClientMessageId returns the existing server message.
        val existing = ownMessage("server-existing", "hello", created = now.minusSeconds(119))
        queue.remove(pending.single().clientMessageId)
        assertTrue(queue.isEmpty())
        val thread = MessageRules.upsert(emptyList(), existing)
        val timeline = MessageTimeline.build(thread, queue.all())
        assertEquals(1, timeline.size)
        assertEquals(MessageUiStatus.SENT, timeline.single().status)
    }
}
