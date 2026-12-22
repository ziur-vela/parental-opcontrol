// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ItemBonusDto
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

enum class AppBlockReason {
    RULE,
    TIME_LIMIT
}

data class AppBlockDecision(
    val blocked: Boolean,
    val reason: AppBlockReason? = null,
    val scheduleName: String? = null
) {
    companion object {
        val ALLOWED = AppBlockDecision(false)
        fun blocked(reason: AppBlockReason, scheduleName: String? = null) = AppBlockDecision(true, reason, scheduleName)
    }
}

/** Local port of PolicyRules.IsAppBlocked for Android package identities. */
object AppBlockRules {
    fun evaluate(
        state: DeviceStateDto?,
        packageName: String?,
        nowUtc: Instant,
        zone: ZoneId,
        neverBlocked: (String) -> Boolean = { false }
    ): AppBlockDecision {
        if (state == null) return AppBlockDecision.ALLOWED
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return AppBlockDecision.ALLOWED
        if (neverBlocked(pkg)) return AppBlockDecision.ALLOWED
        val identity = AppIdentity.forPackage(pkg)
        if (identity.isEmpty()) return AppBlockDecision.ALLOWED

        val rules = state.appRules.orEmpty()
        if (rules.any { it.alwaysAllowed == true && PolicyRules.matchesApp(it.appIdentity, identity) })
            return AppBlockDecision.ALLOWED

        if (hasAppBonus(state.itemBonuses.orEmpty(), identity, nowUtc))
            return AppBlockDecision.ALLOWED

        if (isLimitExceeded(state, identity)) {
            return AppBlockDecision.blocked(AppBlockReason.TIME_LIMIT)
        }

        for (rule in rules) {
            if (rule.isBlocked != true) continue
            if (!PolicyRules.matchesApp(rule.appIdentity, identity)) continue
            if (rule.mode != MODE_SCHEDULED) {
                return AppBlockDecision.blocked(AppBlockReason.RULE)
            }
            if (isScheduleActive(state, rule.scheduleId, zone, nowUtc)) {
                val schedule = state.schedules.orEmpty().firstOrNull { it.id.equals(rule.scheduleId, ignoreCase = true) }
                return AppBlockDecision.blocked(AppBlockReason.RULE, schedule?.name?.takeIf { it.isNotBlank() })
            }
        }
        return AppBlockDecision.ALLOWED
    }

    fun isLimitExceeded(state: DeviceStateDto?, identity: String): Boolean {
        val normalized = identity.trim().lowercase(Locale.ROOT)
        val usage = state?.appUsage.orEmpty().firstOrNull {
            (it.identity ?: "").trim().equals(normalized, ignoreCase = true)
        }
        val rule = state?.appRules.orEmpty().firstOrNull { PolicyRules.matchesApp(it.appIdentity, normalized) }
        val limit = usage?.limitMinutes ?: rule?.dailyLimitMinutes ?: 0
        if (limit <= 0) return false
        val used = usage?.usedTodaySeconds ?: 0
        return used >= limit * 60
    }

    fun isScheduleActive(state: DeviceStateDto, scheduleId: String?, zone: ZoneId, nowUtc: Instant): Boolean {
        if (scheduleId.isNullOrBlank()) return false
        val schedules = state.schedules.orEmpty()
        val schedule = schedules.firstOrNull { it.id.equals(scheduleId, ignoreCase = true) && it.isEnabled == true } ?: return false
        val active = LockRules.activeSchedule(listOf(schedule), zone, nowUtc)
        return active != null
    }

    private fun hasAppBonus(bonuses: List<ItemBonusDto>, identity: String, nowUtc: Instant): Boolean {
        return bonuses.any { bonus ->
            (bonus.ruleType ?: "").equals("app", ignoreCase = true) &&
                (TimeUtils.parseServerInstant(bonus.untilUtc)?.isAfter(nowUtc) == true) &&
                PolicyRules.matchesApp(bonus.identity, identity)
        }
    }

    private const val MODE_SCHEDULED = 1
}
