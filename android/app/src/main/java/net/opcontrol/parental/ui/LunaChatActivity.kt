// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaEntryDecision
import net.opcontrol.parental.core.LunaEntryRouter
import net.opcontrol.parental.core.LunaEntrySource
import net.opcontrol.parental.core.LunaFloatingLayout
import net.opcontrol.parental.core.LunaMotionPolicy
import net.opcontrol.parental.core.LunaThemes
import net.opcontrol.parental.net.LunaApiClient
import net.opcontrol.parental.net.LunaStatusDto
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.TimerPrefs
import net.opcontrol.parental.sync.DeviceSyncManager
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaTheme
import net.opcontrol.parental.ui.theme.lunaColor

class LunaChatActivity : ComponentActivity() {
    override fun onStart() {
        AppRepository.setOtherOwnActivityVisible(true)
        super.onStart()
    }

    override fun onStop() {
        AppRepository.setOtherOwnActivityVisible(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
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

        val source = LunaEntryRouter.resolveSource(
            intent?.action,
            intent?.getStringExtra(LunaEntryRouter.EXTRA_SOURCE)
        )
        val animate = animationsEnabled(this)

        setContent {
            val baseContext = LocalContext.current
            val deviceState by AppRepository.deviceState.collectAsState()
            val lockResult by AppRepository.lockResult.collectAsState()
            val enrollment by AppRepository.enrollment.collectAsState()
            val prefs = remember { TimerPrefs(baseContext) }
            var themeKey by remember { mutableStateOf(prefs.effectiveTheme()) }
            var statusLanguage by remember { mutableStateOf<String?>(null) }
            var credentialReady by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val decideSource: LunaEntrySource = source

            val localized = remember(baseContext, deviceState?.language, statusLanguage) {
                AppLanguage.localizedContext(baseContext, deviceState?.language ?: statusLanguage)
            }
            val palette = LunaThemes.from(themeKey)
            val decision = LunaEntryRouter.decide(
                enrolled = enrollment != null,
                lunaEnabled = deviceState?.lunaEnabled == true,
                deviceLocked = lockResult?.isLocked == true,
                source = decideSource
            )

            LaunchedEffect(deviceState?.theme) {
                themeKey = prefs.effectiveTheme()
            }
            LaunchedEffect(Unit) {
                while (true) {
                    AppRepository.tickLock()
                    delay(1_000)
                }
            }
            LaunchedEffect(enrollment?.serverUrl, enrollment?.deviceId) {
                credentialReady = false
                if (enrollment != null) {
                    withContext(Dispatchers.IO) {
                        try {
                            AppRepository.refreshCredentialIfDue()
                        } catch (_: Exception) {
                        }
                    }
                    credentialReady = true
                }
            }
            LaunchedEffect(decision) {
                if (decision == LunaEntryDecision.IGNORE) finish()
            }

            val api = remember(enrollment?.serverUrl, enrollment?.deviceId, credentialReady) {
                val current = enrollment
                if (current == null || current.serverUrl.isBlank() || !credentialReady) {
                    null
                } else {
                    LunaApiClient(current.serverUrl, deviceCredential = { AppRepository.currentCredential() })
                }
            }

            val progress = remember { Animatable(0f) }
            var closing by remember { mutableStateOf(false) }
            fun close() {
                if (closing) return
                closing = true
                if (animate) {
                    scope.launch {
                        try {
                            progress.animateTo(0f, tween(140))
                        } catch (_: Exception) {
                        }
                        finish()
                    }
                } else {
                    finish()
                }
            }
            LaunchedEffect(Unit) {
                if (animate) progress.animateTo(1f, tween(180)) else progress.snapTo(1f)
            }
            BackHandler { close() }

            CompositionLocalProvider(LocalContext provides localized) {
                LunaTheme(themeKey) {
                    LunaFloatHost(
                        palette = palette,
                        progress = progress,
                        animate = animate,
                        compact = decision != LunaEntryDecision.OPEN_CHAT,
                        onDismiss = { close() },
                        onClose = { close() }
                    ) {
                        when (decision) {
                            LunaEntryDecision.OPEN_CHAT -> {
                                if (api != null) {
                                    LunaChatScreen(
                                        api = api,
                                        palette = palette,
                                        animate = animate,
                                        onToggleTheme = {
                                            val next = LunaThemes.toggle(themeKey)
                                            themeKey = next
                                            prefs.setKidTheme(next)
                                            AppRepository.setKidTheme(next)
                                            DeviceSyncManager.pushTheme(next)
                                            scope.launch {
                                                try {
                                                    withContext(Dispatchers.IO) { api.setTheme(next) }
                                                } catch (_: Exception) {
                                                }
                                            }
                                        },
                                        onClose = { close() },
                                        onStatus = { st: LunaStatusDto? -> statusLanguage = st?.language }
                                    )
                                } else {
                                    LunaGateCard(
                                        palette = palette,
                                        message = stringResourceCompat(R.string.luna_common_loading),
                                        sleepy = false
                                    )
                                }
                            }
                            LunaEntryDecision.SHOW_OFF_CARD -> LunaGateCard(
                                palette = palette,
                                message = stringResourceCompat(R.string.luna_off_card),
                                sleepy = true
                            )
                            LunaEntryDecision.SHOW_LOCKED_CARD -> LunaGateCard(
                                palette = palette,
                                message = stringResourceCompat(R.string.luna_locked_card),
                                sleepy = true
                            )
                            LunaEntryDecision.IGNORE -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun animationsEnabled(context: Context): Boolean {
        return try {
            val resolver = context.contentResolver
            val animator = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            val transition = Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
            LunaMotionPolicy.shouldAnimate(animator, transition)
        } catch (_: Exception) {
            true
        }
    }
}

@Composable
private fun LunaFloatHost(
    palette: net.opcontrol.parental.core.LunaPalette,
    progress: Animatable<Float, *>,
    animate: Boolean,
    compact: Boolean,
    onDismiss: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val size = remember(configuration.screenWidthDp, configuration.screenHeightDp, configuration.smallestScreenWidthDp, landscape) {
        LunaFloatingLayout.compute(
            screenWidthDp = configuration.screenWidthDp.toFloat(),
            screenHeightDp = configuration.screenHeightDp.toFloat(),
            smallestWidthDp = configuration.smallestScreenWidthDp.toFloat(),
            landscape = landscape
        )
    }
    Box(modifier = Modifier.fillMaxSize()) {
        val dimInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f * progress.value))
                .clickable(interactionSource = dimInteraction, indication = null) { onDismiss() }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val availableHeight = maxHeight.value
                val availableWidth = maxWidth.value
                val cardHeight = if (compact) {
                    minOf(200f, availableHeight)
                } else {
                    minOf(size.heightDp, maxOf(220f, availableHeight - 6f))
                }
                val cardWidth = if (compact) {
                    minOf(360f, size.widthDp, availableWidth)
                } else {
                    minOf(size.widthDp, availableWidth)
                }
                val shape = RoundedCornerShape(size.cornerRadiusDp.dp)
                val cardInteraction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .size(cardWidth.dp, cardHeight.dp)
                        .graphicsLayer {
                            translationY = (1f - progress.value) * 90f * density
                            alpha = progress.value
                        }
                        .clip(shape)
                        .background(palette.bg.lunaColor())
                        .border(2.dp, palette.border.lunaColor(), shape)
                        .clickable(interactionSource = cardInteraction, indication = null) { }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(palette.surface2.lunaColor())
                        )
                        val closeInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 8.dp)
                                .size(30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(interactionSource = closeInteraction, indication = null) { onClose() },
                            contentAlignment = Alignment.Center
                        ) {
                            LunaCloseGlyph(palette.text.lunaColor(), 15.dp)
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun LunaGateCard(palette: net.opcontrol.parental.core.LunaPalette, message: String, sleepy: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LunaMoonFace(58.dp, palette, sleepy = sleepy)
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            color = palette.text.lunaColor(),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            textAlign = TextAlign.Center
        )
    }
}
