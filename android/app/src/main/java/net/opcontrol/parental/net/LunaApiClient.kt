// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Android port of the Windows LunaApiClient. Gets a short-lived Luna token
 * with the existing Android device credential, keeps it in memory only, and
 * calls the same server Luna endpoints the Windows client uses.
 */
class LunaApiClient(
    serverUrl: String,
    private val deviceCredential: () -> String?,
    private val now: () -> Instant = { Instant.now() }
) {
    private val baseUrl = serverUrl.trim().trimEnd('/')
    private var token: String? = null
    private var expiresUtc: String? = null
    private var readTimeoutMs: Int = READ_TIMEOUT_MS

    fun getStatus(): LunaStatusDto {
        val status = LunaApiContract.parseStatus(request("GET", LunaApiContract.STATUS_PATH))
        val signaled = LunaApiContract.replyTimeoutSeconds(status)
        readTimeoutMs = if (signaled > 0) signaled * 1000 else READ_TIMEOUT_MS
        return status
    }

    fun getChats(includeHidden: Boolean = false): List<LunaChatDto> =
        LunaApiContract.parseChats(request("GET", LunaApiContract.chatsPath(includeHidden)))

    fun createChat(subject: String): LunaChatDto =
        LunaApiContract.parseChat(request("POST", LunaApiContract.CHATS_PATH, LunaApiContract.createChatBody(subject)))

    fun getMessages(chatId: String): List<LunaChildMessageDto> =
        LunaApiContract.parseMessages(request("GET", LunaApiContract.messagesPath(chatId)))

    fun sendMessage(chatId: String, text: String): LunaMessageResponse =
        LunaApiContract.parseMessageResponse(
            request("POST", LunaApiContract.messagesPath(chatId), LunaApiContract.messageBody(text))
        )

    fun getActivity(chatId: String): LunaActivityDto =
        LunaApiContract.parseActivity(request("GET", LunaApiContract.activityPath(chatId)))

    fun requestMore(): LunaMoreRequestDto =
        LunaApiContract.parseMoreRequest(request("POST", LunaApiContract.MORE_REQUESTS_PATH))

    fun setTheme(theme: String) {
        request("POST", LunaApiContract.THEME_PATH, LunaApiContract.themeBody(theme))
    }

    private fun request(method: String, path: String, body: String? = null): String {
        ensureToken(force = false)
        var response = execute(method, baseUrl + path, token, body)
        if (response.status == 401) {
            ensureToken(force = true)
            response = execute(method, baseUrl + path, token, body)
        }
        if (response.status !in 200..299) {
            throw LunaApiException(
                response.status,
                LunaApiContract.errorMessage(response.body) ?: "HTTP ${response.status}"
            )
        }
        return response.body ?: ""
    }

    private fun ensureToken(force: Boolean) {
        if (!force && !token.isNullOrBlank() && !LunaApiContract.tokenRefreshDue(expiresUtc, now())) return
        val credential = deviceCredential()?.takeIf { it.isNotBlank() }
            ?: throw LunaApiException(401, "No device credential")
        val response = execute("POST", baseUrl + LunaApiContract.DEVICE_TOKEN_PATH, credential, null)
        if (response.status !in 200..299) {
            throw LunaApiException(
                response.status,
                LunaApiContract.errorMessage(response.body) ?: "HTTP ${response.status}"
            )
        }
        val parsed = LunaApiContract.parseToken(response.body ?: "")
        if (parsed.token.isBlank()) throw LunaApiException(502, "Malformed Luna token response")
        token = parsed.token
        expiresUtc = parsed.expiresUtc
    }

    private data class HttpResult(val status: Int, val body: String?)

    private fun execute(method: String, url: String, bearer: String?, body: String?): HttpResult {
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/json")
                if (!bearer.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $bearer")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                } else if (method != "GET") {
                    doOutput = true
                    setRequestProperty("Content-Length", "0")
                }
            }
        } catch (ex: Exception) {
            throw LunaApiException(0, ex.message ?: "Network error")
        }
        return try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            } else if (method != "GET") {
                connection.outputStream.use { }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            var responseBody: String? = null
            try {
                responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            } catch (_: Exception) {
            }
            HttpResult(status, responseBody)
        } catch (ex: IOException) {
            throw LunaApiException(0, ex.message ?: "Network error")
        } catch (ex: Exception) {
            throw LunaApiException(0, ex.message ?: "Network error")
        } finally {
            try { connection.disconnect() } catch (_: Exception) {}
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000
    }
}
