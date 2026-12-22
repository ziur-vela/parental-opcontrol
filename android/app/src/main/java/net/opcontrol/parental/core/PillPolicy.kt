// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import kotlin.math.max
import kotlin.math.roundToInt

enum class TimerPillPolicy {
    ON,
    OFF,
    HOME_ONLY;

    companion object {
        fun parse(value: String?): TimerPillPolicy = when (value?.trim()?.lowercase()) {
            "off" -> OFF
            "home", "home_only", "home-only", "homescreen" -> HOME_ONLY
            else -> ON
        }
    }
}

enum class PillDisplay { HIDDEN, FULL, TUCKED, MESSAGE }

enum class PillMessageKind { WARNING, GOOD, NEUTRAL }

data class PillMessage(
    val text: String,
    val kind: PillMessageKind,
    val holdUntilMs: Long
)

/**
 * Pure pill visibility rules shared by the overlay controller and its tests.
 * Full screen hides the normal pill; only an active alert message can pop up.
 */
object PillPolicy {
    fun decide(
        nowMs: Long,
        settings: LockTimerSettings,
        policy: TimerPillPolicy,
        fullscreen: Boolean,
        foregroundIsHome: Boolean,
        locked: Boolean,
        hasCountdown: Boolean,
        phase: LockTimerPhase,
        message: PillMessage?,
        visibleSinceMs: Long,
        tucked: Boolean
    ): PillDecision {
        if (policy == TimerPillPolicy.OFF) return PillDecision(PillDisplay.HIDDEN)

        val activeMessage = message?.takeIf { nowMs < it.holdUntilMs }
        if (activeMessage != null) {
            val allowed = policy == TimerPillPolicy.ON ||
                (policy == TimerPillPolicy.HOME_ONLY && foregroundIsHome)
            if (allowed) {
                return PillDecision(PillDisplay.MESSAGE, message = activeMessage)
            }
            return PillDecision(PillDisplay.HIDDEN)
        }

        if (fullscreen) return PillDecision(PillDisplay.HIDDEN)
        if (policy == TimerPillPolicy.HOME_ONLY && !foregroundIsHome) return PillDecision(PillDisplay.HIDDEN)
        if (locked) return PillDecision(PillDisplay.HIDDEN)
        if (!hasCountdown) return PillDecision(PillDisplay.HIDDEN)
        if (!settings.enabled && phase == LockTimerPhase.NORMAL) return PillDecision(PillDisplay.HIDDEN)
        if (phase != LockTimerPhase.NORMAL) return PillDecision(PillDisplay.FULL)
        if (!settings.tuck) return PillDecision(PillDisplay.FULL)
        if (tucked) return PillDecision(PillDisplay.TUCKED)
        val tuckAfterMs = settings.tuckAfterSeconds * 1000L
        if (nowMs - visibleSinceMs >= tuckAfterMs) return PillDecision(PillDisplay.TUCKED)
        return PillDecision(PillDisplay.FULL)
    }
}

data class PillDecision(
    val display: PillDisplay,
    val message: PillMessage? = null
)

data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class DisplayMetricsInfo(
    val width: Int,
    val height: Int,
    val statusBarHeight: Int = 0,
    val navBarHeight: Int = 0
)

/**
 * A foreground app is full screen when its root window covers the status bar
 * area and the whole display (both bars hidden). Works in portrait and
 * landscape because the display metrics follow the current rotation.
 */
object FullScreenDetector {
    fun isFullscreen(window: ScreenBounds?, display: DisplayMetricsInfo): Boolean {
        if (window == null || display.width <= 0 || display.height <= 0) return false
        val tolWidth = max(2, display.width / 100)
        val tolHeight = max(2, display.height / 100)
        val coversStatusBar = window.top <= 0 && window.left <= 0
        val coversWidth = window.right >= display.width - tolWidth
        val coversHeight = window.bottom >= display.height - tolHeight
        return coversStatusBar && coversWidth && coversHeight
    }
}

/** Vertical drag bounds and the default right-edge position (55% height). */
object PillDragBounds {
    const val DEFAULT_FRACTION = 0.55f

    fun clampTop(desiredTop: Float, screenHeight: Int, pillHeight: Int, topInset: Int, bottomInset: Int): Int {
        val minTop = topInset.coerceAtLeast(0)
        val maxTop = (screenHeight - bottomInset.coerceAtLeast(0) - pillHeight).coerceAtLeast(minTop)
        return desiredTop.roundToInt().coerceIn(minTop, maxTop)
    }

    fun defaultTop(screenHeight: Int, pillHeight: Int, topInset: Int, bottomInset: Int): Int {
        val center = screenHeight * DEFAULT_FRACTION
        return clampTop(center - pillHeight / 2f, screenHeight, pillHeight, topInset, bottomInset)
    }

    fun fractionForTop(top: Int, screenHeight: Int, pillHeight: Int, topInset: Int, bottomInset: Int): Float {
        if (screenHeight <= 0) return DEFAULT_FRACTION
        val clamped = clampTop(top.toFloat(), screenHeight, pillHeight, topInset, bottomInset)
        return ((clamped + pillHeight / 2f) / screenHeight).coerceIn(0f, 1f)
    }

    fun topForFraction(fraction: Float, screenHeight: Int, pillHeight: Int, topInset: Int, bottomInset: Int): Int {
        val center = screenHeight * fraction.coerceIn(0f, 1f)
        return clampTop(center - pillHeight / 2f, screenHeight, pillHeight, topInset, bottomInset)
    }

    fun xPosition(screenWidth: Int, pillWidth: Int, rightInset: Int): Int =
        (screenWidth - pillWidth - rightInset).coerceAtLeast(0)
}
