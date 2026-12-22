// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import net.opcontrol.parental.core.LunaEntryRouter
import net.opcontrol.parental.core.LunaEntrySource
import net.opcontrol.parental.service.LunaLauncher
import net.opcontrol.parental.storage.AppRepository

/** Exported trampoline for the Android assistant gesture (ACTION_ASSIST / VOICE_COMMAND). */
class LunaAssistantActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRepository.init(applicationContext)
        val resolved = LunaEntryRouter.resolveSource(
            intent?.action,
            intent?.getStringExtra(LunaEntryRouter.EXTRA_SOURCE)
        )
        val source = if (resolved == LunaEntrySource.UNKNOWN) LunaEntrySource.ASSIST else resolved
        LunaLauncher.openFromBackground(applicationContext, source)
        finish()
        try {
            overridePendingTransition(0, 0)
        } catch (_: Exception) {
        }
    }
}
