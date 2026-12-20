// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DeviceOverrideRequest
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ScheduleDto
import net.opcontrol.parental.storage.UsageIntervalDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerContractGsonTest {
    private val gson = Gson()

    @Test
    fun device_state_camel_case_payload_maps_into_typed_dtos() {
        val json = """
            {
              "childId": "11111111-1111-1111-1111-111111111111",
              "childName": "Emma",
              "parentDisplayName": "Ziur",
              "manualLock": false,
              "unlockStartUtc": "2026-10-19T20:00:00Z",
              "unlockUntilUtc": "2026-10-19T22:00:00Z",
              "bonusStartUtc": "2026-10-19T14:00:00Z",
              "bonusUntilUtc": "2026-10-19T14:30:00Z",
              "bonusMinutes": 30,
              "overridePinHash": null,
              "schedules": [
                {"id":"22222222-2222-2222-2222-222222222222","name":"Bedtime","daysMask":1,"startMinutes":1320,"endMinutes":420,"isEnabled":true}
              ],
              "websiteRules": [],
              "appRules": [
                {"id":"33333333-3333-3333-3333-333333333333","appIdentity":"android:com.example.school","displayName":"School","publisher":null,"isBlocked":false,"mode":0,"scheduleId":null,"updatedUtc":"2026-10-19T00:00:00Z","dailyLimitMinutes":null,"alwaysAllowed":true}
              ],
              "itemBonuses": [],
              "categories": [],
              "serverUtc": "2026-10-19T14:00:00Z",
              "appUsage": [{"identity":"android:com.example.game","usedTodaySeconds":600,"limitMinutes":60,"alwaysAllowed":false}],
              "dailyLimit": {"enabled":true,"todayMinutes":120,"usedTodaySeconds":5400,"dayStartUtc":"2026-10-19T00:00:00Z","dayEndUtc":"2026-10-20T00:00:00Z","tomorrowMinutes":90},
              "spokenWarnings": false,
              "language": "es-MX",
              "lunaEnabled": false,
              "theme": "night",
              "reduceMicrosoftBackground": false
            }
        """.trimIndent()
        val state = gson.fromJson(json, DeviceStateDto::class.java)
        assertNotNull(state)
        assertEquals("Emma", state.childName)
        assertEquals("2026-10-19T20:00:00Z", state.unlockStartUtc)
        assertEquals(30, state.bonusMinutes)
        val schedule: ScheduleDto = state.schedules!!.single()
        assertEquals("Bedtime", schedule.name)
        assertEquals(1320, schedule.startMinutes)
        assertEquals(true, schedule.isEnabled)
        val rule: AppRuleDto = state.appRules!!.single()
        assertEquals("android:com.example.school", rule.appIdentity)
        assertTrue(rule.alwaysAllowed == true)
        assertFalse(rule.isBlocked == true)
        assertEquals(5400, state.dailyLimit?.usedTodaySeconds)
        assertEquals(90, state.dailyLimit?.tomorrowMinutes)
        assertEquals("android:com.example.game", state.appUsage!!.single().identity)
    }

    @Test
    fun request_dtos_serialize_camel_case_for_device_endpoints() {
        val usage = gson.toJson(
            UsageIntervalDto(
                id = "44444444-4444-4444-4444-444444444444",
                appIdentity = "android:com.example.game",
                appDisplayName = "Game",
                startUtc = "2026-10-19T14:00:00Z",
                durationSeconds = 45,
                active = true,
                countsTowardLimit = true
            )
        )
        assertTrue(usage.contains("\"appIdentity\":\"android:com.example.game\""))
        assertTrue(usage.contains("\"durationSeconds\":45"))
        assertTrue(usage.contains("\"countsTowardLimit\":true"))

        val override = gson.toJson(DeviceOverrideRequest("bonus", 30, "2026-10-19T14:00:00Z"))
        assertTrue(override.contains("\"option\":\"bonus\""))
        assertTrue(override.contains("\"minutes\":30"))
        assertTrue(override.contains("\"appliedUtc\":\"2026-10-19T14:00:00Z\""))
    }
}
