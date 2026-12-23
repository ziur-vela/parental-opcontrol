// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context

data class PendingAppUpdate(
    val fromVersion: String,
    val toVersion: String,
    val filePath: String
)

object UpdateStore {
    private const val PREFS = "opcontrol_update"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_PENDING = "pending"
    private const val KEY_PROMPT_ACTIVE = "prompt_active"
    private const val KEY_PROMPT_EXPIRES_MS = "prompt_expires_ms"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastCheckMs(context: Context): Long = prefs(context).getLong(KEY_LAST_CHECK_MS, 0L)

    fun setLastCheckMs(context: Context, value: Long) {
        prefs(context).edit().putLong(KEY_LAST_CHECK_MS, value).apply()
    }

    fun pending(context: Context): PendingAppUpdate? {
        val raw = prefs(context).getString(KEY_PENDING, null) ?: return null
        val parts = raw.split('\u001f')
        if (parts.size != 3) return null
        return PendingAppUpdate(parts[0], parts[1], parts[2])
    }

    fun setPending(context: Context, pending: PendingAppUpdate) {
        val raw = listOf(pending.fromVersion, pending.toVersion, pending.filePath).joinToString("\u001f")
        prefs(context).edit().putString(KEY_PENDING, raw).apply()
    }

    fun clearPending(context: Context) {
        prefs(context).edit().remove(KEY_PENDING).apply()
    }

    fun setPromptActive(context: Context, active: Boolean, ttlMs: Long = 15 * 60 * 1000L) {
        val edit = prefs(context).edit()
        if (active) {
            edit.putBoolean(KEY_PROMPT_ACTIVE, true)
                .putLong(KEY_PROMPT_EXPIRES_MS, System.currentTimeMillis() + ttlMs)
        } else {
            edit.putBoolean(KEY_PROMPT_ACTIVE, false).remove(KEY_PROMPT_EXPIRES_MS)
        }
        edit.apply()
    }

    fun isPromptActive(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(KEY_PROMPT_ACTIVE, false)) return false
        val expires = p.getLong(KEY_PROMPT_EXPIRES_MS, 0L)
        if (expires <= nowMs) {
            p.edit().putBoolean(KEY_PROMPT_ACTIVE, false).remove(KEY_PROMPT_EXPIRES_MS).apply()
            return false
        }
        return true
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
