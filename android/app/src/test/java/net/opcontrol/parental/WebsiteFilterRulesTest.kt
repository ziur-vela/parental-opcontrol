// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.WebsiteFilterRules
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ItemBonusDto
import net.opcontrol.parental.storage.ScheduleDto
import net.opcontrol.parental.storage.WebsiteRuleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class WebsiteFilterRulesTest {
    private val now = Instant.parse("2026-10-18T12:00:00Z")
    private val utc = ZoneOffset.UTC

    private fun site(domain: String, blocked: Boolean, mode: Int = 0, scheduleId: String? = null) =
        WebsiteRuleDto(
            id = UUID.randomUUID().toString(),
            domain = domain,
            isBlocked = blocked,
            mode = mode,
            scheduleId = scheduleId,
            updatedUtc = now.toString()
        )

    private fun state(
        sites: List<WebsiteRuleDto> = emptyList(),
        bonuses: List<ItemBonusDto> = emptyList(),
        schedules: List<ScheduleDto> = emptyList()
    ) = DeviceStateDto(
        childId = UUID.randomUUID().toString(),
        childName = "Emma",
        manualLock = false,
        schedules = schedules,
        websiteRules = sites,
        appRules = emptyList(),
        itemBonuses = bonuses,
        categories = emptyList(),
        serverUtc = now.toString()
    )

    private fun reason(
        state: DeviceStateDto?,
        name: String,
        time: Instant = now,
        serverHost: String? = null,
        category: ((String) -> String?)? = null
    ) = WebsiteFilterRules.blockReason(state, name, utc, time, category, serverHost)

    @Test
    fun site_rule_blocks_subdomains_and_allow_rule_wins() {
        val s = state(listOf(site("youtube.com", true), site("classroom.google.com", false)))
        assertEquals("rule:always", reason(s, "www.youtube.com"))
        assertEquals("rule:always", reason(s, "m.youtube.com"))
        assertNull(reason(s, "classroom.google.com"))
        assertNull(reason(s, "example.com"))
    }

    @Test
    fun allow_rule_overrides_categories() {
        val s = state(listOf(site("example.com", false)))
        assertNull(reason(s, "example.com") { "social" })
        assertEquals("category:social", reason(s, "instagram.com") { "social" })
    }

    @Test
    fun scheduled_site_rule_only_applies_inside_window() {
        val scheduleId = UUID.randomUUID().toString()
        val schedule = ScheduleDto(scheduleId, "Homework", 0x7F, 16 * 60, 18 * 60, true)
        val s = state(listOf(site("discord.com", true, 1, scheduleId)), schedules = listOf(schedule))
        assertEquals(
            "rule:schedule:Homework",
            reason(s, "discord.com", Instant.parse("2026-10-18T17:00:00Z"))
        )
        assertNull(reason(s, "discord.com", Instant.parse("2026-10-18T12:00:00Z")))
    }

    @Test
    fun scheduled_rule_with_missing_or_disabled_schedule_does_not_block() {
        val missing = UUID.randomUUID().toString()
        val disabledId = UUID.randomUUID().toString()
        val disabled = ScheduleDto(disabledId, "Night", 0x7F, 0, 1380, false)
        val s = state(
            listOf(site("discord.com", true, 1, missing), site("reddit.com", true, 1, disabledId)),
            schedules = listOf(disabled)
        )
        assertNull(reason(s, "discord.com"))
        assertNull(reason(s, "reddit.com"))
    }

    @Test
    fun item_bonus_allows_one_site_until_expiry() {
        val s = state(
            listOf(site("youtube.com", true)),
            bonuses = listOf(ItemBonusDto("site", "youtube.com", now.plusSeconds(900).toString(), 15))
        )
        assertNull(reason(s, "www.youtube.com", now.plusSeconds(300)))
        assertEquals("rule:always", reason(s, "www.youtube.com", now.plusSeconds(960)))
    }

    @Test
    fun app_bonus_does_not_unlock_a_site() {
        val s = state(
            listOf(site("youtube.com", true)),
            bonuses = listOf(ItemBonusDto("app", "youtube.com", now.plusSeconds(900).toString(), 15))
        )
        assertEquals("rule:always", reason(s, "youtube.com", now.plusSeconds(60)))
    }

    @Test
    fun doh_endpoints_are_blocked_and_canary_is_identified() {
        assertTrue(WebsiteFilterRules.isDohDomain("dns.google"))
        assertTrue(WebsiteFilterRules.isDohDomain("dns.google.com"))
        assertTrue(WebsiteFilterRules.isDohDomain("something.cloudflare-dns.com"))
        assertFalse(WebsiteFilterRules.isDohDomain("example.com"))
        assertEquals("doh", reason(null, "dns.google"))
        assertEquals("doh", reason(state(), "mozilla.cloudflare-dns.com"))
        assertTrue(WebsiteFilterRules.isCanary("use-application-dns.net"))
        assertTrue(WebsiteFilterRules.isCanary("use-application-dns.net."))
        assertFalse(WebsiteFilterRules.isCanary("example.com"))
        // An allow rule or item bonus cannot bypass the DoH block.
        val s = state(
            listOf(site("dns.google", false)),
            bonuses = listOf(ItemBonusDto("site", "dns.google", now.plusSeconds(900).toString(), 15))
        )
        assertEquals("doh", reason(s, "dns.google"))
    }

    @Test
    fun opcontrol_and_background_domains_are_always_allowed() {
        val s = state(
            listOf(site("opcontrol.net", true), site("tailscale.com", true)),
        )
        assertNull(reason(s, "parental.opcontrol.net") { "social" })
        assertNull(reason(s, "luna.opcontrol.net") { "ai" })
        assertNull(reason(s, "login.tailscale.com") { "social" })
        assertNull(reason(s, "dns.malicious-example.opcontrol.net") { "social" })
    }

    @Test
    fun server_host_is_never_blocked() {
        val s = state(listOf(site("school.example", true)))
        assertNull(reason(s, "school.example", serverHost = "school.example"))
        assertEquals("rule:always", reason(s, "www.school.example", serverHost = "other.example"))
    }

    @Test
    fun categories_are_skipped_for_background_domains_and_null_state_allows() {
        assertNull(reason(null, "example.com") { "social" })
        assertNull(reason(state(), "example.com"))
        assertEquals("category:adult", reason(state(), "something.example") { "adult" })
    }
}
