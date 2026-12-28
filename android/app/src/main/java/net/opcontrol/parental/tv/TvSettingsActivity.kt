// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import net.opcontrol.parental.BuildConfig
import net.opcontrol.parental.R
import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.core.TvHomeConfig
import net.opcontrol.parental.service.ConnectionService
import net.opcontrol.parental.service.DevicePermissions
import net.opcontrol.parental.storage.AppRepository
import net.opcontrol.parental.storage.ConnectionState
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant

/** Parents area on TV: apps, look, time and locks, Android settings and This TV. */
class TvSettingsActivity : TvParentActivity() {
    private enum class Section { APPS, LOOK, TIME, ANDROID, THIS_TV, ADD_APPS }

    private lateinit var contentFrame: FrameLayout
    private val navItems = HashMap<Section, TextView>()
    private val navIcons = HashMap<Section, TvNavIconDrawable>()
    private var section = Section.APPS
    private var timeMessage: String? = null
    private var thisTvMessage: String? = null
    private var firstFocus: View? = null
    private var movingPackage: String? = null
    private var appsColumn: LinearLayout? = null
    private var moveHint: View? = null
    private val appRows = LinkedHashMap<String, LinearLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (aborted) return
        AppRepository.init(applicationContext)
        buildRoot()
        showSection(Section.APPS)
    }

    private fun dp(value: Int): Int = TvUi.dp(this, value)

    private fun buildRoot() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1B1442"))
            clipChildren = false
            clipToPadding = false
        }
        val sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#15103A"))
            setPadding(dp(64), dp(52), dp(28), dp(40))
            clipChildren = false
            clipToPadding = false
        }
        root.addView(sidebar, LinearLayout.LayoutParams(dp(344), ViewGroup.LayoutParams.MATCH_PARENT))
        val title = TvUi.text(this, getString(R.string.tv_settings_title), 36f, Color.parseColor("#FFF6C8"), display = true)
        sidebar.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(20)
        })
        addNav(sidebar, Section.APPS, getString(R.string.tv_settings_apps), TvNavIconDrawable.NAV_APPS)
        addNav(sidebar, Section.LOOK, getString(R.string.tv_settings_look), TvNavIconDrawable.NAV_LOOK)
        addNav(sidebar, Section.TIME, getString(R.string.tv_settings_time), TvNavIconDrawable.NAV_TIME)
        addNav(sidebar, Section.ANDROID, getString(R.string.tv_settings_android), TvNavIconDrawable.NAV_ANDROID)
        addNav(sidebar, Section.THIS_TV, getString(R.string.tv_settings_this_tv), TvNavIconDrawable.NAV_THIS_TV)
        sidebar.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val done = TvUi.button(
            this,
            getString(R.string.tv_settings_done),
            radiusDp = 99,
            fill = Color.TRANSPARENT,
            stroke = Color.parseColor("#8F82D8"),
            textSize = 19f
        ) { lockAndFinish() }
        sidebar.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        contentFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#1B1442"))
            // 20 px inner scroll padding plus these margins gives 64 px left / 64 px right / 40 px bottom at 1280x720.
            setPadding(dp(20), dp(32), dp(44), dp(20))
            clipChildren = false
            clipToPadding = false
        }
        root.addView(contentFrame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        setContentView(root)
        navItems[Section.APPS]?.requestFocus()
    }

    private fun addNav(parent: LinearLayout, target: Section, label: String, iconKind: Int) {
        val item = TvUi.navItem(this, label, section == target, iconKind) {
            timeMessage = null
            thisTvMessage = null
            finishMoving()
            showSection(target)
        }
        navItems[target] = item
        val icon = (item.compoundDrawablesRelative.getOrNull(0) as? TvNavIconDrawable)
        if (icon != null) navIcons[target] = icon
        parent.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply {
            topMargin = dp(10)
        })
    }

    private fun showSection(target: Section) {
        if (target == Section.LOOK) {
            // Look is its own full screen; there is nothing to show in between.
            startParentChild(Intent(this, TvLookActivity::class.java), REQUEST_CHILD)
            return
        }
        section = target
        for ((key, view) in navItems) {
            val label = when (key) {
                Section.APPS -> getString(R.string.tv_settings_apps)
                Section.LOOK -> getString(R.string.tv_settings_look)
                Section.TIME -> getString(R.string.tv_settings_time)
                Section.ANDROID -> getString(R.string.tv_settings_android)
                Section.THIS_TV -> getString(R.string.tv_settings_this_tv)
                Section.ADD_APPS -> getString(R.string.tv_settings_apps)
            }
            view.text = label
            val drawable = view.background as? TvFocusDrawable
            drawable?.selected = key == target
            navIcons[key]?.color = if (key == target) Color.WHITE else Color.parseColor("#CFC7F7")
            navIcons[key]?.invalidateSelf()
            if (!view.isFocused) {
                view.setTextColor(if (key == target) Color.WHITE else Color.parseColor("#CFC7F7"))
            }
        }
        contentFrame.removeAllViews()
        firstFocus = null
        val content = when (target) {
            Section.APPS -> buildAppsSection()
            Section.LOOK -> return
            Section.TIME -> buildTimeSection()
            Section.ANDROID -> buildAndroidSection()
            Section.THIS_TV -> buildThisTvSection()
            Section.ADD_APPS -> buildAddAppsSection()
        }
        contentFrame.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentFrame.post {
            (firstFocus ?: navItems[target])?.requestFocus()
        }
    }

    private fun scrollColumn(): Pair<ScrollView, LinearLayout> {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(4))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column)
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        return scroll to column
    }

    private fun header(column: LinearLayout, title: String, subtitle: String?) {
        column.addView(TvUi.text(this, title, 32f, TvUi.TEXT, display = true))
        if (!subtitle.isNullOrBlank()) {
            column.addView(TvUi.text(this, subtitle, 19f, TvUi.MUTED).apply {
                setPadding(0, dp(4), 0, dp(16))
            })
        }
    }

    private fun buildAppsSection(): View {
        val (scroll, column) = scrollColumn()
        val config = TvConfigStore(applicationContext).load()
        val child = AppRepository.deviceState.value?.childName?.trim().orEmpty().ifEmpty {
            getString(R.string.tv_settings_child_generic)
        }
        header(column, getString(R.string.tv_settings_apps), getString(R.string.tv_settings_apps_subtitle, child))
        appsColumn = column
        appRows.clear()
        moveHint = TvUi.text(this, getString(R.string.tv_settings_move_hint), 18f, TvUi.GOLD).apply {
            setPadding(0, 0, 0, dp(12))
            visibility = View.GONE
        }
        column.addView(moveHint)
        if (config.apps.isEmpty()) {
            column.addView(TvUi.text(this, getString(R.string.tv_settings_empty), 16f, TvUi.MUTED).apply {
                setPadding(0, dp(8), 0, dp(14))
            })
        }
        for (app in config.apps) {
            val row = appRow(config, app)
            appRows[app.packageName] = row
            column.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) })
        }
        val add = TvUi.button(this, "+ " + getString(R.string.tv_settings_add)) {
            showSection(Section.ADD_APPS)
        }
        if (firstFocus == null) firstFocus = add
        column.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply {
            topMargin = dp(6)
        })
        return scroll
    }

    private fun appRow(config: TvHomeConfig, app: TvAppConfig): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rowBackground(moving = false)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            clipChildren = false
            clipToPadding = false
        }
        val preview = TvTilePreviewView(this).apply {
            this.app = app
        }
        row.addView(preview, LinearLayout.LayoutParams(dp(112), dp(64)))
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(12), 0)
            clipChildren = false
            clipToPadding = false
        }
        val name = TvUi.text(this, app.displayName, 21f, TvUi.TEXT)
        labels.addView(name)
        val desc = TvUi.text(this, appDescription(app), 17f, Color.parseColor("#CFC7F7"))
        labels.addView(desc)
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val move = TvUi.button(this, getString(R.string.tv_settings_move)) { moveApp(app.packageName) }
        val edit = TvUi.button(this, getString(R.string.tv_settings_edit)) {
            startParentChild(
                Intent(this, TvEditActivity::class.java).putExtra(TvEditActivity.EXTRA_PACKAGE, app.packageName),
                REQUEST_CHILD
            )
        }
        val remove = TvUi.button(this, getString(R.string.tv_settings_remove)) { removeApp(app.packageName) }
        if (firstFocus == null) firstFocus = edit
        val buttonHeight = dp(52)
        row.addView(move, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, buttonHeight).apply { marginStart = dp(TvUi.FOCUS_GAP) })
        row.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, buttonHeight).apply { marginStart = dp(TvUi.FOCUS_GAP) })
        row.addView(remove, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, buttonHeight).apply { marginStart = dp(TvUi.FOCUS_GAP) })
        return row
    }

    private fun appDescription(app: TvAppConfig): String {
        val state = AppRepository.deviceState.value
        val identity = AppIdentity.forPackage(app.packageName)
        val rule = state?.appRules.orEmpty().firstOrNull {
            (it.appIdentity ?: "").trim().equals(identity, ignoreCase = true)
        }
        val usage = state?.appUsage.orEmpty().firstOrNull {
            (it.identity ?: "").trim().equals(identity, ignoreCase = true)
        }
        if (rule?.alwaysAllowed == true || usage?.alwaysAllowed == true) return getString(R.string.tv_no_limit)
        if (rule?.isBlocked == true) {
            if (rule.mode == 1) {
                val schedule = state?.schedules.orEmpty().firstOrNull {
                    it.id.equals(rule.scheduleId, ignoreCase = true)
                } ?: state?.schedules.orEmpty().firstOrNull { it.id == rule.scheduleId }
                val scheduleName = schedule?.name?.trim().orEmpty()
                if (scheduleName.isNotEmpty()) {
                    return getString(R.string.tv_app_locked_schedule, scheduleName)
                }
            }
            return getString(R.string.tv_app_blocked)
        }
        val limit = usage?.limitMinutes ?: rule?.dailyLimitMinutes ?: 0
        if (limit > 0) {
            return getString(R.string.tv_app_limit_desc, TvInstalledApps.label(applicationContext, app.packageName), limit)
        }
        return getString(R.string.tv_no_limit)
    }

    private fun rowBackground(moving: Boolean) = TvUi.rounded(
        if (moving) Color.parseColor("#3A2F7A") else Color.parseColor("#231A57"),
        if (moving) TvUi.GOLD else Color.TRANSPARENT,
        20,
        this,
        if (moving) 3 else 0
    )

    private fun moveApp(packageName: String) {
        if (movingPackage != null) {
            finishMoving()
            return
        }
        movingPackage = packageName
        appRows[packageName]?.background = rowBackground(moving = true)
        moveHint?.visibility = View.VISIBLE
    }

    /**
     * Slides the neighbor to the other side of the row that moves. Nothing is rebuilt and no picture is
     * loaded again, and the moving row keeps the focus. The new order is saved once, at the end.
     */
    private fun shiftMovingPackage(delta: Int) {
        val column = appsColumn ?: return
        val moving = appRows[movingPackage ?: return] ?: return
        val from = column.indexOfChild(moving)
        val neighbor = column.getChildAt(from + delta) as? LinearLayout ?: return
        if (neighbor !in appRows.values) return
        val neighborParams = neighbor.layoutParams
        column.removeView(neighbor)
        column.addView(neighbor, column.indexOfChild(moving) + if (delta > 0) 0 else 1, neighborParams)
        column.post { moving.requestRectangleOnScreen(android.graphics.Rect(0, -dp(40), moving.width, moving.height + dp(40)), true) }
    }

    private fun finishMoving() {
        val moved = movingPackage ?: return
        movingPackage = null
        moveHint?.visibility = View.GONE
        appRows[moved]?.background = rowBackground(moving = false)
        val column = appsColumn ?: return
        val order = appRows.entries.sortedBy { column.indexOfChild(it.value) }.map { it.key }
        val store = TvConfigStore(applicationContext)
        if (store.load().apps.map { it.packageName } != order) store.update { it.ordered(order) }
    }

    override fun onStop() {
        finishMoving()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!aborted && movingPackage != null) {
            val step = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> -1
                KeyEvent.KEYCODE_DPAD_DOWN -> 1
                // The row stays picked up; the other buttons cannot be reached by accident.
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> 0
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK -> null
                else -> return super.dispatchKeyEvent(event)
            }
            parentSession.onKey()
            // One press moves one place: repeats of a held or late button never count.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (step == null) {
                    swallowUp = event.keyCode
                    finishMoving()
                } else if (step != 0) shiftMovingPackage(step)
            }
            return true
        }
        if (swallowUp != 0 && event.keyCode == swallowUp) {
            // The press that put the row down must not also press the button under it.
            if (event.action == KeyEvent.ACTION_UP) swallowUp = 0
            if (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0) return true
            swallowUp = 0
        }
        return super.dispatchKeyEvent(event)
    }

    private var swallowUp = 0

    private fun removeApp(packageName: String) {
        if (movingPackage.equals(packageName, ignoreCase = true)) movingPackage = null
        TvConfigStore(applicationContext).update { it.removeApp(packageName) }
        showSection(Section.APPS)
    }

    private fun buildAddAppsSection(): View {
        val (scroll, column) = scrollColumn()
        val config = TvConfigStore(applicationContext).load()
        val installed = TvInstalledApps.allApps(applicationContext).filter { app ->
            config.apps.none { it.packageName.equals(app.packageName, ignoreCase = true) }
        }
        header(column, getString(R.string.tv_settings_add_title), null)
        val back = TvUi.button(this, getString(R.string.tv_back)) { showSection(Section.APPS) }
        firstFocus = back
        if (installed.isEmpty()) {
            column.addView(TvUi.text(this, getString(R.string.tv_settings_no_apps), 16f, TvUi.MUTED).apply {
                setPadding(0, dp(10), 0, dp(10))
            })
        }
        val palette = listOf("#ffb547", "#ff8fb1", "#3ddc97", "#5b8cff", "#b18cff")
        for (app in installed) {
            val add = TvUi.button(this, "${app.label}  (${app.packageName})") {
                TvConfigStore(applicationContext).update { current ->
                    if (current.apps.any { it.packageName.equals(app.packageName, ignoreCase = true) }) current
                    else current.addApp(
                        TvAppConfig(
                            packageName = app.packageName,
                            label = app.label,
                            name = app.label,
                            pictureMode = TvAppConfig.PICTURE_APP,
                            color = palette[current.apps.size % palette.size]
                        )
                    )
                }
                showSection(Section.APPS)
            }
            column.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                bottomMargin = dp(8)
            })
        }
        column.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
            topMargin = dp(10)
        })
        return scroll
    }

    private fun buildTimeSection(): View {
        val (scroll, column) = scrollColumn()
        header(column, getString(R.string.tv_time_title), null)
        val result = AppRepository.lockResult.value ?: AppRepository.tickLock(Instant.now())
        val statusText = when {
            timeMessage != null -> timeMessage.orEmpty()
            result?.isLocked == true -> getString(R.string.tv_time_status_locked)
            else -> getString(R.string.tv_time_status_free)
        }
        val status = TvUi.text(this, statusText, 18f, if (result?.isLocked == true) TvUi.RED else TvUi.GREEN, display = true)
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
            bottomMargin = dp(14)
        })
        val lockNow = TvUi.button(this, getString(R.string.tv_time_lock_now)) {
            val res = AppRepository.applyLockOverride("lock-now", null)
            timeMessage = if (res != null) getString(R.string.tv_time_locked_done) else getString(R.string.tv_time_override_failed)
            showSection(Section.TIME)
        }
        val unlock = TvUi.button(this, getString(R.string.tv_time_unlock_next)) {
            applyOverride("unlock-until-next", null)
        }
        val b15 = TvUi.button(this, getString(R.string.tv_time_bonus_15)) { applyOverride("bonus", 15) }
        val b30 = TvUi.button(this, getString(R.string.tv_time_bonus_30)) { applyOverride("bonus", 30) }
        val b60 = TvUi.button(this, getString(R.string.tv_time_bonus_60)) { applyOverride("bonus", 60) }
        firstFocus = lockNow
        val rows = listOf(
            listOf(lockNow, unlock),
            listOf(b15, b30),
            listOf(b60)
        )
        for (rowButtons in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
            for (button in rowButtons) {
                button.minWidth = dp(200)
                row.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)).apply {
                    marginEnd = dp(TvUi.FOCUS_GAP)
                })
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }
        return scroll
    }

    private fun applyOverride(option: String, minutes: Int?) {
        val result = AppRepository.applyLockOverride(option, minutes)
        timeMessage = if (result != null) {
            if (result.isLocked) getString(R.string.tv_time_status_locked) else getString(R.string.tv_time_status_free)
        } else {
            getString(R.string.tv_time_override_failed)
        }
        showSection(Section.TIME)
    }

    private fun buildAndroidSection(): View {
        val (scroll, column) = scrollColumn()
        header(column, getString(R.string.tv_android_settings_title), getString(R.string.tv_android_settings_body))
        val open = TvUi.button(this, getString(R.string.tv_android_settings_open), primary = true) {
            TvSettingsAllowance.permit(applicationContext)
            val launch = launchTvSettings()
            try {
                leaveToOtherApp(launch)
            } catch (_: Exception) {
                timeMessage = getString(R.string.tv_android_settings_failed)
            }
        }
        firstFocus = open
        column.addView(open, LinearLayout.LayoutParams(dp(320), dp(50)).apply { topMargin = dp(8) })
        return scroll
    }

    private fun launchTvSettings(): Intent {
        val pm = packageManager
        val packages = listOf("com.android.tv.settings", "com.android.settings")
        for (pkg in packages) {
            val intent = try {
                pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            } catch (_: Exception) {
                null
            }
            if (intent != null) return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun buildThisTvSection(): View {
        val (scroll, column) = scrollColumn()
        header(column, getString(R.string.tv_this_tv_title), null)
        val connection = AppRepository.connection.value.state
        val online = connection == ConnectionState.ONLINE
        infoRow(column, getString(R.string.tv_this_tv_connection), if (online) getString(R.string.tv_this_tv_online) else getString(R.string.tv_this_tv_offline))
        versionRow(column, BuildConfig.VERSION_NAME, getString(R.string.tv_experimental_label))
        val server = AppRepository.enrollment.value?.serverUrl
        if (!server.isNullOrBlank()) infoRow(column, getString(R.string.server_label), server)
        val connect = TvUi.button(this, getString(R.string.tv_this_tv_connect)) {
            leaveToOtherApp(Intent(this, TvConnectActivity::class.java))
        }
        column.addView(connect, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        val mainEnabled = TvMainScreen.isEnabled(applicationContext)
        val main = TvUi.button(
            this,
            if (mainEnabled) getString(R.string.tv_this_tv_main_on) else getString(R.string.tv_this_tv_make_main),
            primary = !mainEnabled
        ) {
            if (!mainEnabled) {
                val ok = TvMainScreen.enableFromParent(applicationContext)
                thisTvMessage = if (ok) getString(R.string.tv_this_tv_main_done) else getString(R.string.tv_time_override_failed)
                showSection(Section.THIS_TV)
            }
        }
        column.addView(main, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
            bottomMargin = dp(6)
        })
        column.addView(TvUi.text(this, getString(R.string.tv_this_tv_main_body), 14f, TvUi.MUTED).apply {
            setPadding(0, 0, 0, dp(10))
        })
        thisTvMessage?.let { msg ->
            column.addView(TvUi.text(this, msg, 15f, TvUi.GREEN).apply {
                setPadding(0, 0, 0, dp(10))
            })
        }
        val permTitle = TvUi.text(this, getString(R.string.tv_this_tv_perm_title), 20f, TvUi.CREAM, display = true)
        column.addView(permTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
        val status = DevicePermissions.status(applicationContext)
        permissionRow(column, getString(R.string.tv_this_tv_perm_accessibility), status.accessibility)
        permissionRow(column, getString(R.string.tv_this_tv_perm_usage), status.usageAccess)
        permissionRow(
            column,
            getString(R.string.tv_this_tv_perm_vpn),
            net.opcontrol.parental.core.TvPermissionPolicy.vpnRunning(status.vpnConsent, AppRepository.vpnActive.value),
            notRunningLabel = R.string.tv_this_tv_perm_not_running
        )
        permissionRow(column, getString(R.string.tv_this_tv_perm_battery), status.batteryUnrestricted)
        firstFocus = connect
        return scroll
    }

    private fun versionRow(column: LinearLayout, version: String, badge: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(TvUi.text(this, getString(R.string.tv_this_tv_version), 15f, TvUi.MUTED), LinearLayout.LayoutParams(dp(170), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(TvUi.text(this, version, 16f, TvUi.TEXT, display = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(TvUi.text(this, badge, 13f, TvUi.GOLD, display = true).apply {
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = TvUi.rounded(Color.parseColor("#2E2568"), TvUi.OUTLINE, 12, this@TvSettingsActivity)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(12)
        })
        column.addView(row)
    }

    private fun infoRow(column: LinearLayout, label: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(TvUi.text(this, label, 15f, TvUi.MUTED), LinearLayout.LayoutParams(dp(170), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(TvUi.text(this, value, 16f, TvUi.TEXT, display = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(row)
    }

    private fun permissionRow(
        column: LinearLayout,
        label: String,
        ok: Boolean,
        notRunningLabel: Int = R.string.tv_this_tv_perm_missing
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(TvUi.text(this, label, 15f, TvUi.TEXT), LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(
            TvUi.text(
                this,
                getString(if (ok) R.string.tv_this_tv_perm_ok else notRunningLabel),
                15f,
                if (ok) TvUi.GREEN else TvUi.RED,
                display = true
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        column.addView(row)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (aborted) return
        if (requestCode == REQUEST_CHILD) {
            showSection(section)
        }
    }

    companion object {
        const val REQUEST_CHILD = 201
    }
}
