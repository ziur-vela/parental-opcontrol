// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/**
 * Job 45: normal Android apps cannot restart or shut down the phone. Only
 * ScreenOff (3) is offered and executed; anything else is answered with a
 * clear failed result instead of silence.
 */
object PowerCommandPolicy {
    const val ACTION_RESTART = 0
    const val ACTION_SLEEP = 1
    const val ACTION_POWER_OFF = 2
    const val ACTION_SCREEN_OFF = 3

    const val STATUS_PENDING = 0
    const val STATUS_ACCEPTED = 1
    const val STATUS_DONE = 2
    const val STATUS_FAILED = 3
    const val STATUS_CANCELLED = 4

    fun actionName(action: Int?): String = when (action) {
        ACTION_RESTART -> "Restart"
        ACTION_SLEEP -> "Sleep"
        ACTION_POWER_OFF -> "PowerOff"
        ACTION_SCREEN_OFF -> "ScreenOff"
        else -> "Unknown"
    }

    fun unsupportedReason(action: Int?, tv: Boolean = false): String? = when (action) {
        ACTION_SCREEN_OFF -> if (tv) "Screen off is not supported on Android TV" else null
        ACTION_RESTART -> if (tv) null else "Restart is not supported on Android phones"
        ACTION_SLEEP -> "Sleep is not supported on Android phones"
        ACTION_POWER_OFF -> "Shutting down is not supported on Android phones"
        else -> "This power action is not supported on Android phones"
    }

    fun failureDetail(action: Int?, tv: Boolean = false): String = when (action) {
        ACTION_SCREEN_OFF -> "Device admin or the accessibility service is required to turn the screen off"
        ACTION_RESTART -> if (tv) "The TV refused the restart request" else unsupportedReason(action) ?: "Power action failed"
        else -> unsupportedReason(action, tv) ?: "Power action failed"
    }
}
