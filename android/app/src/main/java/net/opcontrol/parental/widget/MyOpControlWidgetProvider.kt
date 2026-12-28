// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import net.opcontrol.parental.MainActivity
import net.opcontrol.parental.R
import net.opcontrol.parental.core.AppUsageEntry
import net.opcontrol.parental.core.AppUsageVisibility
import net.opcontrol.parental.core.HomeWidgetBuilder
import net.opcontrol.parental.core.LunaEntrySource
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.PillLaunch
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.WidgetContent
import net.opcontrol.parental.core.WidgetProgressColor
import net.opcontrol.parental.core.WidgetRowKind
import net.opcontrol.parental.core.WidgetRowIcon
import net.opcontrol.parental.core.WidgetRowSpec
import net.opcontrol.parental.core.WidgetSize
import net.opcontrol.parental.core.WidgetSky
import net.opcontrol.parental.core.WidgetState
import net.opcontrol.parental.core.WidgetTextKey
import net.opcontrol.parental.core.WidgetTexts
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.LockedChatLauncher
import net.opcontrol.parental.service.LunaLauncher
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ConnectionState
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.AppLanguage
import net.opcontrol.parental.ui.MessageTexts
import java.time.Instant
import java.time.LocalTime
import java.util.Date

class MyOpControlWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        AppRepository.init(context.applicationContext)
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        AppRepository.init(context.applicationContext)
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    companion object {
        fun updateAll(context: Context) {
            try {
                val appContext = context.applicationContext
                if (TvMode.isTv(appContext)) return
                val manager = AppWidgetManager.getInstance(appContext) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(appContext, MyOpControlWidgetProvider::class.java))
                if (ids.isNotEmpty()) updateWidgets(appContext, manager, ids)
            } catch (_: Exception) {
            }
        }

        fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            try {
                val appContext = context.applicationContext
                if (TvMode.isTv(appContext)) return
                AppRepository.init(appContext)
                val now = Instant.now()
                val state = AppRepository.adjustedDeviceState(now) ?: AppRepository.deviceState.value
                val result = AppRepository.currentLockResult(now) ?: AppRepository.lockResult.value
                val prefs = TimerPrefs(appContext)
                val theme = prefs.effectiveTheme()
                val localized = AppLanguage.localizedContext(appContext, state?.language)
                val texts = AndroidWidgetTexts(localized)
                val timeFormat = DateFormat.getTimeFormat(localized)
                val thread = MessageRepository.thread.value
                val parentMessages = thread.filter {
                    MessageRules.isParentMessage(it) && it.deleted != true
                }
                val unread = parentMessages.filter { it.seenUtc == null }
                val latestUnread = unread.lastOrNull()
                val latestParent = parentMessages.lastOrNull()
                fun toWidgetMessage(message: net.opcontrol.parental.storage.ChildMessageDto?) =
                    message?.let {
                        HomeWidgetBuilder.UnreadMessage(
                            sender = MessageTexts.sender(localized, it),
                            body = MessageTexts.body(localized, it),
                            createdUtc = it.createdUtc,
                            id = it.id
                        )
                    }
                val unreadMessage = toWidgetMessage(latestUnread)
                val latestParentMessage = toWidgetMessage(latestParent)
                val mostUsed = mostUsedApp(appContext, localized, state)
                val connected = AppRepository.connection.value.state == ConnectionState.ONLINE
                val content = HomeWidgetBuilder.build(
                    HomeWidgetBuilder.Input(
                        state = state,
                        result = result,
                        now = now,
                        connected = connected,
                        unreadMessage = unreadMessage,
                        latestParentMessage = latestParentMessage,
                        mostUsedApp = mostUsed,
                        unreadCount = unread.size,
                        texts = texts,
                        timeFormat = { instant -> timeFormat.format(Date.from(instant)) }
                    )
                )
                ids.forEach { id ->
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val mapped = mapOf(
                                SizeF(166f, 166f) to buildViews(appContext, localized, theme, content, WidgetSize.SMALL, result?.isLocked == true),
                                SizeF(300f, 112f) to buildViews(appContext, localized, theme, content, WidgetSize.ROW, result?.isLocked == true),
                                SizeF(300f, 236f) to buildViews(appContext, localized, theme, content, WidgetSize.LARGE, result?.isLocked == true, 1),
                                SizeF(300f, 270f) to buildViews(appContext, localized, theme, content, WidgetSize.LARGE, result?.isLocked == true, 2),
                                SizeF(300f, 304f) to buildViews(appContext, localized, theme, content, WidgetSize.TALL, result?.isLocked == true, 3)
                            )
                            manager.updateAppWidget(id, RemoteViews(mapped))
                        } else {
                            val options = manager.getAppWidgetOptions(id)
                            val width = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
                            val height = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                            val size = HomeWidgetBuilder.selectSize(width, height)
                            manager.updateAppWidget(
                                id,
                                buildViews(appContext, localized, theme, content, size, result?.isLocked == true, WidgetSky.rowsFor(height))
                            )
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }

        private data class ThemeColors(
            val night: Boolean,
            val bgDrawable: Int,
            val rowDrawable: Int,
            val outlineDrawable: Int,
            val text: Int,
            val muted: Int,
            val time: Int,
            val track: Int,
            val lockIcon: Int,
            val messageIcon: Int,
            val appIcon: Int,
            val neutralChipDrawable: Int,
            val neutralChipText: Int
        )

        private fun themeColors(theme: String): ThemeColors {
            return if (theme.equals(LunaThemes.GRAY, ignoreCase = true)) {
                ThemeColors(
                    night = false,
                    bgDrawable = R.drawable.widget_bg_gray,
                    rowDrawable = R.drawable.widget_row_gray,
                    outlineDrawable = R.drawable.widget_btn_outline_gray,
                    text = 0xFF23273A.toInt(),
                    muted = 0xFF565C73.toInt(),
                    time = 0xFF23273A.toInt(),
                    track = 0xFFCFD3DC.toInt(),
                    lockIcon = 0xFFB5650A.toInt(),
                    messageIcon = 0xFFC23A6B.toInt(),
                    appIcon = 0xFF2F5BD3.toInt(),
                    neutralChipDrawable = R.drawable.widget_chip_neutral_gray,
                    neutralChipText = 0xFF23273A.toInt()
                )
            } else {
                ThemeColors(
                    night = true,
                    bgDrawable = R.drawable.widget_bg_night,
                    rowDrawable = R.drawable.widget_row_night,
                    outlineDrawable = R.drawable.widget_btn_outline_night,
                    text = 0xFFF4F1FF.toInt(),
                    muted = 0xFFC9C0F5.toInt(),
                    time = 0xFFFFF6C8.toInt(),
                    track = 0xFF2A2160.toInt(),
                    lockIcon = 0xFFFFB547.toInt(),
                    messageIcon = 0xFFFF8FB1.toInt(),
                    appIcon = 0xFF5BD3FF.toInt(),
                    neutralChipDrawable = R.drawable.widget_chip_neutral_night,
                    neutralChipText = 0xFFF4F1FF.toInt()
                )
            }
        }

        private fun buildViews(
            context: Context,
            localized: Context,
            themeKey: String,
            content: WidgetContent,
            size: WidgetSize,
            locked: Boolean,
            maxRows: Int = 1
        ): RemoteViews {
            val colors = themeColors(themeKey)
            return when (size) {
                WidgetSize.SMALL -> {
                    val views = RemoteViews(context.packageName, R.layout.widget_my_opcontrol_small)
                    populateSmall(views, localized, context, colors, content, locked)
                    views
                }
                WidgetSize.ROW -> {
                    val views = RemoteViews(context.packageName, R.layout.widget_my_opcontrol_row)
                    populateRow(views, localized, context, colors, content, locked)
                    views
                }
                WidgetSize.LARGE, WidgetSize.TALL -> {
                    val layout = if (content.showLuna) R.layout.widget_my_opcontrol_large
                    else R.layout.widget_my_opcontrol_large_solo
                    val views = RemoteViews(context.packageName, layout)
                    populateLarge(views, localized, context, colors, content, locked, maxRows)
                    views
                }
            }
        }

        private fun populateSmall(
            views: RemoteViews,
            localized: Context,
            appContext: Context,
            colors: ThemeColors,
            content: WidgetContent,
            locked: Boolean
        ) {
            views.setInt(R.id.widget_root, "setBackgroundResource", colors.bgDrawable)
            views.setTextViewText(R.id.widget_time_small, content.timeText)
            views.setTextColor(R.id.widget_time_small, colors.time)
            val lines = listOf(content.smallLine1, content.smallLine2).filter { it.isNotBlank() }
            views.setTextViewText(R.id.widget_sub_small, lines.joinToString("\n"))
            views.setTextColor(R.id.widget_sub_small, colors.muted)
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(appContext, 30))
        }

        private fun populateRow(
            views: RemoteViews,
            localized: Context,
            appContext: Context,
            colors: ThemeColors,
            content: WidgetContent,
            locked: Boolean
        ) {
            views.setInt(R.id.widget_root, "setBackgroundResource", colors.bgDrawable)
            views.setTextViewText(R.id.widget_label, content.label)
            views.setTextColor(R.id.widget_label, colors.muted)
            views.setTextViewText(R.id.widget_time, content.timeText)
            views.setTextColor(R.id.widget_time, colors.time)
            val sub = rowSubText(content)
            views.setTextViewText(R.id.widget_sub, sub)
            views.setTextColor(R.id.widget_sub, colors.muted)
            views.setTextColor(R.id.widget_message_badge, 0xFF15103A.toInt())
            updateBadge(views, R.id.widget_message_badge, content.unreadCount)
            views.setOnClickPendingIntent(R.id.widget_message_button, messageIntent(appContext, locked))
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(appContext, 30))
        }

        private fun rowSubText(content: WidgetContent): String {
            val first = content.rows.firstOrNull()
            return if (first != null) {
                val value = first.value
                if (!value.isNullOrBlank()) "${first.text} ${value}" else first.text
            } else {
                content.subText.ifBlank { content.smallLine2 }
            }
        }

        private fun populateLarge(
            views: RemoteViews,
            localized: Context,
            appContext: Context,
            colors: ThemeColors,
            content: WidgetContent,
            locked: Boolean,
            maxRows: Int
        ) {
            views.setInt(R.id.widget_root, "setBackgroundResource", colors.bgDrawable)
            views.setTextViewText(R.id.widget_label, content.label)
            views.setTextColor(R.id.widget_label, colors.muted)
            views.setTextViewText(R.id.widget_time, content.timeText)
            views.setTextColor(R.id.widget_time, colors.time)
            views.setImageViewResource(
                R.id.widget_sky,
                when (WidgetSky.forHour(LocalTime.now().hour)) {
                    WidgetSky.MORNING -> R.drawable.widget_sky_morning
                    WidgetSky.DAY -> R.drawable.widget_sky_day
                    WidgetSky.EVENING -> R.drawable.widget_sky_evening
                    WidgetSky.NIGHT -> R.drawable.widget_sky_night
                }
            )
            views.setTextViewText(R.id.widget_chip, content.chipText)
            val chip = chipStyle(content, colors)
            views.setInt(R.id.widget_chip, "setBackgroundResource", chip.first)
            views.setTextColor(R.id.widget_chip, chip.second)
            views.setTextViewText(R.id.widget_sub, content.subText)
            views.setTextColor(R.id.widget_sub, colors.muted)

            val progress = content.progressPercent
            if (progress != null) {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setProgressBar(R.id.widget_progress, 100, progress, false)
                applyProgressTint(views, colors, content.progressColor)
            } else {
                // Keep the space so the text beside it stays on the right.
                views.setViewVisibility(R.id.widget_progress, View.INVISIBLE)
            }

            populateRow(views, 1, content.rows.getOrNull(0), colors)
            populateRow(views, 2, if (maxRows >= 2) content.rows.getOrNull(1) else null, colors)
            populateRow(views, 3, if (maxRows >= 3) content.rows.getOrNull(2) else null, colors)

            views.setTextViewText(R.id.widget_message_text_button, content.messageButtonText)
            views.setTextColor(R.id.widget_message_text_button, 0xFF15103A.toInt())
            updateBadge(views, R.id.widget_message_badge, content.unreadCount)
            views.setTextColor(R.id.widget_message_badge, 0xFF15103A.toInt())
            val messagePending = messageIntent(appContext, locked)
            views.setOnClickPendingIntent(R.id.widget_message_button, messagePending)
            views.setOnClickPendingIntent(R.id.widget_message_text_button, messagePending)
            if (content.showLuna) {
                views.setTextViewText(R.id.widget_luna_button, content.lunaButtonText)
                views.setTextColor(R.id.widget_luna_button, colors.text)
                views.setInt(R.id.widget_luna_button, "setBackgroundResource", colors.outlineDrawable)
                views.setOnClickPendingIntent(
                    R.id.widget_luna_button,
                    activityIntent(
                        appContext,
                        LunaLauncher.intent(appContext, LunaEntrySource.MY_OPCONTROL),
                        43
                    )
                )
            }
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(appContext, 30))
        }

        private fun populateRow(views: RemoteViews, index: Int, row: WidgetRowSpec?, colors: ThemeColors) {
            val rowId = when (index) {
                1 -> R.id.widget_row1
                2 -> R.id.widget_row2
                else -> R.id.widget_row3
            }
            if (row == null) {
                views.setViewVisibility(rowId, View.GONE)
                return
            }
            views.setViewVisibility(rowId, View.VISIBLE)
            views.setInt(rowId, "setBackgroundResource", colors.rowDrawable)
            val iconId = when (index) {
                1 -> R.id.widget_row1_icon
                2 -> R.id.widget_row2_icon
                else -> R.id.widget_row3_icon
            }
            val textId = when (index) {
                1 -> R.id.widget_row1_text
                2 -> R.id.widget_row2_text
                else -> R.id.widget_row3_text
            }
            val valueId = when (index) {
                1 -> R.id.widget_row1_value
                2 -> R.id.widget_row2_value
                else -> R.id.widget_row3_value
            }
            val iconRes = when (row.icon) {
                WidgetRowIcon.LOCK -> R.drawable.ic_widget_lock
                WidgetRowIcon.MESSAGE -> R.drawable.ic_widget_message
                WidgetRowIcon.APP, WidgetRowIcon.CLOCK -> R.drawable.ic_widget_clock
            }
            views.setImageViewResource(iconId, iconRes)
            views.setInt(iconId, "setColorFilter", rowIconColor(row, colors))
            views.setTextViewText(textId, row.text)
            views.setTextColor(textId, colors.text)
            views.setTextViewText(valueId, row.value.orEmpty())
            views.setTextColor(valueId, colors.muted)
        }

        private fun rowIconColor(row: WidgetRowSpec, colors: ThemeColors): Int = when (row.kind) {
            WidgetRowKind.MESSAGE, WidgetRowKind.LATEST_MESSAGE -> colors.messageIcon
            WidgetRowKind.APP_LIMIT, WidgetRowKind.MOST_USED, WidgetRowKind.DAILY_RESET, WidgetRowKind.USAGE -> colors.appIcon
            WidgetRowKind.NEXT_LOCK, WidgetRowKind.ALERT -> colors.lockIcon
        }

        private fun chipStyle(content: WidgetContent, colors: ThemeColors): Pair<Int, Int> {
            return when (content.state) {
                WidgetState.NORMAL, WidgetState.BONUS, WidgetState.UNLOCKED, WidgetState.NO_LIMIT ->
                    wrapChip(R.drawable.widget_chip_green, 0xFF15103A.toInt(), colors)
                WidgetState.ABOUT_TO_LOCK ->
                    wrapChip(R.drawable.widget_chip_orange, 0xFF15103A.toInt(), colors)
                WidgetState.LOCKED ->
                    wrapChip(R.drawable.widget_chip_red, 0xFF15103A.toInt(), colors)
                WidgetState.NO_DATA ->
                    wrapChip(colors.neutralChipDrawable, colors.neutralChipText, colors)
            }
        }

        private fun wrapChip(drawable: Int, textColor: Int, colors: ThemeColors): Pair<Int, Int> {
            if (colors.night) return drawable to textColor
            return when (drawable) {
                R.drawable.widget_chip_green -> R.drawable.widget_chip_green to 0xFF15103A.toInt()
                R.drawable.widget_chip_orange -> R.drawable.widget_chip_orange to 0xFF15103A.toInt()
                R.drawable.widget_chip_red -> R.drawable.widget_chip_red to 0xFF15103A.toInt()
                else -> colors.neutralChipDrawable to colors.neutralChipText
            }
        }

        private fun applyProgressTint(views: RemoteViews, colors: ThemeColors, color: WidgetProgressColor) {
            val tint = when (color) {
                WidgetProgressColor.GOLD -> if (colors.night) 0xFFF6DC7E.toInt() else 0xFFB5650A.toInt()
                WidgetProgressColor.GREEN -> if (colors.night) 0xFF3DDC97.toInt() else 0xFF14845A.toInt()
                WidgetProgressColor.ORANGE -> if (colors.night) 0xFFFFB547.toInt() else 0xFFB5650A.toInt()
                WidgetProgressColor.RED -> if (colors.night) 0xFFFF8F80.toInt() else 0xFFB3261E.toInt()
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    views.setColorStateList(R.id.widget_progress, "setProgressTintList", ColorStateList.valueOf(tint))
                    views.setColorStateList(R.id.widget_progress, "setProgressBackgroundTintList", ColorStateList.valueOf(colors.track))
                }
            } catch (_: Exception) {
            }
        }

        private fun updateBadge(views: RemoteViews, badgeId: Int, unread: Int) {
            if (unread > 0) {
                views.setViewVisibility(badgeId, View.VISIBLE)
                views.setTextViewText(badgeId, if (unread > 99) "99+" else unread.toString())
            } else {
                views.setViewVisibility(badgeId, View.GONE)
            }
        }

        private fun mostUsedApp(
            context: Context,
            localized: Context,
            state: net.opcontrol.parental.storage.DeviceStateDto?
        ): HomeWidgetBuilder.MostUsedApp? {
            val usage = state?.appUsage.orEmpty()
            if (usage.isEmpty()) return null
            val rules = state?.appRules.orEmpty()
            val pm = localized.packageManager
            val launcherPackages = try {
                pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY
                ).mapNotNull { it.activityInfo?.packageName }.toSet()
            } catch (_: Exception) {
                emptySet()
            }
            val ruleLabels = rules.mapNotNull { rule ->
                rule.appIdentity?.takeIf { it.isNotBlank() }?.let { it to (rule.displayName ?: "") }
            }.toMap()
            val entries = usage.map {
                AppUsageEntry(
                    identity = it.identity.orEmpty(),
                    displayName = it.displayName,
                    usedTodaySeconds = it.usedTodaySeconds ?: 0,
                    limitMinutes = it.limitMinutes,
                    alwaysAllowed = it.alwaysAllowed == true
                )
            }
            val visible = AppUsageVisibility.visibleUsages(
                entries = entries,
                launcherPackages = launcherPackages,
                ownPackage = context.packageName,
                ruleLabels = ruleLabels
            ) { pkg ->
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                }
            }
            val best = visible.filter { it.usedTodaySeconds > 0 }
                .maxByOrNull { it.usedTodaySeconds }
                ?: return null
            val name = best.displayName?.takeIf { it.isNotBlank() }
                ?: best.identity.removePrefix("android:").ifBlank { best.identity }
            return HomeWidgetBuilder.MostUsedApp(name, best.usedTodaySeconds)
        }

        private fun openAppIntent(context: Context, requestCode: Int): PendingIntent {
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun messageIntent(context: Context, locked: Boolean): PendingIntent {
            if (locked) {
                val launch = LockedChatLauncher.intent(context, null)
                return PendingIntent.getActivity(
                    context,
                    45,
                    launch,
                    PillLaunch.pendingIntentFlags()
                )
            }
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ConnectionService.EXTRA_TAB, "messages")
            }
            return PendingIntent.getActivity(
                context,
                31,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun activityIntent(context: Context, intent: Intent, requestCode: Int): PendingIntent =
            PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PillLaunch.pendingIntentFlags()
            )
    }
}

private class AndroidWidgetTexts(private val context: Context) : WidgetTexts {
    override fun get(key: WidgetTextKey, vararg args: Any): String {
        val resId = when (key) {
            WidgetTextKey.TIME_LEFT_TODAY -> R.string.widget_label
            WidgetTextKey.BONUS_TIME_LEFT -> R.string.widget_label_bonus
            WidgetTextKey.LOCKS_IN -> R.string.widget_locks_in
            WidgetTextKey.NO_LIMIT -> R.string.kid_no_limit
            WidgetTextKey.NO_DATA -> R.string.widget_chip_no_data
            WidgetTextKey.UNLOCKED -> R.string.widget_chip_unlocked
            WidgetTextKey.UNLOCKED_UNTIL -> R.string.widget_unlocked_until
            WidgetTextKey.PARENTS_UNLOCKED -> R.string.widget_parents_unlocked
            WidgetTextKey.LOCKED -> R.string.widget_chip_locked
            WidgetTextKey.ALMOST_OUT -> R.string.widget_chip_almost_out
            WidgetTextKey.BONUS_CHIP -> R.string.widget_chip_bonus
            WidgetTextKey.USED_OF -> R.string.widget_used_of
            WidgetTextKey.USED_NO_LIMIT -> R.string.widget_used_no_limit
            WidgetTextKey.SAVE_WORK_SUFFIX -> R.string.widget_save_work
            WidgetTextKey.FROM_PARENT_UNTIL -> R.string.widget_from_parent_until
            WidgetTextKey.FROM_PARENT_UNTIL_USED_UP -> R.string.widget_from_parent_until_used_up
            WidgetTextKey.LOCKS_WHEN_BONUS_ENDS -> R.string.widget_locks_when_bonus_ends
            WidgetTextKey.NEXT_LOCK_NAME -> R.string.widget_next_lock_name
            WidgetTextKey.NEXT_LOCK -> R.string.widget_next_lock
            WidgetTextKey.DAILY_LIMIT -> R.string.widget_daily_limit
            WidgetTextKey.DAILY_LIMIT_AT -> R.string.widget_daily_limit_at
            WidgetTextKey.DAILY_LIMIT_RESETS -> R.string.widget_daily_limit_resets
            WidgetTextKey.UNLOCKS_AGAIN -> R.string.widget_unlocks_again
            WidgetTextKey.UNLOCK_TIME -> R.string.widget_unlock_time
            WidgetTextKey.UNTIL -> R.string.widget_until
            WidgetTextKey.MESSAGE_ROW -> R.string.widget_message_row
            WidgetTextKey.APP_LIMIT -> R.string.widget_app_limit
            WidgetTextKey.MOST_USED -> R.string.widget_most_used
            WidgetTextKey.MINUTES_LEFT -> R.string.widget_minutes_left
            WidgetTextKey.LOCKED_BY -> R.string.widget_locked_by
            WidgetTextKey.LOCKED_GENERIC -> R.string.widget_locked
            WidgetTextKey.DAILY_LIMIT_REACHED -> R.string.widget_daily_limit_reached
            WidgetTextKey.YOUR_PARENTS -> R.string.widget_your_parents
            WidgetTextKey.LEFT_TODAY_SHORT -> R.string.widget_left_today_short
            WidgetTextKey.MESSAGE_PARENTS -> R.string.widget_message_parents
            WidgetTextKey.LUNA_CHAT -> R.string.widget_luna_chat
        }
        return try {
            if (args.isEmpty()) context.getString(resId)
            else context.getString(resId, *args)
        } catch (_: Exception) {
            ""
        }
    }
}
