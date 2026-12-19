// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import com.google.gson.Gson
import java.io.File

class StateCache(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val gson = Gson()

    @Synchronized
    fun load(): DeviceStateDto? {
        return try {
            if (!file.exists()) null else gson.fromJson(file.readText(Charsets.UTF_8), DeviceStateDto::class.java)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun save(state: DeviceStateDto) {
        try {
            val temp = File(file.parentFile, "$FILE_NAME.tmp")
            temp.writeText(gson.toJson(state), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(gson.toJson(state), Charsets.UTF_8)
                temp.delete()
            }
        } catch (_: Exception) {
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
        private const val FILE_NAME = "device-state.json"
    }
}
