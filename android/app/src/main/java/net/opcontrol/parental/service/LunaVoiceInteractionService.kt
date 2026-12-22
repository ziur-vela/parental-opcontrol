// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import net.opcontrol.parental.core.LunaEntrySource

/** Minimal assistant service so Android 10-17 can list Parental OpControl as a digital assistant. */
class LunaVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }
}

class LunaVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        LunaVoiceInteractionSession(this)
}

private class LunaVoiceInteractionSession(context: android.content.Context) :
    VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        LunaLauncher.openFromBackground(context, LunaEntrySource.VOICE_INTERACTION)
        try {
            hide()
        } catch (_: Exception) {
        }
    }
}
