// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import net.opcontrol.parental.core.MetricsPolicy
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TemperaturePolicy
import net.opcontrol.parental.storage.DeviceMetricsDto
import java.time.Instant

/** Collects CPU, temperature, thermal status, GPU, battery, RAM, storage and uptime for the dashboard. */
object MetricsReporter {
    fun collect(context: Context): DeviceMetricsDto {
        val app = context.applicationContext
        val battery = battery(app)
        val (ramUsed, ramTotal) = memory(app)
        val (diskFree, diskTotal) = storage()
        val uptime = (SystemClock.elapsedRealtime() / 1000L).coerceAtLeast(0L)
        val cpu = CpuUsageReader.collect()
        val cpuTemperature = TemperatureReader.cpuCelsius()
        val temperature = when {
            cpuTemperature != null -> TemperaturePolicy.round1(cpuTemperature) to TemperaturePolicy.SOURCE_CPU
            battery.temperatureCelsius != null -> battery.temperatureCelsius to TemperaturePolicy.SOURCE_BATTERY
            else -> null to null
        }
        val adBlocksSnapshot = AdBlockTracker.snapshot()
        return DeviceMetricsDto(
            cpuPercent = cpu.percent ?: 0,
            ramUsedBytes = ramUsed,
            ramTotalBytes = ramTotal,
            diskFreeBytes = diskFree,
            diskTotalBytes = diskTotal,
            batteryPercent = battery.percent,
            batteryState = battery.state,
            uptimeSeconds = uptime,
            collectedUtc = Instant.now().toString(),
            cpuAvailable = cpu.percent != null,
            connectionType = connectionType(app),
            cpuSource = cpu.source,
            temperatureCelsius = temperature.first,
            temperatureSource = temperature.second,
            thermalStatus = thermalStatus(app),
            gpuPercent = TemperatureReader.gpuPercent(),
            adBlocksToday = adBlocksSnapshot.second,
            adBlocksDate = adBlocksSnapshot.first,
            formFactor = MetricsPolicy.formFactor(app.resources.configuration.smallestScreenWidthDp, TvMode.isTv(app))
        )
    }

    private data class BatteryReading(
        val percent: Int?,
        val state: Int,
        val temperatureCelsius: Double?
    )

    private fun battery(context: Context): BatteryReading {
        var percent: Int? = null
        var plugged = false
        var status = 1
        var temperatureTenths = Int.MIN_VALUE
        try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                percent = MetricsPolicy.batteryPercent(level, scale)
                plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, 1)
                temperatureTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            }
        } catch (_: Exception) {
        }
        if (percent == null) {
            try {
                val manager = context.getSystemService(BatteryManager::class.java)
                percent = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    ?.takeIf { it in 0..100 }
                if (manager?.isCharging == true) {
                    plugged = true
                    if (status == 1) status = MetricsPolicy.BATTERY_STATUS_CHARGING
                }
            } catch (_: Exception) {
            }
        }
        return BatteryReading(
            percent = percent,
            state = MetricsPolicy.batteryState(percent, plugged, status),
            temperatureCelsius = TemperaturePolicy.batteryCelsius(temperatureTenths)
        )
    }

    private fun thermalStatus(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            context.getSystemService(PowerManager::class.java)?.currentThermalStatus?.takeIf { it in 0..6 }
        } catch (_: Exception) {
            null
        }
    }

    private fun memory(context: Context): Pair<Long, Long> {
        return try {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return 0L to 0L
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            val total = info.totalMem.coerceAtLeast(0L)
            val used = (info.totalMem - info.availMem).coerceAtLeast(0L)
            used to total
        } catch (_: Exception) {
            0L to 0L
        }
    }

    private fun storage(): Pair<Long, Long> {
        return try {
            val stats = StatFs(Environment.getDataDirectory().absolutePath)
            stats.availableBytes.coerceAtLeast(0L) to stats.totalBytes.coerceAtLeast(0L)
        } catch (_: Exception) {
            0L to 0L
        }
    }

    private fun connectionType(context: Context): String {
        return try {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            val caps = network?.let { manager.getNetworkCapabilities(it) }
            val connected = caps != null &&
                (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
            val mobile = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            MetricsPolicy.connectionType(connected, wifi, mobile)
        } catch (_: Exception) {
            "none"
        }
    }
}
