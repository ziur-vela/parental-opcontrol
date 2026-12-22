// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.core.LunaAssistantComponents
import net.opcontrol.parental.core.LunaAssistantEntryState
import net.opcontrol.parental.core.LunaAssistantPolicy
import net.opcontrol.parental.core.LunaEntryDecision
import net.opcontrol.parental.core.LunaEntryRouter
import net.opcontrol.parental.core.LunaGate
import net.opcontrol.parental.core.LunaGateState
import net.opcontrol.parental.storage.DeviceStateDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job36bLunaAssistantToggleTest {
    @Test
    fun assistant_entry_components_are_enabled_only_when_luna_and_toggle_are_on() {
        assertTrue(LunaAssistantComponents.shouldEnableAssistantEntry(lunaEnabled = true, lunaAssistantEnabled = true))
        assertFalse(LunaAssistantComponents.shouldEnableAssistantEntry(lunaEnabled = true, lunaAssistantEnabled = false))
        assertFalse(LunaAssistantComponents.shouldEnableAssistantEntry(lunaEnabled = false, lunaAssistantEnabled = true))
        assertFalse(LunaAssistantComponents.shouldEnableAssistantEntry(lunaEnabled = false, lunaAssistantEnabled = false))

        assertEquals(
            LunaAssistantEntryState.ENABLED,
            LunaAssistantComponents.stateFor(lunaEnabled = true, lunaAssistantEnabled = true)
        )
        for ((luna, assistant) in listOf(false to true, true to false, false to false)) {
            assertEquals(
                LunaAssistantEntryState.DISABLED,
                LunaAssistantComponents.stateFor(lunaEnabled = luna, lunaAssistantEnabled = assistant)
            )
        }
    }

    @Test
    fun assistant_setting_is_off_by_default_when_the_field_is_missing() {
        val state = Gson().fromJson("""{"childName":"Emma","lunaEnabled":true}""", DeviceStateDto::class.java)
        assertEquals(null, state.lunaAssistantEnabled)
        assertFalse(state.lunaAssistantEnabled == true)
        val on = Gson().fromJson(
            """{"childName":"Emma","lunaEnabled":true,"lunaAssistantEnabled":true}""",
            DeviceStateDto::class.java
        )
        assertTrue(on.lunaAssistantEnabled == true)
    }

    @Test
    fun disabling_the_components_makes_android_drop_the_assistant_role() {
        assertTrue(
            LunaAssistantComponents.releasesAssistantRoleOnDisable(
                roleHeld = true,
                lunaEnabled = true,
                lunaAssistantEnabled = false
            )
        )
        assertTrue(
            LunaAssistantComponents.releasesAssistantRoleOnDisable(
                roleHeld = true,
                lunaEnabled = false,
                lunaAssistantEnabled = true
            )
        )
        assertFalse(
            LunaAssistantComponents.releasesAssistantRoleOnDisable(
                roleHeld = true,
                lunaEnabled = true,
                lunaAssistantEnabled = true
            )
        )
        assertFalse(
            LunaAssistantComponents.releasesAssistantRoleOnDisable(
                roleHeld = false,
                lunaEnabled = true,
                lunaAssistantEnabled = false
            )
        )
    }

    @Test
    fun checklist_item_is_hidden_when_the_parent_assistant_toggle_is_off() {
        assertTrue(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = true, androidAssistantEnabled = true))
        assertFalse(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = true, androidAssistantEnabled = false))
        assertFalse(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = false, androidAssistantEnabled = true))
        assertFalse(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = false, androidAssistantEnabled = false))
    }

    @Test
    fun moon_face_and_my_opcontrol_entries_still_open_luna_when_assistant_toggle_is_off() {
        assertEquals(LunaGateState.ALLOWED, LunaGate.evaluate(lunaEnabled = true, deviceLocked = false))
        assertEquals(
            LunaEntryDecision.OPEN_CHAT,
            LunaEntryRouter.decide(
                enrolled = true,
                lunaEnabled = true,
                deviceLocked = false,
                source = net.opcontrol.parental.core.LunaEntrySource.PILL_MOON
            )
        )
        assertEquals(
            LunaEntryDecision.OPEN_CHAT,
            LunaEntryRouter.decide(
                enrolled = true,
                lunaEnabled = true,
                deviceLocked = false,
                source = net.opcontrol.parental.core.LunaEntrySource.MY_OPCONTROL
            )
        )
    }

    @Test
    fun all_assistant_components_are_listed_and_disabled_by_default_in_the_manifest() {
        val names = LunaAssistantComponents.COMPONENT_CLASS_NAMES
        assertEquals(4, names.size)
        assertTrue(names.any { it.endsWith("LunaAssistantActivity") })
        assertTrue(names.any { it.endsWith("LunaVoiceInteractionService") })
        assertTrue(names.any { it.endsWith("LunaVoiceInteractionSessionService") })
        assertTrue(names.any { it.endsWith("LunaRecognitionService") })

        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (shortName in listOf(
            ".ui.LunaAssistantActivity",
            ".service.LunaVoiceInteractionService",
            ".service.LunaVoiceInteractionSessionService",
            ".service.LunaRecognitionService"
        )) {
            val start = manifest.indexOf("android:name=\"$shortName\"")
            assertTrue("missing $shortName", start >= 0)
            val declaration = manifest.substring(start).substringBefore(">")
            assertTrue("$shortName must default to disabled", declaration.contains("android:enabled=\"false\""))
        }
    }
}
