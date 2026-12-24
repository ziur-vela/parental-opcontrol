// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

object DeviceSettings {
    fun openAccessibility(context: Context) {
        start(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openUsageAccess(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            intent.data = Uri.parse("package:${context.packageName}")
            start(context, intent)
        } catch (_: Exception) {
            start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    fun openNotificationSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            start(context, intent)
        } catch (_: Exception) {
            openAppInfo(context)
        }
    }

    fun openAppInfo(context: Context) {
        start(
            context,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        )
    }

    fun openLocationSettings(context: Context) {
        start(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    fun openAppLocationSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
            start(context, intent)
        } catch (_: Exception) {
            openAppInfo(context)
        }
    }

    fun openAppUpdateSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            start(context, intent)
        } catch (_: Exception) {
            openAppInfo(context)
        }
    }

    fun openVpnSettings(context: Context) {
        try {
            start(context, Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (_: Exception) {
            start(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openPrivateDnsSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            start(context, Intent(Settings.ACTION_SETTINGS))
            return
        }
        try {
            start(context, Intent("android.settings.PRIVATE_DNS_SETTINGS"))
        } catch (_: Exception) {
            start(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        try {
            val component = android.content.ComponentName(context, MediaControlListenerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val detail = Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS").apply {
                    putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", component.flattenToString())
                }
                try {
                    start(context, detail)
                    return
                } catch (_: Exception) {
                }
            }
            start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            try {
                start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            start(context, intent)
        } catch (_: Exception) {
            try {
                start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Android closes this page at once when it is started as a new task, so the screen that shows the
     * button has to launch it for a result instead of using [start].
     */
    fun deviceAdminIntent(context: Context): Intent =
        Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                android.content.ComponentName(context, ParentalDeviceAdminReceiver::class.java)
            )
            putExtra(
                android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                context.getString(net.opcontrol.parental.R.string.setup_device_admin_explanation)
            )
        }

    fun openDigitalAssistantSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }

    fun openPowerButtonAssistantSettings(context: Context) {
        val candidates = listOf(
            "com.android.settings.power.POWER_MENU_SETTINGS",
            "com.android.settings.gestures.GESTURE_SETTINGS",
            "com.android.settings.gestures.GESTURES_SETTINGS",
            "com.android.settings.GESTURE_SETTINGS",
            "android.settings.SYSTEM_SETTINGS",
            "com.android.settings.SYSTEM_SETTINGS",
            Settings.ACTION_SETTINGS
        )
        for (action in candidates) {
            try {
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }

    private fun start(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
