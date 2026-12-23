// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import com.google.gson.Gson
import java.io.File

data class SummaryWeekdayDto(
    val day: Int? = null,
    val minutes: Int? = null
)

data class SummaryDayUsageDto(
    val date: String? = null,
    val day: Int? = null,
    val seconds: Int? = null,
    val limitMinutes: Int? = null
)

data class SummaryAppUsageDto(
    val identity: String? = null,
    val displayName: String? = null,
    val seconds: Int? = null
)

data class SummaryVisitDto(
    val domain: String? = null,
    val visitedUtc: String? = null,
    val blocked: Boolean? = null
)

data class SummaryHistoryDto(
    val kind: String? = null,
    val minutes: Int? = null,
    val createdUtc: String? = null
)

data class ChildSummaryDto(
    val childId: String? = null,
    val childName: String? = null,
    val deviceName: String? = null,
    val generatedUtc: String? = null,
    val screenTimeEnabled: Boolean? = null,
    val todayLimitMinutes: Int? = null,
    val usedTodaySeconds: Int? = null,
    val usedWeekSeconds: Int? = null,
    val weekdays: List<SummaryWeekdayDto>? = null,
    val appsToday: List<SummaryAppUsageDto>? = null,
    val appsWeek: List<SummaryAppUsageDto>? = null,
    val visits: List<SummaryVisitDto>? = null,
    val history: List<SummaryHistoryDto>? = null,
    val days: List<SummaryDayUsageDto>? = null
)

class ChildSummaryStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val gson = Gson()

    @Synchronized
    fun load(): ChildSummaryDto? = try {
        if (!file.exists()) null else gson.fromJson(file.readText(Charsets.UTF_8), ChildSummaryDto::class.java)
    } catch (_: Exception) {
        null
    }

    @Synchronized
    fun save(summary: ChildSummaryDto) {
        try {
            val temp = File(file.parentFile, "$FILE_NAME.tmp")
            temp.writeText(gson.toJson(summary), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(gson.toJson(summary), Charsets.UTF_8)
                temp.delete()
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun clear() {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val FILE_NAME = "child-summary.json"
    }
}
