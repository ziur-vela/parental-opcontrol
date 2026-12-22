// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppBlockReason
import net.opcontrol.parental.core.AppBlockRules
import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.storage.AppDailyUsageDto
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ItemBonusDto
import net.opcontrol.parental.storage.ScheduleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class AppBlockRulesTest {
    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-12-22T14:00:00Z")

    private fun state(
        rules: List<AppRuleDto> = emptyList(),
        usage: List<AppDailyUsageDto> = emptyList(),
        bonuses: List<ItemBonusDto> = emptyList(),
        schedules: List<ScheduleDto> = emptyList()
    ) = DeviceStateDto(
        childId = UUID.randomUUID().toString(),
        childName = "Emma",
        appRules = rules,
        appUsage = usage,
        itemBonuses = bonuses,
        schedules = schedules
    )

    private fun rule(
        identity: String,
        blocked: Boolean = true,
        mode: Int? = 0,
        scheduleId: String? = null,
        limit: Int? = null,
        alwaysAllowed: Boolean? = null
    ) = AppRuleDto(
        id = UUID.randomUUID().toString(),
        appIdentity = identity,
        displayName = identity,
        isBlocked = blocked,
        mode = mode,
        scheduleId = scheduleId,
        dailyLimitMinutes = limit,
        alwaysAllowed = alwaysAllowed
    )

    @Test
    fun android_identity_is_android_colon_package() {
        assertEquals("android:com.example.game", AppIdentity.forPackage("com.example.game"))
        assertEquals("android:com.example.game", AppIdentity.forPackage("android:com.example.game"))
        assertEquals("com.example.game", AppIdentity.packageOf("android:com.example.game"))
        assertEquals("", AppIdentity.forPackage(""))
    }

    @Test
    fun always_blocked_rule_blocks_android_package() {
        val state = state(rules = listOf(rule("android:com.example.game")))
        val decision = AppBlockRules.evaluate(state, "com.example.game", now, utc)
        assertTrue(decision.blocked)
        assertEquals(AppBlockReason.RULE, decision.reason)
        assertFalse(AppBlockRules.evaluate(state, "com.example.other", now, utc).blocked)
    }

    @Test
    fun always_allowed_rule_wins_over_block_rule() {
        val state = state(
            rules = listOf(
                rule("android:com.example.school", alwaysAllowed = true),
                rule("android:com.example.school", blocked = true)
            )
        )
        assertFalse(AppBlockRules.evaluate(state, "com.example.school", now, utc).blocked)
    }

    @Test
    fun app_item_bonus_bypasses_block_and_limit() {
        val state = state(
            rules = listOf(rule("android:com.example.game", limit = 30)),
            usage = listOf(AppDailyUsageDto("android:com.example.game", 30 * 60, 30, false)),
            bonuses = listOf(ItemBonusDto("app", "android:com.example.game", "2026-12-22T15:00:00Z", 15))
        )
        assertFalse(AppBlockRules.evaluate(state, "com.example.game", now, utc).blocked)
    }

    @Test
    fun expired_item_bonus_does_not_bypass_limit() {
        val state = state(
            rules = listOf(rule("android:com.example.game", limit = 30)),
            usage = listOf(AppDailyUsageDto("android:com.example.game", 30 * 60, 30, false)),
            bonuses = listOf(ItemBonusDto("app", "android:com.example.game", "2026-12-22T13:00:00Z", 15))
        )
        val decision = AppBlockRules.evaluate(state, "com.example.game", now, utc)
        assertTrue(decision.blocked)
        assertEquals(AppBlockReason.TIME_LIMIT, decision.reason)
    }

    @Test
    fun per_app_daily_limit_blocks_when_usage_reaches_limit() {
        val state = state(
            rules = listOf(rule("android:com.example.game", blocked = false, limit = 60)),
            usage = listOf(AppDailyUsageDto("android:com.example.game", 59 * 60, 60, false))
        )
        assertFalse(AppBlockRules.evaluate(state, "com.example.game", now, utc).blocked)
        val reached = state(usage = listOf(AppDailyUsageDto("android:com.example.game", 60 * 60, 60, false)))
        val decision = AppBlockRules.evaluate(reached, "com.example.game", now, utc)
        assertTrue(decision.blocked)
        assertEquals(AppBlockReason.TIME_LIMIT, decision.reason)
    }

    @Test
    fun rule_limit_minutes_are_used_when_usage_entry_has_no_limit() {
        val state = state(
            rules = listOf(rule("android:com.example.game", blocked = false, limit = 15)),
            usage = listOf(AppDailyUsageDto("android:com.example.game", 15 * 60, null, false))
        )
        assertEquals(AppBlockReason.TIME_LIMIT, AppBlockRules.evaluate(state, "com.example.game", now, utc).reason)
    }

    @Test
    fun scheduled_rule_blocks_only_inside_the_window() {
        val scheduleId = UUID.randomUUID().toString()
        // 2026-12-22 is a Tuesday (dotnet day index 2), window 13:00-15:00 UTC.
        val schedule = ScheduleDto(scheduleId, "Homework", 1 shl 2, 13 * 60, 15 * 60, true)
        val state = state(
            schedules = listOf(schedule),
            rules = listOf(rule("android:com.example.game", mode = 1, scheduleId = scheduleId))
        )
        val inside = AppBlockRules.evaluate(state, "com.example.game", now, utc)
        assertTrue(inside.blocked)
        assertEquals("Homework", inside.scheduleName)
        assertFalse(AppBlockRules.evaluate(state, "com.example.game", Instant.parse("2026-12-22T16:00:00Z"), utc).blocked)
    }

    @Test
    fun never_blocked_predicate_wins_even_with_block_and_limit_rules() {
        val state = state(
            rules = listOf(rule("android:com.android.dialer", limit = 1)),
            usage = listOf(AppDailyUsageDto("android:com.android.dialer", 3600, 1, false))
        )
        val decision = AppBlockRules.evaluate(state, "com.android.dialer", now, utc) { true }
        assertFalse(decision.blocked)
    }

    @Test
    fun path_rules_do_not_match_android_packages() {
        val state = state(rules = listOf(rule("path:c:\\games\\game.exe")))
        assertFalse(AppBlockRules.evaluate(state, "com.example.game", now, utc).blocked)
    }
}
