// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.opcontrol.parental.storage.ChildMessageDto

/**
 * The device HTTP endpoints serialize enums as strings (JsonStringEnumConverter) while the
 * SignalR hub serializes them as numbers. Gson only understands the numeric form, so every HTTP
 * message payload is normalized before parsing.
 */
object MessageJson {
    private val gson = Gson()
    private val directionNames = mapOf(
        "parenttochild" to 0,
        "childtoparent" to 1
    )
    private val statusNames = mapOf(
        "sent" to 0,
        "delivered" to 1,
        "seen" to 2,
        "acknowledged" to 3
    )

    fun decodeDto(json: String?): ChildMessageDto? {
        val element = parse(json) ?: return null
        if (!element.isJsonObject) return null
        return toDto(normalize(element))
    }

    fun decodeList(json: String?): List<ChildMessageDto>? {
        val element = parse(json) ?: return null
        if (!element.isJsonArray) return null
        return element.asJsonArray.mapNotNull { item ->
            if (!item.isJsonObject) null else toDto(normalize(item))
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

    private fun toDto(element: JsonElement?): ChildMessageDto? {
        val obj = element as? JsonObject ?: return null
        return try {
            gson.fromJson(obj, ChildMessageDto::class.java)
        } catch (_: Exception) {
            null
        }
    }

    private fun normalize(element: JsonElement): JsonElement {
        if (element.isJsonArray) {
            val out = JsonArray()
            element.asJsonArray.forEach { out.add(normalize(it)) }
            return out
        }
        if (!element.isJsonObject) return element
        val source = element.asJsonObject
        val copy = JsonObject()
        for ((key, value) in source.entrySet()) {
            copy.add(
                key,
                when {
                    key.equals("direction", ignoreCase = true) -> normalizedEnum(value, directionNames)
                    key.equals("status", ignoreCase = true) -> normalizedEnum(value, statusNames)
                    else -> value
                }
            )
        }
        return copy
    }

    private fun normalizedEnum(value: JsonElement, names: Map<String, Int>): JsonElement {
        if (value.isJsonNull) return JsonNull.INSTANCE
        if (!value.isJsonPrimitive) return JsonNull.INSTANCE
        val primitive = value.asJsonPrimitive
        if (primitive.isNumber) return primitive
        if (!primitive.isString) return JsonNull.INSTANCE
        val raw = primitive.asString.trim()
        raw.toIntOrNull()?.let { return JsonPrimitive(it) }
        val normalized = raw.lowercase().replace("_", "").replace("-", "").replace(" ", "")
        val mapped = names[normalized] ?: return JsonNull.INSTANCE
        return JsonPrimitive(mapped)
    }
}
