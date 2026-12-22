// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Requests exclusive media audio focus so most media apps pause, then abandons
 * focus shortly after so allowed apps keep working normally later.
 */
class AudioFocusSuppressor(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var focused = false

    private val abandonRunnable = Runnable { abandon() }
    private val listener = AudioManager.OnAudioFocusChangeListener { }

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(listener)
            .build()
    }

    fun request(holdMs: Long = DEFAULT_HOLD_MS) {
        try {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioManager?.requestAudioFocus(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                audioManager?.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focused = true
            handler.removeCallbacks(abandonRunnable)
            handler.postDelayed(abandonRunnable, holdMs)
        } catch (_: Exception) {
        }
    }

    fun abandon() {
        handler.removeCallbacks(abandonRunnable)
        if (!focused) return
        focused = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioManager?.abandonAudioFocusRequest(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                audioManager?.abandonAudioFocus(listener)
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        abandon()
    }

    companion object {
        private const val DEFAULT_HOLD_MS = 4_000L
    }
}
