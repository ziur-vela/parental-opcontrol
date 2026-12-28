// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import net.opcontrol.parental.R
import net.opcontrol.parental.core.TvAppConfig
import net.opcontrol.parental.storage.AppRepository

/** Edit one app tile: name, picture mode, color and own picture. Behind the parent PIN. */
class TvEditActivity : TvParentActivity() {
    private var packageName: String = ""
    private var original: TvAppConfig? = null
    private var nameField: EditText? = null
    private var preview: TvTilePreviewView? = null
    private var errorView: TextView? = null
    private var modeButtons = HashMap<String, TextView>()
    private var colorButtons = HashMap<String, TextView>()
    private var colorDrawables = HashMap<String, TvFocusDrawable>()
    private var selectedColor: String = TvAppConfig.DEFAULT_COLOR
    private var selectedMode: String = TvAppConfig.PICTURE_APP
    private var selectedPictureUri: String? = null
    private var firstFocus: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (aborted) return
        AppRepository.init(applicationContext)
        packageName = intent?.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val config = TvConfigStore(applicationContext).load()
        val app = config.apps.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }
        if (app == null) {
            finish()
            return
        }
        original = app
        selectedColor = app.color
        selectedMode = app.pictureMode
        selectedPictureUri = app.customPictureUri
        buildUi(app)
    }

    private fun dp(value: Int): Int = TvUi.dp(this, value)

    private fun buildUi(app: TvAppConfig) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1B1442"))
            setPadding(dp(64), dp(52), dp(64), dp(40))
            clipChildren = false
            clipToPadding = false
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), dp(40), 0)
            clipChildren = false
            clipToPadding = false
        }
        val previewView = TvTilePreviewView(this).apply { this.app = previewConfig() }
        preview = previewView
        left.addView(TvUi.text(this, getString(R.string.tv_edit_title, app.displayName), 28f, TvUi.TEXT, display = true))
        left.addView(TvUi.text(this, getString(R.string.tv_edit_subtitle, TvInstalledApps.label(applicationContext, app.packageName)), 15f, TvUi.MUTED).apply {
            setPadding(0, dp(4), 0, dp(14))
        })
        left.addView(previewView, LinearLayout.LayoutParams(dp(264), dp(150)))
        left.addView(TvUi.text(this, getString(R.string.tv_edit_hint), 14f, TvUi.MUTED).apply {
            setPadding(0, dp(14), 0, 0)
        })
        root.addView(left, LinearLayout.LayoutParams(dp(304), ViewGroup.LayoutParams.WRAP_CONTENT))

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        right.addView(TvUi.text(this, getString(R.string.tv_edit_name), 15f, TvUi.MUTED).apply {
            setPadding(0, dp(8), 0, dp(4))
        })
        val name = EditText(this).apply {
            setText(app.name.ifBlank { app.label.ifBlank { app.packageName } })
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setTextColor(TvUi.TEXT)
            setHintTextColor(TvUi.MUTED)
            textSize = 20f
            typeface = TvArt.bodyFont(this@TvEditActivity, 700)
            TvUi.applyWeight(this, 700)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        TvFocus.attach(
            view = name,
            radiusDp = 18,
            normalFill = Color.parseColor("#241A56"),
            normalStroke = TvUi.OUTLINE,
            focusedFill = Color.parseColor("#2E2568"),
            focusedStroke = Color.parseColor("#FFF6C8"),
            strokeDp = 2,
            focusedStrokeDp = 3,
            scale = TvFocus.PARENT_SCALE
        )
        nameField = name
        right.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        right.addView(TvUi.text(this, getString(R.string.tv_edit_picture), 15f, TvUi.MUTED).apply {
            setPadding(0, dp(14), 0, dp(4))
        })
        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val modeSpecs = listOf(
            TvAppConfig.PICTURE_APP to getString(R.string.tv_edit_from_app),
            TvAppConfig.PICTURE_COLOR to getString(R.string.tv_edit_name_color),
            TvAppConfig.PICTURE_CUSTOM to getString(R.string.tv_edit_my_picture)
        )
        for ((mode, label) in modeSpecs) {
            val button = TvUi.button(this, label) { chooseMode(mode) }
            modeButtons[mode] = button
            if (firstFocus == null) firstFocus = button
            modes.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
                marginEnd = dp(TvUi.FOCUS_GAP)
            })
        }
        right.addView(modes)

        right.addView(TvUi.text(this, getString(R.string.tv_edit_color), 15f, TvUi.MUTED).apply {
            setPadding(0, dp(14), 0, dp(4))
        })
        val palette = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        for (hex in TvAppConfig.COLORS) {
            val color = parseColorSafe(hex, 0xFFFF8FB1.toInt())
            val swatch = TextView(this).apply {
                text = " "
                isClickable = true
                contentDescription = hex
                setOnClickListener { chooseColor(hex) }
            }
            val drawable = TvFocus.attach(
                view = swatch,
                radiusDp = 27,
                normalFill = color,
                normalStroke = Color.TRANSPARENT,
                focusedFill = color,
                focusedStroke = Color.TRANSPARENT,
                selectedFill = color,
                selectedStroke = TvUi.GOLD,
                strokeDp = 2,
                focusedStrokeDp = 4,
                scale = TvFocus.PARENT_SCALE
            )
            drawable.selected = selectedColor == hex
            colorDrawables[hex] = drawable
            colorButtons[hex] = swatch
            palette.addView(swatch, LinearLayout.LayoutParams(dp(54), dp(54)).apply {
                marginEnd = dp(18)
            })
        }
        right.addView(palette)

        errorView = TvUi.text(this, "", 15f, TvUi.RED).apply {
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        right.addView(errorView)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(18), dp(8), dp(8))
            clipChildren = false
            clipToPadding = false
        }
        val cancel = TvUi.button(this, getString(R.string.tv_edit_cancel)) { finishParentChild(RESULT_CANCELED) }
        val save = TvUi.button(this, getString(R.string.tv_edit_save), primary = true) { save() }
        TvKeyboard.finishWithDone(this, name) { save }
        // The on-screen keyboard keeps the remote's keys, so typing itself counts as activity.
        TvKeyboard.onTyping(name) { parentSession.onKey() }
        actions.addView(cancel, LinearLayout.LayoutParams(dp(120), dp(46)).apply { marginEnd = dp(TvUi.FOCUS_GAP) })
        actions.addView(save, LinearLayout.LayoutParams(dp(120), dp(46)))
        right.addView(actions)

        root.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val scroll = ScrollView(this).apply {
            addView(root)
            setBackgroundColor(Color.parseColor("#1B1442"))
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }
        setContentView(scroll)
        TvKeyboard.closeWhenFocusLeaves(this, scroll)
        refreshSelection()
        scroll.post { (firstFocus ?: name)?.requestFocus() }
    }

    private fun previewConfig(): TvAppConfig {
        val base = original ?: return TvAppConfig(packageName = packageName)
        return base.copy(
            name = nameField?.text?.toString()?.trim().orEmpty().ifEmpty { base.label },
            pictureMode = selectedMode,
            color = selectedColor,
            customPictureUri = selectedPictureUri
        )
    }

    private fun chooseMode(mode: String) {
        if (mode == TvAppConfig.PICTURE_CUSTOM) {
            // Always opens the pictures, so an own picture can also be changed for another one.
            pickPicture()
            return
        }
        selectedMode = mode
        refreshSelection()
    }

    private fun chooseColor(hex: String) {
        selectedColor = hex
        if (selectedMode == TvAppConfig.PICTURE_APP) selectedMode = TvAppConfig.PICTURE_COLOR
        refreshSelection()
    }

    private fun pickPicture() {
        startParentChild(TvPicturePickerActivity.intent(this), REQUEST_PICK_PICTURE)
    }

    private fun refreshSelection() {
        preview?.app = previewConfig()
        for ((mode, button) in modeButtons) {
            val selected = mode == selectedMode
            (button.background as? TvFocusDrawable)?.selected = selected
            if (!button.isFocused) {
                button.setTextColor(if (selected) TvUi.CREAM else TvUi.TEXT)
            }
        }
        for ((hex, drawable) in colorDrawables) {
            drawable.selected = hex == selectedColor
        }
    }

    private fun showError(text: String) {
        val view = errorView ?: return
        view.text = text
        view.visibility = View.VISIBLE
    }

    private fun save() {
        val base = original ?: return
        val newName = nameField?.text?.toString()?.trim().orEmpty()
        val name = newName.ifEmpty { base.label.ifBlank { base.packageName } }
        if (selectedMode == TvAppConfig.PICTURE_CUSTOM && selectedPictureUri.isNullOrBlank()) {
            showError(getString(R.string.tv_edit_picture_pick))
            return
        }
        val updated = base.copy(
            name = name.take(40),
            pictureMode = selectedMode,
            color = selectedColor,
            customPictureUri = if (selectedMode == TvAppConfig.PICTURE_CUSTOM) selectedPictureUri else base.customPictureUri
        )
        TvConfigStore(applicationContext).update { it.withApp(updated) }
        finishParentChild(RESULT_OK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (aborted || original == null) return
        if (requestCode == REQUEST_PICK_PICTURE && resultCode == RESULT_OK) {
            val uri = TvPicturePickerActivity.takePicked()
            if (uri != null) {
                selectedPictureUri = uri
                selectedMode = TvAppConfig.PICTURE_CUSTOM
                errorView?.visibility = View.GONE
                refreshSelection()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (aborted) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
            finishParentChild(RESULT_CANCELED)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
        private const val REQUEST_PICK_PICTURE = 411
    }
}
