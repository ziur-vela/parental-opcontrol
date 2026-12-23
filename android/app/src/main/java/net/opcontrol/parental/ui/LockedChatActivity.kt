// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.core.MessageRules
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.MessageRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.LunaTheme
import net.opcontrol.parental.ui.theme.lunaColor

class LockedChatActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        if (AppRepository.isEnrolled()) ConnectionService.start(applicationContext)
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

        setContent { LockedChatScreen(onClose = { finish() }) }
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
private fun LockedChatScreen(onClose: () -> Unit) {
    val baseContext = LocalContext.current
    val deviceState by AppRepository.deviceState.collectAsState()
    val thread by MessageRepository.thread.collectAsState()
    val outbox by MessageRepository.outbox.collectAsState()
    val scope = rememberCoroutineScope()
    val prefs = remember(baseContext) { TimerPrefs(baseContext) }
    val settings = remember(baseContext) { prefs.readSettings() }
    var kidTheme by remember { mutableStateOf(prefs.kidTheme()) }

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

    CompositionLocalProvider(LocalContext provides localized) {
        LunaTheme(theme) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.bg.lunaColor())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResourceCompat(R.string.msg_child_window_title),
                            color = palette.text.lunaColor(),
                            fontFamily = LunaDisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        Text(
                            text = stringResourceCompat(R.string.kid_messages_only),
                            color = palette.muted.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.5.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.surface2.lunaColor())
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "×",
                            color = palette.text.lunaColor(),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .background(palette.surface.lunaColor())
                        .padding(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        MessageThreadList(
                            palette = palette,
                            thread = thread,
                            outbox = outbox,
                            onRetry = { id -> scope.launch { MessageRepository.retry(id) } },
                            onAck = { id -> scope.launch { MessageRepository.markAcknowledged(id) } }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                MessageComposer(palette = palette)
            }
        }
    }
}
