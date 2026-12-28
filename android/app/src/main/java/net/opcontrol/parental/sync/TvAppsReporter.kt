// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.util.Base64
import net.opcontrol.parental.storage.TvAppReportItem
import net.opcontrol.parental.storage.TvAppsReportRequest
import net.opcontrol.parental.tv.TvInstalledApps
import java.io.ByteArrayOutputStream
import java.time.Instant

/** Reports the apps a TV can open (leanback or normal launcher) and sends banners once per app version. */
object TvAppsReporter {
    private const val PREFS = "opcontrol_tv_apps"
    private const val KEY_SIGNATURE = "report_signature"
    private const val KEY_SENT = "sent_banners"
    private const val MAX_BANNER_BYTES = 40 * 1024

    data class Prepared(val request: TvAppsReportRequest, val signature: String, val sentKeys: Set<String>)

    fun prepare(context: Context): Prepared {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val signature = prefs.getString(KEY_SIGNATURE, "").orEmpty()
        val sent = prefs.getStringSet(KEY_SENT, emptySet()).orEmpty().toMutableSet()
        val installed = TvInstalledApps.allApps(app)
        val items = installed.map { entry ->
            val version = versionName(app, entry.packageName)
            val sentKey = bannerKey(entry.packageName, version)
            val banner = if (sent.contains(sentKey)) null else bannerBase64(app, entry.packageName)
            TvAppReportItem(
                packageName = entry.packageName,
                label = entry.label,
                version = version,
                bannerWebpBase64 = banner
            )
        }
        val newSignature = installed.joinToString("\n") { "${it.packageName}|${versionName(app, it.packageName)}|${it.label}" }
        return Prepared(TvAppsReportRequest(items, Instant.now().toString()), newSignature, emptySet())
    }

    fun shouldSend(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getString(KEY_SIGNATURE, "").orEmpty()
        val installed = TvInstalledApps.allApps(context.applicationContext)
        val current = installed.joinToString("\n") { "${it.packageName}|${versionName(context, it.packageName)}|${it.label}" }
        return current != previous
    }

    /** A new server starts without this TV's apps and pictures, so everything is sent again. */
    fun reset(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun markSent(context: Context, prepared: Prepared) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sent = prefs.getStringSet(KEY_SENT, emptySet()).orEmpty().toMutableSet()
        for (item in prepared.request.apps) {
            if (!item.bannerWebpBase64.isNullOrBlank()) sent.add(bannerKey(item.packageName, item.version))
        }
        prefs.edit()
            .putString(KEY_SIGNATURE, prepared.signature)
            .putStringSet(KEY_SENT, sent)
            .apply()
    }

    private fun bannerKey(packageName: String, version: String?): String =
        "${packageName.lowercase()}|${version.orEmpty()}"

    private fun versionName(context: Context, packageName: String): String? = try {
        val info = context.packageManager.getPackageInfo(packageName, 0)
        info.versionName ?: info.longVersionCode.toString()
    } catch (_: Exception) {
        null
    }

    private fun bannerBase64(context: Context, packageName: String): String? {
        val drawable = TvInstalledApps.banner(context, packageName) ?: TvInstalledApps.icon(context, packageName) ?: return null
        try {
            val width = 264
            val height = 150
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.parseColor("#1B1442"))
            if (drawable is AdaptiveIconDrawable) {
                val fg = drawable.foreground ?: drawable
                val size = 96
                val left = (width - size) / 2
                val top = (height - size) / 2
                fg.setBounds(left, top, left + size, top + size)
                fg.draw(canvas)
            } else {
                drawable.setBounds(0, 0, width, height)
                drawable.draw(canvas)
            }
            for (quality in intArrayOf(72, 50, 35)) {
                val bytes = ByteArrayOutputStream()
                val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                @Suppress("DEPRECATION")
                bitmap.compress(format, quality, bytes)
                val data = bytes.toByteArray()
                if (data.isNotEmpty() && data.size <= MAX_BANNER_BYTES) {
                    bitmap.recycle()
                    return Base64.encodeToString(data, Base64.NO_WRAP)
                }
            }
            bitmap.recycle()
        } catch (_: Exception) {
        }
        return null
    }
}
