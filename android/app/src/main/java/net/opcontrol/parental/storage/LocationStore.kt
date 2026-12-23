// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import com.google.gson.Gson

/** Small persistent state for the location feature: last fix, live window and status dedupe. */
object LocationStore {
    private const val PREFS = "opcontrol_location"
    private const val KEY_LAST_FIX = "last_fix"
    private const val KEY_LIVE_UNTIL = "live_until_ms"
    private const val KEY_STATUS_KEY = "last_status_key"

    private var context: Context? = null
    private val gson = Gson()

    fun init(ctx: Context) {
        context = ctx.applicationContext
    }

    private fun prefs() = context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveLastFix(point: LocationPointDto) {
        try {
            prefs()?.edit()?.putString(KEY_LAST_FIX, gson.toJson(point))?.apply()
        } catch (_: Exception) {
        }
    }

    fun lastFix(): LocationPointDto? {
        return try {
            val raw = prefs()?.getString(KEY_LAST_FIX, null) ?: return null
            gson.fromJson(raw, LocationPointDto::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun setLiveUntil(untilMs: Long) {
        prefs()?.edit()?.putLong(KEY_LIVE_UNTIL, untilMs)?.apply()
    }

    fun liveUntilMs(): Long = try {
        prefs()?.getLong(KEY_LIVE_UNTIL, 0L) ?: 0L
    } catch (_: Exception) {
        0L
    }

    fun clearLive() {
        prefs()?.edit()?.putLong(KEY_LIVE_UNTIL, 0L)?.apply()
    }

    fun lastStatusKey(): String? = prefs()?.getString(KEY_STATUS_KEY, null)

    fun setLastStatusKey(key: String) {
        prefs()?.edit()?.putString(KEY_STATUS_KEY, key)?.apply()
    }

    fun clear() {
        try {
            prefs()?.edit()?.clear()?.apply()
        } catch (_: Exception) {
        }
    }
}
