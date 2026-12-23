// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

enum class WidgetState { NORMAL, BONUS, ABOUT_TO_LOCK, LOCKED, UNLOCKED, NO_LIMIT, NO_DATA }

enum class WidgetSize { LARGE, TALL, ROW, SMALL }

enum class WidgetRowKind { ALERT, MESSAGE, APP_LIMIT, NEXT_LOCK, LATEST_MESSAGE, MOST_USED, DAILY_RESET, USAGE }

enum class WidgetRowIcon { LOCK, MESSAGE, APP, CLOCK }

enum class WidgetProgressColor { GOLD, GREEN, ORANGE, RED }

enum class WidgetTextKey {
    TIME_LEFT_TODAY,
    BONUS_TIME_LEFT,
    LOCKS_IN,
    NO_LIMIT,
    NO_DATA,
    UNLOCKED,
    UNLOCKED_UNTIL,
    PARENTS_UNLOCKED,
    LOCKED,
    ALMOST_OUT,
    BONUS_CHIP,
    USED_OF,
    USED_NO_LIMIT,
    SAVE_WORK_SUFFIX,
    FROM_PARENT_UNTIL,
    FROM_PARENT_UNTIL_USED_UP,
    LOCKS_WHEN_BONUS_ENDS,
    NEXT_LOCK_NAME,
    NEXT_LOCK,
    DAILY_LIMIT,
    DAILY_LIMIT_AT,
    DAILY_LIMIT_RESETS,
    UNLOCKS_AGAIN,
    UNLOCK_TIME,
    UNTIL,
    MESSAGE_ROW,
    APP_LIMIT,
    MOST_USED,
    MINUTES_LEFT,
    LOCKED_BY,
    LOCKED_GENERIC,
    DAILY_LIMIT_REACHED,
    YOUR_PARENTS,
    LEFT_TODAY_SHORT,
    MESSAGE_PARENTS,
    LUNA_CHAT
}

interface WidgetTexts {
    fun get(key: WidgetTextKey, vararg args: Any): String
}

data class WidgetRowSpec(
    val kind: WidgetRowKind,
    val icon: WidgetRowIcon,
    val text: String,
    val value: String?
)

data class WidgetContent(
    val state: WidgetState,
    val label: String,
    val timeText: String,
    val chipText: String,
    val progressPercent: Int?,
    val progressColor: WidgetProgressColor,
    val subText: String,
    val rows: List<WidgetRowSpec>,
    val unreadCount: Int,
    val showLuna: Boolean,
    val smallLine1: String,
    val smallLine2: String,
    val messageButtonText: String,
    val lunaButtonText: String
)

object HomeWidgetBuilder {
    const val ABOUT_TO_LOCK_SECONDS = 15 * 60
    const val TALL_HEIGHT_DP = 300
    const val MAX_ROWS = 3

    data class UnreadMessage(
        val sender: String,
        val body: String,
        val createdUtc: String?,
        val id: String? = null
    )

    data class MostUsedApp(val name: String, val usedTodaySeconds: Int)

    data class Input(
        val state: DeviceStateDto?,
        val result: LockEngineResult?,
        val now: Instant,
        val connected: Boolean = true,
        val unreadMessage: UnreadMessage? = null,
        val latestParentMessage: UnreadMessage? = null,
        val mostUsedApp: MostUsedApp? = null,
        val unreadCount: Int = 0,
        val texts: WidgetTexts,
        val timeFormat: (Instant) -> String? = { null }
    )

    fun selectSize(widthDp: Int, heightDp: Int): WidgetSize {
        if (widthDp <= 0 || heightDp <= 0) return WidgetSize.LARGE
        if (widthDp <= 220 && heightDp <= 220) return WidgetSize.SMALL
        if (heightDp < 180) return WidgetSize.ROW
        if (heightDp >= TALL_HEIGHT_DP) return WidgetSize.TALL
        return WidgetSize.LARGE
    }

    fun build(input: Input): WidgetContent {
        val texts = input.texts
        val state = input.state
        val result = input.result
        val now = input.now
        val messageButtonText = texts.get(WidgetTextKey.MESSAGE_PARENTS)
        val lunaButtonText = texts.get(WidgetTextKey.LUNA_CHAT)

        if (state == null && result == null) {
            return WidgetContent(
                state = WidgetState.NO_DATA,
                label = texts.get(WidgetTextKey.TIME_LEFT_TODAY),
                timeText = "--",
                chipText = texts.get(WidgetTextKey.NO_DATA),
                progressPercent = null,
                progressColor = WidgetProgressColor.GOLD,
                subText = "",
                rows = emptyList(),
                unreadCount = input.unreadCount,
                showLuna = false,
                smallLine1 = "",
                smallLine2 = "",
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        val daily = state?.dailyLimit
        val dailyEnabled = daily?.enabled == true && ((daily.todayMinutes ?: result?.limitMinutes ?: 0) > 0)
        val limitMinutes = daily?.todayMinutes ?: result?.limitMinutes ?: 0
        val limitSeconds = limitMinutes * 60
        val usedSeconds = daily?.usedTodaySeconds ?: 0
        val dailyRemaining = result?.limitRemainingSeconds ?: (limitSeconds - usedSeconds).coerceAtLeast(0)
        val dailyUsedUp = dailyEnabled && dailyRemaining <= 0
        val usedText = duration(usedSeconds)
        val limitText = duration(limitSeconds)
        val locked = result?.isLocked == true

        val bonus = ActiveBonus.fromState(state, now)
        val bonusUntil = result?.takeIf { !it.isLocked && it.activeOverride == LockOverrideKind.BONUS }
            ?.activeOverrideEndUtc?.takeIf { it.isAfter(now) }
            ?: bonus.untilUtc?.takeIf { it.isAfter(now) }
        val bonusActive = !locked && result?.activeOverride == LockOverrideKind.BONUS && bonusUntil != null
        val bonusMinutes = bonus.minutes
            ?: state?.bonusMinutes
            ?: state?.devicePinBonusMinutes
        val bonusStart = result?.activeOverrideStartUtc ?: bonus.startUtc
        val bonusTotalSeconds: Int? = when {
            bonusMinutes != null && bonusMinutes > 0 -> bonusMinutes * 60
            bonusStart != null && bonusUntil != null -> Duration.between(bonusStart, bonusUntil).seconds.toInt().coerceAtLeast(1)
            else -> null
        }
        val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
            ?: texts.get(WidgetTextKey.YOUR_PARENTS)
        val unreadRow = buildMessageRow(input)
        val latestParentRow = buildLatestParentRow(input)
        val appRow = buildAppLimitRow(state, texts)
        val nextRow = buildNextLockRow(result, input)
        val mostUsedRow = buildMostUsedRow(input)
        val dailyResetRow = buildDailyResetRow(state, now, input, texts)
        val lockedReason = lockedReasonText(result, state, texts)
        val unlockInstant = if (locked) {
            result?.endsUtc ?: TimeUtils.parseServerInstant(state?.deviceLockUntilUtc)
                ?: TimeUtils.parseServerInstant(state?.dailyLimit?.dayEndUtc)
        } else null
        val unlockText = unlockInstant?.let { formatInstant(input, it) }
        val showLuna = state?.lunaEnabled == true && !locked

        if (bonusActive && bonusUntil != null) {
            val leftSeconds = ceilSeconds(now, bonusUntil)
            val leftText = duration(leftSeconds)
            val progress = bonusTotalSeconds?.takeIf { it > 0 }
                ?.let { ((leftSeconds.toFloat() / it) * 100f).roundToInt().coerceIn(0, 100) }
            val untilText = formatInstant(input, bonusUntil)
            val sub = if (dailyUsedUp) {
                texts.get(WidgetTextKey.FROM_PARENT_UNTIL_USED_UP, parent, untilText)
            } else {
                texts.get(WidgetTextKey.FROM_PARENT_UNTIL, parent, untilText)
            }
            val alert = WidgetRowSpec(
                WidgetRowKind.ALERT,
                WidgetRowIcon.LOCK,
                texts.get(WidgetTextKey.LOCKS_WHEN_BONUS_ENDS),
                untilText
            )
            val rows = selectRows(
                listOfNotNull(alert, unreadRow, appRow, nextRow, latestParentRow, mostUsedRow, dailyResetRow)
            )
            return WidgetContent(
                state = WidgetState.BONUS,
                label = texts.get(WidgetTextKey.BONUS_TIME_LEFT),
                timeText = leftText,
                chipText = texts.get(WidgetTextKey.BONUS_CHIP, bonusMinutes ?: 0),
                progressPercent = progress,
                progressColor = WidgetProgressColor.GREEN,
                subText = sub,
                rows = rows,
                unreadCount = input.unreadCount,
                showLuna = showLuna,
                smallLine1 = texts.get(WidgetTextKey.LEFT_TODAY_SHORT),
                smallLine2 = texts.get(WidgetTextKey.UNTIL, untilText),
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        if (locked) {
            val progress = if (dailyEnabled && limitSeconds > 0) {
                ((usedSeconds.toFloat() / limitSeconds) * 100f).roundToInt().coerceIn(0, 100)
            } else null
            val alert = if (unlockText != null) {
                WidgetRowSpec(WidgetRowKind.ALERT, WidgetRowIcon.LOCK, texts.get(WidgetTextKey.UNLOCKS_AGAIN), unlockText)
            } else null
            val rows = selectRows(
                listOfNotNull(alert, unreadRow, appRow, nextRow, latestParentRow, mostUsedRow, dailyResetRow)
            )
            return WidgetContent(
                state = WidgetState.LOCKED,
                label = texts.get(WidgetTextKey.TIME_LEFT_TODAY),
                timeText = "0m",
                chipText = texts.get(WidgetTextKey.LOCKED),
                progressPercent = progress,
                progressColor = WidgetProgressColor.RED,
                subText = lockedReason,
                rows = rows,
                unreadCount = input.unreadCount,
                showLuna = false,
                smallLine1 = texts.get(WidgetTextKey.LOCKED),
                smallLine2 = unlockText ?: lockedReason,
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        val overrideEnd = result?.activeOverrideEndUtc
        val unlockActive = !locked && result?.activeOverride == LockOverrideKind.UNLOCK &&
            (overrideEnd == null || overrideEnd.isAfter(now))
        if (unlockActive) {
            val endText = overrideEnd?.let { formatInstant(input, it) }?.takeIf { it.isNotEmpty() }
            val progress = if (dailyEnabled && limitSeconds > 0) 100 else null
            val usedRow = if (dailyEnabled) {
                WidgetRowSpec(
                    WidgetRowKind.USAGE,
                    WidgetRowIcon.CLOCK,
                    texts.get(WidgetTextKey.USED_OF, usedText, limitText),
                    null
                )
            } else null
            val rows = selectRows(
                listOfNotNull(unreadRow, appRow, nextRow, usedRow, latestParentRow, mostUsedRow, dailyResetRow)
            )
            val unlockedTitle = texts.get(WidgetTextKey.UNLOCKED_UNTIL)
            return WidgetContent(
                state = WidgetState.UNLOCKED,
                label = unlockedTitle,
                timeText = endText ?: texts.get(WidgetTextKey.UNLOCKED),
                chipText = texts.get(WidgetTextKey.UNLOCKED),
                progressPercent = progress,
                progressColor = WidgetProgressColor.GREEN,
                subText = texts.get(WidgetTextKey.PARENTS_UNLOCKED),
                rows = rows,
                unreadCount = input.unreadCount,
                showLuna = showLuna,
                smallLine1 = unlockedTitle,
                smallLine2 = endText ?: texts.get(WidgetTextKey.UNLOCKED),
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        val untilLockSeconds = result?.timeUntilLockSeconds?.takeIf { it > 0 }
        val aboutToLock = untilLockSeconds != null && untilLockSeconds <= ABOUT_TO_LOCK_SECONDS
        if (aboutToLock && untilLockSeconds != null) {
            val leftText = DurationText.format(untilLockSeconds)
            val progress = if (dailyEnabled && limitSeconds > 0) {
                ((untilLockSeconds.toFloat() / limitSeconds) * 100f).roundToInt().coerceIn(0, 100)
            } else null
            val dailyKind = result?.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT
            val lockAt = if (dailyKind) {
                now.plusSeconds(untilLockSeconds.toLong())
            } else {
                result?.nextLockAtUtc ?: result?.nextScheduleLockUtc ?: now.plusSeconds(untilLockSeconds.toLong())
            }
            val lockAtText = formatInstant(input, lockAt)
            val scheduleName = result?.nextScheduleName?.takeIf { it.isNotBlank() }
            val alert = if (dailyKind) {
                WidgetRowSpec(
                    WidgetRowKind.ALERT,
                    WidgetRowIcon.LOCK,
                    texts.get(WidgetTextKey.DAILY_LIMIT),
                    texts.get(WidgetTextKey.DAILY_LIMIT_AT, lockAtText)
                )
            } else {
                val name = scheduleName
                WidgetRowSpec(
                    WidgetRowKind.ALERT,
                    WidgetRowIcon.LOCK,
                    if (name != null) texts.get(WidgetTextKey.NEXT_LOCK_NAME, name) else texts.get(WidgetTextKey.NEXT_LOCK),
                    lockAtText
                )
            }
            val sub = if (dailyEnabled) {
                texts.get(WidgetTextKey.USED_OF, usedText, limitText) + texts.get(WidgetTextKey.SAVE_WORK_SUFFIX)
            } else {
                alert.text
            }
            val rows = selectRows(
                listOfNotNull(
                    alert,
                    unreadRow,
                    appRow,
                    if (!dailyKind) null else nextRow,
                    latestParentRow,
                    mostUsedRow,
                    dailyResetRow
                )
            )
            return WidgetContent(
                state = WidgetState.ABOUT_TO_LOCK,
                label = texts.get(WidgetTextKey.LOCKS_IN),
                timeText = leftText,
                chipText = texts.get(WidgetTextKey.ALMOST_OUT),
                progressPercent = progress,
                progressColor = WidgetProgressColor.ORANGE,
                subText = sub,
                rows = rows,
                unreadCount = input.unreadCount,
                showLuna = showLuna,
                smallLine1 = texts.get(WidgetTextKey.LOCKS_IN),
                smallLine2 = leftText,
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        val leftSeconds: Int? = when {
            dailyEnabled -> dailyRemaining
            result?.hasPill == true && result.timeUntilLockSeconds != null -> result.timeUntilLockSeconds.coerceAtLeast(0)
            else -> null
        }
        if (leftSeconds == null) {
            val sub = if (usedSeconds > 0) texts.get(WidgetTextKey.USED_NO_LIMIT, usedText) else ""
            val rows = selectRows(
                listOfNotNull(unreadRow, appRow, nextRow, latestParentRow, mostUsedRow, dailyResetRow)
            )
            val small2 = smallNextLockText(input, result)
            return WidgetContent(
                state = WidgetState.NO_LIMIT,
                label = texts.get(WidgetTextKey.TIME_LEFT_TODAY),
                timeText = texts.get(WidgetTextKey.NO_LIMIT),
                chipText = texts.get(WidgetTextKey.UNLOCKED),
                progressPercent = null,
                progressColor = WidgetProgressColor.GOLD,
                subText = sub,
                rows = rows,
                unreadCount = input.unreadCount,
                showLuna = showLuna,
                smallLine1 = texts.get(WidgetTextKey.NO_LIMIT),
                smallLine2 = small2,
                messageButtonText = messageButtonText,
                lunaButtonText = lunaButtonText
            )
        }

        val progress = if (dailyEnabled && limitSeconds > 0) {
            ((usedSeconds.toFloat() / limitSeconds) * 100f).roundToInt().coerceIn(0, 100)
        } else null
        val sub = if (dailyEnabled) texts.get(WidgetTextKey.USED_OF, usedText, limitText) else ""
        val rows = selectRows(
            listOfNotNull(unreadRow, appRow, nextRow, latestParentRow, mostUsedRow, dailyResetRow)
        )
        return WidgetContent(
            state = WidgetState.NORMAL,
            label = texts.get(WidgetTextKey.TIME_LEFT_TODAY),
            timeText = duration(leftSeconds),
            chipText = texts.get(WidgetTextKey.UNLOCKED),
            progressPercent = progress,
            progressColor = WidgetProgressColor.GOLD,
            subText = sub,
            rows = rows,
            unreadCount = input.unreadCount,
            showLuna = showLuna,
            smallLine1 = texts.get(WidgetTextKey.LEFT_TODAY_SHORT),
            smallLine2 = smallNextLockText(input, result),
            messageButtonText = messageButtonText,
            lunaButtonText = lunaButtonText
        )
    }

    /**
     * Keeps the priority order, removes repeated information (same text/value, or a next-lock
     * row with the same time as the alert row) and returns at most three rows.
     */
    private fun selectRows(candidates: List<WidgetRowSpec>): List<WidgetRowSpec> {
        val out = mutableListOf<WidgetRowSpec>()
        val seen = mutableSetOf<String>()
        var alertValue: String? = null
        for (row in candidates) {
            if (row.text.isBlank() && row.value.isNullOrBlank()) continue
            val value = row.value?.trim().orEmpty()
            if (row.kind == WidgetRowKind.NEXT_LOCK && alertValue != null && value.isNotEmpty() && value == alertValue) {
                continue
            }
            val signature = "${row.text.trim().lowercase()}|${value.lowercase()}"
            if (!seen.add(signature)) continue
            if (row.kind == WidgetRowKind.ALERT) alertValue = value
            out.add(row)
            if (out.size >= MAX_ROWS) break
        }
        return out
    }

    private fun buildMessageRow(input: Input): WidgetRowSpec? {
        val message = input.unreadMessage ?: return null
        if (message.sender.isBlank() && message.body.isBlank()) return null
        val texts = input.texts
        val text = texts.get(WidgetTextKey.MESSAGE_ROW, message.sender, message.body)
        val value = TimeUtils.parseServerInstant(message.createdUtc)?.let { formatInstant(input, it) }
        return WidgetRowSpec(WidgetRowKind.MESSAGE, WidgetRowIcon.MESSAGE, text, value)
    }

    private fun buildLatestParentRow(input: Input): WidgetRowSpec? {
        val message = input.latestParentMessage ?: return null
        if (sameMessage(message, input.unreadMessage)) return null
        if (message.sender.isBlank() && message.body.isBlank()) return null
        val texts = input.texts
        val text = texts.get(WidgetTextKey.MESSAGE_ROW, message.sender, message.body)
        val value = TimeUtils.parseServerInstant(message.createdUtc)?.let { formatInstant(input, it) }
        return WidgetRowSpec(WidgetRowKind.LATEST_MESSAGE, WidgetRowIcon.MESSAGE, text, value)
    }

    private fun sameMessage(a: UnreadMessage, b: UnreadMessage?): Boolean {
        if (b == null) return false
        if (a.id != null && b.id != null) return a.id == b.id
        return a.sender == b.sender && a.body == b.body && a.createdUtc == b.createdUtc
    }

    private fun buildAppLimitRow(state: DeviceStateDto?, texts: WidgetTexts): WidgetRowSpec? {
        val usage = state?.appUsage.orEmpty()
            .filter { it.alwaysAllowed != true }
            .mapNotNull { item ->
                val limit = item.limitMinutes ?: return@mapNotNull null
                if (limit <= 0) return@mapNotNull null
                val used = item.usedTodaySeconds ?: 0
                val remaining = (limit * 60 - used).coerceAtLeast(0)
                if (remaining > ABOUT_TO_LOCK_SECONDS) return@mapNotNull null
                val name = item.displayName?.takeIf { it.isNotBlank() }
                    ?: item.identity?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                Triple(name, remaining, item.identity.orEmpty())
            }
            .sortedWith(compareBy({ it.second }, { it.first }))
        val best = usage.firstOrNull() ?: return null
        return WidgetRowSpec(
            WidgetRowKind.APP_LIMIT,
            WidgetRowIcon.APP,
            texts.get(WidgetTextKey.APP_LIMIT, best.first),
            texts.get(WidgetTextKey.MINUTES_LEFT, duration(best.second))
        )
    }

    private fun buildNextLockRow(result: LockEngineResult?, input: Input): WidgetRowSpec? {
        if (result == null) return null
        val lockAt = result.nextLockAtUtc ?: result.nextScheduleLockUtc ?: return null
        val name = result.nextScheduleName?.takeIf { it.isNotBlank() }
        val text = if (name != null) input.texts.get(WidgetTextKey.NEXT_LOCK_NAME, name)
        else input.texts.get(WidgetTextKey.NEXT_LOCK)
        return WidgetRowSpec(
            WidgetRowKind.NEXT_LOCK,
            WidgetRowIcon.CLOCK,
            text,
            formatInstant(input, lockAt)
        )
    }

    private fun buildMostUsedRow(input: Input): WidgetRowSpec? {
        val app = input.mostUsedApp ?: return null
        if (app.name.isBlank() || app.usedTodaySeconds <= 0) return null
        return WidgetRowSpec(
            WidgetRowKind.MOST_USED,
            WidgetRowIcon.APP,
            input.texts.get(WidgetTextKey.MOST_USED, app.name),
            duration(app.usedTodaySeconds)
        )
    }

    private fun buildDailyResetRow(
        state: DeviceStateDto?,
        now: Instant,
        input: Input,
        texts: WidgetTexts
    ): WidgetRowSpec? {
        val daily = state?.dailyLimit ?: return null
        if (daily.enabled != true) return null
        val dayEnd = TimeUtils.parseServerInstant(daily.dayEndUtc) ?: return null
        if (!dayEnd.isAfter(now)) return null
        return WidgetRowSpec(
            WidgetRowKind.DAILY_RESET,
            WidgetRowIcon.CLOCK,
            texts.get(WidgetTextKey.DAILY_LIMIT_RESETS),
            formatInstant(input, dayEnd)
        )
    }

    private fun smallNextLockText(input: Input, result: LockEngineResult?): String {
        if (result == null) return ""
        val lockAt = result.nextLockAtUtc ?: result.nextScheduleLockUtc ?: return ""
        val name = result.nextScheduleName?.takeIf { it.isNotBlank() }
        val time = formatInstant(input, lockAt)
        return if (name != null) "$name $time" else time
    }

    private fun lockedReasonText(result: LockEngineResult?, state: DeviceStateDto?, texts: WidgetTexts): String {
        return when (result?.reason) {
            LockEngineReason.SCHEDULE -> {
                val name = result.scheduleName?.takeIf { it.isNotBlank() }
                if (name != null) texts.get(WidgetTextKey.LOCKED_BY, name) else texts.get(WidgetTextKey.LOCKED_GENERIC)
            }
            LockEngineReason.DAILY_LIMIT -> texts.get(WidgetTextKey.DAILY_LIMIT_REACHED)
            LockEngineReason.LOCK_NOW -> {
                val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
                if (parent != null) texts.get(WidgetTextKey.LOCKED_BY, parent) else texts.get(WidgetTextKey.LOCKED_GENERIC)
            }
            else -> texts.get(WidgetTextKey.LOCKED_GENERIC)
        }
    }

    private fun formatInstant(input: Input, instant: Instant): String =
        input.timeFormat(instant) ?: ""

    private fun duration(seconds: Int): String {
        if (seconds >= 3600 && seconds % 3600 == 0) return "${seconds / 3600}h"
        return DurationText.format(seconds)
    }

    private fun ceilSeconds(from: Instant, to: Instant): Int {
        val millis = Duration.between(from, to).toMillis()
        return kotlin.math.ceil(millis / 1000.0).toInt().coerceAtLeast(0)
    }
}
