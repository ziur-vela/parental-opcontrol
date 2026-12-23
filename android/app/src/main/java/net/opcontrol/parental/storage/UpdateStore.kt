// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import net.opcontrol.parental.core.UpdatePendingPolicy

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
    private const val KEY_COMMITTED_AT_MS = "committed_at_ms"
    private const val KEY_SESSION_ID = "session_id"
    private const val KEY_TAP_NOTIFIED = "tap_notified"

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
        prefs(context).edit()
            .putString(KEY_PENDING, raw)
            .remove(KEY_COMMITTED_AT_MS)
            .remove(KEY_SESSION_ID)
            .remove(KEY_TAP_NOTIFIED)
            .apply()
    }

    fun clearPending(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING)
            .remove(KEY_COMMITTED_AT_MS)
            .remove(KEY_SESSION_ID)
            .remove(KEY_TAP_NOTIFIED)
            .apply()
    }

    fun setCommitted(context: Context, sessionId: Int, atMs: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_COMMITTED_AT_MS, atMs)
            .putInt(KEY_SESSION_ID, sessionId)
            .putBoolean(KEY_TAP_NOTIFIED, false)
            .apply()
    }

    fun committedAtMs(context: Context): Long = prefs(context).getLong(KEY_COMMITTED_AT_MS, 0L)

    fun setCommittedAtMs(context: Context, value: Long) {
        prefs(context).edit().putLong(KEY_COMMITTED_AT_MS, value).apply()
    }

    fun sessionId(context: Context): Int? {
        val p = prefs(context)
        if (!p.contains(KEY_SESSION_ID)) return null
        return p.getInt(KEY_SESSION_ID, -1).takeIf { it >= 0 }
    }

    fun tapNotified(context: Context): Boolean = prefs(context).getBoolean(KEY_TAP_NOTIFIED, false)

    fun setTapNotified(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_TAP_NOTIFIED, value).apply()
    }

    /** True while the update prompt or a committed install session may show system installer screens. */
    fun isUpdateAwaitingUser(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isPromptActive(context, nowMs)) return true
        if (pending(context) == null) return false
        val committed = committedAtMs(context)
        if (committed <= 0L) return false
        val elapsed = nowMs - committed
        return elapsed in 0 until UpdatePendingPolicy.SESSION_TIMEOUT_MS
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
