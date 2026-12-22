// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

data class AppUsageEntry(
    val identity: String,
    val displayName: String? = null,
    val usedTodaySeconds: Int = 0,
    val limitMinutes: Int? = null,
    val alwaysAllowed: Boolean = false
)

/**
 * Per-app list visibility rules for Android. Daily screen-time totals still
 * count every interval on the server; only these per-app lists hide system,
 * launcher, our own app and automated force-stop visit rows.
 */
object AppUsageVisibility {
    const val ANDROID_DEVICE_IDENTITY = "android:device"
    const val ANDROID_AUTOMATION_IDENTITY = "android:automation"

    val ANDROID_SYSTEM_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.settings.intelligence",
        "com.android.providers.settings",
        "com.android.phone",
        "com.android.dialer",
        "com.android.server.telecom",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.permissioncontroller",
        "com.google.android.packageinstaller",
        "net.opcontrol.parental"
    )

    val ANDROID_LAUNCHER_PACKAGES = setOf(
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        "org.lineageos.trebuchet",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.googlequicksearchbox",
        "com.miui.home",
        "com.sec.android.app.launcher",
        "com.huawei.android.launcher",
        "com.honor.launcher",
        "com.oppo.launcher",
        "com.coloros.launcher",
        "com.vivo.launcher",
        "com.oneplus.launcher",
        "com.asus.launcher",
        "com.motorola.launcher3"
    )

    fun packageName(identity: String?): String? {
        val value = (identity ?: "").trim()
        if (!value.startsWith("android:", ignoreCase = true)) return null
        val pkg = value.substringAfter("android:").trim()
        return pkg.takeIf { it.isNotEmpty() && it != "device" && it != "automation" }
    }

    fun isExcluded(
        identity: String?,
        launcherPackages: Set<String> = emptySet(),
        ownPackage: String? = null,
        displayName: String? = null
    ): Boolean {
        val id = (identity ?: "").trim()
        if (id.equals(ANDROID_DEVICE_IDENTITY, ignoreCase = true) ||
            id.equals(ANDROID_AUTOMATION_IDENTITY, ignoreCase = true)
        ) return true
        val pkg = packageName(id) ?: return false
        if (pkg.lowercase() in ANDROID_SYSTEM_PACKAGES.map { it.lowercase() }.toSet()) return true
        if (pkg.lowercase() in ANDROID_LAUNCHER_PACKAGES.map { it.lowercase() }.toSet()) return true
        if (launcherPackages.any { it.equals(pkg, ignoreCase = true) }) return true
        if (!ownPackage.isNullOrBlank() && pkg.equals(ownPackage, ignoreCase = true)) return true
        if (displayName?.contains("opcontrol", ignoreCase = true) == true) return true
        return false
    }

    fun resolveLabel(
        identity: String?,
        serverDisplayName: String? = null,
        ruleDisplayName: String? = null,
        packageLabel: String? = null
    ): String {
        val id = (identity ?: "").trim()
        val candidate = listOf(ruleDisplayName, serverDisplayName, packageLabel)
            .firstOrNull { !it.isNullOrBlank() }
        if (candidate != null) return candidate.trim()
        return id.removePrefix("android:").ifBlank { id }
    }

    fun visibleUsages(
        entries: List<AppUsageEntry>,
        launcherPackages: Set<String> = emptySet(),
        ownPackage: String? = null,
        ruleLabels: Map<String, String> = emptyMap(),
        packageLabel: (String) -> String? = { null }
    ): List<AppUsageEntry> {
        return entries.mapNotNull { entry ->
            val id = entry.identity
            val ruleLabel = ruleLabels.entries
                .firstOrNull { (key, _) -> key.trim().equals(id.trim(), ignoreCase = true) }
                ?.value
            val pkg = packageName(id)
            val label = resolveLabel(
                id,
                entry.displayName,
                ruleLabel,
                if (pkg != null) packageLabel(pkg) else null
            )
            if (isExcluded(id, launcherPackages, ownPackage, label)) null
            else entry.copy(displayName = label)
        }
    }
}
