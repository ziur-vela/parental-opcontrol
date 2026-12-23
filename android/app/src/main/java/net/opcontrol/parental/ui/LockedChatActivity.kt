// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LockSceneResolver
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.LockSceneView
import net.opcontrol.parental.service.LockedChatLauncher
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.LunaTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

class LockedChatActivity : ComponentActivity() {
    private val prefillState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        if (AppRepository.isEnrolled()) ConnectionService.start(applicationContext)
        prefillState.value = intent?.getStringExtra(LockedChatLauncher.EXTRA_PREFILL)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        try {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        } catch (_: Exception) {
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                window.isNavigationBarContrastEnforced = false
            } catch (_: Exception) {
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        setContent {
            LockedChatScreen(
                onClose = { finish() },
                prefill = prefillState.value
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        prefillState.value = intent.getStringExtra(LockedChatLauncher.EXTRA_PREFILL)
    }

    override fun onStart() {
        AppRepository.setLockedChatVisible(true)
        super.onStart()
    }

    override fun onStop() {
        AppRepository.setLockedChatVisible(false)
        super.onStop()
    }
}

@Composable
private fun LockedChatScreen(
    onClose: () -> Unit,
    prefill: String?
) {
    val baseContext = LocalContext.current
    val deviceState by AppRepository.deviceState.collectAsState()
    val lockResult by AppRepository.lockResult.collectAsState()
    val thread by MessageRepository.thread.collectAsState()
    val outbox by MessageRepository.outbox.collectAsState()
    val scope = rememberCoroutineScope()
    val prefs = remember(baseContext) { TimerPrefs(baseContext) }
    val settings = remember(baseContext) { prefs.readSettings() }
    var kidTheme by remember { mutableStateOf(prefs.kidTheme()) }
    var now by remember { mutableStateOf(Instant.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = Instant.now()
        }
    }
    LaunchedEffect(deviceState?.theme) {
        if (!prefs.hasLocalTheme() && !deviceState?.theme.isNullOrBlank()) {
            kidTheme = LunaThemes.normalize(deviceState?.theme)
        }
    }
    LaunchedEffect(thread) {
        thread.filter { MessageRules.isParentMessage(it) && it.seenUtc == null && it.deleted != true }
            .forEach { message -> message.id?.let { MessageRepository.markSeen(it) } }
    }

    val theme = settings.resolveTheme(kidTheme)
    val palette = LunaThemes.from(theme)
    val localized = remember(baseContext, deviceState?.language) {
        AppLanguage.localizedContext(baseContext, deviceState?.language)
    }
    BackHandler(onBack = onClose)
    val currentResult = remember(lockResult, now) {
        lockResult ?: AppRepository.currentLockResult(now)
    }
    val scene = remember(currentResult, deviceState?.deviceLockKind) {
        LockSceneResolver.resolve(currentResult, deviceState)
    }
    val scrollState = rememberScrollState()
    LaunchedEffect(thread.size, outbox.size) {
        try {
            scrollState.animateScrollTo(scrollState.maxValue)
        } catch (_: Exception) {
        }
    }

    CompositionLocalProvider(LocalContext provides localized) {
        LunaTheme(theme) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF17393D))
            ) {
                AndroidView(
                    factory = { ctx ->
                        LockSceneView(ctx).apply {
                            this.scene = scene
                            focusTime = LocalTime.now()
                            resumeAnimation()
                        }
                    },
                    update = { view ->
                        view.scene = scene
                        view.focusTime = LocalTime.now()
                        view.resumeAnimation()
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.27f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            modifier = Modifier
                                .statusBarsPadding()
                                .padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = clockText(localized, now),
                                color = Color(0xFFE6F7EF),
                                fontFamily = LunaDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 46.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = dateText(localized, now),
                                color = Color(0xFFC8EADF),
                                fontFamily = LunaBodyFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    Column(
                        modifier = Modifier
                            .weight(0.73f)
                            .fillMaxWidth()
                            .clip(sheetShape)
                            .background(Color(0xFF0D2326))
                            .border(2.dp, Color(0xFF2F6B63), sheetShape)
                            .navigationBarsPadding()
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .size(44.dp, 5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFF2F6B63))
                                .align(Alignment.CenterHorizontally)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResourceCompat(R.string.msg_child_window_title),
                                    color = Color(0xFF7EE8C4),
                                    fontFamily = LunaDisplayFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 23.sp
                                )
                                Text(
                                    text = stringResourceCompat(R.string.lock_chat_stays_locked),
                                    color = Color(0xFFA9D8C9),
                                    fontFamily = LunaBodyFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            val closeLabel = stringResourceCompat(R.string.cancel)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, Color(0xFF2F6B63), CircleShape)
                                    .clickable(onClick = onClose)
                                    .semantics { contentDescription = closeLabel },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "×",
                                    color = Color(0xFFE6F7EF),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            MessageThreadList(
                                palette = palette,
                                thread = thread,
                                outbox = outbox,
                                onRetry = { id -> scope.launch { MessageRepository.retry(id) } },
                                onAck = { id -> scope.launch { MessageRepository.markAcknowledged(id) } },
                                lockedStyle = true
                            )
                        }
                        MessageComposer(
                            palette = palette,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            initialText = prefill,
                            lockedStyle = true
                        )
                    }
                }
            }
        }
    }
}

private fun clockText(ctx: Context, now: Instant): String =
    android.text.format.DateFormat.getTimeFormat(ctx).format(Date.from(now))

private fun dateText(ctx: Context, now: Instant): String {
    val local = LocalDateTime.ofInstant(now, ZoneId.systemDefault())
    val locale = ctx.resources.configuration.locales.takeIf { it.size() > 0 }?.get(0)
        ?: Locale.getDefault()
    return DateTimeFormatter.ofPattern("EEE, MMM d", locale).format(local)
}
