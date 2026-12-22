// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

data class LunaFloatingSize(
    val widthDp: Float,
    val heightDp: Float,
    val cornerRadiusDp: Float = LunaFloatingLayout.CORNER_RADIUS_DP,
    val bottomAnchored: Boolean = true
)

/**
 * Floating Luna card size rules: phone portrait about 92% wide and 75% tall
 * (kept between 70 and 80%), phone landscape capped to 600 dp wide, tablets
 * about 480 x 720 dp. Pure math so the rules are unit-tested.
 */
object LunaFloatingLayout {
    const val CORNER_RADIUS_DP = 28f
    const val EDGE_MARGIN_DP = 12f
    const val PHONE_WIDTH_FRACTION = 0.92f
    const val PHONE_HEIGHT_FRACTION = 0.75f
    const val PHONE_MIN_HEIGHT_FRACTION = 0.70f
    const val PHONE_MAX_HEIGHT_FRACTION = 0.80f
    const val LANDSCAPE_MAX_WIDTH_DP = 600f
    const val TABLET_MIN_WIDTH_DP = 600f
    const val TABLET_WIDTH_DP = 480f
    const val TABLET_HEIGHT_DP = 720f

    fun compute(
        screenWidthDp: Float,
        screenHeightDp: Float,
        smallestWidthDp: Float,
        landscape: Boolean
    ): LunaFloatingSize {
        val screenW = screenWidthDp.coerceAtLeast(1f)
        val screenH = screenHeightDp.coerceAtLeast(1f)
        val availableW = (screenW - EDGE_MARGIN_DP * 2f).coerceAtLeast(1f)
        val availableH = (screenH - EDGE_MARGIN_DP * 2f).coerceAtLeast(1f)
        if (smallestWidthDp >= TABLET_MIN_WIDTH_DP) {
            return LunaFloatingSize(
                widthDp = minOf(TABLET_WIDTH_DP, availableW),
                heightDp = minOf(TABLET_HEIGHT_DP, availableH)
            )
        }
        val fraction = PHONE_HEIGHT_FRACTION
            .coerceIn(PHONE_MIN_HEIGHT_FRACTION, PHONE_MAX_HEIGHT_FRACTION)
        val height = (screenH * fraction).coerceAtMost(availableH)
        val width = if (landscape) {
            minOf(screenW * PHONE_WIDTH_FRACTION, LANDSCAPE_MAX_WIDTH_DP, availableW)
        } else {
            minOf(screenW * PHONE_WIDTH_FRACTION, availableW)
        }
        return LunaFloatingSize(widthDp = width, heightDp = height)
    }
}

object LunaMotionPolicy {
    fun shouldAnimate(animatorDurationScale: Float): Boolean = animatorDurationScale > 0.01f

    fun shouldAnimate(animatorDurationScale: Float, transitionAnimationScale: Float): Boolean =
        shouldAnimate(animatorDurationScale) && transitionAnimationScale > 0.01f
}
