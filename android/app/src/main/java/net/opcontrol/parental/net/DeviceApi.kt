// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.net

import com.google.gson.Gson
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ApiResponse(val status: Int, val body: String?)
data class DownloadResponse(val status: Int, val bytes: Long, val sha256: String?)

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

    /** Streams an authenticated file download to destination and returns its HTTP status and SHA-256. */
    fun download(serverUrl: String, credential: String, path: String, destination: File): DownloadResponse? {
        val connection = try {
            (URL("${serverUrl.trimEnd('/')}/${path.trimStart('/')}").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 120_000
                useCaches = false
                setRequestProperty("Authorization", "Bearer $credential")
                setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
            }
        } catch (_: Exception) {
            return null
        }
        return try {
            val status = connection.responseCode
            if (status !in 200..299) {
                try { connection.errorStream?.close() } catch (_: Exception) {
                }
                return DownloadResponse(status, 0, null)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input ->
                destination.parentFile?.mkdirs()
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        total += read
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            DownloadResponse(status, total, sha)
        } catch (_: IOException) {
            try { destination.delete() } catch (_: Exception) {
            }
            null
        } catch (_: Exception) {
            try { destination.delete() } catch (_: Exception) {
            }
            null
        } finally {
            connection.disconnect()
        }
    }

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
