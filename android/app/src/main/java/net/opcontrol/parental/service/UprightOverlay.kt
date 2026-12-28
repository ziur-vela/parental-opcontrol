// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager

/**
 * Lock screens are drawn for an upright phone. When a sideways game or video is open, the window asks
 * Android to turn the screen upright while it shows; the app underneath gets its own direction back after.
 * Tablets keep the way they are held.
 */
object UprightOverlay {
    const val TABLET_MIN_WIDTH_DP = 600

    fun orientationFor(smallestWidthDp: Int): Int =
        if (smallestWidthDp in 1 until TABLET_MIN_WIDTH_DP) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    fun apply(context: Context, params: WindowManager.LayoutParams) {
        params.screenOrientation = orientationFor(context.resources.configuration.smallestScreenWidthDp)
    }
}
