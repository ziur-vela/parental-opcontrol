// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build

/**
 * Prepare-only Device Owner path: suspended packages cannot run at all and are
 * stopped by the system. No Device Owner provisioning is done here.
 */
class DeviceOwnerEnforcer(context: Context) {
    private val appContext = context.applicationContext
    private val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(appContext, ParentalDeviceAdminReceiver::class.java)

    fun isDeviceOwner(): Boolean = try {
        dpm?.isDeviceOwnerApp(appContext.packageName) == true
    } catch (_: Exception) {
        false
    }

    fun suspendPackage(packageName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val failed = dpm?.setPackagesSuspended(admin, arrayOf(packageName), true)
            failed != null && failed.isEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun unsuspendPackage(packageName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val failed = dpm?.setPackagesSuspended(admin, arrayOf(packageName), false)
            failed != null && failed.isEmpty()
        } catch (_: Exception) {
            false
        }
    }
}
