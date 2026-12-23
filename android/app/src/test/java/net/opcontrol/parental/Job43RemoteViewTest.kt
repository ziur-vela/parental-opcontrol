// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.RemoteCaptureKind
import net.opcontrol.parental.core.RemoteDenyReason
import net.opcontrol.parental.core.RemoteNoticePolicy
import net.opcontrol.parental.core.RemoteProtectedFramePolicy
import net.opcontrol.parental.core.RemoteScreenBackoff
import net.opcontrol.parental.core.RemoteViewPolicy
import net.opcontrol.parental.storage.RemoteSessionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Job43RemoteViewTest {

    @Test
    fun frameSettingsFollowWifiAndMobileDataRules() {
        val screenWifi = RemoteViewPolicy.frameSettings(RemoteCaptureKind.SCREEN, metered = false)
        assertEquals(500L, screenWifi.intervalMs)
        assertEquals(640, screenWifi.maxWidth)

        val cameraWifi = RemoteViewPolicy.frameSettings(RemoteCaptureKind.CAMERA, metered = false)
        assertEquals(200L, cameraWifi.intervalMs)
        assertEquals(640, cameraWifi.maxWidth)

        val screenMobile = RemoteViewPolicy.frameSettings(RemoteCaptureKind.SCREEN, metered = true)
        assertEquals(1000L, screenMobile.intervalMs)
        assertEquals(480, screenMobile.maxWidth)
        val cameraMobile = RemoteViewPolicy.frameSettings(RemoteCaptureKind.CAMERA, metered = true)
        assertEquals(1000L, cameraMobile.intervalMs)
        assertEquals(480, cameraMobile.maxWidth)
    }

    @Test
    fun sessionIsTenMinutesAndMobileCapIs25Mb() {
        assertEquals(600, RemoteViewPolicy.MAX_SESSION_SECONDS)
        assertFalse(RemoteViewPolicy.sessionExpired(599_999L))
        assertTrue(RemoteViewPolicy.sessionExpired(600_000L))

        assertFalse(RemoteViewPolicy.dataCapReached(metered = false, bytesSent = 999_000_000L))
        assertFalse(RemoteViewPolicy.dataCapReached(metered = true, bytesSent = 24_999_999L))
        assertTrue(RemoteViewPolicy.dataCapReached(metered = true, bytesSent = 25_000_000L))
    }

    @Test
    fun guardRefusesAsleepLockedAndCameraDuringFullLock() {
        assertEquals(
            RemoteDenyReason.PHONE_LOCKED_OR_ASLEEP,
            RemoteViewPolicy.denyReason(RemoteCaptureKind.SCREEN, interactive = false, keyguardLocked = false, fullLockActive = false)
        )
        assertEquals(
            RemoteDenyReason.PHONE_LOCKED_OR_ASLEEP,
            RemoteViewPolicy.denyReason(RemoteCaptureKind.CAMERA, interactive = true, keyguardLocked = true, fullLockActive = false)
        )
        assertEquals(
            RemoteDenyReason.CAMERA_WHILE_LOCKED,
            RemoteViewPolicy.denyReason(RemoteCaptureKind.CAMERA, interactive = true, keyguardLocked = false, fullLockActive = true)
        )
        // Screen view may show our own lock screen as-is.
        assertNull(RemoteViewPolicy.denyReason(RemoteCaptureKind.SCREEN, interactive = true, keyguardLocked = false, fullLockActive = true))
        assertNull(RemoteViewPolicy.denyReason(RemoteCaptureKind.CAMERA, interactive = true, keyguardLocked = false, fullLockActive = false))
    }

    @Test
    fun noticeFollowsDashboardToggle() {
        assertNull(RemoteNoticePolicy.text(showNotice = false, noticeText = "Parent's watching you", fallback = "fallback"))
        assertEquals("Parent's watching you", RemoteNoticePolicy.text(true, "Parent's watching you", "fallback"))
        assertEquals("fallback", RemoteNoticePolicy.text(true, "  ", "fallback"))
        assertEquals("fallback", RemoteNoticePolicy.text(true, null, "fallback"))
    }

    @Test
    fun protectedFrameOnlyWhenEverySampleIsNearBlack() {
        val black = IntArray(16) { 0xFF000000.toInt() }
        assertTrue(RemoteProtectedFramePolicy.isLikelyProtected(black))
        val nearBlack = IntArray(16) { 0xFF050505.toInt() }
        assertTrue(RemoteProtectedFramePolicy.isLikelyProtected(nearBlack))
        val withContent = IntArray(16) { index -> if (index == 7) 0xFF202020.toInt() else 0xFF000000.toInt() }
        assertFalse(RemoteProtectedFramePolicy.isLikelyProtected(withContent))
        assertFalse(RemoteProtectedFramePolicy.isLikelyProtected(IntArray(0)))
    }

    @Test
    fun screenBackoffWidensUpToTheMaximum() {
        val backoff = RemoteScreenBackoff(500L)
        assertEquals(750L, backoff.onIntervalTooShort())
        assertEquals(1000L, backoff.onIntervalTooShort())
        backoff.onIntervalTooShort()
        backoff.onIntervalTooShort()
        assertEquals(1750L, backoff.onIntervalTooShort())
        assertEquals(RemoteViewPolicy.MAX_SCREEN_INTERVAL_MS, backoff.onIntervalTooShort())
        assertEquals(RemoteViewPolicy.MAX_SCREEN_INTERVAL_MS, backoff.onIntervalTooShort())
    }

    @Test
    fun codecDecodesHubPayloadWithNumericOrStringKind() {
        val numeric = RemoteSessionCodec.decodeRequest(
            """{"sessionId":"s1","deviceId":"d1","childId":"c1","kind":1,"showNotice":true,"noticeText":"Parent's watching you","cameraFacing":"back"}"""
        )
        assertEquals("s1", numeric?.sessionId)
        assertEquals(RemoteCaptureKind.CAMERA, numeric?.let { RemoteSessionCodec.kindOf(it) })
        assertEquals("back", numeric?.let { RemoteSessionCodec.facingOf(it) })
        assertEquals(true, numeric?.showNotice)

        val named = RemoteSessionCodec.decodeRequest("""{"sessionId":"s2","kind":"Screen","showNotice":false}""")
        assertEquals("s2", named?.sessionId)
        assertEquals(RemoteCaptureKind.SCREEN, named?.let { RemoteSessionCodec.kindOf(it) })
        assertFalse(named?.showNotice == true)

        val stop = RemoteSessionCodec.decodeStop("""{"sessionId":"s1"}""")
        assertEquals("s1", stop?.sessionId)
        assertNull(RemoteSessionCodec.decodeRequest("not json"))
    }

    @Test
    fun facingDefaultsToFront() {
        assertEquals("front", RemoteViewPolicy.normalizeFacing(null))
        assertEquals("front", RemoteViewPolicy.normalizeFacing("front"))
        assertEquals("back", RemoteViewPolicy.normalizeFacing(" BACK "))
        assertEquals("front", RemoteViewPolicy.normalizeFacing("side"))
    }
}
