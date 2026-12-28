// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class TvConnectGate { PROCEED, ASK_PIN, REFUSE_NO_PIN }

object TvConnectPolicy {
    /** A TV already connected to a family needs the parent PIN before connecting again. */
    fun gate(enrolled: Boolean, hasPin: Boolean): TvConnectGate = when {
        !enrolled -> TvConnectGate.PROCEED
        !hasPin -> TvConnectGate.REFUSE_NO_PIN
        else -> TvConnectGate.ASK_PIN
    }
}
