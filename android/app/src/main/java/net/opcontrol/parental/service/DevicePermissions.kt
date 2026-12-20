// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

object DevicePermissions {
    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, LockAccessibilityService::class.java).flattenToString()
        val expectedShort = ComponentName(context, LockAccessibilityService::class.java).flattenToShortString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expectedComponent = ComponentName(context, LockAccessibilityService::class.java)
        return enabled.split(':').any { item ->
            if (item.equals(expected, ignoreCase = true) || item.equals(expectedShort, ignoreCase = true)) {
                true
            } else {
                val parsed = ComponentName.unflattenFromString(item)
                parsed == expectedComponent
            }
        }
    }

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(PowerManager::class.java)
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Exception) {
            false
        }
    }

    data class SetupStatus(
        val accessibility: Boolean,
        val usageAccess: Boolean,
        val notifications: Boolean,
        val batteryUnrestricted: Boolean
    ) {
        val allDone: Boolean get() = accessibility && usageAccess && notifications && batteryUnrestricted
        val missingRequired: List<String> get() = buildList {
            if (!accessibility) add("accessibility")
            if (!usageAccess) add("usage")
            if (!notifications) add("notifications")
            if (!batteryUnrestricted) add("battery")
        }
    }

    fun status(context: Context): SetupStatus = SetupStatus(
        accessibility = isAccessibilityEnabled(context),
        usageAccess = hasUsageAccess(context),
        notifications = hasNotificationPermission(context),
        batteryUnrestricted = isIgnoringBatteryOptimizations(context)
    )
}
