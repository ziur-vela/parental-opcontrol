// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import net.opcontrol.parental.R
import net.opcontrol.parental.core.ActiveBonus
import net.opcontrol.parental.core.AppUsageEntry
import net.opcontrol.parental.core.AppUsageVisibility
import net.opcontrol.parental.core.DurationText
import net.opcontrol.parental.core.LockEngineReason
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockEngineTimeKind
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.LockTimerFormat
import net.opcontrol.parental.core.LockTimerPhase
import net.opcontrol.parental.core.LockTimerSettings
import net.opcontrol.parental.core.MessageOutboxItem
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.core.LunaPalette
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.PillColors
import net.opcontrol.parental.core.PillMessageKind
import net.opcontrol.parental.core.TabRequestPolicy
import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TimerPresentationRules
import net.opcontrol.parental.core.TimerPillPolicy
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.service.DnsVpnService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ChildSummaryDto
import net.opcontrol.parental.storage.ChildSummaryStore
import net.opcontrol.parental.storage.ConnectionState
import net.opcontrol.parental.storage.ConnectionUiState
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.ChildMessageDto
import net.opcontrol.parental.storage.LocalEnrollment
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.PinLockoutStore
import net.opcontrol.parental.storage.SummaryAppUsageDto
import net.opcontrol.parental.storage.SummaryHistoryDto
import net.opcontrol.parental.storage.SummaryVisitDto
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.sync.AdBlockTracker
import net.opcontrol.parental.sync.ChildSummaryReporter
import net.opcontrol.parental.sync.DeviceSyncManager
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.LunaTheme
import net.opcontrol.parental.ui.theme.highlight
import net.opcontrol.parental.ui.theme.lunaColor
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private enum class KidTab { HOME, SCHEDULE, RULES, ACTIVITY, MESSAGES, TIMER }
private enum class KidPinAction { PARENT_AREA, OPEN_SETUP }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyOpControlScreen(
    enrollment: LocalEnrollment,
    deviceState: DeviceStateDto?,
    lockResult: LockEngineResult?,
    connection: ConnectionUiState,
    vpnActive: Boolean
) {
    val context = LocalContext.current
    val lockout = remember { PinLockoutStore(context) }
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
    val prefs = remember(context) { TimerPrefs(context) }

    var settings by remember { mutableStateOf(prefs.readSettings()) }
    var kidTheme by remember { mutableStateOf(prefs.kidTheme()) }
    var tab by rememberSaveable { mutableStateOf("home") }
    val thread by MessageRepository.thread.collectAsState()
    val outbox by MessageRepository.outbox.collectAsState()
    val tabRequest by AppRepository.tabRequest.collectAsState()
    val unreadMessages = remember(thread) { MessageRules.unreadCount(thread) }
    val messageScope = rememberCoroutineScope()
    var now by remember { mutableStateOf(Instant.now()) }
    var pinAction by remember { mutableStateOf<KidPinAction?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    var setupStatus by remember { mutableStateOf(DevicePermissions.status(context)) }
    var chatScrollRequest by remember { mutableStateOf(0) }
    val summaryStore = remember { ChildSummaryStore(context) }
    var childSummary by remember { mutableStateOf(summaryStore.load()) }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                ChildSummaryReporter.fetch(context)?.let { childSummary = it }
            } catch (_: Exception) {
            }
            delay(60_000)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = Instant.now()
            AdBlockTracker.refresh(now)
            AppRepository.tickLock(now)
            setupStatus = DevicePermissions.status(context)
        }
    }

    // Live language and server theme changes.
    LaunchedEffect(deviceState?.language, deviceState?.theme) {
        if (!prefs.hasLocalTheme() && !deviceState?.theme.isNullOrBlank()) {
            kidTheme = LunaThemes.normalize(deviceState?.theme)
        }
    }

    LaunchedEffect(tabRequest) {
        val requested = TabRequestPolicy.normalize(tabRequest) ?: return@LaunchedEffect
        if (TabRequestPolicy.dismissesParentScreens(requested)) {
            showSettings = false
            showSetup = false
            pinAction = null
        }
        tab = requested
        if (TabRequestPolicy.isMessageRequest(requested)) chatScrollRequest++
        AppRepository.clearTabRequest()
    }

    BackHandler(enabled = !showSettings && !showSetup && parseTab(tab) == KidTab.MESSAGES) {
        tab = TabRequestPolicy.chatBackTab()
    }

    LaunchedEffect(tab, thread) {
        if (parseTab(tab) == KidTab.MESSAGES) {
            thread.filter { MessageRules.isParentMessage(it) && it.seenUtc == null && it.deleted != true }
                .forEach { message -> message.id?.let { MessageRepository.markSeen(it) } }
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
                net.opcontrol.parental.service.RingController.stop(context.applicationContext)
                net.opcontrol.parental.service.LocationForegroundService.stop(context.applicationContext)
                DnsVpnService.stop(context.applicationContext)
                ConnectionService.stop(context.applicationContext)
                AppRepository.unenroll()
                showSettings = false
            }
        )
        return
    }

    val effectiveTheme = settings.resolveTheme(kidTheme)
    val palette = LunaThemes.from(effectiveTheme)
    val currentTab = parseTab(tab)

    LunaTheme(effectiveTheme) {
        if (currentTab == KidTab.MESSAGES) {
            MessagesChatScreen(
                palette = palette,
                thread = thread,
                outbox = outbox,
                onRetry = { id -> messageScope.launch { MessageRepository.retry(id) } },
                onAck = { id -> messageScope.launch { MessageRepository.markAcknowledged(id) } },
                onBack = { tab = TabRequestPolicy.chatBackTab() },
                scrollToBottomSignal = chatScrollRequest
            )
            return@LunaTheme
        }
        Box(modifier = Modifier.fillMaxSize().background(palette.bg.lunaColor())) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                Header(
                    palette = palette,
                    onToggleTheme = {
                        val next = LunaThemes.toggle(kidTheme)
                        kidTheme = next
                        prefs.setKidTheme(next)
                        AppRepository.setKidTheme(next)
                        DeviceSyncManager.pushTheme(next)
                    }
                )
                Spacer(Modifier.height(14.dp))

                val state = deviceState
                if (state == null && lockResult == null) {
                    Text(
                        text = stringResourceCompat(R.string.kid_no_data),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 13.sp
                    )
                } else {
                    GreetingRow(
                        palette = palette,
                        name = state?.childName.orEmpty(),
                        locked = lockResult?.isLocked == true,
                        online = connection.state == ConnectionState.ONLINE
                    )
                    Spacer(Modifier.height(12.dp))
                    TabChips(palette = palette, selected = currentTab, unreadMessages = unreadMessages, onSelect = { tab = it.name.lowercase() })
                    Spacer(Modifier.height(14.dp))

                    when (currentTab) {
                        KidTab.HOME -> HomeTab(
                            palette = palette,
                            state = state,
                            result = lockResult,
                            connection = connection,
                            vpnActive = vpnActive,
                            setupOk = setupStatus.allDone,
                            setupStatus = setupStatus,
                            now = now,
                            timeFormat = timeFormat,
                            thread = thread,
                            unreadMessages = unreadMessages,
                            formatDuration = { formatDuration(it) },
                            appName = { appDisplayName(state, it) },
                            onOpenTab = { tab = it.name.lowercase() },
                            onSetup = { pinAction = KidPinAction.OPEN_SETUP },
                            onLuna = {
                                net.opcontrol.parental.service.LunaLauncher.open(
                                    context,
                                    net.opcontrol.parental.core.LunaEntrySource.MY_OPCONTROL
                                )
                            }
                        )
                        KidTab.SCHEDULE -> ScheduleTab(palette, state, timeFormat)
                        KidTab.RULES -> RulesTab(palette, state, setupStatus)
                        KidTab.ACTIVITY -> ActivityTab(palette, state, summary = childSummary, appName = { appDisplayName(state, it) })
                        KidTab.MESSAGES -> Unit
                        KidTab.TIMER -> TimerTab(
                            palette = palette,
                            settings = settings,
                            kidTheme = kidTheme,
                            language = deviceState?.language,
                            parentPolicy = TimerPillPolicy.parse(deviceState?.timerPillOnPhones),
                            onChange = { updated ->
                                val normalized = updated.normalize()
                                settings = normalized
                                prefs.writeSettings(normalized)
                                DeviceSyncManager.kick()
                            }
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Footer(
                    palette = palette,
                    updatedUtc = deviceState?.serverUtc?.let { net.opcontrol.parental.core.TimeUtils.parseServerInstant(it) },
                    timeFormat = timeFormat,
                    onParents = { pinAction = KidPinAction.PARENT_AREA }
                )
            }

            pinAction?.let { action ->
                val title = if (action == KidPinAction.OPEN_SETUP) {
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
                            KidPinAction.PARENT_AREA -> showSettings = true
                            KidPinAction.OPEN_SETUP -> showSetup = true
                        }
                    }
                )
            }

        }
    }
}

private fun parseTab(value: String): KidTab = when (value.lowercase()) {
    "schedule" -> KidTab.SCHEDULE
    "rules" -> KidTab.RULES
    "activity" -> KidTab.ACTIVITY
    "messages" -> KidTab.MESSAGES
    "timer" -> KidTab.TIMER
    else -> KidTab.HOME
}

@Composable
private fun Header(palette: LunaPalette, onToggleTheme: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        MoonFace(size = 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResourceCompat(R.string.kid_window_title),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
            Text(
                text = stringResourceCompat(R.string.kid_view_only),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.5.sp
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(palette.surface2.lunaColor())
                .clickable(onClick = onToggleTheme),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "◐",
                color = palette.text.lunaColor(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GreetingRow(palette: LunaPalette, name: String, locked: Boolean, online: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (name.isBlank()) stringResourceCompat(R.string.kid_greeting_plain)
            else stringResourceCompat(R.string.kid_greeting, name),
            color = palette.text.lunaColor(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 25.sp,
            modifier = Modifier.weight(1f)
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TagPill(
                text = if (locked) stringResourceCompat(R.string.kid_status_locked)
                else stringResourceCompat(R.string.kid_status_unlocked),
                background = if (locked) palette.danger else palette.success,
                foreground = if (palette.key == LunaThemes.GRAY) Color.White else palette.accentInk.lunaColor()
            )
            TagPill(
                text = if (online) stringResourceCompat(R.string.kid_status_online)
                else stringResourceCompat(R.string.kid_status_offline),
                background = palette.surface2,
                foreground = palette.muted.lunaColor()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabChips(
    palette: LunaPalette,
    selected: KidTab,
    unreadMessages: Int,
    onSelect: (KidTab) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val tabs = listOf(
            KidTab.HOME to R.string.kid_nav_home,
            KidTab.SCHEDULE to R.string.kid_nav_schedule,
            KidTab.RULES to R.string.kid_nav_rules,
            KidTab.ACTIVITY to R.string.kid_nav_activity,
            KidTab.MESSAGES to R.string.kid_nav_messages,
            KidTab.TIMER to R.string.kid_nav_timer
        )
        tabs.forEach { (tab, label) ->
            val active = tab == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) palette.surface2.lunaColor() else Color.Transparent)
                    .border(
                        width = if (active) 2.dp else 0.dp,
                        color = if (active) palette.accent.lunaColor() else Color.Transparent,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = stringResourceCompat(label),
                        color = if (active) palette.text.lunaColor() else palette.muted.lunaColor(),
                        fontFamily = LunaDisplayFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    if (tab == KidTab.MESSAGES && unreadMessages > 0) {
                        UnreadBadge(unreadMessages, palette)
                    }
                }
            }
        }
    }
}

@Composable
private fun Footer(
    palette: LunaPalette,
    updatedUtc: Instant?,
    timeFormat: java.text.DateFormat,
    onParents: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = if (updatedUtc != null) {
                stringResourceCompat(R.string.kid_updated, timeFormat.format(Date.from(updatedUtc)))
            } else {
                stringResourceCompat(R.string.kid_updated_never)
            },
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontSize = 10.5.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResourceCompat(R.string.kid_view_only),
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onParents) {
            Text(
                text = stringResourceCompat(R.string.parent_area_button),
                color = palette.accent.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun HomeTab(
    palette: LunaPalette,
    state: DeviceStateDto?,
    result: LockEngineResult?,
    connection: ConnectionUiState,
    vpnActive: Boolean,
    setupOk: Boolean,
    setupStatus: DevicePermissions.SetupStatus,
    now: Instant,
    timeFormat: java.text.DateFormat,
    thread: List<ChildMessageDto>,
    unreadMessages: Int,
    formatDuration: (Int) -> String,
    appName: (String) -> String,
    onOpenTab: (KidTab) -> Unit,
    onSetup: () -> Unit,
    onLuna: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeLeftCard(palette, state, result, now, timeFormat, formatDuration)
        NextLockCard(palette, state, result, now, timeFormat, formatDuration, onOpenTab)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SmallActionButton(
                text = stringResourceCompat(R.string.kid_view_schedule),
                palette = palette,
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = { onOpenTab(KidTab.SCHEDULE) }
            )
            SmallActionButton(
                text = stringResourceCompat(R.string.kid_view_rules),
                palette = palette,
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = { onOpenTab(KidTab.RULES) }
            )
        }
        MostUsedCard(palette, state, appName, formatDuration)
        LocationVisibleCard(palette, setupStatus)
        RemoteVisibleCard(palette)
        RulesSummaryCard(palette, state)
        MessagesCard(palette, state, thread, unreadMessages, onLuna, onOpenMessages = { onOpenTab(KidTab.MESSAGES) })
        if (!setupOk) {
            LunaCard(palette) {
                Column {
                    Text(
                        text = stringResourceCompat(R.string.setup_required_title),
                        color = palette.accent.lunaColor(),
                        fontFamily = LunaDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResourceCompat(R.string.setup_required_body, stringResourceCompat(R.string.setup_title)),
                        color = palette.text.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    SmallActionButton(
                        text = stringResourceCompat(R.string.setup_open_button),
                        palette = palette,
                        primary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onSetup
                    )
                }
            }
        }
        if (connection.state == ConnectionState.OFFLINE) {
            Text(
                text = stringResourceCompat(R.string.kid_status_offline),
                color = palette.danger.lunaColor(),
                fontFamily = LunaBodyFont,
                fontSize = 11.sp
            )
        }
        if (vpnActive) {
            Text(
                text = stringResourceCompat(R.string.website_filter_active),
                color = palette.success.lunaColor(),
                fontFamily = LunaBodyFont,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun TimeLeftCard(
    palette: LunaPalette,
    state: DeviceStateDto?,
    result: LockEngineResult?,
    now: Instant,
    timeFormat: java.text.DateFormat,
    formatDuration: (Int) -> String
) {
    val daily = state?.dailyLimit
    val enabled = daily?.enabled == true && ((daily.todayMinutes ?: result?.limitMinutes ?: 0) > 0)
    val limitMinutes = daily?.todayMinutes ?: result?.limitMinutes ?: 0
    val used = daily?.usedTodaySeconds ?: 0
    val rules = TimerPresentationRules.compute(state, result, now)
    val unlockedUntil = rules.label == TimerLeftLabel.UNLOCKED_UNTIL
    val bonusActive = rules.label == TimerLeftLabel.BONUS_TIME_LEFT
    val activeBonus = ActiveBonus.fromState(state, now)
    val unlockEnd = rules.unlockedUntilUtc
    val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
        ?: stringResourceCompat(R.string.kid_your_parents)
    val bigText = when {
        unlockedUntil -> unlockEnd?.let { timeFormat.format(Date.from(it)) }
            ?: stringResourceCompat(R.string.kid_status_unlocked)
        bonusActive -> formatDuration(rules.leftSeconds ?: 0)
        enabled -> formatDuration(result?.limitRemainingSeconds ?: (limitMinutes * 60 - used).coerceAtLeast(0))
        else -> stringResourceCompat(R.string.kid_no_limit)
    }
    val labelText = when {
        unlockedUntil -> stringResourceCompat(R.string.kid_time_unlocked_until)
        bonusActive -> stringResourceCompat(R.string.widget_label_bonus)
        else -> stringResourceCompat(R.string.kid_time_left)
    }
    LunaCard(palette) {
        Column {
            Text(
                text = labelText,
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = bigText,
                color = if (unlockedUntil || bonusActive || enabled) palette.highlight() else palette.muted.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp
            )
            if (unlockedUntil) {
                if (enabled) {
                    Spacer(Modifier.height(8.dp))
                    LunaProgress(palette, 1f, 1f, color = palette.success.lunaColor())
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_parents_unlocked),
                    color = palette.success.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                if (enabled) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResourceCompat(
                            R.string.kid_used_of,
                            formatDuration(used),
                            formatDuration(limitMinutes * 60)
                        ),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_resets_midnight),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.sp
                )
            } else if (bonusActive) {
                val bonusPercent = rules.progressPercent
                if (bonusPercent != null) {
                    Spacer(Modifier.height(8.dp))
                    LunaProgress(palette, bonusPercent.toFloat(), 100f, color = palette.success.lunaColor())
                }
                Spacer(Modifier.height(6.dp))
                val until = rules.bonusUntilUtc ?: activeBonus.untilUtc
                if (until != null) {
                    Text(
                        text = stringResourceCompat(
                            R.string.kid_bonus_active,
                            rules.bonusMinutes ?: activeBonus.minutes ?: 0,
                            parent,
                            timeFormat.format(Date.from(until))
                        ),
                        color = palette.text.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                if (enabled) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResourceCompat(
                            R.string.kid_used_of,
                            formatDuration(used),
                            formatDuration(limitMinutes * 60)
                        ),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_resets_midnight),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.sp
                )
            } else {
                if (enabled) {
                    Spacer(Modifier.height(8.dp))
                    LunaProgress(palette, used.toFloat(), (limitMinutes * 60).coerceAtLeast(1).toFloat())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResourceCompat(
                            R.string.kid_used_of,
                            formatDuration(used),
                            formatDuration(limitMinutes * 60)
                        ),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 11.5.sp
                    )
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResourceCompat(R.string.kid_used_no_limit, formatDuration(used)),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_resets_midnight),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun NextLockCard(
    palette: LunaPalette,
    state: DeviceStateDto?,
    result: LockEngineResult?,
    now: Instant,
    timeFormat: java.text.DateFormat,
    formatDuration: (Int) -> String,
    onOpenSchedule: (KidTab) -> Unit
) {
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_next_lock),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(4.dp))
            if (result?.isLocked == true) {
                Text(
                    text = stringResourceCompat(R.string.kid_status_locked),
                    color = palette.danger.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp
                )
                Text(
                    text = lockedReasonText(palette, result, state),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.sp
                )
            } else if (result?.timeUntilLockSeconds != null && result.timeUntilLockSeconds > 0) {
                Text(
                    text = formatDuration(result.timeUntilLockSeconds),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp
                )
                val detail = when {
                    result.timeUntilLockKind == LockEngineTimeKind.DAILY_LIMIT ->
                        stringResourceCompat(R.string.kid_next_lock_daily)
                    result.nextLockAtUtc != null ->
                        stringResourceCompat(R.string.kid_next_lock_until, timeFormat.format(Date.from(result.nextLockAtUtc)))
                    else -> stringResourceCompat(R.string.kid_next_lock)
                }
                Text(
                    text = detail,
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.sp
                )
            } else {
                Text(
                    text = stringResourceCompat(R.string.kid_no_locks),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }

            val activeBonus = ActiveBonus.fromState(state, now)
            val overrideEnd = if (result?.activeOverride == LockOverrideKind.BONUS) {
                activeBonus.untilUtc ?: result.activeOverrideEndUtc
            } else {
                result?.activeOverrideEndUtc
            }
            if (result?.activeOverride == LockOverrideKind.BONUS && overrideEnd != null && overrideEnd.isAfter(now)) {
                Spacer(Modifier.height(6.dp))
                val bonusMinutes = activeBonus.minutes ?: 0
                val parent = state?.parentDisplayName?.takeIf { it.isNotBlank() }
                    ?: stringResourceCompat(R.string.kid_your_parents)
                Text(
                    text = stringResourceCompat(
                        R.string.kid_bonus_active,
                        bonusMinutes,
                        parent,
                        timeFormat.format(Date.from(overrideEnd))
                    ),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            } else if (result?.activeOverride == LockOverrideKind.UNLOCK && overrideEnd != null && overrideEnd.isAfter(now)) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResourceCompat(
                        R.string.kid_parent_unlock,
                        timeFormat.format(Date.from(overrideEnd))
                    ),
                    color = palette.success.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            SmallActionButton(
                text = stringResourceCompat(R.string.kid_view_schedule),
                palette = palette,
                primary = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onOpenSchedule(KidTab.SCHEDULE) }
            )
        }
    }
}

@Composable
private fun lockedReasonText(palette: LunaPalette, result: LockEngineResult, state: DeviceStateDto?): String {
    val context = LocalContext.current
    return when (result.reason) {
        LockEngineReason.SCHEDULE -> context.getString(
            R.string.kid_reason_schedule,
            result.scheduleName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.lock_a_schedule)
        )
        LockEngineReason.DAILY_LIMIT -> context.getString(R.string.kid_next_lock_daily)
        LockEngineReason.LOCK_NOW -> context.getString(
            R.string.lock_reason_manual,
            state?.parentDisplayName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.lock_a_parent)
        )
        LockEngineReason.NONE -> context.getString(R.string.kid_status_locked)
    }
}

@Composable
private fun MostUsedCard(
    palette: LunaPalette,
    state: DeviceStateDto?,
    appName: (String) -> String,
    formatDuration: (Int) -> String
) {
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_most_used),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            val usage = visibleAppUsage(state).sortedByDescending { it.usedTodaySeconds }.take(4)
            if (usage.isEmpty()) {
                Text(
                    text = stringResourceCompat(R.string.kid_no_usage),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 12.sp
                )
            }
            usage.forEach { app ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = app.displayName?.takeIf { it.isNotBlank() } ?: appName(app.identity),
                        color = palette.text.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatDuration(app.usedTodaySeconds),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RulesSummaryCard(palette: LunaPalette, state: DeviceStateDto?) {
    val websites = state?.websiteRules.orEmpty()
    val apps = state?.appRules.orEmpty()
    val blockedSites = websites.count { it.isBlocked == true }
    val blockedApps = apps.count { it.isBlocked == true }
    val limits = apps.count { it.dailyLimitMinutes != null }
    val allowed = websites.count { it.isBlocked != true } + apps.count { it.alwaysAllowed == true }
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_my_rules),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Stat(palette, blockedSites.toString(), stringResourceCompat(R.string.kid_blocked_sites), Modifier.weight(1f))
                Stat(palette, blockedApps.toString(), stringResourceCompat(R.string.kid_blocked_apps), Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Stat(palette, limits.toString(), stringResourceCompat(R.string.kid_app_limits), Modifier.weight(1f))
                Stat(palette, allowed.toString(), stringResourceCompat(R.string.kid_always_allowed), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stat(palette: LunaPalette, value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = 3.dp)) {
        Text(
            text = value,
            color = palette.highlight(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )
        Text(
            text = label,
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun MessagesCard(
    palette: LunaPalette,
    state: DeviceStateDto?,
    thread: List<ChildMessageDto>,
    unreadMessages: Int,
    onLuna: () -> Unit,
    onOpenMessages: () -> Unit
) {
    val context = LocalContext.current
    val latest = thread.lastOrNull()
    LunaCard(palette) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResourceCompat(R.string.kid_messages),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                UnreadBadge(unreadMessages, palette)
            }
            Spacer(Modifier.height(6.dp))
            if (latest != null) {
                Text(
                    text = MessageTexts.body(context, latest),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = if (latest.sequenceIsUnread()) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = stringResourceCompat(R.string.kid_no_messages),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state?.lunaEnabled == true) {
                SmallActionButton(
                    text = stringResourceCompat(R.string.kid_luna_chat),
                    palette = palette,
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onLuna
                )
                Spacer(Modifier.height(8.dp))
            }
            SmallActionButton(
                text = stringResourceCompat(R.string.kid_message_parents),
                palette = palette,
                primary = true,
                badgeCount = unreadMessages,
                modifier = Modifier.fillMaxWidth(),
                onClick = onOpenMessages
            )
        }
    }
}

private fun ChildMessageDto.sequenceIsUnread(): Boolean =
    MessageRules.isParentMessage(this) && seenUtc == null && deleted != true

@Composable
private fun ScheduleTab(
    palette: LunaPalette,
    state: DeviceStateDto?,
    timeFormat: java.text.DateFormat
) {
    val daily = state?.dailyLimit
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle(
            palette,
            stringResourceCompat(R.string.kid_schedule_eyebrow),
            stringResourceCompat(R.string.kid_schedule_title)
        )
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_schedule_daily),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                if (daily?.enabled == true) {
                    val limit = daily.todayMinutes ?: 0
                    val used = daily.usedTodaySeconds ?: 0
                    Text(
                        text = stringResourceCompat(R.string.kid_schedule_limit, limit),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResourceCompat(
                            R.string.kid_used_of,
                            formatDuration(used),
                            formatDuration(limit * 60)
                        ),
                        color = palette.accent.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    LunaProgress(palette, used.toFloat(), (limit * 60).coerceAtLeast(1).toFloat())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResourceCompat(R.string.kid_schedule_runs_out),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 11.5.sp
                    )
                } else {
                    Text(
                        text = stringResourceCompat(R.string.kid_schedule_off),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_schedule_locked_times),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                val schedules = state?.schedules.orEmpty().filter { it.isEnabled != false }
                if (schedules.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_schedule_no_locks),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                schedules.forEach { schedule ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = schedule.name.orEmpty(),
                                color = palette.text.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                            val daysText = daysLabel(schedule.daysMask ?: 0)
                            Text(
                                text = daysText,
                                color = palette.muted.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontSize = 10.5.sp
                            )
                        }
                        Text(
                            text = "${formatMinutes(schedule.startMinutes ?: 0, timeFormat)} – ${formatMinutes(schedule.endMinutes ?: 0, timeFormat)}",
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_schedule_app_limits),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                val limits = state?.appRules.orEmpty().filter { it.dailyLimitMinutes != null }
                if (limits.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_schedule_no_app_limits),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                limits.forEach { app ->
                    val identity = app.appIdentity.orEmpty()
                    val used = state?.appUsage.orEmpty().firstOrNull { it.identity == identity }?.usedTodaySeconds ?: 0
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            text = app.displayName?.takeIf { it.isNotBlank() } ?: identity,
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${formatDuration(used)} / ${app.dailyLimitMinutes} min",
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)

@Composable
private fun LocationVisibleCard(palette: LunaPalette, status: DevicePermissions.SetupStatus) {
    val stateText = when {
        !status.locationEnabled -> stringResourceCompat(R.string.kid_location_state_off)
        !status.locationForeground -> stringResourceCompat(R.string.kid_location_state_denied)
        !status.locationPrecise -> stringResourceCompat(R.string.kid_location_state_approximate)
        !status.locationBackground -> stringResourceCompat(R.string.kid_location_state_background_missing)
        else -> stringResourceCompat(R.string.kid_location_state_granted)
    }
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_location_visible),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stateText,
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp
            )
        }
    }
}

@Composable
private fun RemoteVisibleCard(palette: LunaPalette) {
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_remote_visible_title),
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResourceCompat(R.string.kid_remote_visible_body),
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontSize = 12.5.sp
            )
        }
    }
}

@Composable
private fun RulesTab(palette: LunaPalette, state: DeviceStateDto?, setupStatus: DevicePermissions.SetupStatus) {
    val adBlocksToday by AdBlockTracker.todayCount.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle(
            palette,
            stringResourceCompat(R.string.kid_rules_eyebrow),
            stringResourceCompat(R.string.kid_rules_title)
        )
        LocationVisibleCard(palette, setupStatus)
        RemoteVisibleCard(palette)
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_rules_categories),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
                val categories = state?.categories.orEmpty().filter { it.enabled == true }
                if (categories.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_rules_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { category ->
                            TagPill(
                                text = localizedCategory(category.key, category.name),
                                background = palette.surface2,
                                foreground = palette.text.lunaColor()
                            )
                        }
                    }
                    if (categories.any { it.key == "ads" }) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResourceCompat(R.string.kid_ads_blocked_today, adBlocksToday),
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResourceCompat(R.string.kid_ads_honest),
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
        val websites = state?.websiteRules.orEmpty()
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_rules_websites),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                if (websites.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_rules_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                RuleGroup(
                    palette,
                    stringResourceCompat(R.string.kid_rules_always_allowed_sites),
                    websites.filter { it.isBlocked != true }.map { it.domain.orEmpty() }
                )
                RuleGroup(
                    palette,
                    stringResourceCompat(R.string.kid_rules_blocked_sites),
                    websites.filter { it.isBlocked == true }.map { site ->
                        val mode = if ((site.mode ?: 0) == 0) stringResourceCompat(R.string.kid_rules_always)
                        else stringResourceCompat(R.string.kid_rules_scheduled)
                        "${site.domain.orEmpty()} · $mode"
                    }
                )
            }
        }
        val apps = state?.appRules.orEmpty()
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_rules_apps),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                if (apps.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_rules_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                RuleGroup(
                    palette,
                    stringResourceCompat(R.string.kid_rules_always_allowed_apps),
                    apps.filter { it.alwaysAllowed == true }.map { it.displayName?.takeIf { name -> name.isNotBlank() } ?: it.appIdentity.orEmpty() }
                )
                RuleGroup(
                    palette,
                    stringResourceCompat(R.string.kid_rules_blocked_apps),
                    apps.filter { it.isBlocked == true }.map { it.displayName?.takeIf { name -> name.isNotBlank() } ?: it.appIdentity.orEmpty() }
                )
            }
        }
        Text(
            text = stringResourceCompat(R.string.kid_rules_always_allowed_note),
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontSize = 11.5.sp
        )
        Text(
            text = stringResourceCompat(R.string.kid_rules_ask_parents),
            color = palette.accent.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun RuleGroup(palette: LunaPalette, title: String, items: List<String>) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(6.dp))
    Text(
        text = title,
        color = palette.muted.lunaColor(),
        fontFamily = LunaBodyFont,
        fontWeight = FontWeight.Bold,
        fontSize = 11.5.sp
    )
    items.forEach { item ->
        Text(
            text = item,
            color = palette.text.lunaColor(),
            fontFamily = LunaBodyFont,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

@Composable
private fun ActivityTab(
    palette: LunaPalette,
    state: DeviceStateDto?,
    summary: ChildSummaryDto?,
    appName: (String) -> String
) {
    val context = LocalContext.current
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
    var week by rememberSaveable { mutableStateOf(false) }
    val locale = AppLanguage.localeForLanguage(state?.language)
    val dayFormatter = remember(locale) { DateTimeFormatter.ofPattern("EEE d", locale) }
    val localFallbackToday = visibleAppUsage(state).map {
        SummaryAppUsageDto(it.identity, it.displayName, it.usedTodaySeconds)
    }
    val apps = if (week) summary?.appsWeek.orEmpty() else (summary?.appsToday ?: localFallbackToday)
    val visits = summary?.visits.orEmpty()
    val history = summary?.history.orEmpty()
    val days = summary?.days.orEmpty()
    val visitRows = visits
        .mapNotNull { visit -> visit.domain?.takeIf { it.isNotBlank() }?.let { it to (visit.blocked == true) } }
        .groupBy({ it.first }, { it.second })
        .map { (domain, blocked) -> Triple(domain, blocked.size, blocked.any { it }) }
        .sortedByDescending { it.second }
        .take(8)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle(
            palette,
            stringResourceCompat(R.string.kid_activity_eyebrow),
            stringResourceCompat(R.string.kid_activity_title)
        )
        Segmented(
            palette = palette,
            current = if (week) "week" else "today",
            options = listOf(
                "today" to stringResourceCompat(R.string.kid_activity_today),
                "week" to stringResourceCompat(R.string.kid_activity_week)
            ),
            enabled = true,
            onSelect = { week = it == "week" }
        )

        if (week && days.isNotEmpty()) {
            LunaCard(palette) {
                Column {
                    Text(
                        text = stringResourceCompat(R.string.kid_activity_days),
                        color = palette.text.lunaColor(),
                        fontFamily = LunaDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    days.forEach { day ->
                        val label = try {
                            LocalDate.parse(day.date.orEmpty()).format(dayFormatter)
                        } catch (_: Exception) {
                            day.date.orEmpty()
                        }
                        val seconds = day.seconds ?: 0
                        val limit = day.limitMinutes ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = palette.text.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (limit > 0) {
                                    stringResourceCompat(R.string.kid_activity_day_limit, formatDuration(seconds), limit)
                                } else {
                                    formatDuration(seconds)
                                },
                                color = palette.muted.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_activity_apps),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                val total = apps.sumOf { it.seconds ?: 0 }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_activity_total, formatDuration(total)),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontSize = 11.5.sp
                )
                if (apps.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResourceCompat(R.string.kid_activity_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                apps.sortedByDescending { it.seconds ?: 0 }.take(8).forEach { app ->
                    val identity = app.identity.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = app.displayName?.takeIf { it.isNotBlank() } ?: appName(identity),
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatDuration(app.seconds ?: 0),
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_activity_websites),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(4.dp))
                if (visitRows.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_activity_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                visitRows.forEach { (domain, count, blocked) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = domain,
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (count > 1) {
                            Text(
                                text = "×$count",
                                color = palette.muted.lunaColor(),
                                fontFamily = LunaBodyFont,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }
                        if (blocked) {
                            Text(
                                text = stringResourceCompat(R.string.kid_activity_blocked),
                                color = palette.danger.lunaColor(),
                                fontFamily = LunaDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_activity_history),
                    color = palette.text.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(4.dp))
                if (history.isEmpty()) {
                    Text(
                        text = stringResourceCompat(R.string.kid_activity_none),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontSize = 12.sp
                    )
                }
                history.take(8).forEach { item: SummaryHistoryDto ->
                    val label = when (item.kind) {
                        "bonus" -> stringResourceCompat(R.string.kid_activity_bonus_minutes, item.minutes ?: 0)
                        "unlocked" -> stringResourceCompat(R.string.kid_activity_unlocked)
                        "locked" -> stringResourceCompat(R.string.kid_activity_locked)
                        else -> item.kind.orEmpty()
                    }
                    val whenText = net.opcontrol.parental.core.TimeUtils.parseServerInstant(item.createdUtc)
                        ?.let { timeFormat.format(Date.from(it)) }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = whenText,
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagesChatScreen(
    palette: LunaPalette,
    thread: List<ChildMessageDto>,
    outbox: List<MessageOutboxItem>,
    onRetry: (String) -> Unit,
    onAck: (String) -> Unit,
    onBack: () -> Unit,
    scrollToBottomSignal: Int
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val density = LocalDensity.current
    val imeOpen = WindowInsets.ime.getBottom(density) > 0
    val compact = landscape && imeOpen
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var pendingScroll by remember { mutableStateOf(false) }
    var wasAtBottom by remember { mutableStateOf(true) }
    var previousCount by remember { mutableStateOf(thread.size + outbox.size) }
    val backLabel = stringResourceCompat(R.string.back)

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 4 }
            .collect { atBottom -> wasAtBottom = atBottom }
    }
    LaunchedEffect(scrollToBottomSignal) {
        if (scrollToBottomSignal > 0) {
            try {
                listState.scrollToItem(0)
            } catch (_: Exception) {
            }
            pendingScroll = false
        }
    }
    val count = thread.size + outbox.size
    LaunchedEffect(count) {
        if (count > previousCount && (wasAtBottom || pendingScroll)) {
            try {
                listState.animateScrollToItem(0)
            } catch (_: Exception) {
            }
        }
        previousCount = count
        pendingScroll = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg.lunaColor()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            if (!compact) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack)
                        .semantics { contentDescription = backLabel },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "\u2190",
                        color = palette.text.lunaColor(),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
                    Text(
                        text = stringResourceCompat(R.string.lock_message_parents),
                        color = palette.text.lunaColor(),
                        fontFamily = LunaDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!landscape) {
                        Text(
                            text = stringResourceCompat(R.string.kid_messages_only),
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                MessageChatList(
                    palette = palette,
                    thread = thread,
                    outbox = outbox,
                    onRetry = onRetry,
                    onAck = onAck,
                    listState = listState,
                    modifier = Modifier.fillMaxSize()
                )
            }
            MessageComposer(
                palette = palette,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 8.dp),
                horizontalQuickReplies = true,
                compact = compact,
                onSendStarted = {
                    pendingScroll = true
                    scope.launch {
                        try {
                            listState.animateScrollToItem(0)
                        } catch (_: Exception) {
                        }
                        pendingScroll = false
                    }
                }
            )
        }
    }
}

@Composable
private fun TimerTab(
    palette: LunaPalette,
    settings: LockTimerSettings,
    kidTheme: String,
    language: String?,
    parentPolicy: TimerPillPolicy,
    onChange: (LockTimerSettings) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle(
            palette,
            stringResourceCompat(R.string.kid_timer_eyebrow),
            stringResourceCompat(R.string.kid_timer_title)
        )
        LunaCard(palette) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (parentPolicy == TimerPillPolicy.OFF) {
                    Text(
                        text = stringResourceCompat(R.string.pill_disabled_by_parents),
                        color = palette.muted.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                } else {
                    TimerRow(
                        palette = palette,
                        title = stringResourceCompat(R.string.kid_timer_show),
                        hint = stringResourceCompat(R.string.kid_timer_show_hint),
                        control = {
                            Switch(
                                checked = settings.enabled,
                                onCheckedChange = { onChange(settings.copy(enabled = it)) }
                            )
                        }
                    )
                }
                val optionsAlpha = if (settings.enabled && parentPolicy != TimerPillPolicy.OFF) 1f else 0.45f
                val optionsEnabled = settings.enabled && parentPolicy != TimerPillPolicy.OFF
                Column(
                    modifier = Modifier.alpha(optionsAlpha),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TimerRow(
                        palette = palette,
                        title = stringResourceCompat(R.string.kid_timer_look),
                        hint = null,
                        control = {
                            Segmented(
                                palette = palette,
                                current = settings.look,
                                options = listOf(
                                    LockTimerSettings.MY_THEME to stringResourceCompat(R.string.kid_timer_my_theme),
                                    LockTimerSettings.NIGHT to stringResourceCompat(R.string.kid_timer_night),
                                    LockTimerSettings.GRAY to stringResourceCompat(R.string.kid_timer_gray)
                                ),
                                enabled = optionsEnabled,
                                onSelect = { onChange(settings.copy(look = it)) }
                            )
                        }
                    )
                    TimerRow(
                        palette = palette,
                        title = stringResourceCompat(R.string.kid_timer_tuck),
                        hint = stringResourceCompat(R.string.kid_timer_tuck_hint),
                        control = {
                            Switch(
                                checked = settings.tuck,
                                enabled = optionsEnabled,
                                onCheckedChange = { onChange(settings.copy(tuck = it)) }
                            )
                        }
                    )
                    val tuckAlpha = if (settings.tuck && optionsEnabled) 1f else 0.45f
                    Box(modifier = Modifier.alpha(tuckAlpha)) {
                        TimerRow(
                            palette = palette,
                            title = stringResourceCompat(R.string.kid_timer_after),
                            hint = null,
                            control = {
                                Segmented(
                                    palette = palette,
                                    current = settings.tuckAfterSeconds.toString(),
                                    options = listOf("5" to "5 s", "10" to "10 s", "30" to "30 s"),
                                    enabled = settings.tuck && optionsEnabled,
                                    onSelect = { onChange(settings.copy(tuckAfterSeconds = it.toInt())) }
                                )
                            }
                        )
                    }
                }
                TimerRow(
                    palette = palette,
                    title = stringResourceCompat(R.string.kid_timer_lock_position),
                    hint = stringResourceCompat(R.string.kid_timer_lock_position_hint),
                    control = {
                        Switch(
                            checked = settings.lockPosition,
                            onCheckedChange = { onChange(settings.copy(lockPosition = it)) }
                        )
                    }
                )
            }
        }
        TimerPreviewCard(palette, settings, kidTheme, language)
        LunaCard(palette) {
            Column {
                Text(
                    text = stringResourceCompat(R.string.kid_timer_good_to_know),
                    color = if (palette.key == LunaThemes.GRAY) palette.text.lunaColor() else palette.accent.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResourceCompat(R.string.kid_timer_good_to_know_body),
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun TimerPreviewCard(
    palette: LunaPalette,
    settings: LockTimerSettings,
    kidTheme: String,
    language: String?
) {
    LunaCard(palette) {
        Column {
            Text(
                text = stringResourceCompat(R.string.kid_timer_preview),
                color = if (palette.key == LunaThemes.GRAY) palette.text.lunaColor() else palette.accent.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF3B4A5E), Color(0xFF26303D))
                        )
                    )
            ) {
                if (settings.enabled) {
                    val theme = settings.resolveTheme(kidTheme)
                    val night = !theme.equals(LunaThemes.GRAY, ignoreCase = true)
                    val bg = if (night) Color(0xFF1B1442) else Color.White
                    val border = if (night) Color(0xFF4A3D94) else Color(0xFFD6DAE3)
                    val labelColor = if (night) Color(0xFFC9C0F5) else Color(0xFF565C73)
                    val timeColor = if (night) Color(0xFFFFF6C8) else Color(0xFF23273A)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 8.dp, bottom = 14.dp)
                            .clip(RoundedCornerShape(topStart = 99.dp, bottomStart = 99.dp))
                            .background(bg)
                            .border(
                                width = 2.dp,
                                color = border,
                                shape = RoundedCornerShape(topStart = 99.dp, bottomStart = 99.dp)
                            )
                            .padding(start = 7.dp, top = 5.dp, bottom = 5.dp, end = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (settings.tuck) {
                            ClockIcon(28.dp)
                        } else {
                            MoonFace(26.dp)
                            Text(
                                text = stringResourceCompat(R.string.pill_lock_in),
                                color = labelColor,
                                fontFamily = LunaBodyFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = LockTimerFormat.format(1L * 86400 + 8 * 3600 + 45 * 60 + 52, settings, previewLanguage(language)),
                                color = timeColor,
                                fontFamily = LunaDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }
                } else {
                    Text(
                        text = stringResourceCompat(R.string.kid_timer_hidden),
                        color = Color(0xFFC4C9D6),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

private fun previewLanguage(language: String?): String =
    net.opcontrol.parental.core.LanguageResolution.effective(language)

@Composable
private fun TimerRow(
    palette: LunaPalette,
    title: String,
    hint: String?,
    control: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.text.lunaColor(),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = hint,
                    color = palette.muted.lunaColor(),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        control()
    }
}

@Composable
private fun Segmented(
    palette: LunaPalette,
    current: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    val onBackground = if (palette.key == LunaThemes.GRAY) palette.text else palette.accent
    val onInk = if (palette.key == LunaThemes.GRAY) Color.White else palette.accentInk.lunaColor()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (palette.key == LunaThemes.GRAY) Color.White else palette.surface.lunaColor())
            .border(2.dp, palette.surface2.lunaColor(), RoundedCornerShape(50))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            val on = value == current
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) onBackground.lunaColor() else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = label,
                    color = if (on) onInk else palette.muted.lunaColor(),
                    fontFamily = LunaDisplayFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ScreenTitle(palette: LunaPalette, eyebrow: String, title: String) {
    Column {
        Text(
            text = eyebrow.uppercase(),
            color = palette.muted.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            color = palette.text.lunaColor(),
            fontFamily = LunaDisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 23.sp
        )
    }
}

@Composable
private fun LunaCard(palette: LunaPalette, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface.lunaColor(),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.surface2.lunaColor(), RoundedCornerShape(20.dp))
    ) {
        Box(modifier = Modifier.padding(15.dp)) { content() }
    }
}

@Composable
private fun TagPill(text: String, background: Int, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background.lunaColor())
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = foreground,
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun SmallActionButton(
    text: String,
    palette: LunaPalette,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badgeCount: Int = 0,
    onClick: () -> Unit
) {
    val background = if (primary) palette.accent else palette.surface2
    val content = if (primary) palette.accentInk.lunaColor() else palette.text.lunaColor()
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = background.lunaColor(),
            contentColor = content,
            disabledContainerColor = palette.surface2.lunaColor().copy(alpha = 0.55f),
            disabledContentColor = palette.muted.lunaColor().copy(alpha = 0.7f)
        ),
        modifier = modifier
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = text,
                color = if (enabled) content else palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (enabled && badgeCount > 0) {
                UnreadBadge(badgeCount, palette)
            }
        }
    }
}

@Composable
private fun LunaProgress(
    palette: LunaPalette,
    value: Float,
    max: Float,
    color: Color = palette.highlight()
) {
    val fraction = if (max <= 0f) 0f else (value / max).coerceIn(0f, 1f)
    LinearProgressIndicator(
        progress = { fraction },
        color = color,
        trackColor = palette.sunken.lunaColor(),
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
    )
}

@Composable
private fun MoonFace(size: androidx.compose.ui.unit.Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color = Color(0xFFF6DC7E), radius = radius, center = center)
        drawCircle(color = Color(0xFFE2BD52), radius = radius, center = center, style = Stroke(width = radius * 0.08f))
        drawCircle(
            color = Color(0xFFECC964),
            radius = radius * 0.13f,
            center = Offset(center.x - radius * 0.5f, center.y - radius * 0.55f)
        )
        val ink = Color(0xFF2B2F3A)
        val eyeR = radius * 0.11f
        val eyeY = center.y - radius * 0.1f
        drawOval(
            color = ink,
            topLeft = Offset(center.x - radius * 0.38f, eyeY - eyeR * 1.25f),
            size = Size(eyeR * 2f, eyeR * 2.5f)
        )
        drawOval(
            color = ink,
            topLeft = Offset(center.x + radius * 0.14f, eyeY - eyeR * 1.25f),
            size = Size(eyeR * 2f, eyeR * 2.5f)
        )
        val mouth = Path().apply {
            moveTo(center.x - radius * 0.34f, center.y + radius * 0.26f)
            quadraticBezierTo(
                center.x,
                center.y + radius * 0.55f,
                center.x + radius * 0.34f,
                center.y + radius * 0.26f
            )
        }
        drawPath(mouth, color = ink, style = Stroke(width = radius * 0.11f, cap = StrokeCap.Round))
    }
}

@Composable
private fun ClockIcon(size: androidx.compose.ui.unit.Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color = Color(0xFFF6DC7E), radius = radius, center = center)
        drawCircle(color = Color(0xFF2B2F3A), radius = radius, center = center, style = Stroke(width = radius * 0.12f))
        val ink = Color(0xFF2B2F3A)
        drawLine(ink, center, Offset(center.x, center.y - radius * 0.55f), strokeWidth = radius * 0.14f, cap = StrokeCap.Round)
        drawLine(
            ink,
            center,
            Offset(center.x + radius * 0.42f, center.y + radius * 0.28f),
            strokeWidth = radius * 0.14f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun visibleAppUsage(state: DeviceStateDto?): List<AppUsageEntry> {
    val context = LocalContext.current
    val usage = state?.appUsage.orEmpty()
    val rules = state?.appRules.orEmpty()
    return remember(usage, rules, context) {
        val pm = context.packageManager
        val launcherPackages = try {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY
            ).mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val ruleLabels = rules.mapNotNull { rule ->
            rule.appIdentity?.takeIf { it.isNotBlank() }?.let { it to (rule.displayName ?: "") }
        }.toMap()
        val entries = usage.map {
            AppUsageEntry(
                identity = it.identity.orEmpty(),
                displayName = it.displayName,
                usedTodaySeconds = it.usedTodaySeconds ?: 0,
                limitMinutes = it.limitMinutes,
                alwaysAllowed = it.alwaysAllowed == true
            )
        }
        AppUsageVisibility.visibleUsages(
            entries = entries,
            launcherPackages = launcherPackages,
            ownPackage = context.packageName,
            ruleLabels = ruleLabels
        ) { pkg -> packageLabel(pm, pkg) }
    }
}

private fun packageLabel(pm: PackageManager, packageName: String): String? = try {
    val info = pm.getApplicationInfo(packageName, 0)
    pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
} catch (_: Exception) {
    null
}

private fun appDisplayName(state: DeviceStateDto?, identity: String): String {
    val rule = state?.appRules.orEmpty().firstOrNull { it.appIdentity == identity }
    val display = rule?.displayName?.takeIf { it.isNotBlank() }
    if (display != null) return display
    return identity.removePrefix("android:").ifBlank { identity }
}

private fun formatDuration(seconds: Int): String = DurationText.format(seconds)

private fun formatMinutes(minutes: Int, format: java.text.DateFormat): String {
    val total = if (minutes >= 1440) 0 else minutes.coerceAtLeast(0)
    val calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, total / 60)
        set(Calendar.MINUTE, total % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return format.format(calendar.time)
}

private fun dayName(day: Int): String = when (day) {
    0 -> "Sun"
    1 -> "Mon"
    2 -> "Tue"
    3 -> "Wed"
    4 -> "Thu"
    5 -> "Fri"
    6 -> "Sat"
    else -> ""
}

@Composable
private fun daysLabel(mask: Int): String {
    val days = (0 until 7).filter { (mask and (1 shl it)) != 0 }.map { dayName(it) }
    if (days.isEmpty()) return ""
    return if (days.size == 7) stringResourceCompat(R.string.kid_schedule_every_day) else days.joinToString(" · ")
}

@Composable
private fun localizedCategory(key: String?, fallback: String?): String {
    val name = when (key) {
        "adult" -> R.string.kid_category_adult
        "gambling" -> R.string.kid_category_gambling
        "social" -> R.string.kid_category_social
        "fakenews" -> R.string.kid_category_fakenews
        "ai" -> R.string.kid_category_ai
        "ads" -> R.string.kid_category_ads
        else -> null
    }
    return if (name != null) stringResourceCompat(name) else fallback?.takeIf { it.isNotBlank() } ?: key.orEmpty()
}
