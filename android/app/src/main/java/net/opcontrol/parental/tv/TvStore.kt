// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import com.google.gson.Gson
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvCrashGuard
import net.opcontrol.parental.core.TvCrashGuardState
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.core.TvHomeConfigCodec
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TvSettingsGuard
import net.opcontrol.parental.storage.TamperEventDto
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.TvConfigEnvelopeDto
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.sync.DeviceSyncManager
import java.time.Instant
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Local notifications when the TV layout or one of its pictures changes. */
object TvConfigBus {
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
    fun add(listener: () -> Unit) { listeners.add(listener) }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    fun notifyChanged() {
        for (listener in listeners) {
            try { listener() } catch (_: Exception) {
            }
        }
    }
}

class TvConfigStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun load(): TvHomeConfig = TvHomeConfigCodec.parse(prefs.getString(KEY_CONFIG, null))

    @Synchronized
    fun revision(): Int = prefs.getInt(KEY_REVISION, 0)

    @Synchronized
    fun hasPending(): Boolean = prefs.getBoolean(KEY_PENDING, false)

    @Synchronized
    fun pendingBaseRevision(): Int = prefs.getInt(KEY_BASE_REVISION, 0)

    @Synchronized
    fun save(config: TvHomeConfig) {
        prefs.edit().putString(KEY_CONFIG, TvHomeConfigCodec.toJson(config)).apply()
    }

    /** A parent edit on the TV: saved locally and queued for the server. */
    @Synchronized
    fun update(block: (TvHomeConfig) -> TvHomeConfig): TvHomeConfig {
        val updated = block(load())
        prefs.edit()
            .putString(KEY_CONFIG, TvHomeConfigCodec.toJson(updated))
            .putBoolean(KEY_PENDING, true)
            .putInt(KEY_BASE_REVISION, revision())
            .apply()
        TvServerPictures.syncHashes(app, TvServerPictures.hashesOf(updated))
        TvConfigBus.notifyChanged()
        net.opcontrol.parental.service.DnsVpnService.onTvAppsChanged()
        DeviceSyncManager.kick()
        return updated
    }

    /** Server version: newest revision wins; a damaged document never replaces a good one. */
    @Synchronized
    fun applyServer(context: Context, envelope: TvConfigEnvelopeDto?): Boolean {
        val incoming = envelope?.revision ?: return false
        if (incoming <= revision()) return false
        val parsed = TvHomeConfigCodec.parseStrict(envelope?.configJson) ?: return false
        prefs.edit()
            .putString(KEY_CONFIG, TvHomeConfigCodec.toJson(parsed))
            .putInt(KEY_REVISION, incoming)
            .putString(KEY_UPDATED_BY, envelope?.updatedBy.orEmpty())
            .putString(KEY_UPDATED_UTC, envelope?.updatedUtc.orEmpty())
            .putBoolean(KEY_PENDING, false)
            .putInt(KEY_BASE_REVISION, incoming)
            .apply()
        TvServerPictures.syncHashes(context.applicationContext, TvServerPictures.hashesOf(parsed))
        TvConfigBus.notifyChanged()
        net.opcontrol.parental.service.DnsVpnService.onTvAppsChanged()
        return true
    }

    /**
     * The TV leaves its family: the look stays on the TV, but its history with that server ends.
     * Otherwise the next server would look older than this TV and neither would accept the other.
     */
    @Synchronized
    fun forgetServer() {
        val config = load()
        val own = config.copy(
            apps = config.apps.map {
                if (it.customPictureUri?.startsWith("server:") == true)
                    it.copy(customPictureUri = null, pictureMode = net.opcontrol.parental.core.TvAppConfig.PICTURE_APP)
                else it
            },
            theme = if (config.customWallpaperUri?.startsWith("server:") == true && config.theme == TvHomeConfig.THEME_PICTURE)
                TvHomeConfig.THEME_SPACE else config.theme,
            customWallpaperUri = config.customWallpaperUri?.takeUnless { it.startsWith("server:") }
        )
        prefs.edit()
            .putString(KEY_CONFIG, TvHomeConfigCodec.toJson(own))
            .remove(KEY_REVISION)
            .remove(KEY_BASE_REVISION)
            .remove(KEY_UPDATED_BY)
            .remove(KEY_UPDATED_UTC)
            .putBoolean(KEY_PENDING, own.initialized)
            .apply()
        TvConfigBus.notifyChanged()
    }

    @Synchronized
    fun clearPending() {
        prefs.edit().putBoolean(KEY_PENDING, false).apply()
    }

    companion object {
        const val PREFS = "opcontrol_tv_home"
        const val KEY_CONFIG = "home_config_json"
        const val KEY_REVISION = "server_revision"
        const val KEY_UPDATED_BY = "server_updated_by"
        const val KEY_UPDATED_UTC = "server_updated_utc"
        const val KEY_PENDING = "sync_pending"
        const val KEY_BASE_REVISION = "sync_base_revision"
    }
}

/**
 * Server pictures: downloaded with the device credentials by content hash into private app
 * storage, decoded off the UI thread, cached, and removed when the layout stops using them.
 */
object TvServerPictures {
    private val executor = Executors.newSingleThreadExecutor()
    private val cache = ConcurrentHashMap<String, Bitmap>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    @Volatile var generation: Int = 0
        private set

    fun hashesOf(config: TvHomeConfig): Set<String> {
        val result = HashSet<String>()
        fun add(uri: String?) {
            if (uri != null && uri.startsWith("server:")) {
                val hash = uri.removePrefix("server:").trim().lowercase()
                if (hash.matches(Regex("[0-9a-f]{64}"))) result.add(hash)
            }
        }
        add(config.customWallpaperUri)
        for (app in config.apps) add(app.customPictureUri)
        return result
    }

    fun bitmap(context: Context, hash: String): Bitmap? {
        val key = hash.lowercase()
        val cached = cache[key]
        if (cached != null && !cached.isRecycled) return cached
        request(context.applicationContext, key)
        return null
    }

    fun syncHashes(context: Context, hashes: Set<String>) {
        val app = context.applicationContext
        val keep = hashes.map { it.lowercase() }.toSet()
        val removed = cache.keys.filter { it !in keep }
        for (key in removed) {
            cache.remove(key)?.let { if (!it.isRecycled) it.recycle() }
            try { file(app, key).delete() } catch (_: Exception) {
            }
        }
        val dir = dir(app)
        try {
            dir.listFiles()?.forEach { candidate ->
                val name = candidate.name.removeSuffix(".webp").removeSuffix(".tmp")
                if (!name.matches(Regex("[0-9a-f]{64}")) || name !in keep) candidate.delete()
            }
        } catch (_: Exception) {
        }
        for (hash in keep) request(app, hash)
    }

    private fun dir(context: Context): File {
        val dir = File(context.filesDir, "tv_pictures")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun file(context: Context, hash: String): File = File(dir(context), "$hash.webp")

    private fun request(context: Context, hash: String) {
        if (cache.containsKey(hash)) return
        if (!inFlight.add(hash)) return
        executor.execute {
            try {
                val target = file(context, hash)
                if (!target.exists() || target.length() == 0L) {
                    val enrollment = AppRepository.enrollment.value
                    val credential = AppRepository.currentCredential()
                    if (enrollment != null && !credential.isNullOrBlank()) {
                        val temp = File(dir(context), "$hash.tmp")
                        val response = DeviceApi.download(enrollment.serverUrl, credential,
                            "api/device/tv/pictures/$hash", temp)
                        if (response != null && response.status in 200..299 && temp.exists() && temp.length() > 0 &&
                            (response.sha256 == null || response.sha256.equals(hash, ignoreCase = true))) {
                            temp.renameTo(target)
                        } else {
                            try { temp.delete() } catch (_: Exception) {
                            }
                        }
                    }
                }
                if (target.exists()) {
                    val bitmap = BitmapFactory.decodeFile(target.absolutePath)
                    if (bitmap != null) {
                        cache[hash] = bitmap
                        generation++
                        TvConfigBus.notifyChanged()
        net.opcontrol.parental.service.DnsVpnService.onTvAppsChanged()
                    }
                }
            } catch (_: Exception) {
            } finally {
                inFlight.remove(hash)
            }
        }
    }
}

class TvCrashGuardStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val gson = Gson()

    @Synchronized
    fun load(): TvCrashGuardState {
        val raw = prefs.getString(KEY_STATE, null) ?: return TvCrashGuard.reset()
        return try {
            gson.fromJson(raw, TvCrashGuardState::class.java) ?: TvCrashGuard.reset()
        } catch (_: Exception) {
            TvCrashGuard.reset()
        }
    }

    /** commit(), not apply(): this runs while the process is about to die. */
    @Synchronized
    fun save(state: TvCrashGuardState) {
        prefs.edit().putString(KEY_STATE, gson.toJson(state)).commit()
    }

    @Synchronized
    fun recordCrash(nowMs: Long = System.currentTimeMillis()): TvCrashGuardState {
        val next = TvCrashGuard.record(load(), nowMs)
        prefs.edit().putString(KEY_STATE, gson.toJson(next)).commit()
        if (next.tripped) {
            prefs.edit().putBoolean(KEY_ALERT_PENDING, true).commit()
        }
        return next
    }

    @Synchronized
    fun reset() {
        prefs.edit().putString(KEY_STATE, gson.toJson(TvCrashGuard.reset())).commit()
    }

    /**
     * Returns true once when a tripped guard still needs its alert sent. The alert is
     * queued at the next start, never inside the crash handler.
     */
    @Synchronized
    fun takePendingAlert(): Boolean {
        val pending = prefs.getBoolean(KEY_ALERT_PENDING, false)
        val alerted = prefs.getBoolean(KEY_ALERTED, false)
        val tripped = load().tripped
        if (!pending && (alerted || !tripped)) return false
        prefs.edit()
            .putBoolean(KEY_ALERTED, true)
            .putBoolean(KEY_ALERT_PENDING, false)
            .commit()
        return true
    }

    companion object {
        private const val PREFS = "opcontrol_tv_crash_guard"
        private const val KEY_STATE = "state"
        private const val KEY_ALERTED = "alerted"
        private const val KEY_ALERT_PENDING = "alert_pending"
    }
}

/** Sends the crash guard alert outside the crash handler, at the next start. */
object TvCrashAlerts {
    const val KIND = "tv-home-crash-guard"

    fun sendIfPending(context: Context) {
        val app = context.applicationContext
        try {
            AppRepository.init(app)
        } catch (_: Exception) {
            return
        }
        if (!AppRepository.isEnrolled()) return
        val store = TvCrashGuardStore(app)
        if (!store.takePendingAlert()) return
        try {
            AppRepository.enqueueTamper(
                TamperEventDto(KIND, "TvHomeActivity crashed 3 times in 2 minutes", Instant.now().toString())
            )
            DeviceSyncManager.kick()
        } catch (_: Exception) {
        }
    }
}

object TvMainScreen {
    const val ALIAS_CLASS = "net.opcontrol.parental.tv.TvHomeAlias"

    fun isEnabled(context: Context): Boolean {
        val pm = context.packageManager
        val component = ComponentName(context.packageName, ALIAS_CLASS)
        return try {
            when (pm.getComponentEnabledSetting(component)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Only TV devices can enable it, and never on a phone or tablet. */
    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        if (!TvMode.isTv(context)) return false
        if (!enabled) {
            applyState(context, false)
            return true
        }
        if (!AppRepository.isEnrolled()) return false
        if (TvCrashGuardStore(context).load().tripped) return false
        applyState(context, true)
        TvConfigStore(context).update { it.copy(mainScreenChosen = true) }
        return true
    }

    /** The parent chose "Make this the main screen" again behind the PIN: reset and enable. */
    fun enableFromParent(context: Context): Boolean {
        if (!TvMode.isTv(context)) return false
        if (!AppRepository.isEnrolled()) return false
        TvCrashGuardStore(context).reset()
        applyState(context, true)
        TvConfigStore(context).update { it.copy(mainScreenChosen = true) }
        return true
    }

    fun refreshForTv(context: Context): Boolean {
        val app = context.applicationContext
        if (!TvMode.isTv(app)) {
            applyState(app, false)
            return false
        }
        val config = TvConfigStore(app).load()
        val tripped = TvCrashGuardStore(app).load().tripped
        val wanted = net.opcontrol.parental.core.TvMainScreenPolicy.shouldEnable(
            mainScreenChosen = config.mainScreenChosen,
            tvMode = true,
            enrolled = AppRepository.isEnrolled(),
            crashGuardTripped = tripped
        )
        applyState(app, wanted)
        return wanted
    }

    private fun applyState(context: Context, enabled: Boolean) {
        try {
            val pm = context.packageManager
            val component = ComponentName(context.packageName, ALIAS_CLASS)
            pm.setComponentEnabledSetting(
                component,
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (_: Exception) {
        }
    }
}

object TvSettingsAllowance {
    private const val PREFS = "opcontrol_tv_allowance"
    private const val KEY_UNTIL = "settings_permit_until"

    fun permitUntil(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_UNTIL, 0L)
    }

    fun permit(context: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val until = nowMs + TvSettingsGuard.SETTINGS_PERMIT_MS
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_UNTIL, until).apply()
        return until
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_UNTIL).apply()
    }
}

data class TvInstalledApp(
    val packageName: String,
    val label: String,
    val leanback: Boolean,
    val activityName: String?
)

object TvInstalledApps {
    private const val PLAY_STORE = "com.android.vending"
    private val TV_SETTINGS = setOf("com.android.tv.settings", "com.android.settings", "com.google.android.tv.settings")

    fun firstRunApps(context: Context): List<TvInstalledApp> =
        leanbackApps(context).filter { app ->
            val pkg = app.packageName.lowercase()
            pkg != PLAY_STORE && pkg !in TV_SETTINGS && pkg != context.packageName.lowercase()
        }

    fun leanbackApps(context: Context): List<TvInstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        return resolve(pm, intent, context.packageName).filter { it.leanback }
    }

    fun allApps(context: Context): List<TvInstalledApp> {
        val pm = context.packageManager
        val leanback = resolve(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), context.packageName)
        val normal = resolve(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), context.packageName)
        val result = LinkedHashMap<String, TvInstalledApp>()
        for (item in leanback + normal) {
            result.putIfAbsent(item.packageName.lowercase(), item.copy(leanback = item.packageName.lowercase() in leanback.map { it.packageName.lowercase() }))
        }
        return result.values.sortedBy { it.label.lowercase() }
    }

    private fun resolve(pm: PackageManager, intent: Intent, ownPackage: String): List<TvInstalledApp> {
        val list = try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        val result = LinkedHashMap<String, TvInstalledApp>()
        for (info in list) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg.equals(ownPackage, ignoreCase = true)) continue
            val label = try {
                info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
            } catch (_: Exception) {
                pkg
            }
            val leanback = intent.categories?.contains(Intent.CATEGORY_LEANBACK_LAUNCHER) == true
            result.putIfAbsent(
                pkg.lowercase(),
                TvInstalledApp(pkg, label, leanback, info.activityInfo?.name)
            )
        }
        return result.values.sortedBy { it.label.lowercase() }
    }

    fun launchIntent(context: Context, packageName: String): Intent? {
        val pm = context.packageManager
        val intent = try {
            pm.getLeanbackLaunchIntentForPackage(packageName)
                ?: pm.getLaunchIntentForPackage(packageName)
        } catch (_: Exception) {
            null
        } ?: return null
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    fun label(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info)?.toString()?.trim().orEmpty().ifEmpty { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    fun icon(context: Context, packageName: String): Drawable? {
        return try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (_: Exception) {
            null
        }
    }

    fun banner(context: Context, packageName: String): Drawable? {
        return try {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(packageName)
            val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)).firstOrNull()?.activityInfo
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0).firstOrNull()?.activityInfo
            }
            val bannerRes = info?.banner ?: 0
            if (bannerRes != 0) pm.getDrawable(packageName, bannerRes, null) else null
        } catch (_: Exception) {
            null
        }
    }

    fun allHomeLauncherPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            list.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun imePackages(context: Context): Set<String> {
        return try {
            val imm = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            imm?.enabledInputMethodList.orEmpty()
                .mapNotNull { it.packageName }
                .toSet() + TvSettingsGuard.METHOD_FALLBACK_IMES
        } catch (_: Exception) {
            TvSettingsGuard.METHOD_FALLBACK_IMES
        }
    }
}

/** Clean seam for pictures coming from the server in part 2. */
interface TvPictureSource {
    fun appPicture(context: Context, app: TvAppConfig): Bitmap?
    fun wallpaper(context: Context, config: TvHomeConfig): Bitmap?
}

object TvLocalPictures : TvPictureSource {
    override fun appPicture(context: Context, app: TvAppConfig): Bitmap? {
        val uri = app.customPictureUri ?: return null
        if (uri.startsWith("server:")) return TvServerPictures.bitmap(context, uri.removePrefix("server:").trim())
        return loadUri(context, uri, 512, 512)
    }

    override fun wallpaper(context: Context, config: TvHomeConfig): Bitmap? {
        val uri = config.customWallpaperUri ?: return null
        if (uri.startsWith("server:")) return TvServerPictures.bitmap(context, uri.removePrefix("server:").trim())
        return loadUri(context, uri, 1280, 720)
    }

    private fun loadUri(context: Context, uriText: String, maxWidth: Int, maxHeight: Int): Bitmap? {
        return try {
            val uri = Uri.parse(uriText)
            val resolver = context.contentResolver
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            var sample = 1
            while (options.outWidth / (sample * 2) >= maxWidth || options.outHeight / (sample * 2) >= maxHeight) sample *= 2
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
        } catch (_: Exception) {
            null
        }
    }
}

fun Drawable.toBitmap(width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap
}

fun parseColorSafe(value: String?, fallback: Int): Int {
    return try {
        Color.parseColor(value ?: return fallback)
    } catch (_: Exception) {
        fallback
    }
}
