// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import net.opcontrol.parental.core.LanguageResolution
import java.util.Locale

/** Speaks parent messages when SpeakAloud is set. Best effort; engine failures are logged. */
class MessageSpeaker(context: Context) {
    private val appContext = context.applicationContext
    private var ready = false
    private var failed = false
    private var pending: Pair<String, String?>? = null
    private var tts: TextToSpeech? = null

    fun init() {
        if (tts != null || failed) return
        try {
            tts = TextToSpeech(appContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (!ready) {
                    failed = true
                    Log.w(TAG, "TextToSpeech init failed status=$status")
                    return@TextToSpeech
                }
                pending?.let { (text, language) ->
                    pending = null
                    speakNow(text, language)
                }
            }
        } catch (ex: Exception) {
            failed = true
            Log.w(TAG, "TextToSpeech unavailable", ex)
        }
    }

    fun speak(text: String, language: String?) {
        if (text.isBlank()) return
        if (failed) return
        init()
        if (!ready) {
            pending = text to language
            return
        }
        speakNow(text, language)
    }

    private fun speakNow(text: String, language: String?) {
        try {
            val locale = if (LanguageResolution.normalize(language) == LanguageResolution.SPANISH) {
                Locale.forLanguageTag("es-MX")
            } else {
                Locale.ENGLISH
            }
            tts?.language = locale
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "oc-message")
        } catch (ex: Exception) {
            Log.w(TAG, "TextToSpeech speak failed", ex)
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ready = false
    }

    companion object {
        private const val TAG = "OpControlMessages"
    }
}
