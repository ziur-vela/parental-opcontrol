// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.opcontrol.parental.core.AdBlockPolicy
import net.opcontrol.parental.core.DomainUtil
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.CategoryDeltaDto
import net.opcontrol.parental.storage.CategoryToggleDto
import java.io.File
import java.net.URLEncoder
import java.util.Locale

object CategoryCache {
    private const val TAG = "OpControlCategories"

    private data class CacheEntry(
        val version: Int = 0,
        val domains: MutableSet<String> = mutableSetOf()
    )

    private val gson = Gson()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Any()
    private var cacheFile: File? = null
    private var entries: MutableMap<String, CacheEntry> = mutableMapOf()
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            cacheFile = File(context.applicationContext.filesDir, "categories.json")
            loadLocked()
            initialized = true
        }
    }

    fun getEnabledCategory(domain: String, categories: List<CategoryToggleDto>): String? =
        AdBlockPolicy.selectCategory(
            domain,
            categories,
            regularLookup = { value -> regularCategory(value, categories) },
            adsLookup = { value ->
                AdBlockPolicy.systemAdsBlockingEnabled(net.opcontrol.parental.BuildConfig.AD_BLOCK_SCOPE) &&
                    LargeCategoryStore.isBlocked(value)
            }
        )

    private fun regularCategory(domain: String, categories: List<CategoryToggleDto>): String? {
        synchronized(gate) {
            for (category in categories) {
                if (category.enabled != true) continue
                val key = category.key ?: continue
                if (AdBlockPolicy.isAdsCategory(key)) continue
                val entry = entries[key] ?: continue
                if (DomainUtil.setContainsDomainOrParent(entry.domains, domain)) return key
            }
        }
        return null
    }

    fun requestUpdate(categories: List<CategoryToggleDto>) {
        if (!initialized) return
        scope.launch { updateAsync(categories) }
    }

    suspend fun updateAsync(categories: List<CategoryToggleDto>) {
        LargeCategoryStore.updateAsync(categories)
        val enabled = AdBlockPolicy.regularCacheCategories(categories)
        if (enabled.isEmpty()) {
            synchronized(gate) {
                val stale = entries.keys.filter { it == AdBlockPolicy.ADS_CATEGORY_KEY }
                if (stale.isNotEmpty()) {
                    for (key in stale) entries.remove(key)
                    saveLocked()
                }
            }
            return
        }
        mutex.withLock {
            try {
                val enrollment = AppRepository.enrollment.value ?: return@withLock
                var credential = AppRepository.currentCredential() ?: return@withLock
                val server = enrollment.serverUrl.trimEnd('/')
                var changed = false

                for (category in enabled) {
                    val key = category.key!!
                    val since = synchronized(gate) { entries[key]?.version ?: 0 }
                    val desiredVersion = category.version ?: 0
                    if (since == desiredVersion && since > 0) continue

                    val encoded = URLEncoder.encode(key, "UTF-8").replace("+", "%20")
                    val path = "api/device/categories/$encoded?since=$since"
                    var response = DeviceApi.get(server, credential, path)
                    if (response?.status == 401) {
                        if (AppRepository.forceRefreshCredential()) {
                            credential = AppRepository.currentCredential() ?: return@withLock
                            response = DeviceApi.get(server, credential, path)
                        }
                    }
                    if (response == null || response.status !in 200..299 || response.body.isNullOrBlank()) continue
                    val delta = try {
                        gson.fromJson(response.body, CategoryDeltaDto::class.java)
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    synchronized(gate) {
                        var entry = entries[key]
                        if (entry == null || delta.reset == true) {
                            entry = CacheEntry()
                            entries[key] = entry
                        }
                        for (domain in delta.removed.orEmpty()) {
                            entry.domains.remove(normalizeDomain(domain))
                        }
                        for (domain in delta.added.orEmpty()) {
                            val cleaned = normalizeDomain(domain)
                            if (cleaned.isNotEmpty()) entry.domains.add(cleaned)
                        }
                        entries[key] = CacheEntry(delta.version ?: entry.version, entry.domains)
                        changed = true
                    }
                    Log.i(
                        TAG,
                        "Category $key cached at v${delta.version} (${delta.added?.size ?: 0} added, ${delta.removed?.size ?: 0} removed)"
                    )
                }

                synchronized(gate) {
                    val active = enabled.mapNotNull { it.key }.toSet()
                    val stale = entries.keys.filter { it !in active }
                    for (key in stale) entries.remove(key)
                    if (stale.isNotEmpty()) changed = true
                    if (changed) saveLocked()
                }
            } catch (ex: Exception) {
                Log.w(TAG, "Category refresh failed", ex)
            }
        }
    }

    private fun normalizeDomain(domain: String): String =
        domain.trim().trimEnd('.').lowercase(Locale.ROOT)

    private fun loadLocked() {
        try {
            val file = cacheFile ?: return
            if (!file.exists()) return
            val type = object : TypeToken<MutableMap<String, CacheEntry>>() {}.type
            val loaded: MutableMap<String, CacheEntry>? = gson.fromJson(file.readText(Charsets.UTF_8), type)
            entries = loaded ?: mutableMapOf()
            entries.remove(AdBlockPolicy.ADS_CATEGORY_KEY)
        } catch (_: Exception) {
            entries = mutableMapOf()
        }
    }

    private fun saveLocked() {
        try {
            val file = cacheFile ?: return
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(gson.toJson(entries), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(gson.toJson(entries), Charsets.UTF_8)
                temp.delete()
            }
        } catch (_: Exception) {
        }
    }
}
