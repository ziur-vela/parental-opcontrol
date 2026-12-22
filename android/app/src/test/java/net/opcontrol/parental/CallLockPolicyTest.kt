// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.CallLockPolicy
import net.opcontrol.parental.core.CallStateSource
import net.opcontrol.parental.core.CallStateTracker
import net.opcontrol.parental.core.CallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLockPolicyTest {
    private class FakeCallState(var value: CallStatus) : CallStateSource {
        override fun read(): CallStatus = value
    }

    @Test
    fun incoming_call_hides_lock_then_call_end_brings_it_back() {
        val fake = FakeCallState(CallStatus.IDLE)
        val tracker = CallStateTracker(fake)
        assertEquals(CallStatus.IDLE, tracker.refresh())
        assertFalse(CallLockPolicy.shouldStepAside(tracker.status(), "com.example.game"))
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.android.incallui"))

        fake.value = CallStatus.RINGING
        assertEquals(CallStatus.RINGING, tracker.refresh())
        assertTrue(tracker.hasActiveCall())
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.android.incallui"))
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.example.game"))

        tracker.update(CallStatus.OFFHOOK)
        assertTrue(tracker.hasActiveCall())
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.example.game"))

        fake.value = CallStatus.IDLE
        assertEquals(CallStatus.IDLE, tracker.refresh())
        assertFalse(tracker.hasActiveCall())
        assertFalse(CallLockPolicy.shouldStepAside(tracker.status(), "com.example.game"))
    }

    @Test
    fun outgoing_call_from_lock_button_hides_for_dialer_and_returns_for_other_apps() {
        val tracker = CallStateTracker { CallStatus.IDLE }
        tracker.refresh()
        val dynamic = setOf("com.oem.dialer")
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.oem.dialer", dynamic))
        assertTrue(CallLockPolicy.shouldStepAside(tracker.status(), "com.android.incallui", dynamic))
        assertFalse(CallLockPolicy.shouldStepAside(tracker.status(), "com.android.launcher3", dynamic))
    }

    @Test
    fun call_state_source_failure_degrades_to_idle() {
        val tracker = CallStateTracker { throw SecurityException("denied") }
        assertEquals(CallStatus.IDLE, tracker.refresh())
        assertFalse(tracker.hasActiveCall())
    }
}
