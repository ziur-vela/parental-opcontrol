// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Base64
import android.util.Log
import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.storage.AppInventoryItemDto
import net.opcontrol.parental.storage.AppInventoryRequest
import net.opcontrol.parental.storage.AppRepository
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant

/** Reports the installed launchable apps for the current Android user. */
object AppInventoryReporter {
    private const val TAG = "OpControlInventory"
    private const val ICON_SIZE_PX = 48
    private const val MAX_ICON_BYTES = 16_000

    private data class Meta(
        val packageName: String,
        val identity: String,
        val label: String,
        val version: String?,
        val isSystem: Boolean,
        val installedUtc: String?
    )

    @Synchronized
    fun checkAndQueue(context: Context): Boolean {
        if (!AppRepository.isEnrolled()) return false
        return try {
            val meta = collectMeta(context.applicationContext)
            val signature = signature(meta)
            if (signature == AppRepository.inventoryHash()) return false
            val items = meta.map { item ->
                AppInventoryItemDto(
                    identity = item.identity,
                    displayName = item.label,
                    publisher = if (item.packageName == context.packageName) "OpControl" else null,
                    path = null,
                    source = "android",
                    version = item.version,
                    isSystem = item.isSystem,
                    installedUtc = item.installedUtc,
                    iconPngBase64 = loadIcon(context.applicationContext, item.packageName)
                )
            }
            AppRepository.appendInventory(AppInventoryRequest(items, Instant.now().toString()))
            AppRepository.setInventoryHash(signature)
            DeviceSyncManager.kick()
            true
        } catch (ex: Exception) {
            Log.w(TAG, "App inventory scan failed", ex)
            false
        }
    }

    fun appLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
                .ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    private fun collectMeta(context: Context): List<Meta> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val result = LinkedHashMap<String, Meta>()
        for (resolve in activities) {
            val pkg = resolve.activityInfo?.packageName?.takeIf { it.isNotBlank() } ?: continue
            if (result.containsKey(pkg)) continue
            val appInfo = resolve.activityInfo.applicationInfo
            val label = try {
                pm.getApplicationLabel(appInfo).toString().ifBlank { pkg }
            } catch (_: Exception) {
                pkg
            }
            var version: String? = null
            var installedUtc: String? = null
            try {
                val info = pm.getPackageInfo(pkg, 0)
                version = info.versionName
                if (info.firstInstallTime > 0) {
                    installedUtc = Instant.ofEpochMilli(info.firstInstallTime).toString()
                }
            } catch (_: Exception) {
            }
            val isSystem = try {
                (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            } catch (_: Exception) {
                false
            }
            result[pkg] = Meta(pkg, AppIdentity.forPackage(pkg), label, version, isSystem, installedUtc)
        }
        return result.values.sortedBy { it.label.lowercase() }
    }

    private fun signature(apps: List<Meta>): String {
        val text = apps.map {
            "${it.identity}|${it.version.orEmpty()}|${it.label}|${it.isSystem}|${it.installedUtc.orEmpty()}"
        }.sorted().joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun loadIcon(context: Context, packageName: String): String? {
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = drawableToBitmap(drawable)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            val bytes = out.toByteArray()
            if (bytes.isEmpty() || bytes.size > MAX_ICON_BYTES) return null
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(canvas)
        return bitmap
    }
}
