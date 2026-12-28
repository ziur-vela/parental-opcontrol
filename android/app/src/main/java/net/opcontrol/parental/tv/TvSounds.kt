// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import net.opcontrol.parental.R

/**
 * Small sounds of the child's home screen: moving, opening an app and a locked app.
 * Never used on the PIN screen, where a sound could give away what was pressed.
 */
class TvSounds(context: Context) {
    enum class Effect { MOVE, OPEN, LOCKED }

    private val pool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val ids = mapOf(
        Effect.MOVE to pool.load(context, R.raw.tv_move, 1),
        Effect.OPEN to pool.load(context, R.raw.tv_open, 1),
        Effect.LOCKED to pool.load(context, R.raw.tv_locked, 1)
    )

    /** [step] raises the note a little from tile to tile, so the row plays like a small scale. */
    fun play(effect: Effect, step: Int = 0) {
        try {
            val volume = if (effect == Effect.MOVE) 0.45f else 0.6f
            pool.play(ids.getValue(effect), volume, volume, 1, 0, rate(effect, step))
        } catch (_: Exception) {
        }
    }

    fun release() {
        try {
            pool.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        fun rate(effect: Effect, step: Int): Float =
            if (effect == Effect.MOVE) 1f + step.coerceIn(0, 8) * 0.045f else 1f
    }
}
