// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

/** Builds the default Android enrollment name without repeating the maker. */
object DeviceNamePolicy {
    fun defaultName(manufacturer: String, model: String): String {
        val maker = manufacturer.trim().let { value ->
            if (value.isEmpty()) value
            else value.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        }
        val modelTrim = model.trim()
        return when {
            maker.isEmpty() -> modelTrim
            modelTrim.isEmpty() -> maker
            modelTrim.lowercase(Locale.ROOT).startsWith(maker.lowercase(Locale.ROOT)) ->
                modelTrim.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            else -> "$maker $modelTrim"
        }
    }
}
