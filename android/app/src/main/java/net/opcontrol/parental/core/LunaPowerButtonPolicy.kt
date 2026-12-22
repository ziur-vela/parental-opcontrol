// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class PowerButtonAssistantState { UNKNOWN, DONE, NOT_DONE }

/**
 * Android stores the long-press power action in Settings.Global.power_button_long_press
 * (overrides config_longPressOnPowerBehavior). AOSP values: 1 = power menu, 5 = assistant
 * (4 = legacy voice assist). Reads are best-effort; when the ROM does not expose a usable
 * value the checklist leaves the power-button sub-step as an instruction.
 */
object LunaPowerButtonPolicy {
    const val POWER_BUTTON_LONG_PRESS = "power_button_long_press"
    const val SECURE_POWER_BUTTON_LONG_PRESS = "power_button_long_press"
    const val SECURE_ASSIST_LONG_PRESS_HOME = "assist_long_press_home_enabled"

    fun stateForValue(value: String?): PowerButtonAssistantState {
        val normalized = value?.trim()?.lowercase() ?: return PowerButtonAssistantState.UNKNOWN
        if (normalized.isEmpty()) return PowerButtonAssistantState.UNKNOWN
        if (normalized.contains("assist")) return PowerButtonAssistantState.DONE
        val numeric = normalized.toIntOrNull() ?: return PowerButtonAssistantState.UNKNOWN
        return if (numeric == 4 || numeric == 5) {
            PowerButtonAssistantState.DONE
        } else {
            PowerButtonAssistantState.NOT_DONE
        }
    }

    fun resolve(
        globalValue: String?,
        secureValue: String?,
        secureAssistLongPressHome: String?
    ): PowerButtonAssistantState {
        val global = stateForValue(globalValue)
        if (global != PowerButtonAssistantState.UNKNOWN) return global
        val secure = stateForValue(secureValue)
        if (secure != PowerButtonAssistantState.UNKNOWN) return secure
        val home = secureAssistLongPressHome?.trim()?.lowercase()
        if (home == "1" || home == "true") return PowerButtonAssistantState.DONE
        return PowerButtonAssistantState.UNKNOWN
    }
}
