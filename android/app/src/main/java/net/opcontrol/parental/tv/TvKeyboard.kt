// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

/**
 * The on-screen keyboard takes every remote key while it is open, so it must close when the
 * parent finishes typing or the focus leaves the text field. Otherwise the remote is stuck.
 */
object TvKeyboard {
    fun hide(activity: Activity) {
        try {
            val token = (activity.currentFocus ?: activity.window.decorView).windowToken
            activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(token, 0)
        } catch (_: Exception) {
        }
    }

    /** Closes the keyboard whenever the focus moves to something that is not a text field. */
    fun closeWhenFocusLeaves(activity: Activity, root: View) {
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            if (old is EditText && new !is EditText) hide(activity)
        }
    }

    /** The check key of the keyboard closes it and moves on to [next]. */
    fun finishWithDone(activity: Activity, field: EditText, next: () -> View?) {
        field.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        field.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER || event?.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (isFinish(actionId, enter)) {
                hide(activity)
                next()?.requestFocus()
                true
            } else {
                false
            }
        }
    }

    fun onTyping(field: EditText, action: () -> Unit) {
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = action()
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    fun isFinish(actionId: Int, enterKey: Boolean): Boolean =
        enterKey || actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT ||
            actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEND
}
