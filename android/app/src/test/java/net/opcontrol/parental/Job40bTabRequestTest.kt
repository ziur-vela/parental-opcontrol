// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.TabRequestPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Job40bTabRequestTest {
    @Test
    fun message_parents_requests_normalize_to_the_messages_tab() {
        assertTrue(TabRequestPolicy.isMessageRequest("messages"))
        assertTrue(TabRequestPolicy.isMessageRequest(" Messages "))
        assertTrue(TabRequestPolicy.isMessageRequest("MESSAGES"))
        assertFalse(TabRequestPolicy.isMessageRequest("home"))
        assertFalse(TabRequestPolicy.isMessageRequest(null))
        assertFalse(TabRequestPolicy.isMessageRequest("  "))
    }

    @Test
    fun any_tab_request_dismisses_pin_protected_parent_screens_and_empty_requests_do_not() {
        assertTrue(TabRequestPolicy.dismissesParentScreens("messages"))
        assertTrue(TabRequestPolicy.dismissesParentScreens("timer"))
        assertFalse(TabRequestPolicy.dismissesParentScreens(null))
        assertFalse(TabRequestPolicy.dismissesParentScreens("  "))
        assertEquals("messages", TabRequestPolicy.normalize(" Messages "))
        assertEquals("timer", TabRequestPolicy.normalize("TIMER"))
        assertNull(TabRequestPolicy.normalize(""))
    }

    @Test
    fun back_from_the_chat_returns_to_home() {
        assertEquals("home", TabRequestPolicy.chatBackTab())
    }
}
