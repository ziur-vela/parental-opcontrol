// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import net.opcontrol.parental.R
import java.util.concurrent.Executors

/** Picks a picture from the TV's own folders. Google TV has no picture browser of its own. */
class TvPicturePickerActivity : TvParentActivity() {
    private lateinit var column: LinearLayout
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var asked = false
    private var shown = false
    private var choosing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (aborted) return
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(64), dp(52), dp(64), dp(40))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#1B1442"))
            isVerticalScrollBarEnabled = false
            clipChildren = false
            addView(column)
        })
        asked = savedInstanceState?.getBoolean(STATE_ASKED) ?: false
    }

    override fun onResume() {
        super.onResume()
        if (aborted || shown) return
        if (!TvFolderPictures.allowed(this) && !asked) {
            asked = true
            requestPermissions(arrayOf(TvFolderPictures.permission), REQUEST_READ_PICTURES)
            return
        }
        build()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_ASKED, asked)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(value: Int): Int = TvUi.dp(this, value)

    private fun build() {
        shown = true
        column.removeAllViews()
        column.addView(TvUi.text(this, getString(R.string.tv_picker_title), 32f, TvUi.TEXT, display = true))
        val entries = TvFolderPictures.entries(this)
        val hint = when {
            !TvFolderPictures.allowed(this) -> R.string.tv_look_show_denied
            entries.isEmpty() -> R.string.tv_picker_empty
            else -> R.string.tv_picker_subtitle
        }
        column.addView(TvUi.text(this, getString(hint), 19f, TvUi.MUTED).apply { setPadding(0, dp(4), 0, dp(20)) })
        var first: View? = null
        var row: LinearLayout? = null
        entries.forEachIndexed { index, entry ->
            if (index % COLUMNS == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = false
                    clipToPadding = false
                }
                column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(20) })
            }
            val card = card(entry)
            if (first == null) first = card
            row?.addView(card, LinearLayout.LayoutParams(dp(264), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index % COLUMNS != COLUMNS - 1) marginEnd = dp(32)
            })
        }
        column.post { first?.requestFocus() }
    }

    private fun card(entry: TvFolderPictures.Entry): View {
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#231A57"))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
            }
        }
        val label = TvUi.text(this, entry.name, 17f, TvUi.TEXT).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = entry.name
            isClickable = true
            addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)))
            addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).apply { topMargin = dp(6) })
            setOnClickListener { choose(entry) }
        }
        TvFocus.attach(
            view = card,
            radiusDp = 20,
            normalFill = Color.parseColor("#231A57"),
            normalStroke = Color.TRANSPARENT,
            focusedFill = Color.parseColor("#3A2F7A"),
            focusedStroke = TvUi.GOLD
        )
        worker.execute {
            val bitmap = TvFolderPictures.thumbnail(applicationContext, entry.uri, 320) ?: return@execute
            main.post { image.setImageBitmap(bitmap) }
        }
        return card
    }

    private fun choose(entry: TvFolderPictures.Entry) {
        if (choosing) return
        choosing = true
        val app = applicationContext
        Thread {
            val kept = TvFolderPictures.keepCopy(app, entry.uri)
            main.post {
                if (isDestroyed) return@post
                choosing = false
                if (kept != null) {
                    picked = kept
                    finishParentChild(RESULT_OK)
                }
            }
        }.start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!aborted && event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
            finishParentChild(RESULT_CANCELED)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val COLUMNS = 4
        private const val REQUEST_READ_PICTURES = 611
        private const val STATE_ASKED = "asked"

        /** Handed over inside the app only; the base class closes with a result code and no data. */
        private var picked: String? = null

        fun takePicked(): String? = picked.also { picked = null }

        fun intent(context: android.content.Context): Intent = Intent(context, TvPicturePickerActivity::class.java)
    }
}
