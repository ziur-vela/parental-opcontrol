// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.LunaPowerButtonPolicy
import net.opcontrol.parental.core.PowerButtonAssistantState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job37LunaFixesTest {
    @Test
    fun power_button_setting_values_map_to_done_not_done_and_unknown() {
        assertEquals(PowerButtonAssistantState.DONE, LunaPowerButtonPolicy.stateForValue("5"))
        assertEquals(PowerButtonAssistantState.DONE, LunaPowerButtonPolicy.stateForValue("4"))
        assertEquals(PowerButtonAssistantState.DONE, LunaPowerButtonPolicy.stateForValue("assistant"))
        assertEquals(PowerButtonAssistantState.NOT_DONE, LunaPowerButtonPolicy.stateForValue("1"))
        assertEquals(PowerButtonAssistantState.NOT_DONE, LunaPowerButtonPolicy.stateForValue("0"))
        assertEquals(PowerButtonAssistantState.NOT_DONE, LunaPowerButtonPolicy.stateForValue("2"))
        assertEquals(PowerButtonAssistantState.NOT_DONE, LunaPowerButtonPolicy.stateForValue("101"))
        assertEquals(PowerButtonAssistantState.UNKNOWN, LunaPowerButtonPolicy.stateForValue(null))
        assertEquals(PowerButtonAssistantState.UNKNOWN, LunaPowerButtonPolicy.stateForValue(""))
        assertEquals(PowerButtonAssistantState.UNKNOWN, LunaPowerButtonPolicy.stateForValue("not-a-number"))
    }

    @Test
    fun power_button_state_resolves_global_then_secure_then_unknown() {
        assertEquals(
            PowerButtonAssistantState.DONE,
            LunaPowerButtonPolicy.resolve("5", "1", null)
        )
        assertEquals(
            PowerButtonAssistantState.NOT_DONE,
            LunaPowerButtonPolicy.resolve("1", "5", null)
        )
        assertEquals(
            PowerButtonAssistantState.DONE,
            LunaPowerButtonPolicy.resolve(null, "5", null)
        )
        assertEquals(
            PowerButtonAssistantState.DONE,
            LunaPowerButtonPolicy.resolve(null, null, "1")
        )
        assertEquals(
            PowerButtonAssistantState.UNKNOWN,
            LunaPowerButtonPolicy.resolve(null, null, null)
        )
        assertEquals(
            PowerButtonAssistantState.UNKNOWN,
            LunaPowerButtonPolicy.resolve("bad", "bad", "0")
        )
    }

    @Test
    fun checklist_reads_power_button_setting_and_offers_power_button_settings_button() {
        val permissions = File("src/main/java/net/opcontrol/parental/service/DevicePermissions.kt").readText()
        assertTrue(permissions.contains("Settings.Global.getString"))
        assertTrue(permissions.contains("LunaPowerButtonPolicy.POWER_BUTTON_LONG_PRESS"))
        assertTrue(permissions.contains("LunaPowerButtonPolicy.SECURE_POWER_BUTTON_LONG_PRESS"))
        assertTrue(permissions.contains("powerButtonAssistant = powerButtonAssistantState(context)"))

        val settings = File("src/main/java/net/opcontrol/parental/service/DeviceSettings.kt").readText()
        assertTrue(settings.contains("fun openPowerButtonAssistantSettings"))
        assertTrue(settings.contains("com.android.settings.gestures.GESTURE_SETTINGS"))
        assertTrue(settings.contains("android.settings.SYSTEM_SETTINGS"))
        assertTrue(settings.contains("Settings.ACTION_SETTINGS"))

        val checklist = File("src/main/java/net/opcontrol/parental/ui/SetupChecklistScreen.kt").readText()
        assertTrue(checklist.contains("extraBody = context.getString(R.string.setup_power_assistant_body)"))
        assertTrue(checklist.contains("extraButtonText = context.getString(R.string.setup_open_power_assistant)"))
        assertTrue(checklist.contains("onExtraOpen = { DeviceSettings.openPowerButtonAssistantSettings(context) }"))
        assertTrue(checklist.contains("PowerButtonAssistantState.DONE -> true"))
        assertTrue(checklist.contains("PowerButtonAssistantState.NOT_DONE -> false"))
        assertTrue(checklist.contains("PowerButtonAssistantState.UNKNOWN -> null"))
    }

    @Test
    fun power_button_strings_exist_in_english_and_spanish() {
        val en = File("src/main/res/values/strings.xml").readText()
        val es = File("src/main/res/values-es/strings.xml").readText()
        for (key in listOf(
            "setup_power_assistant_title", "setup_power_assistant_body",
            "setup_power_assistant_not_done", "setup_open_power_assistant"
        )) {
            assertTrue("EN missing $key", en.contains("name=\"$key\""))
            assertTrue("ES missing $key", es.contains("name=\"$key\""))
        }
        assertTrue(en.contains("quick settings panel"))
        assertTrue(es.contains("ajustes rápidos"))
        assertTrue(en.contains("Press &amp; hold power button"))
        assertTrue(es.contains("Mantener presionado el botón de encendido"))
    }
}
