// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import com.google.gson.Gson
import net.opcontrol.parental.storage.ChildSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job45ActivityTest {
    @Test
    fun child_summary_json_with_week_data_parses() {
        val json = """
            {
              "childId": "11111111-1111-1111-1111-111111111111",
              "childName": "Emma",
              "deviceName": "Phone",
              "screenTimeEnabled": true,
              "usedTodaySeconds": 900,
              "usedWeekSeconds": 5400,
              "appsToday": [{"identity":"android:com.a","displayName":"App A","seconds":600}],
              "appsWeek": [{"identity":"android:com.a","displayName":"App A","seconds":4200},{"identity":"android:com.b","displayName":"App B","seconds":1200}],
              "visits": [{"domain":"example.com","visitedUtc":"2026-12-23T10:00:00Z","blocked":false},{"domain":"blocked.test","visitedUtc":"2026-12-23T11:00:00Z","blocked":true}],
              "history": [{"kind":"bonus","minutes":15,"createdUtc":"2026-12-23T09:00:00Z"},{"kind":"locked","minutes":null,"createdUtc":"2026-12-23T12:00:00Z"}],
              "days": [{"date":"2026-12-21","day":1,"seconds":1800,"limitMinutes":120},{"date":"2026-12-23","day":3,"seconds":900,"limitMinutes":90}]
            }
            """.trimIndent()
        val summary = Gson().fromJson(json, ChildSummaryDto::class.java)
        assertEquals("Emma", summary.childName)
        assertEquals(5400, summary.usedWeekSeconds)
        assertEquals(2, summary.appsWeek?.size)
        assertEquals(4200, summary.appsWeek?.get(0)?.seconds)
        assertEquals(2, summary.visits?.size)
        assertTrue(summary.visits?.get(1)?.blocked == true)
        assertEquals("bonus", summary.history?.get(0)?.kind)
        assertEquals(15, summary.history?.get(0)?.minutes)
        assertEquals(2, summary.days?.size)
        assertEquals(1800, summary.days?.get(0)?.seconds)
        assertEquals(120, summary.days?.get(0)?.limitMinutes)
    }

    @Test
    fun activity_tab_uses_child_summary_with_week_toggle_and_cache() {
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val screen = File(root, "java/net/opcontrol/parental/ui/MyOpControlScreen.kt").readText()
        assertTrue(screen.contains("ChildSummaryReporter.fetch"))
        assertTrue(screen.contains("ChildSummaryStore"))
        assertTrue(screen.contains("kid_activity_week"))
        assertTrue(screen.contains("kid_activity_days"))
        assertTrue(screen.contains("kid_activity_websites"))
        assertTrue(screen.contains("kid_activity_history"))
        assertTrue(screen.contains("SummaryHistoryDto"))
        val reporter = File(root, "java/net/opcontrol/parental/sync/ChildSummaryReporter.kt").readText()
        assertTrue(reporter.contains("api/device/child-summary"))
        val store = File(root, "java/net/opcontrol/parental/storage/ChildSummaryStore.kt").readText()
        assertTrue(store.contains("child-summary.json"))
        val repo = File(root, "java/net/opcontrol/parental/storage/AppRepository.kt").readText()
        assertTrue(repo.contains("ChildSummaryStore(appContext).clear()"))
        for (path in listOf("res/values/strings.xml", "res/values-es/strings.xml")) {
            val text = File(root, path).readText()
            for (key in listOf("kid_activity_week", "kid_activity_days", "kid_activity_day_limit",
                "kid_activity_locked", "kid_activity_unlocked", "kid_activity_bonus_minutes")) {
                assertTrue("$path missing $key", text.contains(key))
            }
        }
    }
}
