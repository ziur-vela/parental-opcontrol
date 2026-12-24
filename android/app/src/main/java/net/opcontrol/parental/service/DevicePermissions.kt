// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.location.LocationManager
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import net.opcontrol.parental.core.AlwaysOnVpnPolicy
import net.opcontrol.parental.core.LunaPowerButtonPolicy
import net.opcontrol.parental.core.PowerButtonAssistantState
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.core.LocationPermissionPolicy
import net.opcontrol.parental.core.LocationPermissionReport

object DevicePermissions {
    data class PrivateDnsStatus(val active: Boolean, val serverName: String?)

    fun privateDnsStatus(context: Context): PrivateDnsStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return PrivateDnsStatus(false, null)
        return try {
            val manager = context.getSystemService(ConnectivityManager::class.java)
                ?: return PrivateDnsStatus(false, null)
            var active = false
            var serverName: String? = null
            for (network in manager.allNetworks) {
                val capabilities = manager.getNetworkCapabilities(network)
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) continue
                val properties = manager.getLinkProperties(network) ?: continue
                if (properties.isPrivateDnsActive) {
                    active = true
                    val name = properties.privateDnsServerName
                    if (!name.isNullOrBlank()) serverName = name
                }
            }
            PrivateDnsStatus(active, serverName)
        } catch (_: Exception) {
            PrivateDnsStatus(false, null)
        }
    }

    fun privateDnsMode(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            Settings.Global.getString(
                context.applicationContext.contentResolver,
                "private_dns_mode"
            )?.lowercase()
        } catch (_: Exception) {
            null
        }
    }

    fun isPrivateDnsHostname(context: Context): Boolean {
        val status = privateDnsStatus(context)
        return status.active && !status.serverName.isNullOrBlank()
    }

    fun hasVpnConsent(context: Context): Boolean {
        return try {
            VpnService.prepare(context.applicationContext) == null
        } catch (_: Exception) {
            false
        }
    }

    fun isAlwaysOnVpnEnabled(context: Context): Boolean {
        return try {
            val resolver = context.applicationContext.contentResolver
            val app = Settings.Secure.getString(resolver, "always_on_vpn_app")
            val lockdown = Settings.Secure.getString(resolver, "always_on_vpn_lockdown")
            AlwaysOnVpnPolicy.isReady(app, lockdown, context.packageName)
        } catch (_: Exception) {
            false
        }
    }

    fun vpnCutsInternet(context: Context): Boolean {
        return try {
            val resolver = context.applicationContext.contentResolver
            AlwaysOnVpnPolicy.cutsInternet(
                Settings.Secure.getString(resolver, "always_on_vpn_app"),
                Settings.Secure.getString(resolver, "always_on_vpn_lockdown"),
                context.packageName
            )
        } catch (_: Exception) {
            false
        }
    }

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

    fun hasFineLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationServiceEnabled(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(LocationManager::class.java)
            if (manager == null) false
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) manager.isLocationEnabled
            else manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
            false
        }
    }

    fun locationReport(context: Context): LocationPermissionReport = LocationPermissionPolicy.classify(
        fineGranted = hasFineLocationPermission(context),
        coarseGranted = hasCoarseLocationPermission(context),
        backgroundGranted = hasBackgroundLocationPermission(context),
        sdkInt = Build.VERSION.SDK_INT,
        locationEnabled = isLocationServiceEnabled(context)
    )

    fun hasPhoneStatePermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCameraPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    fun hasNotificationListenerAccess(context: Context): Boolean {
        return try {
            val expected = ComponentName(context, MediaControlListenerService::class.java)
            val flatFull = expected.flattenToString()
            val flatShort = expected.flattenToShortString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            enabled.split(':').any { item ->
                val trimmed = item.trim()
                trimmed.equals(flatFull, ignoreCase = true) ||
                    trimmed.equals(flatShort, ignoreCase = true) ||
                    ComponentName.unflattenFromString(trimmed) == expected
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isAssistantRoleHeld(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val manager = context.getSystemService(android.app.role.RoleManager::class.java)
                if (manager != null &&
                    manager.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT) &&
                    manager.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
                ) {
                    return true
                }
            }
            val resolver = context.applicationContext.contentResolver
            val pkg = context.packageName
            val assistant = Settings.Secure.getString(resolver, "assistant")
            val voice = Settings.Secure.getString(resolver, "voice_interaction_service")
            assistant?.startsWith("$pkg/") == true || voice?.startsWith("$pkg/") == true
        } catch (_: Exception) {
            false
        }
    }

    fun powerButtonAssistantState(context: Context): PowerButtonAssistantState {
        return try {
            val resolver = context.applicationContext.contentResolver
            LunaPowerButtonPolicy.resolve(
                Settings.Global.getString(resolver, LunaPowerButtonPolicy.POWER_BUTTON_LONG_PRESS),
                Settings.Secure.getString(resolver, LunaPowerButtonPolicy.SECURE_POWER_BUTTON_LONG_PRESS),
                Settings.Secure.getString(resolver, LunaPowerButtonPolicy.SECURE_ASSIST_LONG_PRESS_HOME)
            )
        } catch (_: Exception) {
            PowerButtonAssistantState.UNKNOWN
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
            val component = ComponentName(context, ParentalDeviceAdminReceiver::class.java)
            dpm?.isAdminActive(component) == true
        } catch (_: Exception) {
            false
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

    fun canRequestPackageInstalls(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.applicationContext.packageManager.canRequestPackageInstalls()
            } else {
                true
            }
        } catch (_: Exception) {
            false
        }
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
        val batteryUnrestricted: Boolean,
        val vpnActive: Boolean,
        val vpnConsent: Boolean,
        val privateDnsOk: Boolean,
        val privateDnsHostname: String?,
        val alwaysOnVpn: Boolean,
        val phoneState: Boolean = false,
        val camera: Boolean = false,
        val deviceAdmin: Boolean = false,
        val mediaListener: Boolean = false,
        val assistant: Boolean = false,
        val powerButtonAssistant: PowerButtonAssistantState = PowerButtonAssistantState.UNKNOWN,
        val locationFine: Boolean = false,
        val locationCoarse: Boolean = false,
        val locationBackground: Boolean = true,
        val locationEnabled: Boolean = false,
        val canInstallUpdates: Boolean = true
    ) {
        val locationForeground: Boolean get() = locationFine || locationCoarse
        val locationPrecise: Boolean get() = locationFine
        val locationSetupComplete: Boolean get() = locationFine && locationBackground && locationEnabled
        val allDone: Boolean
            get() = accessibility && usageAccess && notifications && batteryUnrestricted &&
                vpnActive && privateDnsOk && alwaysOnVpn && phoneState && camera && locationSetupComplete
        val missingRequired: List<String> get() = buildList {
            if (!accessibility) add("accessibility")
            if (!usageAccess) add("usage")
            if (!notifications) add("notifications")
            if (!batteryUnrestricted) add("battery")
            if (!vpnActive) add("vpn")
            if (!privateDnsOk) add("privateDns")
            if (!alwaysOnVpn) add("alwaysOnVpn")
            if (!phoneState) add("phone")
            if (!camera) add("camera")
            if (!locationSetupComplete) add("location")
        }
    }

    fun status(context: Context): SetupStatus {
        val privateDns = privateDnsStatus(context)
        val privateDnsOk = !(privateDns.active && !privateDns.serverName.isNullOrBlank())
        val vpnConsent = hasVpnConsent(context)
        val report = locationReport(context)
        return SetupStatus(
            accessibility = isAccessibilityEnabled(context),
            usageAccess = hasUsageAccess(context),
            notifications = hasNotificationPermission(context),
            batteryUnrestricted = isIgnoringBatteryOptimizations(context),
            vpnActive = AppRepository.vpnActive.value,
            vpnConsent = vpnConsent,
            privateDnsOk = privateDnsOk,
            privateDnsHostname = privateDns.serverName,
            alwaysOnVpn = isAlwaysOnVpnEnabled(context),
            phoneState = hasPhoneStatePermission(context),
            camera = hasCameraPermission(context),
            deviceAdmin = isDeviceAdminActive(context),
            mediaListener = hasNotificationListenerAccess(context),
            assistant = isAssistantRoleHeld(context),
            powerButtonAssistant = powerButtonAssistantState(context),
            locationFine = report.precise,
            locationCoarse = hasCoarseLocationPermission(context),
            locationBackground = report.background,
            locationEnabled = report.locationEnabled,
            canInstallUpdates = canRequestPackageInstalls(context)
        )
    }
}
