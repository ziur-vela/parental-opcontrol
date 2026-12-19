// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import com.google.gson.Gson
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val statusCode: Int, val responseBody: String?) : Exception("HTTP $statusCode")

object EnrollmentApi {
    private val gson = Gson()
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    fun enroll(serverUrl: String, request: EnrollRequest): EnrollResponse {
        val connection = open("${serverUrl.trimEnd('/')}/api/enroll", "POST")
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("Accept", "application/json")
        val payload = gson.toJson(request).toByteArray(Charsets.UTF_8)
        try {
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val text = readBody(connection, status)
            if (status !in 200..299) throw ApiException(status, text)
            return gson.fromJson(text, EnrollResponse::class.java)
                ?: throw IllegalStateException("Empty enrollment response")
        } finally {
            connection.disconnect()
        }
    }

    fun refresh(serverUrl: String, credential: String): DeviceRefreshResponse? {
        val connection = open("${serverUrl.trimEnd('/')}/api/device/refresh", "POST")
        connection.setRequestProperty("Authorization", "Bearer $credential")
        connection.setRequestProperty("Accept", "application/json")
        try {
            val status = connection.responseCode
            val text = readBody(connection, status)
            if (status !in 200..299) return null
            return gson.fromJson(text, DeviceRefreshResponse::class.java)
        } catch (_: IOException) {
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, method: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.useCaches = false
        return connection
    }

    private fun readBody(connection: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }
}
