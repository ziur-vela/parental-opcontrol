// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.net

import com.google.gson.Gson
import com.google.gson.JsonParser
import net.opcontrol.parental.core.TimeUtils
import java.time.Duration
import java.time.Instant

const val LUNA_ROLE_CHILD = "child"
const val LUNA_ROLE_LUNA = "luna"

data class LunaStatusDto(
    val enabled: Boolean = false,
    val childFirstName: String = "",
    val theme: String = "night",
    val messagesLeftToday: Int = 0,
    val cooldownUntilUtc: String? = null,
    val dailyLimitReached: Boolean = false,
    val language: String? = null,
    val helplineText: String? = null,
    val notice: String? = null,
    val warning: String? = null,
    val childId: String? = null,
    val gamesEnabled: Boolean = true,
    val stagingSimulated: Boolean? = null,
    val stagingReplyTimeoutSeconds: Int? = null
)

data class LunaChatDto(
    val id: String = "",
    val subject: String = "curious",
    val title: String = "",
    val titleSetByChild: Boolean = false,
    val hiddenByChild: Boolean = false,
    val createdUtc: String? = null,
    val lastMessageUtc: String? = null
)

data class LunaSourceDto(
    val url: String = "",
    val title: String = "",
    val site: String = ""
)

data class LunaChildMessageDto(
    val id: String = "",
    val chatId: String = "",
    val role: String = LUNA_ROLE_LUNA,
    val text: String = "",
    val createdUtc: String? = null,
    val flag: String = "none",
    val sources: List<LunaSourceDto>? = null
)

data class LunaMessageResponse(
    val chatId: String = "",
    val childMessage: LunaChildMessageDto? = null,
    val lunaMessage: LunaChildMessageDto? = null,
    val messagesLeftToday: Int = 0,
    val limitReached: Boolean = false,
    val cooldown: Boolean = false,
    val urgent: Boolean = false,
    val notice: String? = null,
    val warning: String? = null
)

data class LunaActivityDto(val state: String = "idle")

data class LunaMoreRequestDto(
    val id: String = "",
    val childId: String = "",
    val createdUtc: String? = null,
    val status: String = "Pending",
    val grantedAmount: Int? = null,
    val handledBy: String? = null
)

data class LunaTokenResponse(
    val token: String = "",
    val expiresUtc: String? = null
)

data class LunaCreateChatRequest(val subject: String)

data class LunaUpdateChatRequest(val title: String? = null, val hidden: Boolean? = null)

data class LunaMessageRequest(val text: String)

data class LunaThemeRequest(val theme: String)

class LunaApiException(val status: Int, message: String) : Exception(message)

/** Shared paths, JSON bodies and parsing used by the Luna API client and its tests. */
object LunaApiContract {
    const val DEVICE_TOKEN_PATH = "/api/device/luna/token"
    const val STATUS_PATH = "/api/luna/status"
    const val CHATS_PATH = "/api/luna/chats"
    const val MORE_REQUESTS_PATH = "/api/luna/more-requests"
    const val THEME_PATH = "/api/luna/theme"

    private val gson = Gson()

    fun chatsPath(includeHidden: Boolean = false): String =
        if (includeHidden) "$CHATS_PATH?includeHidden=true" else CHATS_PATH

    fun chatPath(chatId: String): String = "$CHATS_PATH/$chatId"

    fun messagesPath(chatId: String): String = "${chatPath(chatId)}/messages"

    fun activityPath(chatId: String): String = "${chatPath(chatId)}/activity"

    fun createChatBody(subject: String): String = gson.toJson(LunaCreateChatRequest(subject))

    fun messageBody(text: String): String = gson.toJson(LunaMessageRequest(text))

    fun themeBody(theme: String): String = gson.toJson(LunaThemeRequest(theme))

    fun parseToken(json: String): LunaTokenResponse = gson.fromJson(json, LunaTokenResponse::class.java)

    fun parseStatus(json: String): LunaStatusDto = gson.fromJson(json, LunaStatusDto::class.java)

    fun parseChats(json: String): List<LunaChatDto> =
        gson.fromJson(json, Array<LunaChatDto>::class.java)?.toList().orEmpty()

    fun parseChat(json: String): LunaChatDto = gson.fromJson(json, LunaChatDto::class.java)

    fun parseMessages(json: String): List<LunaChildMessageDto> =
        gson.fromJson(json, Array<LunaChildMessageDto>::class.java)?.toList().orEmpty()

    fun parseMessageResponse(json: String): LunaMessageResponse =
        gson.fromJson(json, LunaMessageResponse::class.java)

    fun parseActivity(json: String): LunaActivityDto = gson.fromJson(json, LunaActivityDto::class.java)

    fun parseMoreRequest(json: String): LunaMoreRequestDto =
        gson.fromJson(json, LunaMoreRequestDto::class.java)

    fun errorMessage(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return try {
            val root = JsonParser.parseString(body)
            if (root.isJsonObject && root.asJsonObject.has("error")) {
                root.asJsonObject.get("error").takeIf { !it.isJsonNull }?.asString
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun replyTimeoutSeconds(status: LunaStatusDto): Int {
        val signaled = status.stagingReplyTimeoutSeconds ?: 0
        return if (signaled > 0) signaled.coerceIn(30, 300) else 0
    }

    fun tokenRefreshDue(
        expiresUtc: String?,
        nowUtc: Instant = Instant.now(),
        skew: Duration = Duration.ofMinutes(2)
    ): Boolean {
        val expiry = TimeUtils.parseServerInstant(expiresUtc) ?: return true
        return !nowUtc.isBefore(expiry.minus(skew))
    }
}
