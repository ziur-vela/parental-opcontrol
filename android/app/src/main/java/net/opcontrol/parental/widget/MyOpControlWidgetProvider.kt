// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.widget.RemoteViews
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.service.TimerPresentationBuilder
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.AppLanguage

class MyOpControlWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        AppRepository.init(context.applicationContext)
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun updateAll(context: Context) {
            try {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(appContext, MyOpControlWidgetProvider::class.java))
                if (ids.isNotEmpty()) updateWidgets(appContext, manager, ids)
            } catch (_: Exception) {
            }
        }

        fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            try {
                val appContext = context.applicationContext
                AppRepository.init(appContext)
                val state = AppRepository.deviceState.value
                val result = AppRepository.currentLockResult()
                val prefs = TimerPrefs(appContext)
                val localized = AppLanguage.localizedContext(appContext, state?.language)
                val content = TimerPresentationBuilder.build(localized, state, result, prefs)
                val palette = LunaThemes.from(content.theme)
                val views = RemoteViews(appContext.packageName, R.layout.widget_my_opcontrol)
                views.setTextViewText(R.id.widget_label, content.timeLeftLabel)
                views.setTextViewText(R.id.widget_time, content.timeLeftText)
                views.setTextViewText(R.id.widget_next, content.nextLockText)
                views.setTextColor(R.id.widget_time, if (palette.key == LunaThemes.GRAY) palette.text else palette.accent)
                views.setTextColor(R.id.widget_label, palette.muted)
                views.setTextColor(R.id.widget_next, palette.muted)
                views.setInt(R.id.widget_root, "setBackgroundColor", palette.bg)
                val progress = content.progressPercent
                if (progress != null) {
                    views.setViewVisibility(R.id.widget_progress, android.view.View.VISIBLE)
                    views.setProgressBar(R.id.widget_progress, 100, progress, false)
                    val tint = if (palette.key == LunaThemes.GRAY) palette.success else palette.accent
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        try {
                            views.setColorStateList(R.id.widget_progress, "setProgressTintList", ColorStateList.valueOf(tint))
                        } catch (_: Exception) {
                        }
                    }
                } else {
                    views.setViewVisibility(R.id.widget_progress, android.view.View.GONE)
                }
                val launch = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pending = PendingIntent.getActivity(appContext, 30, launch, flags)
                views.setOnClickPendingIntent(R.id.widget_root, pending)
                ids.forEach { id -> manager.updateAppWidget(id, views) }
            } catch (_: Exception) {
            }
        }
    }
}
