// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class TvAppConfig(
    val packageName: String = "",
    val label: String = "",
    val name: String = "",
    val pictureMode: String = PICTURE_APP,
    val color: String = DEFAULT_COLOR,
    val customPictureUri: String? = null
) {
    val identity: String get() = AppIdentity.forPackage(packageName)
    val displayName: String get() = name.trim().ifEmpty { label.trim().ifEmpty { packageName } }

    companion object {
        const val PICTURE_APP = "app"
        const val PICTURE_COLOR = "color"
        const val PICTURE_CUSTOM = "custom"
        const val DEFAULT_COLOR = "#ff8fb1"
        val PICTURE_MODES = setOf(PICTURE_APP, PICTURE_COLOR, PICTURE_CUSTOM)
        val COLORS = listOf("#ff8fb1", "#3ddc97", "#5b8cff", "#ffb547", "#b18cff", "#ffffff")
    }
}

/**
 * One versioned JSON document with everything the TV home screen looks like and shows.
 * Part 2 will sync this document with the server.
 */
data class TvHomeConfig(
    val version: Int = VERSION,
    val initialized: Boolean = false,
    val apps: List<TvAppConfig> = emptyList(),
    val theme: String = THEME_SPACE,
    val customWallpaperUri: String? = null,
    val movingBackground: Boolean = true,
    val showClock: Boolean = true,
    val showTimeLeft: Boolean = true,
    val showAppNames: Boolean = true,
    val sounds: Boolean = true,
    val mainScreenChosen: Boolean = false
) {
    /** The drawn scenes have characters that move; pictures have none. */
    val usesPictures: Boolean get() = theme == THEME_PICTURE || theme == THEME_SHOW

    fun withApp(updated: TvAppConfig): TvHomeConfig =
        copy(apps = apps.map { if (it.packageName.equals(updated.packageName, ignoreCase = true)) updated else it })

    fun removeApp(packageName: String): TvHomeConfig =
        copy(apps = apps.filterNot { it.packageName.equals(packageName, ignoreCase = true) })

    fun moveApp(packageName: String, delta: Int): TvHomeConfig {
        val index = apps.indexOfFirst { it.packageName.equals(packageName, ignoreCase = true) }
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, apps.size - 1)
        if (target == index) return this
        val list = apps.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        return copy(apps = list)
    }

    /** Puts the apps in this order; an app that is not in the list keeps its place at the end. */
    fun ordered(packages: List<String>): TvHomeConfig {
        val place = packages.withIndex().associate { it.value.lowercase() to it.index }
        return copy(apps = apps.sortedBy { place[it.packageName.lowercase()] ?: Int.MAX_VALUE })
    }

    fun addApp(app: TvAppConfig): TvHomeConfig {
        if (apps.any { it.packageName.equals(app.packageName, ignoreCase = true) }) return this
        if (apps.size >= MAX_APPS) return this
        return copy(apps = apps + app, initialized = true)
    }

    companion object {
        const val VERSION = 1
        const val THEME_SPACE = "space"
        const val THEME_TREEHOUSE = "treehouse"
        const val THEME_PICTURE = "picture"
        const val THEME_SHOW = "show"
        const val MAX_APPS = 50
        val THEMES = setOf(THEME_SPACE, THEME_TREEHOUSE, THEME_PICTURE, THEME_SHOW)
    }
}

object TvHomeConfigCodec {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun defaults(): TvHomeConfig = TvHomeConfig()

    fun toJson(config: TvHomeConfig): String {
        val root = JsonObject()
        root.addProperty("version", TvHomeConfig.VERSION)
        root.addProperty("initialized", config.initialized)
        root.addProperty("theme", config.theme)
        if (config.customWallpaperUri != null) root.addProperty("customWallpaperUri", config.customWallpaperUri)
        root.addProperty("movingBackground", config.movingBackground)
        root.addProperty("showClock", config.showClock)
        root.addProperty("showTimeLeft", config.showTimeLeft)
        root.addProperty("showAppNames", config.showAppNames)
        root.addProperty("sounds", config.sounds)
        root.addProperty("mainScreenChosen", config.mainScreenChosen)
        val apps = JsonArray()
        for (app in config.apps) {
            val item = JsonObject()
            item.addProperty("packageName", app.packageName)
            item.addProperty("label", app.label)
            item.addProperty("name", app.name)
            item.addProperty("pictureMode", app.pictureMode)
            item.addProperty("color", app.color)
            if (app.customPictureUri != null) item.addProperty("customPictureUri", app.customPictureUri)
            apps.add(item)
        }
        root.add("apps", apps)
        return gson.toJson(root)
    }

    /** Strict for server documents: returns null when damaged or from an unknown version. */
    fun parseStrict(raw: String?): TvHomeConfig? {
        if (raw.isNullOrBlank()) return null
        return try {
            val element = JsonParser.parseString(raw)
            if (!element.isJsonObject) return null
            val obj = element.asJsonObject
            val version = int(obj, "version", 0)
            if (version <= 0 || version > TvHomeConfig.VERSION) return null
            val appsNode = obj.get("apps")
            if (appsNode != null && !appsNode.isJsonArray) return null
            val appsArray = appsNode?.asJsonArray
            if (appsArray != null) {
                for (entry in appsArray) {
                    if (entry == null || !entry.isJsonObject) return null
                    if (string(entry.asJsonObject, "packageName").trim().isEmpty()) return null
                }
            }
            parseObject(obj)
        } catch (_: Exception) {
            null
        }
    }

    /** Never throws: a damaged file or an unknown version falls back to defaults. */
    fun parse(raw: String?): TvHomeConfig {
        if (raw.isNullOrBlank()) return defaults()
        return try {
            val element = JsonParser.parseString(raw)
            if (!element.isJsonObject) return defaults()
            parseObject(element.asJsonObject)
        } catch (_: Exception) {
            defaults()
        }
    }

    private fun parseObject(obj: JsonObject): TvHomeConfig {
        val version = int(obj, "version", 0)
        if (version <= 0 || version > TvHomeConfig.VERSION) return defaults()
        val apps = ArrayList<TvAppConfig>()
        val array = obj.get("apps")
        if (array != null && array.isJsonArray) {
            for (entry in array.asJsonArray) {
                if (entry == null || !entry.isJsonObject) continue
                val item = entry.asJsonObject
                val pkg = clean(string(item, "packageName"), 128)
                if (pkg.isEmpty()) continue
                if (apps.any { it.packageName.equals(pkg, ignoreCase = true) }) continue
                val label = clean(string(item, "label"), 80)
                val name = clean(string(item, "name"), 40)
                val mode = string(item, "pictureMode").trim().lowercase()
                    .takeIf { it in TvAppConfig.PICTURE_MODES } ?: TvAppConfig.PICTURE_APP
                val color = normalizeColor(string(item, "color"))
                val uri = string(item, "customPictureUri").trim().takeIf { it.isNotEmpty() }?.take(1024)
                apps.add(TvAppConfig(pkg, label, name, mode, color, uri))
                if (apps.size >= TvHomeConfig.MAX_APPS) break
            }
        }
        val theme = string(obj, "theme").trim().lowercase()
            .takeIf { it in TvHomeConfig.THEMES } ?: TvHomeConfig.THEME_SPACE
        val wallpaper = string(obj, "customWallpaperUri").trim().takeIf { it.isNotEmpty() }?.take(1024)
        return TvHomeConfig(
            version = TvHomeConfig.VERSION,
            initialized = bool(obj, "initialized", false),
            apps = apps,
            theme = theme,
            customWallpaperUri = wallpaper,
            movingBackground = bool(obj, "movingBackground", true),
            showClock = bool(obj, "showClock", true),
            showTimeLeft = bool(obj, "showTimeLeft", true),
            showAppNames = bool(obj, "showAppNames", true),
            sounds = bool(obj, "sounds", true),
            mainScreenChosen = bool(obj, "mainScreenChosen", false)
        )
    }

    private fun string(obj: JsonObject, name: String): String {
        val value: JsonElement = obj.get(name) ?: return ""
        return try {
            if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun bool(obj: JsonObject, name: String, fallback: Boolean): Boolean {
        val value = obj.get(name) ?: return fallback
        return try {
            if (value.isJsonPrimitive && value.asJsonPrimitive.isBoolean) value.asBoolean else fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun int(obj: JsonObject, name: String, fallback: Int): Int {
        val value = obj.get(name) ?: return fallback
        return try {
            if (value.isJsonPrimitive && value.asJsonPrimitive.isNumber) value.asInt else fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun clean(value: String, max: Int): String =
        value.replace(Regex("[\\p{Cntrl}]"), " ").trim().take(max)

    private fun normalizeColor(value: String): String {
        val v = value.trim().lowercase()
        return if (v in TvAppConfig.COLORS) v else TvAppConfig.DEFAULT_COLOR
    }
}
