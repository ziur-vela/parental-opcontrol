// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.net

import com.google.gson.Gson
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ApiResponse(val status: Int, val body: String?)

object DeviceApi {
    private val gson = Gson()
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    /** Returns the HTTP status and body, or null when the network request failed. */
    fun get(serverUrl: String, credential: String, path: String): ApiResponse? {
        val connection = try {
            (URL("${serverUrl.trimEnd('/')}/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Authorization", "Bearer $credential")
                setRequestProperty("Accept", "application/json")
            }
        } catch (_: Exception) {
            return null
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            var body: String? = null
            try {
                body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            } catch (_: Exception) {
            }
            ApiResponse(status, body)
        } catch (_: IOException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Returns the HTTP status code, or null when the network request failed. */
    fun post(serverUrl: String, credential: String, path: String, body: Any): Int? =
        postResponse(serverUrl, credential, path, body)?.status

    /** Returns the HTTP status and response body, or null when the network request failed. */
    fun postResponse(serverUrl: String, credential: String, path: String, body: Any?): ApiResponse? {
        val connection = try {
            (URL("${serverUrl.trimEnd('/')}/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                doOutput = true
                setRequestProperty("Authorization", "Bearer $credential")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
        } catch (_: Exception) {
            return null
        }
        return try {
            val payload = if (body == null) ByteArray(0) else gson.toJson(body).toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            var text: String? = null
            try {
                text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            } catch (_: Exception) {
            }
            ApiResponse(status, text)
        } catch (_: IOException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
