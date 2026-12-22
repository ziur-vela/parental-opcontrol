// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import net.opcontrol.parental.core.LunaAssistantComponents
import net.opcontrol.parental.storage.DeviceStateDto

/**
 * Applies the parent's "Luna as the phone's assistant" toggle (default off).
 * Disabling the ACTION_ASSIST activity and the VoiceInteractionService stack
 * makes the package unqualified for android.app.role.ASSISTANT; Android's
 * package-changed role reconciliation then removes the role holder and applies
 * the ROM fallback (configured default assistant, otherwise None).
 */
object LunaAssistantComponentSync {
    private const val TAG = "OpControlLunaAssistant"

    fun apply(context: Context, state: DeviceStateDto?) {
        applyDecision(
            context,
            lunaEnabled = state?.lunaEnabled == true,
            lunaAssistantEnabled = state?.lunaAssistantEnabled == true
        )
    }

    fun applyDecision(context: Context, lunaEnabled: Boolean, lunaAssistantEnabled: Boolean) {
        val enable = LunaAssistantComponents.shouldEnableAssistantEntry(lunaEnabled, lunaAssistantEnabled)
        val desired = if (enable) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val app = context.applicationContext
        val manager = app.packageManager
        for (className in LunaAssistantComponents.COMPONENT_CLASS_NAMES) {
            val component = ComponentName(app.packageName, className)
            try {
                if (manager.getComponentEnabledSetting(component) != desired) {
                    manager.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP)
                }
            } catch (ex: Exception) {
                Log.w(TAG, "Could not update $className", ex)
            }
        }
        if (!enable) {
            try {
                if (DevicePermissions.isAssistantRoleHeld(app)) {
                    Log.i(TAG, "Assistant components disabled; Android will clear the assistant role on package change")
                }
            } catch (_: Exception) {
            }
        }
    }
}
