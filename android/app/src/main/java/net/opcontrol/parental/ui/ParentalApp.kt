// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.opcontrol.parental.BuildConfig
import net.opcontrol.parental.R
import net.opcontrol.parental.core.EnrollLink
import net.opcontrol.parental.core.LocalNetwork
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.PinHasher
import net.opcontrol.parental.core.TimeUtils
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.service.DnsVpnService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ConnectionState
import net.opcontrol.parental.storage.ConnectionUiState
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.EnrollError
import net.opcontrol.parental.storage.EnrollResult
import net.opcontrol.parental.storage.LocalEnrollment
import net.opcontrol.parental.storage.PinLockoutStore
import net.opcontrol.parental.ui.theme.NightBackground
import net.opcontrol.parental.ui.theme.NightGold
import net.opcontrol.parental.ui.theme.NightGreen
import net.opcontrol.parental.ui.theme.NightMuted
import net.opcontrol.parental.ui.theme.NightPrimary
import net.opcontrol.parental.ui.theme.NightRed
import net.opcontrol.parental.ui.theme.NightSurface
import net.opcontrol.parental.ui.theme.NightSurfaceVariant
import net.opcontrol.parental.ui.theme.NightText
import net.opcontrol.parental.ui.theme.ParentalTheme
import java.time.Duration
import java.time.Instant
import java.util.Date

private enum class PinAction { PARENT_AREA, OPEN_SETUP }

@Composable
fun ParentalApp() {
    val enrollment by AppRepository.enrollment.collectAsState()
    val deviceState by AppRepository.deviceState.collectAsState()
    val lockResult by AppRepository.lockResult.collectAsState()
    val connection by AppRepository.connection.collectAsState()
    val pendingLink by AppRepository.pendingEnrollLink.collectAsState()
    val setupCompleted by AppRepository.setupCompleted.collectAsState()
    val vpnActive by AppRepository.vpnActive.collectAsState()
    val tabRequest by AppRepository.tabRequest.collectAsState()
    var chatEntryOverride by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(tabRequest) {
        if (enrollment != null && net.opcontrol.parental.core.TabRequestPolicy.isMessageRequest(tabRequest)) {
            chatEntryOverride = true
        }
    }

    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, deviceState?.language) {
        AppLanguage.localizedContext(baseContext, deviceState?.language)
    }

    // Capture the activity's result registry before swapping LocalContext for the localized one;
    // otherwise rememberLauncherForActivityResult cannot find it and the app crashes.
    val registryOwner = LocalActivityResultRegistryOwner.current

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        *(registryOwner?.let { arrayOf(LocalActivityResultRegistryOwner provides it) } ?: emptyArray())
    ) {
        ParentalTheme {
            val current = enrollment
            when {
                current == null -> EnrollmentScreen(pendingLink = pendingLink)
                !setupCompleted && !chatEntryOverride -> SetupChecklistScreen(
                    firstRun = true,
                    onDone = {
                        AppRepository.completeSetup(
                            DevicePermissions.isAccessibilityEnabled(baseContext.applicationContext)
                        )
                    }
                )
                else -> MyOpControlScreen(
                    enrollment = current,
                    deviceState = deviceState,
                    lockResult = lockResult,
                    connection = connection,
                    vpnActive = vpnActive
                )
            }
        }
    }
}

@Composable
private fun EnrollmentScreen(pendingLink: EnrollLink?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val defaultDeviceName = remember {
        net.opcontrol.parental.core.DeviceNamePolicy.defaultName(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty())
    }
    var deviceName by rememberSaveable { mutableStateOf(defaultDeviceName) }
    var busy by remember { mutableStateOf(false) }
    var errorKind by remember { mutableStateOf<EnrollError?>(null) }

    suspend fun runEnroll() {
        busy = true
        errorKind = null
        when (val result = AppRepository.enroll(server, code, deviceName)) {
            is EnrollResult.Success -> ConnectionService.start(context.applicationContext)
            is EnrollResult.Error -> errorKind = result.error
        }
        busy = false
    }

    // Android 17+: a server on the home network (self-hosted) needs the local network permission.
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { runEnroll() } else errorKind = EnrollError.LocalNetworkDenied
    }

    LaunchedEffect(pendingLink) {
        val link = pendingLink ?: return@LaunchedEffect
        server = link.serverUrl
        code = link.code
        AppRepository.clearPendingLink()
    }

    Column(
        modifier = Modifier
            .insetScreenBackground(NightBackground)
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResourceCompat(R.string.enroll_title),
            color = NightText,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResourceCompat(R.string.enroll_subtitle),
            color = NightMuted,
            fontSize = 16.sp
        )
        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text(stringResourceCompat(R.string.server_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text(stringResourceCompat(R.string.code_label)) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = deviceName,
            onValueChange = { deviceName = it },
            label = { Text(stringResourceCompat(R.string.device_name_label)) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )

        errorKind?.let { kind ->
            Spacer(Modifier.height(16.dp))
            Text(
                text = enrollErrorMessage(kind),
                color = NightRed,
                fontSize = 15.sp
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                if (busy) return@Button
                scope.launch {
                    busy = true
                    errorKind = null
                    val needsLocalPermission = Build.VERSION.SDK_INT >= LocalNetwork.FIRST_SDK &&
                        context.checkSelfPermission(LocalNetwork.PERMISSION) != PackageManager.PERMISSION_GRANTED &&
                        withContext(Dispatchers.IO) { LocalNetwork.serverNeedsPermission(server) }
                    if (needsLocalPermission) {
                        busy = false
                        localNetworkLauncher.launch(LocalNetwork.PERMISSION)
                        return@launch
                    }
                    runEnroll()
                }
            },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(
                containerColor = NightPrimary,
                contentColor = NightBackground
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    color = NightBackground,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.size(10.dp))
                Text(stringResourceCompat(R.string.enroll_connecting))
            } else {
                Text(
                    text = stringResourceCompat(R.string.connect_button),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun enrollErrorMessage(kind: EnrollError): String = when (kind) {
    EnrollError.MissingFields -> stringResourceCompat(R.string.enroll_error_fields)
    EnrollError.BadServer -> stringResourceCompat(R.string.enroll_error_bad_server)
    EnrollError.InvalidCode -> stringResourceCompat(R.string.enroll_error_invalid)
    EnrollError.Unreachable -> stringResourceCompat(R.string.enroll_error_unreachable)
    EnrollError.Generic -> stringResourceCompat(R.string.enroll_error_generic)
    EnrollError.LocalNetworkDenied -> stringResourceCompat(R.string.enroll_error_local_network)
}

@Composable
internal fun stringResourceCompat(id: Int, vararg args: Any): String {
    val context = LocalContext.current
    return if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
}

@Composable
private fun KidStatusScreen(
    enrollment: LocalEnrollment,
    deviceState: DeviceStateDto?,
    lockResult: LockEngineResult?,
    connection: ConnectionUiState,
    vpnActive: Boolean
) {
    val context = LocalContext.current
    val lockout = remember { PinLockoutStore(context) }
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }

    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = Instant.now()
            AppRepository.tickLock(now)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!notificationAsked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationAsked = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var pinAction by remember { mutableStateOf<PinAction?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    var setupStatus by remember { mutableStateOf(DevicePermissions.status(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            setupStatus = DevicePermissions.status(context)
            delay(1000)
        }
    }

    fun formatTime(instant: Instant): String = timeFormat.format(Date.from(instant))

    if (showSetup) {
        SetupChecklistScreen(firstRun = false, onDone = { showSetup = false })
        return
    }
    if (showSettings) {
        ParentSettingsScreen(
            enrollment = enrollment,
            pinHash = deviceState?.overridePinHash,
            lockout = lockout,
            onBack = { showSettings = false },
            onOpenSetup = {
                showSettings = false
                showSetup = true
            },
            onUnenroll = {
                DnsVpnService.stop(context.applicationContext)
                ConnectionService.stop(context.applicationContext)
                AppRepository.unenroll()
                showSettings = false
            }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .insetScreenBackground(NightBackground)
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val childName = deviceState?.childName?.takeIf { it.isNotBlank() }
                Text(
                    text = if (childName != null) {
                        stringResourceCompat(R.string.kid_greeting, childName)
                    } else {
                        stringResourceCompat(R.string.kid_greeting_plain)
                    },
                    color = NightText,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { pinAction = PinAction.PARENT_AREA }) {
                    Text(
                        text = stringResourceCompat(R.string.parent_area_button),
                        color = NightPrimary
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = NightSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    val result = lockResult
                    if (result == null) {
                        if (deviceState == null) {
                            Text(
                                text = stringResourceCompat(R.string.waiting_for_settings),
                                color = NightMuted,
                                fontSize = 17.sp
                            )
                        } else {
                            Text(
                                text = stringResourceCompat(R.string.status_unlocked),
                                color = NightGreen,
                                fontSize = 40.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (result.isLocked) {
                        Text(
                            text = stringResourceCompat(R.string.status_locked),
                            color = NightRed,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = lockedReasonText(result),
                            color = NightText,
                            fontSize = 18.sp
                        )
                        if (result.endsUtc != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResourceCompat(R.string.lock_unlocks, formatTime(result.endsUtc)),
                                color = NightMuted,
                                fontSize = 16.sp
                            )
                        } else if (result.reason == LockEngineReason.DAILY_LIMIT) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResourceCompat(R.string.lock_resets_midnight),
                                color = NightMuted,
                                fontSize = 16.sp
                            )
                        }
                    } else {
                        Text(
                            text = stringResourceCompat(R.string.status_unlocked),
                            color = NightGreen,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        val overrideEnd = result.activeOverrideEndUtc ?: result.unlockedUntilUtc
                        when {
                            result.activeOverride == LockOverrideKind.BONUS && overrideEnd != null -> {
                                val remaining = Duration.between(now, overrideEnd).seconds.coerceAtLeast(0)
                                Text(
                                    text = stringResourceCompat(
                                        R.string.bonus_until_countdown,
                                        formatTime(overrideEnd),
                                        TimeUtils.formatCountdown(remaining)
                                    ),
                                    color = NightText,
                                    fontSize = 18.sp
                                )
                            }
                            result.activeOverride == LockOverrideKind.UNLOCK && overrideEnd != null -> {
                                val remaining = Duration.between(now, overrideEnd).seconds.coerceAtLeast(0)
                                Text(
                                    text = stringResourceCompat(
                                        R.string.unlocked_until_countdown,
                                        formatTime(overrideEnd),
                                        TimeUtils.formatCountdown(remaining)
                                    ),
                                    color = NightText,
                                    fontSize = 18.sp
                                )
                            }
                            result.timeUntilLockSeconds != null && result.timeUntilLockSeconds > 0 -> {
                                Text(
                                    text = stringResourceCompat(
                                        R.string.kid_locks_in,
                                        TimeUtils.formatCountdown(result.timeUntilLockSeconds.toLong())
                                    ),
                                    color = NightText,
                                    fontSize = 18.sp
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    val connectionLabel = when (connection.state) {
                        ConnectionState.ONLINE -> stringResourceCompat(R.string.status_online)
                        ConnectionState.CONNECTING -> stringResourceCompat(R.string.status_connecting)
                        ConnectionState.OFFLINE -> stringResourceCompat(R.string.status_offline)
                    }
                    val connectionColor = when (connection.state) {
                        ConnectionState.ONLINE -> NightGreen
                        ConnectionState.CONNECTING -> NightGold
                        ConnectionState.OFFLINE -> NightMuted
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(connectionColor)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(text = connectionLabel, color = connectionColor, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (vpnActive) {
                            stringResourceCompat(R.string.website_filter_active)
                        } else {
                            stringResourceCompat(R.string.website_filter_inactive)
                        },
                        color = if (vpnActive) NightGreen else NightMuted,
                        fontSize = 14.sp
                    )
                }
            }

            val remainingSeconds = lockResult?.limitRemainingSeconds
            if (remainingSeconds != null && remainingSeconds > 0) {
                Spacer(Modifier.height(16.dp))
                val minutes = (remainingSeconds + 59) / 60
                val limitText = if (minutes >= 60) {
                    stringResourceCompat(R.string.daily_limit_remaining_hours, minutes / 60, minutes % 60)
                } else {
                    stringResourceCompat(R.string.daily_limit_remaining_minutes, minutes)
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = NightSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = limitText,
                        color = NightGold,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }

            if (!setupStatus.allDone) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = NightSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = stringResourceCompat(R.string.setup_required_title),
                            color = NightGold,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = missingSetupText(setupStatus),
                            color = NightText,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { pinAction = PinAction.OPEN_SETUP },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NightSurface,
                                contentColor = NightGold
                            )
                        ) {
                            Text(stringResourceCompat(R.string.setup_open_button))
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            val updated = TimeUtils.parseServerInstant(deviceState?.serverUtc)
            Text(
                text = if (updated != null) {
                    stringResourceCompat(R.string.last_updated, formatTime(updated))
                } else {
                    stringResourceCompat(R.string.last_updated_never)
                },
                color = NightMuted,
                fontSize = 13.sp
            )
        }

        pinAction?.let { action ->
            val title = if (action == PinAction.OPEN_SETUP) {
                stringResourceCompat(R.string.setup_title)
            } else {
                stringResourceCompat(R.string.parent_pin_title)
            }
            PinDialog(
                title = title,
                prompt = stringResourceCompat(R.string.parent_pin_prompt),
                pinHash = deviceState?.overridePinHash,
                lockout = lockout,
                onDismiss = { pinAction = null },
                onVerified = {
                    pinAction = null
                    when (action) {
                        PinAction.PARENT_AREA -> showSettings = true
                        PinAction.OPEN_SETUP -> showSetup = true
                    }
                }
            )
        }
    }
}

@Composable
private fun lockedReasonText(result: LockEngineResult): String {
    val context = LocalContext.current
    return when (result.reason) {
        LockEngineReason.SCHEDULE -> context.getString(
            R.string.lock_reason_schedule,
            result.scheduleName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.lock_a_schedule)
        )
        LockEngineReason.DAILY_LIMIT -> context.getString(R.string.lock_reason_daily_limit)
        LockEngineReason.LOCK_NOW -> context.getString(
            R.string.lock_reason_manual,
            AppRepository.deviceState.value?.parentDisplayName?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.lock_a_parent)
        )
        LockEngineReason.NONE -> context.getString(R.string.lock_reason_locked)
    }
}

@Composable
private fun missingSetupText(status: DevicePermissions.SetupStatus): String {
    val context = LocalContext.current
    val missing = mutableListOf<String>()
    if (!status.accessibility) missing.add(context.getString(R.string.setup_accessibility_title))
    if (!status.usageAccess) missing.add(context.getString(R.string.setup_usage_title))
    if (!status.notifications) missing.add(context.getString(R.string.setup_notifications_title))
    if (!status.batteryUnrestricted) missing.add(context.getString(R.string.setup_battery_title))
    if (!status.vpnActive) missing.add(context.getString(R.string.setup_vpn_title))
    if (!status.privateDnsOk) missing.add(context.getString(R.string.setup_private_dns_title))
    if (!status.alwaysOnVpn) missing.add(context.getString(R.string.setup_always_on_title))
    if (!status.phoneState) missing.add(context.getString(R.string.setup_phone_title))
    return context.getString(R.string.setup_required_body, missing.joinToString(", "))
}

@Composable
internal fun ParentSettingsScreen(
    enrollment: LocalEnrollment,
    pinHash: String?,
    lockout: PinLockoutStore,
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
    onUnenroll: () -> Unit
) {
    var askForPin by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { net.opcontrol.parental.sync.AdBlockTracker.refreshRecent() }

    Column(
        modifier = Modifier
            .insetScreenBackground(NightBackground)
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onBack) {
            Text(text = stringResourceCompat(R.string.back), color = NightPrimary)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResourceCompat(R.string.parent_settings_title),
            color = NightText,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(22.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = NightSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                SettingRow(
                    label = stringResourceCompat(R.string.parent_settings_server),
                    value = enrollment.serverUrl
                )
                Spacer(Modifier.height(14.dp))
                SettingRow(
                    label = stringResourceCompat(R.string.parent_settings_device),
                    value = enrollment.deviceName
                )
                Spacer(Modifier.height(14.dp))
                SettingRow(
                    label = stringResourceCompat(R.string.parent_settings_version),
                    value = BuildConfig.VERSION_NAME,
                    badge = stringResourceCompat(R.string.experimental_beta)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        val recentAds by net.opcontrol.parental.sync.AdBlockTracker.recent.collectAsState()
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = NightSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResourceCompat(R.string.parent_recent_ads_title),
                    color = NightText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                if (recentAds.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.parent_recent_ads_empty),
                        color = NightMuted,
                        fontSize = 13.sp
                    )
                } else {
                    recentAds.take(20).forEach { entry ->
                        Text(
                            text = entry.domain,
                            color = NightMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val forceStopStats = AppRepository.forceStopStats()
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = NightSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResourceCompat(R.string.parent_settings_diagnostics),
                    color = NightText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResourceCompat(
                        R.string.diagnostics_force_stop,
                        forceStopStats.successCount,
                        forceStopStats.failureCount
                    ),
                    color = NightMuted,
                    fontSize = 14.sp
                )
                if (!forceStopStats.lastPackage.isNullOrBlank() && !forceStopStats.lastOccurredUtc.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResourceCompat(
                            R.string.diagnostics_force_stop_last,
                            forceStopStats.lastPackage,
                            if (forceStopStats.lastSuccess) {
                                stringResourceCompat(R.string.diagnostics_force_stop_ok)
                            } else {
                                stringResourceCompat(R.string.diagnostics_force_stop_failed)
                            },
                            forceStopStats.lastOccurredUtc
                        ),
                        color = NightMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onOpenSetup,
            colors = ButtonDefaults.buttonColors(
                containerColor = NightSurfaceVariant,
                contentColor = NightPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = stringResourceCompat(R.string.setup_title),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { askForPin = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = NightRed,
                contentColor = NightBackground
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = stringResourceCompat(R.string.unenroll_button),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (askForPin) {
        PinDialog(
            title = stringResourceCompat(R.string.unenroll_confirm_title),
            prompt = stringResourceCompat(R.string.unenroll_confirm_body) + "\n\n" +
                stringResourceCompat(R.string.parent_pin_prompt),
            pinHash = pinHash,
            lockout = lockout,
            onDismiss = { askForPin = false },
            onVerified = {
                askForPin = false
                onUnenroll()
            }
        )
    }
}

@Composable
private fun SettingRow(label: String, value: String, badge: String? = null) {
    Column {
        Text(text = label, color = NightMuted, fontSize = 13.sp)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = value, color = NightText, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (badge != null) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NightPrimary.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = badge,
                        color = NightPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PinDialog(
    title: String,
    prompt: String,
    pinHash: String?,
    lockout: PinLockoutStore,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val incorrectText = stringResourceCompat(R.string.pin_incorrect)
    val noPinText = stringResourceCompat(R.string.pin_no_pin)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(prompt)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text(stringResourceCompat(R.string.parent_pin_title)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(text = it, color = NightRed, fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val check = lockout.check()
                if (check.lockedOut) {
                    error = context.getString(R.string.pin_too_many, check.remainingSeconds)
                    return@TextButton
                }
                if (pinHash.isNullOrBlank()) {
                    error = noPinText
                    return@TextButton
                }
                if (PinHasher.verify(pinHash, pin)) {
                    lockout.reset()
                    onVerified()
                } else {
                    val failure = lockout.registerFailure()
                    error = when {
                        failure.lockedOut -> context.getString(R.string.pin_too_many, failure.remainingSeconds)
                        failure.attemptsRemaining > 0 -> "$incorrectText " +
                            context.getString(R.string.pin_attempts_left, failure.attemptsRemaining)
                        else -> incorrectText
                    }
                }
            }) {
                Text(stringResourceCompat(R.string.pin_verify))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResourceCompat(R.string.cancel))
            }
        }
    )
}
