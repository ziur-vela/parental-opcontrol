// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

object TvMainScreenPolicy {
    fun shouldEnable(
        mainScreenChosen: Boolean,
        tvMode: Boolean,
        enrolled: Boolean,
        crashGuardTripped: Boolean
    ): Boolean = mainScreenChosen && tvMode && enrolled && !crashGuardTripped
}
