// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AdBlockDailyCounter
import net.opcontrol.parental.core.AdBlockDayState
import net.opcontrol.parental.core.AdBlockPolicy
import net.opcontrol.parental.core.AdBlockProtectedHosts
import net.opcontrol.parental.core.DnsPacket
import net.opcontrol.parental.core.LargeDomainIndex
import net.opcontrol.parental.core.RecentAdBlocks
import net.opcontrol.parental.core.WebsiteFilterRules
import net.opcontrol.parental.storage.CategoryToggleDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ItemBonusDto
import net.opcontrol.parental.storage.WebsiteRuleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.zip.GZIPOutputStream

class Job49AdBlockTest {
    private val now = Instant.parse("2026-12-23T12:00:00Z")
    private val utc = ZoneOffset.UTC
    private val hermosillo = ZoneId.of("America/Hermosillo")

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
        bonuses: List<ItemBonusDto> = emptyList()
    ) = DeviceStateDto(
        childId = UUID.randomUUID().toString(),
        childName = "Emma",
        manualLock = false,
        schedules = emptyList(),
        websiteRules = sites,
        appRules = emptyList(),
        itemBonuses = bonuses,
        categories = emptyList(),
        serverUtc = now.toString()
    )

    private fun toggle(key: String, enabled: Boolean, version: Int = 1) =
        CategoryToggleDto(key = key, name = key, enabled = enabled, version = version)

    private fun DnsPacket.readU32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun query(name: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x12); out.write(0x34); out.write(0x01); out.write(0x00)
        out.write(0x00); out.write(0x01); out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00)
        for (label in name.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size); out.write(bytes)
        }
        out.write(0)
        out.write((type shr 8) and 0xFF); out.write(type and 0xFF)
        out.write(0x00); out.write(0x01)
        return out.toByteArray()
    }

    @Test
    fun large_index_matches_exact_and_parent_domains_without_json_strings() {
        val index = LargeDomainIndex.build(
            sequenceOf("ads.example", "doubleclick.net", "tracker.test"),
            version = 4
        )
        assertEquals(3, index.count)
        assertEquals(24, index.memoryBytes)
        assertTrue(index.containsDomain("ads.example"))
        assertTrue(index.containsDomain("ADS.EXAMPLE."))
        assertTrue(index.containsDomain("sub.ads.example"))
        assertTrue(index.containsDomain("a.b.doubleclick.net"))
        assertFalse(index.containsDomain("example"))
        assertFalse(index.containsDomain("notads.example"))
        assertFalse(index.containsDomain(""))
        assertEquals(4, index.version)
    }

    @Test
    fun large_index_file_roundtrip_and_size_limit_for_200k_entries() {
        val entries = 197_167
        val index = LargeDomainIndex.build(
            (1..entries).asSequence().map { "ad$it.tracker.example" },
            version = 7
        )
        assertEquals(entries, index.count)
        val expectedBytes = entries * 8
        assertEquals(expectedBytes, index.memoryBytes)
        assertTrue("index must stay under 5 MB: ${index.memoryBytes}", index.memoryBytes < 5 * 1024 * 1024)
        assertEquals(LargeDomainIndex.HEADER_BYTES.toLong() + expectedBytes, LargeDomainIndex.fileSizeBytes(entries))
        assertTrue(index.falsePositiveProbability() < 1.2e-14)

        val file = File.createTempFile("job49-ads-", ".bin")
        try {
            index.writeTo(file)
            assertEquals(LargeDomainIndex.fileSizeBytes(entries), file.length())
            val loaded = LargeDomainIndex.readFrom(file)
            assertNotNull(loaded)
            assertEquals(entries, loaded!!.count)
            assertEquals(7, loaded.version)
            assertTrue(loaded.containsDomain("x.ad123.tracker.example"))
            assertFalse(loaded.containsDomain("clean.example"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun large_index_reads_gzip_snapshot_stream() {
        val gzip = ByteArrayOutputStream()
        GZIPOutputStream(gzip).use { out ->
            out.write("# comment\nads.example\nTracker.Example.\nbad/domain\n".toByteArray())
        }
        val index = LargeDomainIndex.fromGzipStream(gzip.toByteArray().inputStream(), version = 3)
        assertEquals(2, index.count)
        assertTrue(index.containsDomain("img.ads.example"))
        assertTrue(index.containsDomain("tracker.example"))
        assertEquals(3, index.version)
    }

    @Test
    fun lookup_benchmark_is_fast_enough_for_dns() {
        val index = LargeDomainIndex.build(
            (1..197_167).asSequence().map { "ad$it.tracker.example" },
            version = 1
        )
        val queries = (1..5_000).map { i ->
            if (i % 2 == 0) "host$i.sub.ad${i % 197_167 + 1}.tracker.example" else "clean$i.example"
        }
        // warm up
        repeat(200) { index.containsDomain(queries[it % queries.size]) }
        val start = System.nanoTime()
        var hits = 0
        for (q in queries) if (index.containsDomain(q)) hits++
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        val averageMicros = elapsedMs * 1000.0 / queries.size
        println("JOB49 lookup benchmark: entries=${index.count} queries=${queries.size} hits=$hits elapsedMs=$elapsedMs avgMicros=$averageMicros memoryBytes=${index.memoryBytes}")
        assertTrue("Average lookup too slow: $averageMicros us", averageMicros < 500.0)
        assertTrue(hits > 0)
    }

    @Test
    fun category_priority_other_category_wins_and_protected_hosts_skip_ads() {
        val categories = listOf(toggle("ads", true), toggle("social", true))
        assertEquals("social", AdBlockPolicy.selectCategory("ads.example", categories, { "social" }, { true }))
        assertEquals("ads", AdBlockPolicy.selectCategory("ads.example", categories, { null }, { true }))
        assertNull(AdBlockPolicy.selectCategory("ads.example", listOf(toggle("ads", false)), { null }, { true }))
        assertNull(AdBlockPolicy.selectCategory("play.googleapis.com", categories, { null }, { true }))
        assertNull(AdBlockPolicy.selectCategory("x.accounts.google.com", categories, { null }, { true }))
        assertNull(AdBlockPolicy.selectCategory("tiles.openfreemap.org", categories, { null }, { true }))
        assertNull(AdBlockPolicy.selectCategory("school.opcontrol.net", categories, { null }, { true }))
        assertTrue(AdBlockProtectedHosts.isProtected("android.clients.google.com"))
        assertTrue(AdBlockProtectedHosts.isProtected("fcm.googleapis.com"))
        assertTrue(AdBlockProtectedHosts.isProtected("captive.apple.com"))
        assertFalse(AdBlockProtectedHosts.isProtected("doubleclick.net"))
        // Only regular categories go into the Gson categories.json set.
        assertEquals(listOf("social"), AdBlockPolicy.regularCacheCategories(categories).map { it.key })
    }

    @Test
    fun explicit_blocks_and_allow_rules_win_over_ads() {
        val adsIndex = LargeDomainIndex.build(sequenceOf("ads.example", "allow.example"), version = 1)
        val category: (String) -> String? = { domain ->
            if (adsIndex.containsDomain(domain)) "ads" else null
        }
        val s = state(
            sites = listOf(site("ads.example", true), site("allow.example", false)),
            bonuses = listOf(ItemBonusDto("site", "bonus.example", now.plusSeconds(600).toString(), 10))
        )
        // Explicit parent block keeps its normal notice/reason.
        assertEquals("rule:always", WebsiteFilterRules.blockReason(s, "ads.example", utc, now, category))
        assertFalse(AdBlockPolicy.isSilent("rule:always"))
        // Explicit parent allow wins over ads.
        assertNull(WebsiteFilterRules.blockReason(s, "www.allow.example", utc, now, category))
        // Silent ads block reason.
        assertEquals("category:ads", WebsiteFilterRules.blockReason(state(), "ads.example", utc, now, category))
        assertTrue(AdBlockPolicy.isSilent("category:ads"))
        // Protected host never blocked by ads, even when the list contains it.
        val protectedIndex = LargeDomainIndex.build(sequenceOf("play.googleapis.com"), version = 1)
        assertNull(WebsiteFilterRules.blockReason(
            state(), "play.googleapis.com", utc, now,
            enabledCategoryKey = { d -> if (protectedIndex.containsDomain(d)) "ads" else null }
        ))
    }

    @Test
    fun ads_blocked_response_is_low_ttl_and_https_svcb_is_nxdomain() {
        assertEquals(60L, DnsPacket.BLOCKED_TTL_SECONDS)
        val aQuery = query("ads.example.com", DnsPacket.TYPE_A)
        val aParsed = DnsPacket.tryParseQuestion(aQuery)!!
        val aResponse = DnsPacket.buildBlockedResponse(aQuery, aParsed)
        assertEquals(0, DnsPacket.rcode(aResponse))
        assertEquals(DnsPacket.BLOCKED_TTL_SECONDS, DnsPacket.readU32(aResponse, aParsed.questionEnd + 6))
        for (i in 0 until 4) assertEquals(0, aResponse[aParsed.questionEnd + 12 + i].toInt())

        val httpsQuery = query("ads.example.com", DnsPacket.TYPE_HTTPS)
        val httpsParsed = DnsPacket.tryParseQuestion(httpsQuery)!!
        val httpsResponse = DnsPacket.buildBlockedResponse(httpsQuery, httpsParsed)
        assertEquals(3, DnsPacket.rcode(httpsResponse))
        assertEquals(0, DnsPacket.readU16(httpsResponse, 6))
        assertEquals(DnsPacket.TYPE_HTTPS, httpsParsed.type)
    }

    @Test
    fun daily_count_rolls_over_at_midnight_in_child_time_zone() {
        // Hermosillo is UTC-7. 06:59Z = 23:59 local Dec 23; 07:01Z = 00:01 local Dec 24.
        var state = AdBlockDayState()
        val beforeMidnight = Instant.parse("2026-12-24T06:59:00Z")
        val afterMidnight = Instant.parse("2026-12-24T07:01:00Z")
        repeat(3) { state = AdBlockDailyCounter.record(state, hermosillo, beforeMidnight) }
        assertEquals("2026-12-23", state.date)
        assertEquals(3, state.count)
        assertEquals(3, AdBlockDailyCounter.countOn(state, hermosillo, beforeMidnight))
        // UTC already says Dec 24, but the child's local day is still Dec 23.
        assertEquals("2026-12-24", AdBlockDailyCounter.localDate(utc, beforeMidnight))
        assertEquals(3, AdBlockDailyCounter.countOn(state, hermosillo, beforeMidnight))

        val nextDay = AdBlockDailyCounter.record(state, hermosillo, afterMidnight)
        assertEquals("2026-12-24", nextDay.date)
        assertEquals(1, nextDay.count)
        assertEquals(0, AdBlockDailyCounter.countOn(state, hermosillo, afterMidnight))
        // Tokio is UTC+9: 16:00Z Dec 23 is already Dec 24 there.
        assertEquals("2026-12-24", AdBlockDailyCounter.localDate(ZoneId.of("Asia/Tokyo"), Instant.parse("2026-12-23T16:00:00Z")))
    }

    @Test
    fun recent_ad_log_is_memory_only_and_window_limited() {
        val log = RecentAdBlocks(windowMs = 10 * 60_000L, maxEntries = 200)
        val base = 1_000_000L
        log.record("ads.example", base)
        log.record("tracker.test", base + 5 * 60_000L)
        assertEquals(2, log.recent(base + 6 * 60_000L).size)
        assertEquals("tracker.test", log.recent(base + 6 * 60_000L).first().domain)
        // ads.example is older than 10 minutes at base + 11 min.
        assertEquals(1, log.recent(base + 11 * 60_000L).size)
        for (i in 1..500) log.record("ad$i.example", base + 12 * 60_000L + i)
        assertTrue(log.size() <= 200)
        assertTrue(log.recent(base + 12 * 60_000L + 600, limit = 20).size <= 20)
        log.clear()
        assertEquals(0, log.size())
    }

    @Test
    fun silent_ad_path_never_records_visits_blocks_or_notifications() {
        val service = File("src/main/java/net/opcontrol/parental/service/DnsVpnService.kt").readText()
        assertTrue(service.contains("AdBlockPolicy.isSilent(reason)"))
        val silentBranch = service
            .substringAfter("if (AdBlockPolicy.isSilent(reason))")
            .substringBefore("val registrable = DomainUtil.getRegistrableDomain(name)")
        assertTrue(silentBranch.contains("AdBlockTracker.record(normalized)"))
        assertTrue(silentBranch.contains("DnsPacket.buildBlockedResponse(payload, parsed)"))
        assertFalse(silentBranch.contains("recordVisit"))
        assertFalse(silentBranch.contains("recordBlockEvent"))
        assertFalse(silentBranch.contains("notifyBlocked"))
        val dto = File("src/main/java/net/opcontrol/parental/storage/DeviceState.kt").readText()
        assertTrue(dto.contains("val adBlocksToday: Int? = null"))
        assertTrue(dto.contains("val adBlocksDate: String? = null"))
    }

    @Test
    fun build_flag_can_restrict_ads_scope_without_code_removal() {
        assertTrue(AdBlockPolicy.systemAdsBlockingEnabled("all"))
        assertTrue(AdBlockPolicy.systemAdsBlockingEnabled(" ALL "))
        assertTrue(AdBlockPolicy.systemAdsBlockingEnabled(null))
        assertFalse(AdBlockPolicy.systemAdsBlockingEnabled("browser"))
    }
}
