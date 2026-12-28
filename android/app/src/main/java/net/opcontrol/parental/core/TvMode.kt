// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Single place that decides whether this install runs in TV mode.
 * A phone or tablet is never a TV, so none of the TV behavior applies there.
 */
object TvMode {
    const val UI_MODE_TYPE_TELEVISION = Configuration.UI_MODE_TYPE_TELEVISION

    fun isTv(uiModeType: Int, hasLeanbackFeature: Boolean): Boolean =
        uiModeType == UI_MODE_TYPE_TELEVISION || hasLeanbackFeature

    fun isTv(context: Context): Boolean {
        val app = context.applicationContext
        val uiMode = app.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        val leanback = try {
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        } catch (_: Exception) {
            false
        }
        return isTv(uiMode, leanback)
    }
}
