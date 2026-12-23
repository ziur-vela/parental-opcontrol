// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.opcontrol.parental.core.AdBlockPolicy
import net.opcontrol.parental.core.LargeDomainIndex
import net.opcontrol.parental.net.DeviceApi
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.CategoryToggleDto
import java.io.File
import java.io.FileInputStream

/**
 * Keeps the large ads/tracker list as a sorted 64-bit hash file (about 1.6 MB
 * for ~197k domains). It loads on a background thread, never blocks startup, and
 * is never kept in the Gson categories.json set.
 */
object LargeCategoryStore {
    private const val TAG = "OpControlAdsIndex"
    private const val FILE_NAME = "ads-index.bin"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var file: File? = null
    private var initialized = false
    @Volatile private var index: LargeDomainIndex? = null

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            file = File(context.applicationContext.filesDir, FILE_NAME)
            initialized = true
        }
        scope.launch {
            mutex.withLock { loadLocked() }
        }
    }

    fun isBlocked(domain: String?): Boolean = index?.containsDomain(domain) ?: false

    fun currentVersion(): Int = index?.version ?: 0

    fun currentCount(): Int = index?.count ?: 0

    fun memoryBytes(): Int = index?.memoryBytes ?: 0

    suspend fun updateAsync(categories: List<CategoryToggleDto>) {
        if (!initialized) return
        mutex.withLock {
            val ads = categories.firstOrNull { AdBlockPolicy.isAdsCategory(it.key) }
            if (ads == null || ads.enabled != true) {
                clearLocked()
                return@withLock
            }
            val desiredVersion = ads.version ?: 0
            val existing = index
            if (desiredVersion > 0 && existing?.version == desiredVersion) return@withLock
            if (!AdBlockPolicy.systemAdsBlockingEnabled(net.opcontrol.parental.BuildConfig.AD_BLOCK_SCOPE)) return@withLock

            val targetFile = file ?: return@withLock
            val enrollment = AppRepository.enrollment.value ?: return@withLock
            var credential = AppRepository.currentCredential() ?: return@withLock
            val server = enrollment.serverUrl.trimEnd('/')
            val since = existing?.version ?: 0
            val path = "api/device/categories/ads/snapshot?since=$since"
            val temp = File(targetFile.parentFile, "$FILE_NAME.gz")
            var response = DeviceApi.download(server, credential, path, temp)
            if (response?.status == 401 && AppRepository.forceRefreshCredential()) {
                credential = AppRepository.currentCredential() ?: return@withLock
                response = DeviceApi.download(server, credential, path, temp)
            }
            try {
                val status = response?.status
                if (status == 204) {
                    temp.delete()
                    return@withLock
                }
                if (status == null || status !in 200..299 || !temp.exists() || temp.length() <= 0L) {
                    Log.w(TAG, "Ads snapshot download failed (status=$status)")
                    temp.delete()
                    return@withLock
                }
                val parsed = FileInputStream(temp).use { input ->
                    LargeDomainIndex.fromGzipStream(input, desiredVersion)
                }
                if (parsed.count == 0) {
                    Log.w(TAG, "Ads snapshot was empty; keeping the previous index")
                    temp.delete()
                    return@withLock
                }
                parsed.writeTo(targetFile)
                index = parsed
                Log.i(TAG, "Ads index cached at v$desiredVersion (${parsed.count} domains, ${parsed.memoryBytes} bytes in memory)")
            } catch (ex: Exception) {
                Log.w(TAG, "Ads index update failed", ex)
            } finally {
                temp.delete()
            }
        }
    }

    suspend fun reloadFromDisk() {
        mutex.withLock { loadLocked() }
    }

    private fun loadLocked() {
        try {
            val target = file ?: return
            val loaded = LargeDomainIndex.readFrom(target)
            index = loaded
            if (loaded != null) {
                Log.i(TAG, "Ads index loaded from disk at v${loaded.version} (${loaded.count} domains, ${loaded.memoryBytes} bytes)")
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Could not load ads index", ex)
        }
    }

    private fun clearLocked() {
        if (index == null && file?.exists() != true) return
        index = null
        try {
            file?.delete()
        } catch (_: Exception) {
        }
        Log.i(TAG, "Ads index cleared because the category is off")
    }
}
