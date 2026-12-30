// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.opcontrol.parental.core.CredentialRefreshPolicy
import net.opcontrol.parental.core.DeepLinkParser
import net.opcontrol.parental.core.DomainUtil
import net.opcontrol.parental.core.EnrollLink
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LocationSamplingPolicy
import net.opcontrol.parental.core.LockRuntime
import net.opcontrol.parental.core.OfflineQueuePolicy
import net.opcontrol.parental.core.ServerUrl
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.sync.AdBlockTracker
import net.opcontrol.parental.sync.CategoryCache
import net.opcontrol.parental.sync.LargeCategoryStore
import net.opcontrol.parental.sync.DeviceSyncManager
import java.io.IOException
import java.time.Duration
import java.time.Instant

enum class ConnectionState {
    CONNECTING,
    ONLINE,
    OFFLINE
}

data class ConnectionUiState(
    val state: ConnectionState = ConnectionState.OFFLINE,
    val lastHeartbeatUtc: Instant? = null
)

enum class EnrollError {
    MissingFields,
    BadServer,
    InvalidCode,
    Unreachable,
    Generic,
    LocalNetworkDenied
}

sealed interface EnrollResult {
    data object Success : EnrollResult
    data class Error(val error: EnrollError) : EnrollResult
}

object AppRepository {
    private lateinit var appContext: Context
    private var store: SecureStore? = null
    private var cache: StateCache? = null
    private var queues: DeviceQueues? = null
    private var initialized = false
    private val gson = Gson()
    private val refreshMutex = Mutex()
    private val lockRuntime = LockRuntime()

    private val _enrollment = MutableStateFlow<LocalEnrollment?>(null)
    val enrollment: StateFlow<LocalEnrollment?> = _enrollment

    private val _deviceState = MutableStateFlow<DeviceStateDto?>(null)
    val deviceState: StateFlow<DeviceStateDto?> = _deviceState

    private val _connection = MutableStateFlow(ConnectionUiState())
    val connection: StateFlow<ConnectionUiState> = _connection

    private val _lockResult = MutableStateFlow<LockEngineResult?>(null)
    val lockResult: StateFlow<LockEngineResult?> = _lockResult

    private val _pendingEnrollLink = MutableStateFlow<EnrollLink?>(null)
    val pendingEnrollLink: StateFlow<EnrollLink?> = _pendingEnrollLink

    private val _setupCompleted = MutableStateFlow(false)
    val setupCompleted: StateFlow<Boolean> = _setupCompleted

    private val _vpnActive = MutableStateFlow(false)
    val vpnActive: StateFlow<Boolean> = _vpnActive

    @Volatile
    var mainActivityVisible: Boolean = false
        private set
    private val _mainActivityVisibleFlow = MutableStateFlow(false)
    val mainActivityVisibleFlow: StateFlow<Boolean> = _mainActivityVisibleFlow

    @Volatile
    var lockedChatVisible: Boolean = false
        private set
    private val _lockedChatVisibleFlow = MutableStateFlow(false)
    val lockedChatVisibleFlow: StateFlow<Boolean> = _lockedChatVisibleFlow

    @Volatile
    var otherOwnActivityVisible: Boolean = false
        private set

    private val _tabRequest = MutableStateFlow<String?>(null)
    val tabRequest: StateFlow<String?> = _tabRequest

    fun setMainActivityVisible(visible: Boolean) {
        mainActivityVisible = visible
        _mainActivityVisibleFlow.value = visible
        // The main activity is not the locked chat; if it comes up, chat is no longer foreground.
        if (visible) {
            lockedChatVisible = false
            _lockedChatVisibleFlow.value = false
        }
    }

    fun setLockedChatVisible(visible: Boolean) {
        lockedChatVisible = visible
        _lockedChatVisibleFlow.value = visible
    }

    fun setOtherOwnActivityVisible(visible: Boolean) {
        otherOwnActivityVisible = visible
    }

    fun requestTab(tab: String?) {
        val normalized = tab?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (normalized != null) _tabRequest.value = normalized
    }

    fun clearTabRequest() {
        _tabRequest.value = null
    }

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            runCatching {
                appContext.assets.open("public_suffix_list.dat").bufferedReader().use {
                    DomainUtil.loadSuffixList(it)
                }
            }
            store = SecureStore(appContext)
            cache = StateCache(appContext)
            queues = DeviceQueues(appContext)
            MessageRepository.init(appContext)
            LocationStore.init(appContext)
            AdBlockTracker.init(appContext)
            LargeCategoryStore.init(appContext)
            CategoryCache.init(appContext)
            _enrollment.value = store?.loadEnrollment()
            val cached = cache?.load()
            _deviceState.value = cached
            val prefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            if (cached != null) {
                lockRuntime.initialize(cached)
                lockRuntime.restoreLocalLockNow(prefs.getString(KEY_LOCAL_LOCK_NOW, null))
                _deviceState.value = lockRuntime.deviceState() ?: cached
                _lockResult.value = lockRuntime.compute(Instant.now())
                CategoryCache.requestUpdate(cached.categories.orEmpty())
            }
            _setupCompleted.value = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
            initialized = true
        }
    }

    fun isEnrolled(): Boolean = _enrollment.value != null

    fun appContext(): Context = appContext

    fun currentCredential(): String? = _enrollment.value?.credential

    fun handleDeepLink(raw: String?) {
        val link = DeepLinkParser.parse(raw) ?: return
        _pendingEnrollLink.value = link
    }

    fun clearPendingLink() {
        _pendingEnrollLink.value = null
    }

    fun updateDeviceState(state: DeviceStateDto) {
        if (!isEnrolled()) return
        val before = lockRuntime.deviceState()
        lockRuntime.applyServerState(state)
        var effective = lockRuntime.deviceState() ?: state
        val allPending = pendingOverrideRequests()
        val pending = allPending.filter { it.option != APP_TIME_OPTION }
        if (pending.isNotEmpty()) {
            val last = pending.last()
            if (!serverReflectsOverride(state, before, last)) {
                var replayed: DeviceStateDto? = null
                for (request in pending) {
                    replayed = lockRuntime.applyLocalOverride(request.option, request.minutes, Instant.now())
                }
                if (replayed != null) effective = replayed
            }
        }
        // App time given here that the server has not received yet still counts.
        for (request in allPending) {
            if (request.option != APP_TIME_OPTION) continue
            val identity = request.identity ?: continue
            val minutes = request.minutes ?: continue
            val until = TimeUtils.parseServerInstant(request.appliedUtc)?.plusSeconds(minutes * 60L) ?: continue
            if (until.isAfter(Instant.now())) lockRuntime.applyLocalAppBonus(identity, until, minutes)?.let { effective = it }
        }
        persistLocalLockNow()
        _deviceState.value = effective
        cache?.save(effective)
        CategoryCache.requestUpdate(effective.categories.orEmpty())
        AdBlockTracker.refresh()
        val childName = effective.childName?.trim()
        val current = _enrollment.value
        if (!childName.isNullOrEmpty() && current != null && current.childName != childName) {
            val updated = current.copy(childName = childName)
            store?.saveEnrollment(updated)
            _enrollment.value = updated
        }
        _lockResult.value = lockRuntime.compute(Instant.now())
        val prefs = TimerPrefs(appContext)
        if (!prefs.hasLocalTheme() && !effective.theme.isNullOrBlank()) {
            prefs.setKidTheme(effective.theme)
        }
    }

    fun setKidTheme(theme: String): String {
        val normalized = net.opcontrol.parental.core.LunaThemes.normalize(theme)
        TimerPrefs(appContext).setKidTheme(normalized)
        _deviceState.value = _deviceState.value?.copy(theme = normalized)
        return normalized
    }

    fun effectiveTimerTheme(): String =
        TimerPrefs(appContext).effectiveTheme()

    fun setConnection(state: ConnectionState, heartbeatUtc: Instant? = null) {
        val previous = _connection.value
        _connection.value = ConnectionUiState(
            state = state,
            lastHeartbeatUtc = heartbeatUtc ?: previous.lastHeartbeatUtc
        )
    }

    fun tickLock(nowUtc: Instant = Instant.now()): LockEngineResult? {
        if (!isEnrolled()) return null
        val result = lockRuntime.compute(nowUtc)
        _lockResult.value = result
        return result
    }

    fun currentLockResult(nowUtc: Instant = Instant.now()): LockEngineResult? =
        if (!isEnrolled()) null else lockRuntime.compute(nowUtc)

    fun addLocalUsage(
        id: String,
        identity: String,
        seconds: Int,
        alwaysAllowed: Boolean,
        countsTowardLimit: Boolean,
        displayName: String? = null
    ) {
        if (!isEnrolled()) return
        lockRuntime.addLocalUsage(id, identity, seconds, alwaysAllowed, countsTowardLimit, displayName)
    }

    @Volatile
    private var automatedVisitPackage: String? = null

    @Volatile
    private var automatedVisitUntilMs: Long = Long.MIN_VALUE

    fun beginAutomatedVisit(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        automatedVisitPackage = packageName
        automatedVisitUntilMs = nowMs + 5_000L
    }

    fun endAutomatedVisit() {
        automatedVisitPackage = null
        automatedVisitUntilMs = Long.MIN_VALUE
    }

    fun isAutomatedVisit(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (automatedVisitPackage == null) return false
        if (nowMs > automatedVisitUntilMs) {
            automatedVisitPackage = null
            return false
        }
        return true
    }

    fun applyLocalLockNow(nowUtc: Instant = Instant.now()): LockEngineResult? =
        applyLockOverride("lock-now", null, nowUtc)

    private fun persistLocalLockNow() {
        val prefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
        val signature = lockRuntime.localLockNowSignature()
        if (signature == null) prefs.edit().remove(KEY_LOCAL_LOCK_NOW).apply()
        else prefs.edit().putString(KEY_LOCAL_LOCK_NOW, signature).apply()
    }

    fun applyLockOverride(option: String, minutes: Int?, nowUtc: Instant = Instant.now()): LockEngineResult? {
        if (!isEnrolled()) return null
        val updated = lockRuntime.applyLocalOverride(option, minutes, nowUtc) ?: return null
        persistLocalLockNow()
        _deviceState.value = updated
        cache?.save(updated)
        queues?.override?.append(DeviceOverrideRequest(option, minutes, nowUtc.toString()))
        val result = lockRuntime.compute(nowUtc)
        _lockResult.value = result
        DeviceSyncManager.kick()
        return result
    }

    const val APP_TIME_OPTION = "app-bonus"

    /** A parent gave one blocked app time on this device. Works offline; the server is told as soon as possible. */
    fun applyAppTime(packageName: String, minutes: Int, nowUtc: Instant = Instant.now()): Boolean {
        if (!isEnrolled()) return false
        val identity = net.opcontrol.parental.core.AppIdentity.forPackage(packageName)
        if (identity.isEmpty()) return false
        val clamped = minutes.coerceIn(1, 1440)
        val updated = lockRuntime.applyLocalAppBonus(identity, nowUtc.plusSeconds(clamped * 60L), clamped) ?: return false
        _deviceState.value = updated
        cache?.save(updated)
        queues?.override?.append(DeviceOverrideRequest(APP_TIME_OPTION, clamped, nowUtc.toString(), identity))
        DeviceSyncManager.kick()
        return true
    }

    private fun closeInstants(a: String?, b: String?, tolerance: Duration): Boolean {
        val first = TimeUtils.parseServerInstant(a) ?: return false
        val second = TimeUtils.parseServerInstant(b) ?: return false
        return Duration.between(first, second).abs() <= tolerance
    }

    private fun persistentStateReflects(server: DeviceStateDto, before: DeviceStateDto?, request: DeviceOverrideRequest): Boolean {
        if (before == null) return false
        val tolerance = Duration.ofSeconds(5)
        return when (request.option) {
            "unlock-until-next" -> {
                if (!server.deviceLockActive && !before.deviceLockActive) return true
                closeInstants(server.devicePinUnlockStartUtc, before.devicePinUnlockStartUtc, tolerance) &&
                    closeInstants(server.devicePinUnlockUntilUtc, before.devicePinUnlockUntilUtc, tolerance) ||
                    closeInstants(server.unlockStartUtc, before.unlockStartUtc, tolerance) &&
                    closeInstants(server.unlockUntilUtc, before.unlockUntilUtc, tolerance)
            }
            "bonus" -> {
                closeInstants(server.deviceLockSuspendedUntilUtc, before.deviceLockSuspendedUntilUtc, tolerance) ||
                    closeInstants(server.devicePinBonusStartUtc, before.devicePinBonusStartUtc, tolerance) &&
                    closeInstants(server.devicePinBonusUntilUtc, before.devicePinBonusUntilUtc, tolerance) ||
                    closeInstants(server.bonusStartUtc, before.bonusStartUtc, tolerance) &&
                    closeInstants(server.bonusUntilUtc, before.bonusUntilUtc, tolerance)
            }
            else -> true
        }
    }

    private fun serverReflectsOverride(server: DeviceStateDto, before: DeviceStateDto?, last: DeviceOverrideRequest): Boolean =
        persistentStateReflects(server, before, last)

    private fun pendingOverrideRequests(): List<DeviceOverrideRequest> {
        val lines = queues?.override?.readLines(200).orEmpty()
        val result = mutableListOf<DeviceOverrideRequest>()
        for (line in lines) {
            try {
                gson.fromJson(line, DeviceOverrideRequest::class.java)?.let { result.add(it) }
            } catch (_: Exception) {
            }
        }
        return result
    }

    fun readOverrideLines(max: Int = 500): List<String> = queues?.override?.readLines(max).orEmpty()
    fun removeOverrideLines(count: Int) { queues?.override?.removeFirst(count) }
    fun readUsageLines(max: Int = 2000): List<String> = queues?.usage?.readLines(max).orEmpty()
    fun removeUsageLines(count: Int) { queues?.usage?.removeFirst(count) }
    fun readTamperLines(max: Int = 500): List<String> = queues?.tamper?.readLines(max).orEmpty()
    fun removeTamperLines(count: Int) { queues?.tamper?.removeFirst(count) }
    fun readVisitLines(max: Int = 2000): List<String> = queues?.visits?.readLines(max).orEmpty()
    fun removeVisitLines(count: Int) { queues?.visits?.removeFirst(count) }
    fun readBlockEventLines(max: Int = 500): List<String> = queues?.blockEvents?.readLines(max).orEmpty()
    fun removeBlockEventLines(count: Int) { queues?.blockEvents?.removeFirst(count) }
    fun readInventoryLines(max: Int = 20): List<String> = queues?.inventory?.readLines(max).orEmpty()
    fun removeInventoryLines(count: Int) { queues?.inventory?.removeFirst(count) }
    fun appendInventory(request: AppInventoryRequest) {
        if (!isEnrolled()) return
        queues?.inventory?.append(request)
    }
    fun appendBlockEvent(event: BlockEventDto) {
        if (!isEnrolled()) return
        queues?.blockEvents?.append(event)
    }
    fun appendLocationPoint(point: LocationPointDto) {
        if (!isEnrolled()) return
        val queue = queues?.location ?: return
        val lines = queue.readLines(LocationSamplingPolicy.MAX_OFFLINE_POINTS + 100)
        val overflow = OfflineQueuePolicy.overflowBeforeAppend(lines.size, LocationSamplingPolicy.MAX_OFFLINE_POINTS)
        if (overflow > 0) queue.removeFirst(overflow)
        queue.append(point)
        LocationStore.saveLastFix(point)
    }
    fun readLocationLines(max: Int = LocationSamplingPolicy.BATCH_SIZE): List<String> = queues?.location?.readLines(max).orEmpty()
    fun removeLocationLines(count: Int) { queues?.location?.removeFirst(count) }
    fun appendLocationStatus(status: LocationStatusRequest) {
        if (!isEnrolled()) return
        queues?.locationStatus?.append(status)
    }
    fun readLocationStatusLine(): String? = queues?.locationStatus?.lastLine()
    fun clearLocationStatus() { queues?.locationStatus?.clear() }
    fun inventoryHash(): String =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_INVENTORY_HASH, "") ?: ""
    fun setInventoryHash(hash: String) {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_INVENTORY_HASH, hash)
            .apply()
    }
    fun adjustedDeviceState(nowUtc: Instant = Instant.now()): DeviceStateDto? {
        if (!isEnrolled()) return null
        return lockRuntime.adjustedState(nowUtc)
    }

    fun appendUsageInterval(interval: UsageIntervalDto) {
        if (!isEnrolled()) return
        queues?.usage?.append(interval)
    }

    fun appendVisit(event: VisitEventDto) {
        if (!isEnrolled()) return
        queues?.visits?.append(event)
    }

    fun setVpnActive(active: Boolean) {
        _vpnActive.value = active
    }

    fun isVpnArmed(): Boolean =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_VPN_ARMED, false)

    fun setVpnArmed(armed: Boolean) {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_VPN_ARMED, armed)
            .apply()
    }

    /** The family DNS service this device used in Private DNS; the website filter keeps using it. */
    fun familyDnsProvider(): String =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_FAMILY_DNS, "") ?: ""

    fun setFamilyDnsProvider(hostname: String) {
        if (hostname == familyDnsProvider()) return
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_FAMILY_DNS, hostname)
            .apply()
    }

    fun lastPrivateDnsHostname(): String =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PRIVATE_DNS_HOST, "") ?: ""

    fun setLastPrivateDnsHostname(hostname: String) {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRIVATE_DNS_HOST, hostname)
            .apply()
    }

    fun enqueueTamper(event: TamperEventDto) {
        if (!isEnrolled()) return
        queues?.tamper?.append(event)
        DeviceSyncManager.kick()
    }

    fun setupCompleted(): Boolean = _setupCompleted.value

    fun completeSetup(accessibilityEnabled: Boolean) {
        _setupCompleted.value = true
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SETUP_COMPLETED, true)
            .putBoolean(KEY_ACCESSIBILITY_ARMED, accessibilityEnabled)
            .apply()
    }

    fun isAccessibilityArmed(): Boolean =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ACCESSIBILITY_ARMED, false)

    fun setAccessibilityArmed(armed: Boolean) {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ACCESSIBILITY_ARMED, armed)
            .apply()
    }

    suspend fun enroll(serverInput: String, codeInput: String, deviceNameInput: String): EnrollResult =
        withContext(Dispatchers.IO) {
            val code = codeInput.trim()
            val deviceName = deviceNameInput.trim()
            if (code.isEmpty() || serverInput.isBlank() || deviceName.isEmpty()) {
                return@withContext EnrollResult.Error(EnrollError.MissingFields)
            }
            val serverUrl = ServerUrl.normalize(serverInput)
                ?: return@withContext EnrollResult.Error(EnrollError.BadServer)

            val request = EnrollRequest(
                code = code,
                deviceName = deviceName,
                platform = "Android",
                osVersion = android.os.Build.VERSION.RELEASE,
                timeZoneId = java.util.TimeZone.getDefault().id,
                osAccountName = null
            )

            try {
                val response = EnrollmentApi.enroll(serverUrl, request)
                val credential = response.credential
                val expires = response.credentialExpiresUtc
                val deviceId = response.deviceId
                val childId = response.childId
                if (credential.isNullOrBlank() || expires.isNullOrBlank() || deviceId.isNullOrBlank() || childId.isNullOrBlank()) {
                    return@withContext EnrollResult.Error(EnrollError.Generic)
                }
                val now = Instant.now().toString()
                val stored = LocalEnrollment(
                    serverUrl = serverUrl,
                    deviceId = deviceId,
                    childId = childId,
                    childName = null,
                    deviceName = response.deviceName?.takeIf { it.isNotBlank() } ?: deviceName,
                    credential = credential,
                    credentialExpiresUtc = expires,
                    lastRefreshUtc = now
                )
                if (_enrollment.value != null) {
                    // From one family straight to another: nothing of the old one may stay behind
                    // (its rules, PIN, waiting reports or layout history), but the filter goes on.
                    val familyDns = familyDnsProvider()
                    unenroll()
                    if (familyDns.isNotEmpty()) setFamilyDnsProvider(familyDns)
                    if (net.opcontrol.parental.service.DnsVpnService.isRunning) {
                        setVpnActive(true)
                        setVpnArmed(true)
                    }
                }
                store?.saveEnrollment(stored)
                _enrollment.value = stored
                _connection.value = ConnectionUiState(state = ConnectionState.CONNECTING)
                EnrollResult.Success
            } catch (ex: ApiException) {
                when (ex.statusCode) {
                    400 -> EnrollResult.Error(EnrollError.InvalidCode)
                    // The address answers, but it is not a Parental OpControl server.
                    404, 405 -> EnrollResult.Error(EnrollError.BadServer)
                    else -> EnrollResult.Error(EnrollError.Generic)
                }
            } catch (_: IOException) {
                EnrollResult.Error(EnrollError.Unreachable)
            } catch (_: Exception) {
                EnrollResult.Error(EnrollError.Generic)
            }
        }

    suspend fun refreshCredentialIfDue(): Boolean = refreshCredentialInternal(force = false)

    suspend fun forceRefreshCredential(): Boolean = refreshCredentialInternal(force = true)

    private suspend fun refreshCredentialInternal(force: Boolean): Boolean = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val current = _enrollment.value ?: return@withLock false
            if (!force) {
                val expires = TimeUtils.parseServerInstant(current.credentialExpiresUtc)
                val lastRefresh = TimeUtils.parseServerInstant(current.lastRefreshUtc)
                if (!CredentialRefreshPolicy.shouldRefresh(expires, lastRefresh, Instant.now())) {
                    return@withLock false
                }
            }

            val refreshed = try {
                EnrollmentApi.refresh(current.serverUrl, current.credential)
            } catch (_: Exception) {
                null
            }
            val credential = refreshed?.credential
            val expiresUtc = refreshed?.credentialExpiresUtc
            if (credential.isNullOrBlank() || expiresUtc.isNullOrBlank()) return@withLock false

            val updated = current.copy(
                credential = credential,
                credentialExpiresUtc = expiresUtc,
                lastRefreshUtc = Instant.now().toString()
            )
            store?.saveEnrollment(updated)
            _enrollment.value = updated
            true
        }
    }

    fun unenroll() {
        store?.clearEnrollment()
        cache?.clear()
        queues?.clearAll()
        MessageRepository.clear()
        LocationStore.clear()
        lockRuntime.clear()
        lockedChatVisible = false
        _lockedChatVisibleFlow.value = false
        otherOwnActivityVisible = false
        _tabRequest.value = null
        _enrollment.value = null
        _deviceState.value = null
        _lockResult.value = null
        _pendingEnrollLink.value = null
        _connection.value = ConnectionUiState()
        _setupCompleted.value = false
        _vpnActive.value = false
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_SETUP_COMPLETED)
            .remove(KEY_ACCESSIBILITY_ARMED)
            .remove(KEY_VPN_ARMED)
            .remove(KEY_PRIVATE_DNS_HOST)
            .remove(KEY_FAMILY_DNS)
            .remove(KEY_INVENTORY_HASH)
            .remove(KEY_FORCE_STOP_OK)
            .remove(KEY_FORCE_STOP_FAILED)
            .remove(KEY_FORCE_STOP_LAST_PACKAGE)
            .remove(KEY_FORCE_STOP_LAST_SUCCESS)
            .remove(KEY_FORCE_STOP_LAST_UTC)
            .remove(KEY_FORCE_STOP_LOG)
            .remove(KEY_LOCAL_LOCK_NOW)
            .apply()
        TimerPrefs(appContext).clear()
        UpdateStore.pending(appContext)?.let { pending ->
            try { java.io.File(pending.filePath).delete() } catch (_: Exception) {
            }
        }
        UpdateStore.clear(appContext)
        if (net.opcontrol.parental.core.TvMode.isTv(appContext)) {
            net.opcontrol.parental.tv.TvConfigStore(appContext).forgetServer()
            net.opcontrol.parental.sync.TvAppsReporter.reset(appContext)
        }
        ChildSummaryStore(appContext).clear()
        appContext.getSharedPreferences("opcontrol_pin_lockout", Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun recordForceStopResult(packageName: String, success: Boolean, nowUtc: Instant = Instant.now()) {
        if (!initialized) return
        val prefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
        val ok = prefs.getInt(KEY_FORCE_STOP_OK, 0) + if (success) 1 else 0
        val failed = prefs.getInt(KEY_FORCE_STOP_FAILED, 0) + if (success) 0 else 1
        val recent = forceStopLog().toMutableList()
        recent.add(ForceStopLogEntry(nowUtc.toString(), packageName, success))
        while (recent.size > FORCE_STOP_LOG_MAX) recent.removeAt(0)
        val encoded = recent.joinToString("\n") { entry ->
            "${entry.occurredUtc}|${entry.packageName}|${if (entry.success) "1" else "0"}"
        }
        prefs.edit()
            .putInt(KEY_FORCE_STOP_OK, ok)
            .putInt(KEY_FORCE_STOP_FAILED, failed)
            .putString(KEY_FORCE_STOP_LAST_PACKAGE, packageName)
            .putBoolean(KEY_FORCE_STOP_LAST_SUCCESS, success)
            .putString(KEY_FORCE_STOP_LAST_UTC, nowUtc.toString())
            .putString(KEY_FORCE_STOP_LOG, encoded)
            .apply()
    }

    fun forceStopStats(): ForceStopStats {
        if (!initialized) return ForceStopStats()
        val prefs = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
        return ForceStopStats(
            successCount = prefs.getInt(KEY_FORCE_STOP_OK, 0),
            failureCount = prefs.getInt(KEY_FORCE_STOP_FAILED, 0),
            lastPackage = prefs.getString(KEY_FORCE_STOP_LAST_PACKAGE, null),
            lastSuccess = prefs.getBoolean(KEY_FORCE_STOP_LAST_SUCCESS, false),
            lastOccurredUtc = prefs.getString(KEY_FORCE_STOP_LAST_UTC, null),
            recent = forceStopLog()
        )
    }

    private fun forceStopLog(): List<ForceStopLogEntry> {
        val raw = appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_FORCE_STOP_LOG, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size != 3) return@mapNotNull null
            ForceStopLogEntry(parts[0], parts[1], parts[2] == "1")
        }
    }

    fun batteryPromptDone(): Boolean =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).getBoolean("battery_prompt_done", false)

    fun setBatteryPromptDone() {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("battery_prompt_done", true).apply()
    }

    private const val APP_PREFS = "opcontrol_prefs"
    private const val KEY_SETUP_COMPLETED = "setup_completed"
    private const val KEY_ACCESSIBILITY_ARMED = "accessibility_armed"
    private const val KEY_VPN_ARMED = "vpn_armed"
    private const val KEY_FAMILY_DNS = "family_dns_provider"
    private const val KEY_PRIVATE_DNS_HOST = "last_private_dns_hostname"
    private const val KEY_LOCAL_LOCK_NOW = "tv_local_lock_now"
    private const val KEY_INVENTORY_HASH = "app_inventory_hash"
    private const val KEY_FORCE_STOP_OK = "force_stop_ok_count"
    private const val KEY_FORCE_STOP_FAILED = "force_stop_failed_count"
    private const val KEY_FORCE_STOP_LAST_PACKAGE = "force_stop_last_package"
    private const val KEY_FORCE_STOP_LAST_SUCCESS = "force_stop_last_success"
    private const val KEY_FORCE_STOP_LAST_UTC = "force_stop_last_utc"
    private const val KEY_FORCE_STOP_LOG = "force_stop_log"
    private const val FORCE_STOP_LOG_MAX = 10
}

data class ForceStopLogEntry(
    val occurredUtc: String,
    val packageName: String,
    val success: Boolean
)

data class ForceStopStats(
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastPackage: String? = null,
    val lastSuccess: Boolean = false,
    val lastOccurredUtc: String? = null,
    val recent: List<ForceStopLogEntry> = emptyList()
)
