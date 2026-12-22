// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppUsageVisibility
import net.opcontrol.parental.core.LunaAssistantPolicy
import net.opcontrol.parental.core.LunaEntryDecision
import net.opcontrol.parental.core.LunaEntryRouter
import net.opcontrol.parental.core.LunaEntrySource
import net.opcontrol.parental.core.LunaFloatingLayout
import net.opcontrol.parental.core.LunaGate
import net.opcontrol.parental.core.LunaGateState
import net.opcontrol.parental.core.LunaInlineStyle
import net.opcontrol.parental.core.LunaMarkdown
import net.opcontrol.parental.core.LunaMdBlockKind
import net.opcontrol.parental.core.LunaMotionPolicy
import net.opcontrol.parental.core.LunaPictureKind
import net.opcontrol.parental.core.LunaPictures
import net.opcontrol.parental.core.LunaScreenTime
import net.opcontrol.parental.core.PillDisplay
import net.opcontrol.parental.core.PillInteractionState
import net.opcontrol.parental.core.PillTapOutcome
import net.opcontrol.parental.core.PillTapPolicy
import net.opcontrol.parental.core.PillTapRegion
import net.opcontrol.parental.core.PillTapStateMachine
import net.opcontrol.parental.net.LunaApiContract
import net.opcontrol.parental.net.LUNA_ROLE_CHILD
import net.opcontrol.parental.net.LUNA_ROLE_LUNA
import net.opcontrol.parental.net.LunaChildMessageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant

class Job36LunaChatTest {
    @Test
    fun api_paths_match_the_shared_windows_contract() {
        assertEquals("/api/device/luna/token", LunaApiContract.DEVICE_TOKEN_PATH)
        assertEquals("/api/luna/status", LunaApiContract.STATUS_PATH)
        assertEquals("/api/luna/chats", LunaApiContract.CHATS_PATH)
        assertEquals("/api/luna/chats?includeHidden=true", LunaApiContract.chatsPath(includeHidden = true))
        assertEquals("/api/luna/chats/abc", LunaApiContract.chatPath("abc"))
        assertEquals("/api/luna/chats/abc/messages", LunaApiContract.messagesPath("abc"))
        assertEquals("/api/luna/chats/abc/activity", LunaApiContract.activityPath("abc"))
        assertEquals("/api/luna/more-requests", LunaApiContract.MORE_REQUESTS_PATH)
        assertEquals("/api/luna/theme", LunaApiContract.THEME_PATH)
        assertEquals("{\"subject\":\"math\"}", LunaApiContract.createChatBody("math"))
        assertEquals("{\"text\":\"hello\"}", LunaApiContract.messageBody("hello"))
        assertEquals("{\"theme\":\"gray\"}", LunaApiContract.themeBody("gray"))
    }

    @Test
    fun api_parses_the_shared_json_payloads() {
        val status = LunaApiContract.parseStatus(
            """{"enabled":true,"childFirstName":"Ana","theme":"night","messagesLeftToday":42,""" +
                """"cooldownUntilUtc":null,"dailyLimitReached":false,"language":"es","helplineText":"x",""" +
                """"notice":null,"warning":null,"childId":"11111111-1111-1111-1111-111111111111","gamesEnabled":false}"""
        )
        assertTrue(status.enabled)
        assertEquals("Ana", status.childFirstName)
        assertEquals("night", status.theme)
        assertEquals(42, status.messagesLeftToday)
        assertEquals("es", status.language)
        assertFalse(status.gamesEnabled)

        val chats = LunaApiContract.parseChats(
            """[{"id":"c1","subject":"math","title":"Fractions","titleSetByChild":false,""" +
                """"hiddenByChild":false,"createdUtc":"2026-10-24T17:00:00Z","lastMessageUtc":"2026-10-24T17:05:00Z"}]"""
        )
        assertEquals(1, chats.size)
        assertEquals("c1", chats[0].id)
        assertEquals("math", chats[0].subject)
        assertEquals("Fractions", chats[0].title)

        val messages = LunaApiContract.parseMessages(
            """[{"id":"m1","chatId":"c1","role":"$LUNA_ROLE_CHILD","text":"hi","createdUtc":"2026-10-24T17:01:00Z","flag":"none"},""" +
                """{"id":"m2","chatId":"c1","role":"$LUNA_ROLE_LUNA","text":"hello","createdUtc":"2026-10-24T17:01:05Z",""" +
                """"flag":"none","sources":[{"url":"https://example.org/a","title":"Example","site":"example.org"}]}]"""
        )
        assertEquals(2, messages.size)
        assertEquals(LUNA_ROLE_CHILD, messages[0].role)
        assertEquals(1, messages[1].sources?.size)
        assertEquals("example.org", messages[1].sources?.get(0)?.site)

        val response = LunaApiContract.parseMessageResponse(
            """{"chatId":"c1","childMessage":{"id":"m3","chatId":"c1","role":"child","text":"q",""" +
                """"createdUtc":"2026-10-24T17:02:00Z","flag":"none"},"lunaMessage":null,""" +
                """"messagesLeftToday":41,"limitReached":true,"cooldown":false,"urgent":false,""" +
                """"notice":"Luna is resting","warning":null}"""
        )
        assertEquals("c1", response.chatId)
        assertEquals("q", response.childMessage?.text)
        assertEquals(41, response.messagesLeftToday)
        assertTrue(response.limitReached)
        assertEquals("Luna is resting", response.notice)

        assertEquals("searching", LunaApiContract.parseActivity("""{"state":"searching"}""").state)
        val staging = LunaApiContract.parseStatus(
            """{"enabled":true,"childFirstName":"Ana","theme":"night","messagesLeftToday":5,""" +
                """"dailyLimitReached":false,"language":"en","stagingSimulated":true,"stagingReplyTimeoutSeconds":75}"""
        )
        assertTrue(staging.stagingSimulated == true)
        assertEquals(75, LunaApiContract.replyTimeoutSeconds(staging))
        assertEquals(0, LunaApiContract.replyTimeoutSeconds(status))
        assertEquals(30, LunaApiContract.replyTimeoutSeconds(status.copy(stagingReplyTimeoutSeconds = 5)))
        assertEquals(300, LunaApiContract.replyTimeoutSeconds(status.copy(stagingReplyTimeoutSeconds = 900)))
        val token = LunaApiContract.parseToken("""{"token":"abc","expiresUtc":"2026-10-24T18:30:00Z"}""")
        assertEquals("abc", token.token)
        assertEquals("Luna.Error.Disabled", LunaApiContract.errorMessage("""{"error":"Luna.Error.Disabled"}"""))
        assertEquals(null, LunaApiContract.errorMessage("not json"))
    }

    @Test
    fun luna_token_refreshes_two_minutes_before_expiry() {
        val now = Instant.parse("2026-10-24T18:10:00Z")
        assertFalse(LunaApiContract.tokenRefreshDue("2026-10-24T18:30:00Z", now))
        assertTrue(LunaApiContract.tokenRefreshDue("2026-10-24T18:11:59Z", now))
        assertTrue(LunaApiContract.tokenRefreshDue("2026-10-24T18:12:00Z", now))
        assertTrue(LunaApiContract.tokenRefreshDue(null, now))
        assertTrue(LunaApiContract.tokenRefreshDue("", now))
        assertTrue(
            LunaApiContract.tokenRefreshDue("2026-10-24T18:30:00Z", now, Duration.ofMinutes(25))
        )
    }

    @Test
    fun luna_gate_mirrors_the_windows_launch_policy() {
        assertEquals(LunaGateState.ALLOWED, LunaGate.evaluate(lunaEnabled = true, deviceLocked = false))
        assertEquals(LunaGateState.LOCKED, LunaGate.evaluate(lunaEnabled = true, deviceLocked = true))
        assertEquals(LunaGateState.OFF, LunaGate.evaluate(lunaEnabled = false, deviceLocked = false))
        assertEquals(LunaGateState.OFF, LunaGate.evaluate(lunaEnabled = false, deviceLocked = true))
        assertEquals(
            false,
            LunaGate.matchesWindowsLaunchPolicy(lunaEnabled = false, deviceLocked = false)
        )
        assertEquals(
            false,
            LunaGate.matchesWindowsLaunchPolicy(lunaEnabled = true, deviceLocked = true)
        )
        assertEquals(
            true,
            LunaGate.matchesWindowsLaunchPolicy(lunaEnabled = true, deviceLocked = false)
        )
    }

    @Test
    fun entry_routing_covers_assist_moon_and_my_opcontrol() {
        assertEquals(
            LunaEntrySource.ASSIST,
            LunaEntryRouter.resolveSource("android.intent.action.ASSIST", null)
        )
        assertEquals(
            LunaEntrySource.VOICE_COMMAND,
            LunaEntryRouter.resolveSource("android.intent.action.VOICE_COMMAND", null)
        )
        assertEquals(
            LunaEntrySource.PILL_MOON,
            LunaEntryRouter.resolveSource("android.intent.action.ASSIST", "pill_moon")
        )
        assertEquals(
            LunaEntrySource.MY_OPCONTROL,
            LunaEntryRouter.resolveSource(null, "my_opcontrol")
        )
        assertEquals(
            LunaEntrySource.VOICE_INTERACTION,
            LunaEntryRouter.resolveSource(null, "voice_interaction")
        )
        assertEquals(LunaEntrySource.UNKNOWN, LunaEntryRouter.resolveSource(null, null))

        for (source in LunaEntrySource.values()) {
            assertEquals(
                LunaEntryDecision.OPEN_CHAT,
                LunaEntryRouter.decide(enrolled = true, lunaEnabled = true, deviceLocked = false, source = source)
            )
            assertEquals(
                LunaEntryDecision.SHOW_OFF_CARD,
                LunaEntryRouter.decide(enrolled = true, lunaEnabled = false, deviceLocked = false, source = source)
            )
            assertEquals(
                LunaEntryDecision.SHOW_LOCKED_CARD,
                LunaEntryRouter.decide(enrolled = true, lunaEnabled = true, deviceLocked = true, source = source)
            )
            assertEquals(
                LunaEntryDecision.IGNORE,
                LunaEntryRouter.decide(enrolled = false, lunaEnabled = true, deviceLocked = false, source = source)
            )
        }
    }

    @Test
    fun pill_moon_tap_opens_luna_while_tucked_and_timer_taps_stay_unchanged() {
        val density = 2.5f
        val shown = PillInteractionState(display = PillDisplay.FULL, visibleSinceMs = 1_000)
        val moonRegion = PillTapPolicy.regionForTap(PillDisplay.FULL, 20f, 520f, density)
        assertEquals(PillTapRegion.MOON, moonRegion)
        assertEquals(PillTapOutcome.OPEN_LUNA, PillTapPolicy.outcome(PillDisplay.FULL, moonRegion))
        val moonTap = PillTapStateMachine.onTap(shown, moonRegion, nowMs = 9_000, tuckAfterSeconds = 10)
        assertTrue(moonTap.openLuna)
        assertTrue(moonTap.lunaHook)
        assertFalse(moonTap.openApp)
        assertEquals(PillDisplay.FULL, moonTap.state.display)
        assertFalse(moonTap.state.tucked)
        assertEquals(9_000, moonTap.state.visibleSinceMs)

        val timerTap = PillTapStateMachine.onTap(
            shown,
            PillTapPolicy.regionForTap(PillDisplay.FULL, 240f, 520f, density),
            nowMs = 11_000,
            tuckAfterSeconds = 10
        )
        assertTrue(timerTap.openApp)
        assertFalse(timerTap.openLuna)
        assertTrue(timerTap.state.tucked)

        val tuckedTap = PillTapStateMachine.onTap(
            PillInteractionState(display = PillDisplay.TUCKED, tucked = true),
            PillTapRegion.TUCKED,
            nowMs = 2_000,
            tuckAfterSeconds = 10
        )
        assertFalse(tuckedTap.openLuna)
        assertFalse(tuckedTap.openApp)
        assertEquals(PillDisplay.FULL, tuckedTap.state.display)
    }

    @Test
    fun floating_window_size_rules_for_phone_landscape_and_tablet() {
        val portrait = LunaFloatingLayout.compute(400f, 850f, 400f, landscape = false)
        assertEquals(400f * 0.92f, portrait.widthDp, 0.01f)
        assertEquals(850f * 0.75f, portrait.heightDp, 0.01f)
        assertTrue(portrait.heightDp >= 850f * 0.70f)
        assertTrue(portrait.heightDp <= 850f * 0.80f)
        assertEquals(28f, portrait.cornerRadiusDp, 0.01f)
        assertTrue(portrait.bottomAnchored)

        val landscape = LunaFloatingLayout.compute(850f, 400f, 400f, landscape = true)
        assertEquals(600f, landscape.widthDp, 0.01f)
        assertTrue(landscape.widthDp <= 600f)
        assertEquals(400f * 0.75f, landscape.heightDp, 0.01f)

        val tablet = LunaFloatingLayout.compute(800f, 1280f, 800f, landscape = false)
        assertEquals(480f, tablet.widthDp, 0.01f)
        assertEquals(720f, tablet.heightDp, 0.01f)

        val tabletLandscape = LunaFloatingLayout.compute(1280f, 800f, 800f, landscape = true)
        assertEquals(480f, tabletLandscape.widthDp, 0.01f)
        assertEquals(720f, tabletLandscape.heightDp, 0.01f)

        val small = LunaFloatingLayout.compute(320f, 420f, 320f, landscape = false)
        assertTrue(small.widthDp <= 320f - LunaFloatingLayout.EDGE_MARGIN_DP * 2f)
        assertTrue(small.heightDp <= 420f - LunaFloatingLayout.EDGE_MARGIN_DP * 2f)

        assertFalse(LunaMotionPolicy.shouldAnimate(0f))
        assertFalse(LunaMotionPolicy.shouldAnimate(0f, 1f))
        assertTrue(LunaMotionPolicy.shouldAnimate(1f, 1f))
    }

    @Test
    fun luna_sessions_count_as_screen_time_like_windows() {
        val identity = LunaScreenTime.identityFor("net.opcontrol.parental")
        assertEquals("android:net.opcontrol.parental", identity)
        assertTrue(LunaScreenTime.countsTowardLimit(alwaysAllowed = false, overrideActive = false))
        assertFalse(LunaScreenTime.countsTowardLimit(alwaysAllowed = true, overrideActive = false))
        assertFalse(LunaScreenTime.countsTowardLimit(alwaysAllowed = false, overrideActive = true))
        assertTrue(
            AppUsageVisibility.isExcluded(
                identity,
                ownPackage = "net.opcontrol.parental"
            )
        )
    }

    @Test
    fun assistant_role_is_not_requestable_and_checks_both_qualification_paths() {
        assertEquals("android.app.role.ASSISTANT", LunaAssistantPolicy.ROLE_ASSISTANT)
        assertFalse(LunaAssistantPolicy.ROLE_REQUESTABLE_BY_APPS)
        assertEquals("android.settings.VOICE_INPUT_SETTINGS", LunaAssistantPolicy.ACTION_VOICE_INPUT_SETTINGS)
        assertTrue(LunaAssistantPolicy.QUALIFYING_ACTIONS.contains("android.intent.action.ASSIST"))
        assertTrue(LunaAssistantPolicy.QUALIFYING_ACTIONS.contains("android.intent.action.VOICE_COMMAND"))
        assertTrue(LunaAssistantPolicy.qualifies(handlesAssist = true, hasVoiceInteractionService = false))
        assertTrue(LunaAssistantPolicy.qualifies(handlesAssist = false, hasVoiceInteractionService = true))
        assertFalse(LunaAssistantPolicy.qualifies(handlesAssist = false, hasVoiceInteractionService = false))
        assertTrue(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = true, androidAssistantEnabled = true))
        assertFalse(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = false, androidAssistantEnabled = true))
        assertFalse(LunaAssistantPolicy.checklistItemVisible(lunaEnabled = true, androidAssistantEnabled = false))
    }

    @Test
    fun manifest_declares_assist_entry_floating_activity_and_voice_service() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.intent.action.ASSIST"))
        assertTrue(manifest.contains("android.intent.action.VOICE_COMMAND"))
        assertTrue(manifest.contains(".ui.LunaAssistantActivity"))
        assertTrue(manifest.contains(".ui.LunaChatActivity"))
        assertTrue(manifest.contains("android.service.voice.VoiceInteractionService"))
        assertTrue(manifest.contains("android.permission.BIND_VOICE_INTERACTION"))
        assertTrue(manifest.contains("android.voice_interaction"))
        assertTrue(manifest.contains("android.speech.RecognitionService"))
        val chatActivity = manifest.substringAfter("android:name=\".ui.LunaChatActivity\"")
            .substringBefore("/>")
        assertTrue(chatActivity.contains("android:exported=\"false\""))
        assertTrue(chatActivity.contains("adjustResize"))
        val voiceMeta = File("src/main/res/xml/luna_voice_interaction_service.xml").readText()
        assertTrue(voiceMeta.contains("sessionService"))
        assertTrue(voiceMeta.contains("recognitionService"))
        assertTrue(voiceMeta.contains("supportsAssist=\"true\""))
        assertTrue(voiceMeta.contains("supportsLaunchVoiceAssistFromKeyguard=\"false\""))
        assertTrue(File("src/main/res/values/strings.xml").readText().contains("Use Luna as the assistant"))
        assertTrue(File("src/main/res/values-es/strings.xml").readText().contains("Usar a Luna como asistente"))
    }

    @Test
    fun luna_pictures_port_matches_the_windows_split_and_layout() {
        val parts = LunaPictures.split("Half of [[bar 1/2]] done")
        assertEquals(3, parts.size)
        val picture = (parts[1] as net.opcontrol.parental.core.LunaChatPart.Picture).picture
        assertEquals(LunaPictureKind.BAR, picture.kind)
        assertEquals(1, picture.terms[0].numerator)
        assertEquals(2, picture.terms[0].denominator)
        val layout = LunaPictures.layout(picture)
        assertEquals(300.0, layout.width, 0.01)
        assertTrue(layout.shapes.any { it.kind == "bar" && it.colorRole == "term1" && it.width == 150.0 })
        assertTrue(layout.shapes.any { it.kind == "bar-divider" })

        val bars = LunaPictures.parse("bars 1/4 + 2/4")
        assertNotNull(bars)
        assertEquals(LunaPictureKind.BARS, bars!!.kind)
        val answer = bars.answer!!
        assertEquals(3, answer.numerator)
        assertEquals(4, answer.denominator)
        val barsLayout = LunaPictures.layout(bars)
        assertEquals(3 * LunaPictures.BAR_HEIGHT + 2 * LunaPictures.BAR_GAP, barsLayout.height, 0.01)

        val pie = LunaPictures.parse("pie 2/6")
        assertNotNull(pie)
        val pieLayout = LunaPictures.layout(pie!!)
        assertTrue(pieLayout.shapes.count { it.kind == "pie-slice" } == 6)
        assertTrue(pieLayout.shapes.count { it.kind == "pie-slice" && it.colorRole == "term1" } == 2)

        assertTrue(LunaPictures.fallbackText("weird 1/3").contains("\\frac{1}{3}"))
        assertTrue(LunaPictures.fallbackText("nothing").startsWith("[["))
    }

    @Test
    fun luna_markdown_handles_blocks_inline_and_readable_latex() {
        val blocks = LunaMarkdown.parse(
            "# Fractions\n\nUse **bold** and `code`.\n\n- one\n- two\n\n```kotlin\nval x = 1\n```\n\n| A | B |\n| --- | --- |\n| 1 | 2 |"
        )
        assertTrue(blocks.any { it.kind == LunaMdBlockKind.HEADING && it.level == 1 && it.text == "Fractions" })
        assertTrue(blocks.any { it.kind == LunaMdBlockKind.BULLET && it.text == "one" })
        assertTrue(blocks.any { it.kind == LunaMdBlockKind.CODE && it.text.contains("val x = 1") })
        val table = blocks.first { it.kind == LunaMdBlockKind.TABLE }
        assertEquals(2, table.rows.size)
        assertEquals(listOf("1", "2"), table.rows[1])

        val tokens = LunaMarkdown.inlineTokens("Hi **there** `now` $\\frac{1}{2}$ [link](https://x.test)")
        assertTrue(tokens.any { it.style == LunaInlineStyle.BOLD && it.text == "there" })
        assertTrue(tokens.any { it.style == LunaInlineStyle.CODE && it.text == "now" })
        assertTrue(tokens.any { it.style == LunaInlineStyle.MATH && it.text == "1/2" })
        assertEquals("Hi there now 1/2 link", tokens.joinToString("") { it.text })

        assertEquals("1/2", LunaMarkdown.latexToReadable("\\frac{1}{2}"))
        assertEquals("(a+b)/(c)", LunaMarkdown.latexToReadable("\\frac{a+b}{c}").replace(" ", ""))
        assertTrue(LunaMarkdown.latexToReadable("x \\times 2").contains("×"))
    }

    @Test
    fun luna_strings_are_neutral_and_present_in_both_languages() {
        val en = File("src/main/res/values/strings.xml").readText()
        val es = File("src/main/res/values-es/strings.xml").readText()
        for (key in listOf(
            "luna_off_card", "luna_locked_card", "luna_voice_soon", "luna_chat_thinking",
            "luna_chat_investigating", "setup_assistant_title", "setup_assistant_body",
            "setup_open_assistant", "luna_subject_math", "luna_chat_paused", "luna_chat_offline",
            "luna_disclaimer"
        )) {
            assertTrue("EN missing $key", en.contains("name=\"$key\""))
            assertTrue("ES missing $key", es.contains("name=\"$key\""))
        }
    }
}
