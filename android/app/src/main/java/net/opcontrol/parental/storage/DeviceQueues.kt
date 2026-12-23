// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import com.google.gson.Gson
import java.io.File

class JsonLineQueue(private val file: File) {
    private val gson = Gson()

    @Synchronized
    fun append(value: Any) {
        try {
            file.parentFile?.mkdirs()
            file.appendText(gson.toJson(value) + "\n", Charsets.UTF_8)
            if (file.length() > MAX_FILE_BYTES) {
                val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
                val kept = lines.drop(lines.size / 2)
                file.writeText(kept.joinToString("\n") + if (kept.isEmpty()) "" else "\n", Charsets.UTF_8)
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun readLines(max: Int): List<String> {
        return try {
            if (!file.exists()) emptyList()
            else file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.take(max)
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun removeFirst(count: Int) {
        if (count <= 0) return
        try {
            if (!file.exists()) return
            val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            val remaining = lines.drop(count)
            if (remaining.isEmpty()) {
                file.delete()
            } else {
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(remaining.joinToString("\n") + "\n", Charsets.UTF_8)
                if (!temp.renameTo(file)) {
                    file.writeText(remaining.joinToString("\n") + "\n", Charsets.UTF_8)
                    temp.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun lastLine(): String? {
        return try {
            if (!file.exists()) null
            else file.readLines(Charsets.UTF_8).lastOrNull { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun isEmpty(): Boolean {
        return try {
            !file.exists() || file.length() == 0L
        } catch (_: Exception) {
            true
        }
    }

    @Synchronized
    fun clear() {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MAX_FILE_BYTES = 4L * 1024 * 1024
    }
}

class DeviceQueues(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "queues")

    val usage = JsonLineQueue(File(directory, "usage.jsonl"))
    val tamper = JsonLineQueue(File(directory, "tamper.jsonl"))
    val override = JsonLineQueue(File(directory, "override.jsonl"))
    val visits = JsonLineQueue(File(directory, "visits.jsonl"))
    val blockEvents = JsonLineQueue(File(directory, "block-events.jsonl"))
    val inventory = JsonLineQueue(File(directory, "inventory.jsonl"))
    val location = JsonLineQueue(File(directory, "location.jsonl"))
    val locationStatus = JsonLineQueue(File(directory, "location-status.jsonl"))

    fun clearAll() {
        usage.clear()
        tamper.clear()
        override.clear()
        visits.clear()
        blockEvents.clear()
        inventory.clear()
        location.clear()
        locationStatus.clear()
    }
}
