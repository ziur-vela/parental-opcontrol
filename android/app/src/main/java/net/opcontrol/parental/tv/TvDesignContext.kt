// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * The TV drawings are 1280 units wide. With this context one dp or sp is one unit of the
 * drawing on every TV, whatever density the box reports.
 */
object TvDesignContext {
    const val DESIGN_WIDTH = 1280

    fun densityDpi(widthPixels: Int): Int =
        (widthPixels * 160f / DESIGN_WIDTH).roundToInt().coerceAtLeast(120)

    fun wrap(base: Context): Context {
        if (!net.opcontrol.parental.core.TvMode.isTv(base)) return base
        val metrics = base.resources.displayMetrics
        val config = Configuration(base.resources.configuration)
        config.densityDpi = densityDpi(maxOf(metrics.widthPixels, metrics.heightPixels))
        return base.createConfigurationContext(config)
    }
}
