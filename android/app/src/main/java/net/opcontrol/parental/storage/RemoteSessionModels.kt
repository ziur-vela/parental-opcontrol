// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.opcontrol.parental.core.RemoteCaptureKind
import net.opcontrol.parental.core.RemoteViewPolicy

data class RemoteSessionRequestDto(
    val sessionId: String? = null,
    val deviceId: String? = null,
    val childId: String? = null,
    val kind: Int? = null,
    val showNotice: Boolean = false,
    val noticeText: String? = null,
    val cameraFacing: String? = null
)

data class RemoteSessionStopRequestDto(
    val sessionId: String? = null
)

data class RemoteCameraSwitchDto(
    val sessionId: String? = null,
    val cameraFacing: String? = null
)

object RemoteSessionCodec {
    private val gson = Gson()

    fun decodeRequest(json: String?): RemoteSessionRequestDto? {
        val element = parse(json) ?: return null
        if (!element.isJsonObject) return null
        val source = element.asJsonObject
        val copy = JsonObject()
        for ((key, value) in source.entrySet()) {
            if (key.equals("kind", ignoreCase = true)) {
                copy.add("kind", normalizedKind(value))
            } else {
                copy.add(key, value)
            }
        }
        return try {
            gson.fromJson(copy, RemoteSessionRequestDto::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeStop(json: String?): RemoteSessionStopRequestDto? {
        val element = parse(json) ?: return null
        if (!element.isJsonObject) return null
        return try {
            gson.fromJson(element, RemoteSessionStopRequestDto::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun kindOf(request: RemoteSessionRequestDto): RemoteCaptureKind? =
        RemoteViewPolicy.kindFromWire(request.kind)

    fun facingOf(request: RemoteSessionRequestDto): String =
        RemoteViewPolicy.normalizeFacing(request.cameraFacing)

    private fun normalizedKind(value: JsonElement?): JsonElement {
        if (value == null || value.isJsonNull) return JsonPrimitive(-1)
        if (!value.isJsonPrimitive) return JsonPrimitive(-1)
        val primitive = value.asJsonPrimitive
        if (primitive.isNumber) return primitive
        if (!primitive.isString) return JsonPrimitive(-1)
        val byName = RemoteViewPolicy.kindFromName(primitive.asString)
        return when (byName) {
            RemoteCaptureKind.SCREEN -> JsonPrimitive(0)
            RemoteCaptureKind.CAMERA -> JsonPrimitive(1)
            null -> primitive.asString.trim().toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(-1)
        }
    }

    private fun parse(json: String?): JsonElement? {
        if (json.isNullOrBlank()) return null
        return try {
            JsonParser.parseString(json)
        } catch (_: Exception) {
            null
        }
    }
}
