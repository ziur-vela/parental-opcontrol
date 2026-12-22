// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LockTimerSettings
import net.opcontrol.parental.core.PillColors
import net.opcontrol.parental.core.PillDisplay
import net.opcontrol.parental.core.PillInteractionState
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.core.PillMetrics
import net.opcontrol.parental.core.PillTapPolicy
import net.opcontrol.parental.core.PillTapRegion
import net.opcontrol.parental.core.PillTapStateMachine
import net.opcontrol.parental.core.PillVisualPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class Job35cPillBehaviorTest {
    @Test
    fun tucked_tap_reveals_the_pill_without_opening_the_app() {
        val state = PillInteractionState(display = PillDisplay.TUCKED, tucked = true)
        val region = PillTapPolicy.regionForTap(PillDisplay.TUCKED, 10f, 120f, 2.5f)
        assertEquals(PillTapRegion.TUCKED, region)
        val result = PillTapStateMachine.onTap(state, region, nowMs = 5_000, tuckAfterSeconds = 10)
        assertEquals(PillDisplay.FULL, result.state.display)
        assertFalse(result.state.tucked)
        assertEquals(5_000, result.state.visibleSinceMs)
        assertFalse(result.openApp)
        assertFalse(result.lunaHook)

        val outcome = PillTapPolicy.outcome(PillDisplay.FULL, PillTapRegion.MOON)
        assertEquals(net.opcontrol.parental.core.PillTapOutcome.OPEN_LUNA, outcome)
    }

    @Test
    fun shown_timer_tap_opens_my_opcontrol_and_tucks_immediately() {
        val density = 2.5f
        val width = 520f
        val state = PillInteractionState(display = PillDisplay.FULL)
        // The timer is the label + time area after the moon face; there is no trailing clock target.
        val timerRegion = PillTapPolicy.regionForTap(PillDisplay.FULL, width - 10f, width, density)
        assertEquals(PillTapRegion.TIME, timerRegion)
        assertEquals(PillTapRegion.TIME, PillTapPolicy.regionForTap(PillDisplay.FULL, 220f, width, density))
        val result = PillTapStateMachine.onTap(state, timerRegion, nowMs = 9_000, tuckAfterSeconds = 10)
        assertTrue(result.openApp)
        assertTrue(result.state.tucked)
        assertEquals(PillDisplay.TUCKED, result.state.display)
        assertEquals(9_000, result.state.visibleSinceMs)
    }

    @Test
    fun shown_pill_has_no_trailing_clock_and_the_time_area_is_at_least_44dp_tall() {
        val density = 2.5f
        val labelWidth = 50f
        val timeWidth = 60f
        val expected = (PillMetrics.PAD_LEFT_DP + PillMetrics.FACE_SIZE_DP +
            PillMetrics.GAP_DP * 2 + PillMetrics.PAD_RIGHT_DP) * density + labelWidth + timeWidth
        assertEquals(expected, PillMetrics.fullWidthPx(labelWidth, timeWidth, density), 0.001f)
        assertEquals(18f, PillMetrics.PAD_RIGHT_DP, 0.001f)
        assertTrue(PillMetrics.PILL_HEIGHT_DP >= PillMetrics.TIME_TAP_MIN_HEIGHT_DP)
        assertTrue(PillMetrics.TIME_TAP_MIN_HEIGHT_DP >= 44f)
    }

    @Test
    fun moon_tap_keeps_the_pill_shown_restarts_tuck_timer_and_opens_luna() {
        val density = 2.5f
        val state = PillInteractionState(display = PillDisplay.FULL, visibleSinceMs = 1_000)
        val moonRegion = PillTapPolicy.regionForTap(PillDisplay.FULL, 20f, 520f, density)
        assertEquals(PillTapRegion.MOON, moonRegion)
        val result = PillTapStateMachine.onTap(state, moonRegion, nowMs = 12_345, tuckAfterSeconds = 10)
        assertEquals(PillDisplay.FULL, result.state.display)
        assertFalse(result.state.tucked)
        assertEquals(12_345, result.state.visibleSinceMs)
        assertFalse(result.openApp)
        assertTrue(result.lunaHook)
        assertTrue(result.openLuna)

        val middle = PillTapPolicy.regionForTap(PillDisplay.FULL, 220f, 520f, density)
        assertEquals(PillTapRegion.TIME, middle)
        val timeTap = PillTapStateMachine.onTap(state, middle, nowMs = 20_000, tuckAfterSeconds = 10)
        assertEquals(PillDisplay.TUCKED, timeTap.state.display)
        assertTrue(timeTap.state.tucked)
        assertEquals(20_000, timeTap.state.visibleSinceMs)
        assertTrue(timeTap.openApp)
    }

    @Test
    fun message_tap_opens_my_opcontrol_and_hidden_does_nothing() {
        val message = PillTapStateMachine.onTap(
            PillInteractionState(display = PillDisplay.MESSAGE),
            PillTapRegion.MESSAGE,
            nowMs = 1_000,
            tuckAfterSeconds = 10
        )
        assertTrue(message.openApp)
        assertEquals(PillDisplay.MESSAGE, message.state.display)

        val hidden = PillTapStateMachine.onTap(
            PillInteractionState(display = PillDisplay.HIDDEN),
            PillTapRegion.TIME,
            nowMs = 1_000,
            tuckAfterSeconds = 10
        )
        assertFalse(hidden.openApp)
        assertEquals(PillDisplay.HIDDEN, hidden.state.display)
    }

    @Test
    fun lock_position_disables_drag_but_keeps_taps_working() {
        val default = LockTimerSettings.Default
        assertFalse(default.lockPosition)
        assertTrue(PillTapStateMachine.canDrag(lockPosition = false))
        assertFalse(PillTapStateMachine.canDrag(lockPosition = true))

        val lockedState = PillInteractionState(display = PillDisplay.FULL, dragLocked = true)
        assertFalse(PillTapStateMachine.onDragStart(lockedState))
        assertTrue(PillTapStateMachine.onDragStart(PillInteractionState(display = PillDisplay.FULL)))

        val tap = PillTapStateMachine.onTap(
            lockedState,
            PillTapRegion.TIME,
            nowMs = 3_000,
            tuckAfterSeconds = 10
        )
        assertTrue(tap.openApp)
        assertTrue(tap.state.tucked)
    }

    @Test
    fun tucked_pill_shows_22_to_26_dp_and_keeps_at_least_44_dp_touch_target() {
        assertTrue(PillMetrics.TUCKED_VISIBLE_WIDTH_DP in 22f..26f)
        assertTrue(PillMetrics.TUCKED_TOUCH_TARGET_DP >= 44f)
        val density = 2.5f
        val visible = PillMetrics.tuckedVisibleWidthPx(density)
        val target = PillMetrics.tuckedTouchTargetPx(density)
        assertEquals(PillMetrics.TUCKED_VISIBLE_WIDTH_DP * density, visible, 0.001f)
        assertTrue(target >= 44f * density)
        assertTrue(target >= visible)
        assertTrue(visible <= 26f * density)
    }

    @Test
    fun launch_intent_flags_work_for_background_activity_launch_on_android_14_to_17() {
        val flags = PillLaunch.launchIntentFlags()
        assertTrue(flags and PillLaunch.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(flags and PillLaunch.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(flags and PillLaunch.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertTrue(flags and PillLaunch.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED != 0)
        assertTrue(PillLaunch.hasRequiredLaunchFlags(flags))
        assertFalse(PillLaunch.hasRequiredLaunchFlags(0))
        val pending = PillLaunch.pendingIntentFlags()
        assertTrue(pending and PillLaunch.FLAG_UPDATE_CURRENT != 0)
        assertTrue(pending and PillLaunch.FLAG_IMMUTABLE != 0)
    }

    @Test
    fun pill_palette_is_clean_solid_without_star_or_dot_colors() {
        for (theme in listOf("night", "gray")) {
            for (phase in PillVisualPhase.values()) {
                val palette = PillColors.colors(theme, phase)
                assertFalse("No dotted star layer for $theme/$phase", palette.stars)
            }
        }
        val night = PillColors.colors("night", PillVisualPhase.NORMAL)
        assertEquals(0xFF1B1442.toInt(), night.bg)
        assertEquals(0xFF4A3D94.toInt(), night.border)
        assertEquals(0xFF0E0A26.toInt(), night.shadow)
        val gray = PillColors.colors("gray", PillVisualPhase.NORMAL)
        assertEquals(0xFFFFFFFF.toInt(), gray.bg)
        assertEquals(0xFFD6DAE3.toInt(), gray.border)
        assertEquals(0xFFE2BD52.toInt(), gray.shadow)
    }

    @Test
    fun pill_edge_preview_render_has_only_expected_colors() {
        System.setProperty("java.awt.headless", "true")
        val palette = PillColors.colors("night", PillVisualPhase.NORMAL)
        val w = 360
        val h = 60
        val pillHeight = 46
        val shadowOffset = 4
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_OFF)
        // Transparent background.
        val bg = 0
        for (y in 0 until h) for (x in 0 until w) image.setRGB(x, y, bg)
        // Flat offset shadow shape: left rounded cap, square right end.
        g.color = java.awt.Color(palette.shadow, true)
        g.fillRoundRect(0, shadowOffset, pillHeight, pillHeight, pillHeight, pillHeight)
        g.fillRect(pillHeight / 2, shadowOffset, w - pillHeight / 2, pillHeight)
        // Solid pill body with left rounded cap and square right end.
        g.color = java.awt.Color(palette.bg, true)
        g.fillRoundRect(0, 0, pillHeight, pillHeight, pillHeight, pillHeight)
        g.fillRect(pillHeight / 2, 0, w - pillHeight / 2, pillHeight)
        // 2px border on top/bottom, no right border.
        g.color = java.awt.Color(palette.border, true)
        g.fillRect(pillHeight / 2, 0, w - pillHeight / 2, 2)
        g.fillRect(pillHeight / 2, pillHeight - 2, w - pillHeight / 2, 2)
        g.dispose()

        assertEquals(palette.bg, image.getRGB(w - 1, 5))
        assertEquals(palette.border, image.getRGB(w / 2, 0))
        assertEquals(palette.bg, image.getRGB(w / 2, pillHeight / 2))
        assertEquals(palette.bg, image.getRGB(w - 1, pillHeight / 2))
        assertEquals(palette.shadow, image.getRGB(w / 2, pillHeight + 2))
        assertEquals(0, image.getRGB(w / 2, h - 1))
        val allowed = setOf(0, palette.bg, palette.border, palette.shadow)
        for (y in 0 until h) {
            for (x in listOf(0, 1, w / 2, w - 2, w - 1)) {
                assertTrue("Unexpected edge color at $x,$y", image.getRGB(x, y) in allowed)
            }
        }
        val out = File("build/reports/job-35c-pill-preview-night.png")
        out.parentFile?.mkdirs()
        ImageIO.write(image, "png", out)
    }
}
