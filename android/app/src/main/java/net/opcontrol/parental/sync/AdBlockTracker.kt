// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.opcontrol.parental.core.AdBlockDailyCounter
import net.opcontrol.parental.core.AdBlockDayState
import net.opcontrol.parental.core.RecentAdBlocks
import java.time.Instant
import java.time.ZoneId

/** Persists only the daily count (date + count) and keeps recent domains in memory. */
object AdBlockTracker {
    private const val TAG = "OpControlAdBlock"
    private const val PREFS = "ad_block_counter"
    private const val KEY_DATE = "date"
    private const val KEY_COUNT = "count"

    private var prefs: android.content.SharedPreferences? = null
    private val gate = Any()
    private var state = AdBlockDayState()

    private val _todayCount = MutableStateFlow(0)
    val todayCount: StateFlow<Int> = _todayCount

    private val _recent = MutableStateFlow<List<RecentAdBlocks.Entry>>(emptyList())
    val recent: StateFlow<List<RecentAdBlocks.Entry>> = _recent

    private val log = RecentAdBlocks()

    fun init(context: Context) {
        synchronized(gate) {
            if (prefs != null) return
            val loaded = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = loaded
            state = AdBlockDayState(
                loaded.getString(KEY_DATE, "") ?: "",
                loaded.getInt(KEY_COUNT, 0)
            )
            refreshCountLocked(Instant.now(), ZoneId.systemDefault())
        }
    }

    fun record(domain: String, nowUtc: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        val nowMs = nowUtc.toEpochMilli()
        synchronized(gate) {
            state = AdBlockDailyCounter.record(state, zone, nowUtc)
            val saved = prefs
            if (saved != null) {
                saved.edit().putString(KEY_DATE, state.date).putInt(KEY_COUNT, state.count).apply()
            } else {
                Log.w(TAG, "Ad counter recorded before init")
            }
            _todayCount.value = state.count
        }
        log.record(domain, nowMs)
        _recent.value = log.recent(nowMs)
    }

    fun snapshot(nowUtc: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<String, Int> {
        synchronized(gate) {
            refreshCountLocked(nowUtc, zone)
            return AdBlockDailyCounter.localDate(zone, nowUtc) to _todayCount.value
        }
    }

    /** Called when the device state is refreshed so a midnight rollover shows immediately. */
    fun refresh(nowUtc: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        synchronized(gate) { refreshCountLocked(nowUtc, zone) }
    }

    private fun refreshCountLocked(nowUtc: Instant, zone: ZoneId) {
        _todayCount.value = AdBlockDailyCounter.countOn(state, zone, nowUtc)
    }

    fun refreshRecent(nowMs: Long = System.currentTimeMillis()) {
        _recent.value = log.recent(nowMs)
    }

    fun clearRecent() {
        log.clear()
        _recent.value = emptyList()
    }
}
