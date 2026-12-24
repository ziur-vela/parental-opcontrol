// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

enum class RemovalScreen(val detail: String) {
    NONE(""),
    APP_INFO("android-app-info"),
    UNINSTALL("android-uninstall-dialog"),
    LOCATION_PERMISSION("android-location-permission")
}

/**
 * Conservative detection of an attempt to open this app's own App info page or
 * uninstall dialog. Anything else in Settings is left alone.
 */
object TamperGuard {
    val WATCHED_PACKAGES: Set<String> = setOf(
        "com.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    private val APP_INFO_CLASS_MARKERS = listOf(
        "installedappdetails",
        "appinfodashboard",
        "appinfoactivity",
        "installedappdetailsactivity"
    )

    private val APP_INFO_TEXTS = listOf(
        "app info",
        "application info",
        "informacion de la app",
        "información de la app",
        "información de aplicación",
        "informacion de aplicacion"
    )

    private val LOCATION_MARKERS = listOf(
        "location",
        "ubicacion",
        "allow all the time",
        "permitir todo el tiempo",
        "while using the app",
        "solo al usar la app",
        "precise",
        "precisa"
    )

    private val UNINSTALL_MARKERS = listOf(
        "uninstall",
        "desinstalar",
        "remove app",
        "quitar app"
    )

    fun detect(
        packageName: String?,
        className: String?,
        texts: List<String>,
        ourPackage: String,
        appLabels: List<String>
    ): RemovalScreen {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty() || pkg !in WATCHED_PACKAGES) return RemovalScreen.NONE
        val normalizedClass = normalize(className.orEmpty())
        val normalizedTexts = texts.map { normalize(it) }.filter { it.isNotEmpty() }
        val markers = buildList {
            add(normalize(ourPackage))
            addAll(appLabels.map { normalize(it) })
        }.filter { it.isNotEmpty() }
        val mentionsUs = markers.any { marker ->
            normalizedClass.contains(marker) || normalizedTexts.any { it.contains(marker) }
        }
        if (!mentionsUs) return RemovalScreen.NONE

        val uninstall = normalizedClass.contains("uninstall") ||
            normalizedTexts.any { text -> UNINSTALL_MARKERS.any { text.contains(it) } }
        if (uninstall) return RemovalScreen.UNINSTALL

        val permissionClass = normalizedClass.contains("permission") || normalizedClass.contains("location")
        val locationMention = normalizedClass.contains("location") ||
            normalizedTexts.any { text -> LOCATION_MARKERS.any { text.contains(it) } }
        val permissionPage = permissionClass ||
            normalizedTexts.any { it == "permissions" || it == "permisos" } ||
            normalizedTexts.any { it.contains("allow all the time") || it.contains("permitir todo el tiempo") }
        if (locationMention && permissionPage) return RemovalScreen.LOCATION_PERMISSION

        val appInfo = APP_INFO_CLASS_MARKERS.any { normalizedClass.contains(it) } ||
            normalizedTexts.any { text -> APP_INFO_TEXTS.any { marker -> text == marker || text.contains(marker) } }
        if (appInfo) return RemovalScreen.APP_INFO
        return RemovalScreen.NONE
    }

    /**
     * While a parent is still working through the first setup, the settings pages of this app stay open.
     * App info has an Uninstall button on it, so it looks like a removal attempt. The real uninstall
     * dialog belongs to the package installer and is guarded from the start.
     */
    fun effective(detected: RemovalScreen, packageName: String?, setupCompleted: Boolean): RemovalScreen {
        if (setupCompleted) return detected
        val installer = packageName?.trim()?.lowercase(Locale.ROOT)?.endsWith("packageinstaller") == true
        return if (detected == RemovalScreen.UNINSTALL && installer) detected else RemovalScreen.NONE
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT)
            .replace('á', 'a')
            .replace('é', 'e')
            .replace('í', 'i')
            .replace('ó', 'o')
            .replace('ú', 'u')
            .replace('\'', ' ')
}
