// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaAssistantPolicy
import net.opcontrol.parental.core.PowerButtonAssistantState
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.service.DeviceSettings
import net.opcontrol.parental.service.DnsVpnService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.ui.theme.NightBackground
import net.opcontrol.parental.ui.theme.NightGold
import net.opcontrol.parental.ui.theme.NightGreen
import net.opcontrol.parental.ui.theme.NightMuted
import net.opcontrol.parental.ui.theme.NightPrimary
import net.opcontrol.parental.ui.theme.NightSurface
import net.opcontrol.parental.ui.theme.NightSurfaceVariant
import net.opcontrol.parental.ui.theme.NightText

@Composable
fun SetupChecklistScreen(firstRun: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val deviceState by AppRepository.deviceState.collectAsState()
    var status by remember { mutableStateOf(DevicePermissions.status(context)) }
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            DnsVpnService.start(context.applicationContext)
        }
    }
    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }
    val phonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    var backgroundAskedAt by remember { mutableStateOf(0L) }
    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // Android answers at once, without showing anything, when it will not ask again.
        if (!granted && System.currentTimeMillis() - backgroundAskedAt < 700) {
            DeviceSettings.openAppLocationSettings(context)
        }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        while (true) {
            status = DevicePermissions.status(context)
            delay(600)
        }
    }

    Column(
        modifier = Modifier
            .insetScreenBackground(NightBackground)
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        if (!firstRun) {
            TextButton(onClick = onDone) {
                Text(context.getString(R.string.back), color = NightPrimary)
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }
        Text(
            text = context.getString(R.string.setup_title),
            color = NightText,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = context.getString(R.string.setup_subtitle),
            color = NightMuted,
            fontSize = 15.sp
        )
        Spacer(Modifier.height(20.dp))

        SetupItem(
            title = context.getString(R.string.setup_accessibility_title),
            body = context.getString(R.string.setup_accessibility_body),
            done = status.accessibility,
            buttonText = context.getString(R.string.setup_open_accessibility),
            onOpen = { DeviceSettings.openAccessibility(context) }
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !status.accessibility) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NightSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = context.getString(R.string.setup_restricted_title),
                        color = NightGold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = context.getString(R.string.setup_restricted_body),
                        color = NightText,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { DeviceSettings.openAppInfo(context) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NightSurface,
                            contentColor = NightGold
                        )
                    ) {
                        Text(context.getString(R.string.setup_open_app_info))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SetupItem(
            title = context.getString(R.string.setup_usage_title),
            body = context.getString(R.string.setup_usage_body),
            done = status.usageAccess,
            buttonText = context.getString(R.string.setup_open_usage),
            onOpen = { DeviceSettings.openUsageAccess(context) }
        )
        SetupItem(
            title = context.getString(R.string.setup_notifications_title),
            body = context.getString(R.string.setup_notifications_body),
            done = status.notifications,
            buttonText = context.getString(R.string.setup_open_notifications),
            onOpen = { DeviceSettings.openNotificationSettings(context) }
        )
        SetupItem(
            title = context.getString(R.string.setup_battery_title),
            body = context.getString(R.string.battery_body),
            done = status.batteryUnrestricted,
            buttonText = context.getString(R.string.battery_allow),
            onOpen = { DeviceSettings.requestIgnoreBatteryOptimizations(context) }
        )
        SetupItem(
            title = context.getString(R.string.setup_updates_title),
            body = context.getString(R.string.setup_updates_body) + "\n\n" +
                context.getString(R.string.setup_updates_play_protect),
            done = status.canInstallUpdates,
            buttonText = context.getString(R.string.setup_open_updates),
            onOpen = { DeviceSettings.openAppUpdateSettings(context) }
        )
        SetupItem(
            title = context.getString(R.string.setup_vpn_title),
            body = context.getString(R.string.setup_vpn_body),
            done = status.vpnActive && status.vpnConsent,
            buttonText = context.getString(R.string.setup_open_vpn),
            onOpen = {
                val appContext = context.applicationContext
                val prepare = try {
                    VpnService.prepare(appContext)
                } catch (_: Exception) {
                    null
                }
                if (prepare != null) {
                    try {
                        vpnConsentLauncher.launch(prepare)
                    } catch (_: Exception) {
                    }
                } else {
                    DnsVpnService.start(appContext)
                }
            }
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SetupItem(
                title = context.getString(R.string.setup_private_dns_title),
                body = context.getString(R.string.setup_private_dns_body),
                done = status.privateDnsOk,
                buttonText = context.getString(R.string.setup_open_private_dns),
                onOpen = { DeviceSettings.openPrivateDnsSettings(context) }
            )
        }
        SetupItem(
            title = context.getString(R.string.setup_always_on_title),
            body = context.getString(
                if (DevicePermissions.vpnCutsInternet(context)) R.string.setup_always_on_cuts_internet
                else R.string.setup_always_on_body
            ),
            done = status.alwaysOnVpn,
            buttonText = context.getString(R.string.setup_open_always_on),
            onOpen = { DeviceSettings.openVpnSettings(context) }
        )
        SetupItem(
            title = context.getString(R.string.setup_phone_title),
            body = context.getString(R.string.setup_phone_body),
            done = status.phoneState,
            buttonText = context.getString(R.string.setup_open_phone),
            onOpen = { phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE) }
        )
        SetupItem(
            title = context.getString(R.string.setup_camera_title),
            body = context.getString(R.string.setup_camera_body),
            done = status.camera,
            buttonText = context.getString(R.string.setup_open_camera),
            onOpen = {
                if (status.camera) DeviceSettings.openAppInfo(context)
                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        )
        val locationBody = buildString {
            append(context.getString(R.string.setup_location_body))
            if (status.locationForeground && !status.locationPrecise) {
                append(" ").append(context.getString(R.string.setup_location_approximate_note))
            }
            if (!status.locationEnabled) {
                append(" ").append(context.getString(R.string.setup_location_off_note))
            }
        }
        SetupItem(
            title = context.getString(R.string.setup_location_title),
            body = locationBody,
            done = status.locationFine && status.locationEnabled,
            buttonText = context.getString(
                if (status.locationForeground && !status.locationEnabled) R.string.setup_open_location_settings
                else R.string.setup_open_location
            ),
            onOpen = {
                when {
                    !status.locationForeground -> locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                    !status.locationPrecise -> DeviceSettings.openAppLocationSettings(context)
                    !status.locationEnabled -> DeviceSettings.openLocationSettings(context)
                    else -> locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }
        )
        SetupItem(
            title = context.getString(R.string.setup_location_background_title),
            body = context.getString(R.string.setup_location_background_body),
            done = status.locationBackground,
            buttonText = context.getString(R.string.setup_open_location_background),
            onOpen = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && status.locationForeground) {
                    // On Android 11 and newer this opens the location choice of this app directly.
                    backgroundAskedAt = System.currentTimeMillis()
                    backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                } else {
                    DeviceSettings.openAppLocationSettings(context)
                }
            }
        )
        SetupItem(
            title = context.getString(R.string.setup_device_admin_title),
            body = context.getString(R.string.setup_device_admin_body),
            done = status.deviceAdmin,
            buttonText = context.getString(R.string.setup_open_device_admin),
            onOpen = {
                try {
                    deviceAdminLauncher.launch(DeviceSettings.deviceAdminIntent(context))
                } catch (_: Exception) {
                }
            }
        )
        SetupItem(
            title = context.getString(R.string.setup_media_title),
            body = context.getString(R.string.setup_media_body),
            done = status.mediaListener,
            buttonText = context.getString(R.string.setup_open_media),
            onOpen = { DeviceSettings.openNotificationListenerSettings(context) }
        )
        if (LunaAssistantPolicy.checklistItemVisible(
                deviceState?.lunaEnabled == true,
                deviceState?.lunaAssistantEnabled == true
            )
        ) {
            SetupItem(
                title = context.getString(R.string.setup_assistant_title),
                body = context.getString(R.string.setup_assistant_body),
                done = status.assistant,
                buttonText = context.getString(R.string.setup_open_assistant),
                onOpen = { DeviceSettings.openDigitalAssistantSettings(context) },
                extraTitle = context.getString(R.string.setup_power_assistant_title),
                extraBody = context.getString(R.string.setup_power_assistant_body),
                extraDone = when (status.powerButtonAssistant) {
                    PowerButtonAssistantState.DONE -> true
                    PowerButtonAssistantState.NOT_DONE -> false
                    PowerButtonAssistantState.UNKNOWN -> null
                },
                extraButtonText = context.getString(R.string.setup_open_power_assistant),
                onExtraOpen = { DeviceSettings.openPowerButtonAssistantSettings(context) }
            )
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onDone,
            colors = ButtonDefaults.buttonColors(
                containerColor = NightPrimary,
                contentColor = NightBackground
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = context.getString(
                    if (firstRun) R.string.setup_continue else R.string.back
                ),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SetupItem(
    title: String,
    body: String,
    done: Boolean,
    buttonText: String,
    onOpen: () -> Unit,
    extraTitle: String? = null,
    extraBody: String? = null,
    extraDone: Boolean? = null,
    extraButtonText: String? = null,
    onExtraOpen: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = NightSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = NightText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (done) {
                    Text(
                        text = "✓ " + context.getString(R.string.setup_done),
                        color = NightGreen,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Spacer(Modifier.size(1.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(text = body, color = NightMuted, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onOpen,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NightSurfaceVariant,
                    contentColor = NightPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(buttonText)
            }
            if (extraBody != null) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = extraTitle ?: "",
                        color = NightText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    when (extraDone) {
                        true -> Text(
                            text = "✓ " + context.getString(R.string.setup_done),
                            color = NightGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        false -> Text(
                            text = context.getString(R.string.setup_power_assistant_not_done),
                            color = NightGold,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        null -> Spacer(Modifier.size(1.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(text = extraBody, color = NightMuted, fontSize = 14.sp)
                if (extraButtonText != null && onExtraOpen != null) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onExtraOpen,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NightSurfaceVariant,
                            contentColor = NightPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(extraButtonText)
                    }
                }
            }
        }
    }
}
