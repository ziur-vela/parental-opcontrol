// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ItemBonusDto
import net.opcontrol.parental.storage.ScheduleDto
import net.opcontrol.parental.storage.WebsiteRuleDto
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

object WebsiteFilterRules {
    const val CANARY_DOMAIN = "use-application-dns.net"
    const val RULE_MODE_ALWAYS = 0
    const val RULE_MODE_SCHEDULED = 1

    private val dohDomains = setOf(
        "dns.google", "dns.google.com", "cloudflare-dns.com", "mozilla.cloudflare-dns.com",
        "chrome.cloudflare-dns.com", "dns.quad9.net", "doh.opendns.com", "dns.nextdns.io",
        "dns.adguard.com", "dns.adguard-dns.com", "family.adguard-dns.com", "doh.pub",
        "dns.alidns.com", "doh.360.cn", "dot.pub", "dns.tencent.com", "dns.baidu.com"
    )

    fun isCanary(name: String): Boolean = normalize(name) == CANARY_DOMAIN

    fun isDohDomain(name: String): Boolean = DomainUtil.setContainsDomainOrParent(dohDomains, name)

    fun blockReason(
        state: DeviceStateDto?,
        name: String,
        zone: ZoneId,
        nowUtc: Instant,
        enabledCategoryKey: ((String) -> String?)? = null,
        serverHost: String? = null
    ): String? {
        val domain = normalize(name)
        if (domain.isEmpty()) return null
        if (!serverHost.isNullOrBlank() && matches(serverHost, domain)) return null
        if (BackgroundDomains.isBackground(domain)) return null
        if (isDohDomain(domain)) return "doh"
        if (state == null) return null

        if (hasItemBonus(state, "site", domain, nowUtc)) return null

        val rules = state.websiteRules.orEmpty()
        if (rules.any { it.isBlocked == false && it.mode == RULE_MODE_ALWAYS && matches(it.domain, domain) }) {
            return null
        }

        for (rule in rules.filter { it.isBlocked == true }) {
            if (!matches(rule.domain, domain)) continue
            if (rule.mode == RULE_MODE_ALWAYS) return "rule:always"
            if (rule.mode == RULE_MODE_SCHEDULED &&
                scheduleActive(state.schedules.orEmpty(), rule.scheduleId, zone, nowUtc)
            ) {
                val scheduleName = state.schedules.orEmpty()
                    .firstOrNull { it.id != null && rule.scheduleId != null && it.id.trim().equals(rule.scheduleId.trim(), ignoreCase = true) }
                    ?.name
                return if (scheduleName.isNullOrBlank()) "rule:schedule" else "rule:schedule:" + scheduleName.trim()
            }
        }

        if (enabledCategoryKey != null) {
            val category = enabledCategoryKey(domain)
            if (!category.isNullOrBlank()) {
                if (AdBlockPolicy.isAdsCategory(category)) {
                    if (AdBlockProtectedHosts.isProtected(domain)) return null
                    return "category:${AdBlockPolicy.ADS_CATEGORY_KEY}"
                }
                return "category:$category"
            }
        }
        return null
    }

    fun matches(ruleDomain: String?, domain: String): Boolean {
        val rule = normalize(ruleDomain ?: return false)
        if (rule.isEmpty()) return false
        val value = normalize(domain)
        return value == rule || value.endsWith(".$rule")
    }

    fun scheduleActive(schedules: List<ScheduleDto>, scheduleId: String?, zone: ZoneId, nowUtc: Instant): Boolean {
        val id = scheduleId?.trim() ?: return false
        if (id.isEmpty()) return false
        val schedule = schedules.firstOrNull {
            it.id != null && it.id.trim().equals(id, ignoreCase = true) && it.isEnabled == true
        } ?: return false
        return LockRules.activeSchedule(listOf(schedule), zone, nowUtc) != null
    }

    fun hasItemBonus(state: DeviceStateDto, type: String, identity: String, nowUtc: Instant): Boolean =
        state.itemBonuses.orEmpty().any { bonus ->
            val ruleType = bonus.ruleType ?: return@any false
            ruleType.equals(type, ignoreCase = true) &&
                (TimeUtils.parseServerInstant(bonus.untilUtc)?.isAfter(nowUtc) == true) &&
                matches(bonus.identity, identity)
        }

    private fun normalize(value: String?): String =
        (value ?: "").trim().trimEnd('.').lowercase(Locale.ROOT)
}
