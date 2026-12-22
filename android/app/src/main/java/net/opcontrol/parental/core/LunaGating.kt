// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import java.util.Locale

/** Mirrors the Windows LunaLaunchPolicy: Luna runs only while enabled and unlocked. */
enum class LunaGateState {
    ALLOWED,
    OFF,
    LOCKED
}

object LunaGate {
    fun evaluate(lunaEnabled: Boolean, deviceLocked: Boolean): LunaGateState = when {
        !lunaEnabled -> LunaGateState.OFF
        deviceLocked -> LunaGateState.LOCKED
        else -> LunaGateState.ALLOWED
    }

    fun matchesWindowsLaunchPolicy(lunaEnabled: Boolean, deviceLocked: Boolean): Boolean =
        lunaEnabled && !deviceLocked
}

enum class LunaEntrySource {
    ASSIST,
    VOICE_COMMAND,
    VOICE_INTERACTION,
    PILL_MOON,
    MY_OPCONTROL,
    UNKNOWN
}

enum class LunaEntryDecision {
    OPEN_CHAT,
    SHOW_OFF_CARD,
    SHOW_LOCKED_CARD,
    IGNORE
}

/** Shared routing for the assistant gesture, pill moon face and My OpControl button. */
object LunaEntryRouter {
    const val EXTRA_SOURCE = "net.opcontrol.parental.extra.LUNA_SOURCE"
    const val ACTION_ASSIST = "android.intent.action.ASSIST"
    const val ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND"

    fun sourceFromAction(action: String?): LunaEntrySource = when (action?.trim()) {
        ACTION_ASSIST -> LunaEntrySource.ASSIST
        ACTION_VOICE_COMMAND -> LunaEntrySource.VOICE_COMMAND
        else -> LunaEntrySource.UNKNOWN
    }

    fun sourceFromName(value: String?): LunaEntrySource = when (value?.trim()?.lowercase(Locale.ROOT)) {
        "assist" -> LunaEntrySource.ASSIST
        "voice_command" -> LunaEntrySource.VOICE_COMMAND
        "voice_interaction" -> LunaEntrySource.VOICE_INTERACTION
        "pill_moon" -> LunaEntrySource.PILL_MOON
        "my_opcontrol" -> LunaEntrySource.MY_OPCONTROL
        else -> LunaEntrySource.UNKNOWN
    }

    fun sourceName(source: LunaEntrySource): String = when (source) {
        LunaEntrySource.ASSIST -> "assist"
        LunaEntrySource.VOICE_COMMAND -> "voice_command"
        LunaEntrySource.VOICE_INTERACTION -> "voice_interaction"
        LunaEntrySource.PILL_MOON -> "pill_moon"
        LunaEntrySource.MY_OPCONTROL -> "my_opcontrol"
        LunaEntrySource.UNKNOWN -> "unknown"
    }

    fun resolveSource(action: String?, extraSource: String?): LunaEntrySource {
        val fromExtra = sourceFromName(extraSource)
        if (fromExtra != LunaEntrySource.UNKNOWN) return fromExtra
        return sourceFromAction(action)
    }

    fun decide(
        enrolled: Boolean,
        lunaEnabled: Boolean,
        deviceLocked: Boolean,
        source: LunaEntrySource = LunaEntrySource.UNKNOWN
    ): LunaEntryDecision {
        if (!enrolled) return LunaEntryDecision.IGNORE
        return when (LunaGate.evaluate(lunaEnabled, deviceLocked)) {
            LunaGateState.ALLOWED -> LunaEntryDecision.OPEN_CHAT
            LunaGateState.OFF -> LunaEntryDecision.SHOW_OFF_CARD
            LunaGateState.LOCKED -> LunaEntryDecision.SHOW_LOCKED_CARD
        }
    }
}

/**
 * Facts verified against AOSP (PackageInstaller roles.xml + AssistantRoleBehavior,
 * API 29-37): the ASSISTANT role is requestable="false", and an app qualifies by
 * handling ACTION_ASSIST or declaring a VoiceInteractionService whose metadata
 * has sessionService + recognitionService + supportsAssist=true.
 */
object LunaAssistantPolicy {
    const val ROLE_ASSISTANT = "android.app.role.ASSISTANT"
    const val ACTION_VOICE_INPUT_SETTINGS = "android.settings.VOICE_INPUT_SETTINGS"
    const val ACTION_MANAGE_DEFAULT_APPS_SETTINGS = "android.settings.MANAGE_DEFAULT_APPS_SETTINGS"
    const val SERVICE_ACTION_VOICE_INTERACTION = "android.service.voice.VoiceInteractionService"
    const val PERMISSION_BIND_VOICE_INTERACTION = "android.permission.BIND_VOICE_INTERACTION"
    const val ROLE_REQUESTABLE_BY_APPS = false

    val QUALIFYING_ACTIONS: List<String> = listOf(
        LunaEntryRouter.ACTION_ASSIST,
        LunaEntryRouter.ACTION_VOICE_COMMAND
    )

    fun qualifies(handlesAssist: Boolean, hasVoiceInteractionService: Boolean): Boolean =
        handlesAssist || hasVoiceInteractionService

    fun checklistItemVisible(lunaEnabled: Boolean, androidAssistantEnabled: Boolean): Boolean =
        lunaEnabled && androidAssistantEnabled
}

/** Parent toggle for "Luna as the phone's assistant" on Android (default off). */
enum class LunaAssistantEntryState { DISABLED, ENABLED }

object LunaAssistantComponents {
    val COMPONENT_CLASS_NAMES: List<String> = listOf(
        "net.opcontrol.parental.ui.LunaAssistantActivity",
        "net.opcontrol.parental.service.LunaVoiceInteractionService",
        "net.opcontrol.parental.service.LunaVoiceInteractionSessionService",
        "net.opcontrol.parental.service.LunaRecognitionService"
    )

    fun shouldEnableAssistantEntry(lunaEnabled: Boolean, lunaAssistantEnabled: Boolean): Boolean =
        lunaEnabled && lunaAssistantEnabled

    fun stateFor(lunaEnabled: Boolean, lunaAssistantEnabled: Boolean): LunaAssistantEntryState =
        if (shouldEnableAssistantEntry(lunaEnabled, lunaAssistantEnabled)) {
            LunaAssistantEntryState.ENABLED
        } else {
            LunaAssistantEntryState.DISABLED
        }

    /** Disabling the qualifying components makes Android remove this app from the ASSISTANT role. */
    fun releasesAssistantRoleOnDisable(roleHeld: Boolean, lunaEnabled: Boolean, lunaAssistantEnabled: Boolean): Boolean =
        roleHeld && stateFor(lunaEnabled, lunaAssistantEnabled) == LunaAssistantEntryState.DISABLED
}

/** Luna sessions count as screen time like the Windows Luna app. */
object LunaScreenTime {
    fun identityFor(packageName: String): String = "android:${packageName.trim().lowercase(Locale.ROOT)}"

    fun countsTowardLimit(alwaysAllowed: Boolean, overrideActive: Boolean): Boolean =
        !alwaysAllowed && !overrideActive
}
