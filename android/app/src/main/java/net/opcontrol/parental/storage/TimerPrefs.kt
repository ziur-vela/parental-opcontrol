// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import net.opcontrol.parental.core.LockTimerSettings
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.PillDragBounds

/** Per-device timer pill and My OpControl theme preferences. */
class TimerPrefs(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)

    fun readSettings(): LockTimerSettings = LockTimerSettings(
        enabled = prefs.getBoolean(KEY_ENABLED, true),
        showSeconds = prefs.getBoolean(KEY_SHOW_SECONDS, false),
        daysFormat = prefs.getBoolean(KEY_DAYS_FORMAT, true),
        look = prefs.getString(KEY_LOOK, LockTimerSettings.MY_THEME) ?: LockTimerSettings.MY_THEME,
        tuck = prefs.getBoolean(KEY_TUCK, true),
        tuckAfterSeconds = prefs.getInt(KEY_TUCK_AFTER, LockTimerSettings.DEFAULT_TUCK_SECONDS),
        lockPosition = prefs.getBoolean(KEY_LOCK_POSITION, false)
    ).normalize()

    fun writeSettings(settings: LockTimerSettings) {
        val normalized = settings.normalize()
        prefs.edit()
            .putBoolean(KEY_ENABLED, normalized.enabled)
            .putBoolean(KEY_SHOW_SECONDS, normalized.showSeconds)
            .putBoolean(KEY_DAYS_FORMAT, normalized.daysFormat)
            .putString(KEY_LOOK, normalized.look)
            .putBoolean(KEY_TUCK, normalized.tuck)
            .putInt(KEY_TUCK_AFTER, normalized.tuckAfterSeconds)
            .putBoolean(KEY_LOCK_POSITION, normalized.lockPosition)
            .apply()
    }

    /** The My OpControl theme: Night unless the child picked Gray. */
    fun kidTheme(): String = LunaThemes.normalize(prefs.getString(KEY_THEME, null))

    fun hasLocalTheme(): Boolean = prefs.contains(KEY_THEME)

    fun setKidTheme(theme: String) {
        prefs.edit().putString(KEY_THEME, LunaThemes.normalize(theme)).apply()
    }

    fun effectiveTheme(settings: LockTimerSettings = readSettings()): String =
        settings.resolveTheme(kidTheme())

    fun dragFraction(): Float = prefs.getFloat(KEY_DRAG_FRACTION, PillDragBounds.DEFAULT_FRACTION)
        .coerceIn(0f, 1f)

    fun setDragFraction(fraction: Float) {
        prefs.edit().putFloat(KEY_DRAG_FRACTION, fraction.coerceIn(0f, 1f)).apply()
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_ENABLED)
            .remove(KEY_SHOW_SECONDS)
            .remove(KEY_DAYS_FORMAT)
            .remove(KEY_LOOK)
            .remove(KEY_TUCK)
            .remove(KEY_TUCK_AFTER)
            .remove(KEY_LOCK_POSITION)
            .remove(KEY_THEME)
            .remove(KEY_DRAG_FRACTION)
            .apply()
    }

    companion object {
        const val APP_PREFS = "opcontrol_prefs"
        const val KEY_ENABLED = "timer_enabled"
        const val KEY_SHOW_SECONDS = "timer_show_seconds"
        const val KEY_DAYS_FORMAT = "timer_days_format"
        const val KEY_LOOK = "timer_look"
        const val KEY_TUCK = "timer_tuck"
        const val KEY_TUCK_AFTER = "timer_tuck_after_seconds"
        const val KEY_LOCK_POSITION = "timer_lock_position"
        const val KEY_THEME = "kid_theme"
        const val KEY_DRAG_FRACTION = "timer_pill_drag_fraction"
    }
}
