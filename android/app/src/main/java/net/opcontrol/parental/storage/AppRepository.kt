// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.storage

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.opcontrol.parental.core.CredentialRefreshPolicy
import net.opcontrol.parental.core.DeepLinkParser
import net.opcontrol.parental.core.EnrollLink
import net.opcontrol.parental.core.ServerUrl
import net.opcontrol.parental.core.TimeUtils
import java.io.IOException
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
    private var initialized = false

    private val _enrollment = MutableStateFlow<LocalEnrollment?>(null)
    val enrollment: StateFlow<LocalEnrollment?> = _enrollment

    private val _deviceState = MutableStateFlow<DeviceStateDto?>(null)
    val deviceState: StateFlow<DeviceStateDto?> = _deviceState

    private val _connection = MutableStateFlow(ConnectionUiState())
    val connection: StateFlow<ConnectionUiState> = _connection

    private val _pendingEnrollLink = MutableStateFlow<EnrollLink?>(null)
    val pendingEnrollLink: StateFlow<EnrollLink?> = _pendingEnrollLink

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            store = SecureStore(appContext)
            cache = StateCache(appContext)
            _enrollment.value = store?.loadEnrollment()
            _deviceState.value = cache?.load()
            initialized = true
        }
    }

    fun isEnrolled(): Boolean = _enrollment.value != null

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
        _deviceState.value = state
        cache?.save(state)
        val childName = state.childName?.trim()
        val current = _enrollment.value
        if (!childName.isNullOrEmpty() && current != null && current.childName != childName) {
            val updated = current.copy(childName = childName)
            store?.saveEnrollment(updated)
            _enrollment.value = updated
        }
    }

    fun setConnection(state: ConnectionState, heartbeatUtc: Instant? = null) {
        val previous = _connection.value
        _connection.value = ConnectionUiState(
            state = state,
            lastHeartbeatUtc = heartbeatUtc ?: previous.lastHeartbeatUtc
        )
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
                store?.saveEnrollment(stored)
                _enrollment.value = stored
                _connection.value = ConnectionUiState(state = ConnectionState.CONNECTING)
                EnrollResult.Success
            } catch (ex: ApiException) {
                if (ex.statusCode == 400) EnrollResult.Error(EnrollError.InvalidCode)
                else EnrollResult.Error(EnrollError.Generic)
            } catch (_: IOException) {
                EnrollResult.Error(EnrollError.Unreachable)
            } catch (_: Exception) {
                EnrollResult.Error(EnrollError.Generic)
            }
        }

    suspend fun refreshCredentialIfDue(): Boolean = withContext(Dispatchers.IO) {
        val current = _enrollment.value ?: return@withContext false
        val expires = TimeUtils.parseServerInstant(current.credentialExpiresUtc)
        val lastRefresh = TimeUtils.parseServerInstant(current.lastRefreshUtc)
        if (!CredentialRefreshPolicy.shouldRefresh(expires, lastRefresh, Instant.now())) return@withContext false

        val refreshed = try {
            EnrollmentApi.refresh(current.serverUrl, current.credential)
        } catch (_: Exception) {
            null
        }
        val credential = refreshed?.credential
        val expiresUtc = refreshed?.credentialExpiresUtc
        if (credential.isNullOrBlank() || expiresUtc.isNullOrBlank()) return@withContext false

        val updated = current.copy(
            credential = credential,
            credentialExpiresUtc = expiresUtc,
            lastRefreshUtc = Instant.now().toString()
        )
        store?.saveEnrollment(updated)
        _enrollment.value = updated
        true
    }

    fun unenroll() {
        store?.clearEnrollment()
        cache?.clear()
        _enrollment.value = null
        _deviceState.value = null
        _pendingEnrollLink.value = null
        _connection.value = ConnectionUiState()
    }

    fun batteryPromptDone(): Boolean =
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).getBoolean("battery_prompt_done", false)

    fun setBatteryPromptDone() {
        appContext.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("battery_prompt_done", true).apply()
    }

    private const val APP_PREFS = "opcontrol_prefs"
}
