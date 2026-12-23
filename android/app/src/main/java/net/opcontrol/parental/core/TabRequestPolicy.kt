// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** Shared handling for "open My OpControl on this tab" requests from widget/notification/pill/tile. */
object TabRequestPolicy {
    const val MESSAGES = "messages"
    const val HOME = "home"

    fun normalize(value: String?): String? =
        value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    fun isMessageRequest(value: String?): Boolean = normalize(value) == MESSAGES

    /** Any tab request must dismiss PIN-protected settings, setup and PIN dialogs. */
    fun dismissesParentScreens(value: String?): Boolean = normalize(value) != null

    /** Back from the full-height chat returns to the Home tab. */
    fun chatBackTab(): String = HOME
}
