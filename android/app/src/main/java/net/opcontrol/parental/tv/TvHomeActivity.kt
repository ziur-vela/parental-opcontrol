// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import net.opcontrol.parental.R
import net.opcontrol.parental.core.ActiveBonus
import net.opcontrol.parental.core.DurationText
import net.opcontrol.parental.core.LockEngineResult
import net.opcontrol.parental.core.LockOverrideKind
import net.opcontrol.parental.core.TimerLeftLabel
import net.opcontrol.parental.core.TimerPresentationRules
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.core.TvHomeRules
import net.opcontrol.parental.core.TvMode
import net.opcontrol.parental.core.TvTileInfo
import net.opcontrol.parental.core.TvTileRules
import net.opcontrol.parental.core.TvTileTextKind
import net.opcontrol.parental.service.AudioFocusSuppressor
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.MediaControlBridge
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.DeviceStateDto
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** Child home screen on TV. Plain Views and Canvas only: Compose is never loaded here. */
class TvHomeActivity : Activity() {
    private var root: FrameLayout? = null
    private var homeView: TvHomeView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var blockedOverlay: TvLockScreenView? = null
    private var cachedConfig: TvHomeConfig? = null
    private var clockPattern: String? = null
    private var clockFormatter: SimpleDateFormat? = null
    private var timeFormatCache: java.text.DateFormat? = null
    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null
    private var crashHandler: Thread.UncaughtExceptionHandler? = null
    private var visible = false
    private var uiReady = false
    private var blockedAudioFocus: AudioFocusSuppressor? = null
    private val configListener: () -> Unit = {
        handler.post {
            if (uiReady && visible) {
                refreshContent(full = true)
                homeView?.invalidate()
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!visible || !uiReady) return
            try {
                AppRepository.tickLock(Instant.now())
                if (blockedOverlay != null) {
                    blockedOverlay?.updateClock(formatClock(Instant.now()))
                } else {
                    refreshContent(full = false)
                }
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!TvMode.isTv(applicationContext)) {
            finish()
            return
        }
        // The crash guard is installed before AppRepository.init and only stores a flag;
        // the alert is queued at the next start outside the crash handler.
        installCrashGuard()
        val guardStore = TvCrashGuardStore(applicationContext)
        if (guardStore.load().tripped && openedAsHomeScreen()) {
            leaveToOriginalLauncher()
            return
        }
        AppRepository.init(applicationContext)
        try {
            TvCrashAlerts.sendIfPending(applicationContext)
        } catch (_: Exception) {
        }
        if (!AppRepository.isEnrolled()) {
            startActivity(Intent(this, TvConnectActivity::class.java))
            finish()
            return
        }
        window.setBackgroundDrawableResource(R.color.ic_launcher_background)
        val container = FrameLayout(this)
        val view = TvHomeView(this)
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root = container
        homeView = view
        setContentView(container)
        view.setListeners(
            onTile = { tile -> openTile(tile) },
            onParents = { openParentPin() }
        )
        uiReady = true
        ensureFirstRunConfig()
        try {
            ConnectionService.start(applicationContext)
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        if (!uiReady) {
            finish()
            return
        }
        if (!TvMode.isTv(applicationContext)) {
            finish()
            return
        }
        if (!AppRepository.isEnrolled()) {
            startActivity(Intent(this, TvConnectActivity::class.java))
            finish()
            return
        }
        if (TvCrashGuardStore(applicationContext).load().tripped && openedAsHomeScreen()) {
            leaveToOriginalLauncher()
            return
        }
        visible = true
        AppRepository.setOtherOwnActivityVisible(true)
        ensureFirstRunConfig()
        TvConfigBus.add(configListener)
        val currentConfig = TvConfigStore(applicationContext).load()
        TvServerPictures.syncHashes(applicationContext, TvServerPictures.hashesOf(currentConfig))
        refreshContent(full = true)
        homeView?.resume()
        if (blockedOverlay == null) homeView?.restoreFocus()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        visible = false
        if (uiReady) AppRepository.setOtherOwnActivityVisible(false)
        handler.removeCallbacks(ticker)
        TvConfigBus.remove(configListener)
        homeView?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        homeView?.stop()
        try {
            blockedAudioFocus?.release()
        } catch (_: Exception) {
        }
        blockedAudioFocus = null
        restoreCrashGuard()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!uiReady) return
        if (hasFocus && visible) {
            homeView?.resume()
            handler.removeCallbacks(ticker)
            handler.post(ticker)
        } else {
            handler.removeCallbacks(ticker)
            homeView?.stop()
        }
    }

    private fun installCrashGuard() {
        val store = TvCrashGuardStore(applicationContext)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        previousUncaughtHandler = previous
        val wrapper = Thread.UncaughtExceptionHandler { thread, throwable ->
            try {
                val state = store.recordCrash()
                if (state.tripped) {
                    try {
                        TvMainScreen.setEnabled(applicationContext, false)
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                try {
                    android.os.Process.killProcess(android.os.Process.myPid())
                    Runtime.getRuntime().halt(10)
                } catch (_: Exception) {
                }
            }
        }
        crashHandler = wrapper
        Thread.setDefaultUncaughtExceptionHandler(wrapper)
    }

    private fun restoreCrashGuard() {
        val installed = crashHandler ?: return
        if (Thread.getDefaultUncaughtExceptionHandler() === installed) {
            Thread.setDefaultUncaughtExceptionHandler(previousUncaughtHandler)
        }
        crashHandler = null
        previousUncaughtHandler = null
    }

    /**
     * After repeated crashes the original launcher is the home screen again. Opening the app from
     * its icon still works, so a parent can reach the PIN and choose this screen again.
     */
    private fun openedAsHomeScreen(): Boolean = intent?.hasCategory(Intent.CATEGORY_HOME) == true

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun leaveToOriginalLauncher() {
        try {
            TvMainScreen.setEnabled(applicationContext, false)
        } catch (_: Exception) {
        }
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(home)
        } catch (_: Exception) {
        }
        finishAndRemoveTask()
    }

    private fun ensureFirstRunConfig() {
        val store = TvConfigStore(applicationContext)
        val config = store.load()
        if (config.initialized) return
        val palette = listOf("#ffb547", "#ff8fb1", "#3ddc97", "#5b8cff", "#b18cff")
        val apps = TvInstalledApps.firstRunApps(applicationContext).mapIndexed { index, app ->
            TvAppConfig(
                packageName = app.packageName,
                label = app.label,
                name = app.label,
                pictureMode = TvAppConfig.PICTURE_APP,
                color = palette[index % palette.size]
            )
        }
        store.update { it.copy(apps = apps, initialized = true) }
    }

    private fun refreshContent(full: Boolean) {
        if (!uiReady) return
        val config = if (full || cachedConfig == null) {
            TvConfigStore(applicationContext).load().also { cachedConfig = it }
        } else {
            cachedConfig ?: return
        }
        val state = AppRepository.deviceState.value
        val now = Instant.now()
        val result = AppRepository.lockResult.value ?: AppRepository.tickLock(now)
        val header = buildHeader(state, result, now)
        val zone = ZoneId.systemDefault()
        val timeFormat = TimeFormat()
        val tiles = config.apps.map { app ->
            val info = TvTileRules.evaluate(state, app.packageName, now, zone)
            TvTileVisual(app, info, tileText(info, timeFormat))
        }
        if (full) homeView?.setContent(config, header, tiles, getString(R.string.tv_home_apps_empty))
        else homeView?.updateContent(header, tiles, getString(R.string.tv_home_apps_empty))
    }

    private fun TimeFormat(): java.text.DateFormat {
        val current = timeFormatCache
        return current ?: DateFormat.getTimeFormat(this).also { timeFormatCache = it }
    }

    private fun tileText(info: TvTileInfo, timeFormat: java.text.DateFormat): String {
        return when (TvTileRules.textKind(info)) {
            TvTileTextKind.MINUTES_LEFT -> getString(R.string.tv_min_left_minutes, info.minutesLeft ?: 0)
            TvTileTextKind.USED_UP -> getString(R.string.tv_time_used_up)
            TvTileTextKind.OPENS_AT -> info.opensAtUtc?.let {
                getString(R.string.tv_opens_at, timeFormat.format(Date.from(it)))
            } ?: getString(R.string.tv_app_blocked)
            TvTileTextKind.BLOCKED -> getString(R.string.tv_app_blocked)
            TvTileTextKind.EMPTY -> ""
        }
    }

    private fun buildHeader(state: DeviceStateDto?, result: LockEngineResult?, now: Instant): TvHeaderVisual {
        val child = state?.childName?.trim().orEmpty()
        val greeting = if (child.isNotEmpty()) getString(R.string.tv_greeting, child) else getString(R.string.tv_greeting_plain)
        val clock = formatClock(now)
        if (state == null && result == null) {
            return TvHeaderVisual(greeting, clock, "--", getString(R.string.tv_time_left_today), null, 0xFFF6DC7E.toInt(), "")
        }
        val rules = TimerPresentationRules.compute(state, result, now)
        val timeFormat = TimeFormat()
        val timeText: String
        val timeLabel: String
        when (rules.label) {
            TimerLeftLabel.UNLOCKED_UNTIL -> {
                timeText = rules.unlockedUntilUtc?.let { timeFormat.format(Date.from(it)) } ?: getString(R.string.kid_status_unlocked)
                timeLabel = getString(R.string.kid_status_unlocked)
            }
            TimerLeftLabel.BONUS_TIME_LEFT -> {
                timeText = rules.leftSeconds?.let { DurationText.format(it) } ?: "--"
                timeLabel = getString(R.string.tv_bonus_time_left)
            }
            TimerLeftLabel.TIME_LEFT_TODAY -> {
                timeText = rules.leftSeconds?.let { DurationText.format(it) } ?: getString(R.string.tv_no_limit)
                timeLabel = getString(R.string.tv_time_left_today)
            }
        }
        // The bar shows the share of time LEFT: full at the start, empty at the end.
        val progress = TvHomeRules.timeLeftBarPercent(rules.label, rules.progressPercent)
        val progressColor = when {
            rules.label == TimerLeftLabel.BONUS_TIME_LEFT -> 0xFF7EE8C4.toInt()
            progress != null && progress <= 10 -> 0xFFFF9B7A.toInt()
            else -> 0xFFF6DC7E.toInt()
        }
        val nextLockText = buildNextLockText(state, result, now)
        return TvHeaderVisual(greeting, clock, timeText, timeLabel, progress, progressColor, nextLockText)
    }

    private fun buildNextLockText(state: DeviceStateDto?, result: LockEngineResult?, now: Instant): String {
        val timeFormat = TimeFormat()
        if (result == null) return ""
        if (!result.isLocked && result.activeOverride == LockOverrideKind.BONUS) {
            val until = result.activeOverrideEndUtc ?: ActiveBonus.fromState(state, now).untilUtc
            if (until != null && until.isAfter(now)) {
                return getString(R.string.tv_bonus_ends_at, timeFormat.format(Date.from(until)))
            }
        }
        val lockAt = result.nextLockAtUtc ?: result.nextScheduleLockUtc
        if (lockAt != null && lockAt.isAfter(now)) {
            val time = timeFormat.format(Date.from(lockAt))
            val name = result.nextScheduleName?.trim().orEmpty()
            return if (name.isNotEmpty()) getString(R.string.tv_next_lock_named, name, time)
            else getString(R.string.tv_next_lock_at, time)
        }
        val dayEnd = state?.dailyLimit?.takeIf { it.enabled == true }?.dayEndUtc
        if (dayEnd != null) {
            val end = try {
                Instant.parse(dayEnd)
            } catch (_: Exception) {
                null
            }
            if (end != null && end.isAfter(now)) {
                return getString(R.string.tv_resets_at, timeFormat.format(Date.from(end)))
            }
        }
        return ""
    }

    private fun formatClock(now: Instant): String {
        val pattern = if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm"
        var formatter = clockFormatter
        if (pattern != clockPattern || formatter == null) {
            formatter = SimpleDateFormat(pattern, Locale.getDefault())
            clockFormatter = formatter
            clockPattern = pattern
        }
        return formatter.format(Date.from(now))
    }

    private fun openTile(tile: TvTileVisual) {
        if (!uiReady) return
        if (tile.info.locked) {
            showBlocked(tile)
            return
        }
        val intent = TvInstalledApps.launchIntent(applicationContext, tile.config.packageName)
        if (intent != null) {
            try {
                startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun showBlocked(tile: TvTileVisual) {
        if (!uiReady) return
        val container = root ?: return
        val overlay = blockedOverlay ?: TvLockScreenView(this).also {
            blockedOverlay = it
            container.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val state = AppRepository.deviceState.value
        val now = Instant.now()
        val content = TvLockContentFactory.forBlockedApp(
            this,
            state,
            tile.config.packageName,
            tile.config.displayName,
            tile.info,
            now
        )
        homeView?.stop()
        try {
            val focus = blockedAudioFocus ?: AudioFocusSuppressor(this).also { blockedAudioFocus = it }
            focus.request()
            MediaControlBridge.pauseAll(emptySet())
        } catch (_: Exception) {
        }
        overlay.setSecureModeListener { secure ->
            try {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (_: Exception) {
            }
        }
        overlay.setOnBackAtLocked {
            hideBlocked()
            true
        }
        overlay.show(
            content,
            hashProvider = { AppRepository.deviceState.value?.overridePinHash },
            app = TvBlockedApp(
                tile.config.packageName,
                tile.config.displayName,
                net.opcontrol.parental.core.TvAppUnlock.endsUtc(tile.info, now, java.time.ZoneId.systemDefault())
            ),
            onOverrideApplied = {
                hideBlocked()
                AppRepository.tickLock(Instant.now())
                refreshContent(full = false)
                TvInstalledApps.launchIntent(applicationContext, tile.config.packageName)?.let {
                    try {
                        startActivity(it)
                    } catch (_: Exception) {
                    }
                }
            }
        )
        overlay.requestFocus()
    }

    private fun hideBlocked() {
        val overlay = blockedOverlay ?: return
        overlay.setSecureModeListener(null)
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } catch (_: Exception) {
        }
        overlay.releaseBitmaps()
        root?.removeView(overlay)
        blockedOverlay = null
        try {
            blockedAudioFocus?.abandon()
        } catch (_: Exception) {
        }
        if (!uiReady) return
        homeView?.requestFocus()
        homeView?.restoreFocus()
        homeView?.resume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun openParentPin() {
        if (!uiReady) return
        startActivityForResult(Intent(this, TvPinActivity::class.java), REQUEST_PARENTS)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (!uiReady) return
        if (requestCode == REQUEST_PARENTS && resultCode == RESULT_OK) {
            startActivity(Intent(this, TvSettingsActivity::class.java))
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!uiReady) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_HOME) {
            if (blockedOverlay != null) hideBlocked()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && blockedOverlay == null) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean = true

    companion object {
        private const val REQUEST_PARENTS = 101
    }
}
