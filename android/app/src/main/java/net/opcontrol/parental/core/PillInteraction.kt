// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object PillMetrics {
    const val PILL_HEIGHT_DP = 46f
    const val SHADOW_DP = 4f
    const val FACE_SIZE_DP = 30f
    const val PAD_LEFT_DP = 7f
    const val GAP_DP = 8f
    const val PAD_RIGHT_DP = 18f
    const val CLOCK_SIZE_DP = 28f
    const val TUCKED_VISIBLE_WIDTH_DP = 24f
    const val TUCKED_TOUCH_TARGET_DP = 48f
    const val TIME_TAP_MIN_HEIGHT_DP = 44f

    fun tuckedVisibleWidthPx(density: Float): Float = TUCKED_VISIBLE_WIDTH_DP * density
    fun tuckedTouchTargetPx(density: Float): Float =
        maxOf(TUCKED_TOUCH_TARGET_DP, TUCKED_VISIBLE_WIDTH_DP) * density
    fun moonTapRightPx(density: Float): Float =
        (PAD_LEFT_DP + FACE_SIZE_DP + GAP_DP / 2f) * density
    fun fullWidthPx(labelWidthPx: Float, timeWidthPx: Float, density: Float): Float =
        (PAD_LEFT_DP + FACE_SIZE_DP + GAP_DP + GAP_DP + PAD_RIGHT_DP) * density +
            labelWidthPx + timeWidthPx
    fun messageWidthPx(messageWidthPx: Float, density: Float): Float =
        (PAD_LEFT_DP + FACE_SIZE_DP + GAP_DP + PAD_RIGHT_DP) * density + messageWidthPx
}

enum class PillTapRegion { TUCKED, MOON, TIME, MESSAGE }

enum class PillTapOutcome { NONE, REVEAL, OPEN_AND_TUCK, RESTART_TUCK, OPEN, OPEN_LUNA }

/** Tap target rules copied from the Windows pill behavior. */
object PillTapPolicy {
    fun regionForTap(
        display: PillDisplay,
        x: Float,
        viewWidthPx: Float,
        density: Float
    ): PillTapRegion = when (display) {
        PillDisplay.TUCKED -> PillTapRegion.TUCKED
        PillDisplay.MESSAGE -> PillTapRegion.MESSAGE
        PillDisplay.HIDDEN -> PillTapRegion.TIME
        PillDisplay.FULL -> when {
            x <= PillMetrics.moonTapRightPx(density) -> PillTapRegion.MOON
            else -> PillTapRegion.TIME
        }
    }

    fun outcome(display: PillDisplay, region: PillTapRegion): PillTapOutcome = when (display) {
        PillDisplay.HIDDEN -> PillTapOutcome.NONE
        PillDisplay.TUCKED -> PillTapOutcome.REVEAL
        PillDisplay.MESSAGE -> PillTapOutcome.OPEN
        PillDisplay.FULL -> when (region) {
            // Moon face opens the Luna floating window (Job 36).
            PillTapRegion.MOON -> PillTapOutcome.OPEN_LUNA
            // The label + time area (the timer) opens My OpControl and tucks right away.
            else -> PillTapOutcome.OPEN_AND_TUCK
        }
    }
}

data class PillInteractionState(
    val display: PillDisplay = PillDisplay.HIDDEN,
    val tucked: Boolean = false,
    val visibleSinceMs: Long = 0L,
    val dragLocked: Boolean = false
)

data class PillTapResult(
    val state: PillInteractionState,
    val openApp: Boolean,
    val lunaHook: Boolean = false,
    val openLuna: Boolean = false
)

object PillTapStateMachine {
    fun onTap(
        state: PillInteractionState,
        region: PillTapRegion,
        nowMs: Long,
        tuckAfterSeconds: Int
    ): PillTapResult {
        val outcome = PillTapPolicy.outcome(state.display, region)
        return when (outcome) {
            PillTapOutcome.NONE -> PillTapResult(state, openApp = false)
            PillTapOutcome.REVEAL -> PillTapResult(
                state.copy(
                    display = PillDisplay.FULL,
                    tucked = false,
                    visibleSinceMs = nowMs
                ),
                openApp = false
            )
            PillTapOutcome.OPEN_AND_TUCK -> PillTapResult(
                state.copy(
                    display = PillDisplay.TUCKED,
                    tucked = true,
                    visibleSinceMs = nowMs
                ),
                openApp = true
            )
            PillTapOutcome.RESTART_TUCK -> PillTapResult(
                state.copy(
                    display = PillDisplay.FULL,
                    tucked = false,
                    visibleSinceMs = nowMs
                ),
                openApp = false
            )
            PillTapOutcome.OPEN_LUNA -> PillTapResult(
                state.copy(
                    display = PillDisplay.FULL,
                    tucked = false,
                    visibleSinceMs = nowMs
                ),
                openApp = false,
                lunaHook = true,
                openLuna = true
            )
            PillTapOutcome.OPEN -> PillTapResult(state, openApp = true)
        }
    }

    fun canDrag(lockPosition: Boolean): Boolean = !lockPosition

    fun onDragStart(state: PillInteractionState): Boolean = !state.dragLocked
}

/** Android 14-17 launch flags/creator options for opening My OpControl from the pill. */
object PillLaunch {
    const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
    const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
    const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
    const val FLAG_ACTIVITY_RESET_TASK_IF_NEEDED = 0x00200000
    const val FLAG_UPDATE_CURRENT = 0x08000000
    const val FLAG_IMMUTABLE = 0x04000000
    const val PENDING_REQUEST_CODE = 41

    fun launchIntentFlags(): Int =
        FLAG_ACTIVITY_NEW_TASK or
            FLAG_ACTIVITY_SINGLE_TOP or
            FLAG_ACTIVITY_CLEAR_TOP or
            FLAG_ACTIVITY_RESET_TASK_IF_NEEDED

    fun pendingIntentFlags(): Int = FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE

    fun hasRequiredLaunchFlags(flags: Int): Boolean =
        (flags and FLAG_ACTIVITY_NEW_TASK) != 0 &&
            (flags and FLAG_ACTIVITY_CLEAR_TOP) != 0
}
