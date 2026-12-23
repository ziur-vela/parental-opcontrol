// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import com.google.gson.Gson
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildSummaryDto
import net.opcontrol.parental.storage.ChildSummaryStore

/** Fetches the same /api/device/child-summary the Windows kid window uses and caches it offline. */
object ChildSummaryReporter {
    private val gson = Gson()

    suspend fun fetch(context: Context): ChildSummaryDto? {
        val app = context.applicationContext
        val enrollment = AppRepository.enrollment.value ?: return null
        var credential = AppRepository.currentCredential() ?: return null
        var response = DeviceApi.get(enrollment.serverUrl, credential, "api/device/child-summary")
        if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
            credential = AppRepository.currentCredential() ?: return null
            response = DeviceApi.get(enrollment.serverUrl, credential, "api/device/child-summary")
        }
        val body = response?.body
        if (response == null || response.status !in 200..299 || body.isNullOrBlank()) return null
        val summary = try {
            gson.fromJson(body, ChildSummaryDto::class.java)
        } catch (_: Exception) {
            null
        } ?: return null
        ChildSummaryStore(app).save(summary)
        return summary
    }
}
