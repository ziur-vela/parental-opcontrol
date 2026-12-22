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
              "reduceMicrosoftBackground": false,
              "deviceLockUntilUtc": "2026-10-19T15:00:00Z",
              "deviceLockKind": "focus",
              "baseManualLock": true,
              "deviceLockActive": true,
              "deviceLockSuspendedUntilUtc": "2026-10-19T14:15:00Z",
              "devicePinUnlockStartUtc": "2026-10-19T14:00:00Z",
              "devicePinUnlockUntilUtc": "2026-10-19T17:00:00Z",
              "devicePinBonusStartUtc": "2026-10-19T14:00:00Z",
              "devicePinBonusUntilUtc": "2026-10-19T14:30:00Z",
              "devicePinBonusMinutes": 30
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
        assertEquals("focus", state.deviceLockKind)
        assertEquals(true, state.baseManualLock)
        assertEquals(true, state.deviceLockActive)
        assertEquals("2026-10-19T14:15:00Z", state.deviceLockSuspendedUntilUtc)
        assertEquals("2026-10-19T17:00:00Z", state.devicePinUnlockUntilUtc)
        assertEquals(30, state.devicePinBonusMinutes)
    }

    @Test
    fun website_rules_item_bonuses_and_categories_map_into_typed_dtos() {
        val json = """
            {
              "childId": "11111111-1111-1111-1111-111111111111",
              "childName": "Emma",
              "manualLock": false,
              "schedules": [],
              "websiteRules": [
                {"id":"55555555-5555-5555-5555-555555555555","domain":"youtube.com","isBlocked":true,"mode":1,"scheduleId":"22222222-2222-2222-2222-222222222222","updatedUtc":"2026-10-19T00:00:00Z"},
                {"id":"66666666-6666-6666-6666-666666666666","domain":"classroom.google.com","isBlocked":false,"mode":0,"scheduleId":null,"updatedUtc":"2026-10-19T00:00:00Z"}
              ],
              "appRules": [],
              "itemBonuses": [
                {"ruleType":"site","identity":"youtube.com","untilUtc":"2026-10-19T15:00:00Z","minutes":15}
              ],
              "categories": [
                {"key":"adult","name":"Adult","enabled":true,"version":7}
              ],
              "serverUtc": "2026-10-19T14:00:00Z"
            }
        """.trimIndent()
        val state = gson.fromJson(json, DeviceStateDto::class.java)
        assertNotNull(state)
        val rule = state.websiteRules!!.first()
        assertEquals("youtube.com", rule.domain)
        assertEquals(true, rule.isBlocked)
        assertEquals(1, rule.mode)
        assertEquals("22222222-2222-2222-2222-222222222222", rule.scheduleId)
        assertFalse(state.websiteRules!![1].isBlocked == true)
        val bonus = state.itemBonuses!!.single()
        assertEquals("site", bonus.ruleType)
        assertEquals("youtube.com", bonus.identity)
        assertEquals(15, bonus.minutes)
        val category = state.categories!!.single()
        assertEquals("adult", category.key)
        assertEquals(true, category.enabled)
        assertEquals(7, category.version)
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

        val visit = gson.toJson(
            net.opcontrol.parental.storage.VisitEventDto(
                domain = "youtube.com",
                visitedUtc = "2026-10-19T14:00:00Z",
                blocked = true,
                blockReason = "rule:always",
                lookups = 1,
                host = "www.youtube.com"
            )
        )
        assertTrue(visit.contains("\"domain\":\"youtube.com\""))
        assertTrue(visit.contains("\"visitedUtc\":\"2026-10-19T14:00:00Z\""))
        assertTrue(visit.contains("\"blocked\":true"))
        assertTrue(visit.contains("\"blockReason\":\"rule:always\""))
        assertTrue(visit.contains("\"host\":\"www.youtube.com\""))

        val event = gson.toJson(
            net.opcontrol.parental.storage.BlockEventDto("site", "youtube.com", "www.youtube.com", "2026-10-19T14:00:00Z")
        )
        assertTrue(event.contains("\"ruleType\":\"site\""))
        assertTrue(event.contains("\"identity\":\"youtube.com\""))
        assertTrue(event.contains("\"displayName\":\"www.youtube.com\""))

        val inventory = gson.toJson(
            net.opcontrol.parental.storage.AppInventoryRequest(
                apps = listOf(
                    net.opcontrol.parental.storage.AppInventoryItemDto(
                        identity = "android:com.example.game",
                        displayName = "Game",
                        source = "android",
                        version = "1.2.3",
                        isSystem = false,
                        installedUtc = "2026-12-20T10:00:00Z",
                        iconPngBase64 = "iVBORw0KGgo="
                    )
                ),
                collectedUtc = "2026-12-22T14:00:00Z"
            )
        )
        assertTrue(inventory.contains("\"identity\":\"android:com.example.game\""))
        assertTrue(inventory.contains("\"source\":\"android\""))
        assertTrue(inventory.contains("\"isSystem\":false"))
        assertTrue(inventory.contains("\"installedUtc\":\"2026-12-20T10:00:00Z\""))
        assertTrue(inventory.contains("\"iconPngBase64\":\"iVBORw0KGgo"))
        val parsed = gson.fromJson(inventory, net.opcontrol.parental.storage.AppInventoryRequest::class.java)
        assertEquals("iVBORw0KGgo=", parsed.apps.single().iconPngBase64)
        assertTrue(inventory.contains("\"collectedUtc\":\"2026-12-22T14:00:00Z\""))
    }
}
