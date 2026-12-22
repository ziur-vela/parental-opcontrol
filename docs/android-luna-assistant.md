# Luna Chat as the Android assistant

Parent setup for Parental OpControl on Android 8.0 (API 26) to Android 17 (API 37).

## What the child gets

- Long-press the power button or use the phone's assistant gesture -> the floating Luna Chat window opens over whatever is on screen (text for now; voice comes later).
- Tap Luna's moon face on the timer pill -> Luna Chat opens.
- My OpControl -> **Luna Chat** -> Luna Chat opens.

Luna follows the same rules as Windows: it only opens when the parents turned Luna on for the child and the phone is not locked. When Luna is off, the assistant gesture and the moon face show "Luna is off. Ask your parents to turn it on."

## Parent setup (phone UI)

Do this in the child's Android user profile after Parental OpControl is enrolled and setup is finished.

1. Dashboard > Luna AI > open the child > turn **Luna** on for the child and make sure the family Luna setup test passed.
   - Turn on **Luna as the phone's assistant (Android)** (default off). When it is off, the child's Android devices do not offer Luna as the digital assistant and the phone keeps its normal assistant.
2. On the phone, open Parental OpControl > **For parents** > enter the PIN > **Open setup**.
   - The optional item **Use Luna as the assistant** appears only when Luna is on for the child.
   - Tap **Open digital assistant settings**.
3. Choose **Default digital assistant app** = **Parental OpControl** (shown as Parental OpControl / Luna).
   - Path: Settings > Apps > Default apps > Digital assistant app > Parental OpControl.
4. If the phone offers it, also set the power-button gesture:
   - Settings > System > Gestures > Press & hold power button > **Digital assistant**.
   - Some OEM builds (for example LineageOS-based ones) use Settings > System > Buttons or Settings > System > Gestures instead.

Español (pasos en el teléfono):

1. Panel de padres > Luna AI > abrir al niño > activar **Luna** para el niño y activar **Luna como asistente del teléfono (Android)** (apagado por defecto).
2. En el teléfono: Parental OpControl > **Para padres** > PIN > **Abrir configuración** > **Usar a Luna como asistente** > **Abrir ajustes del asistente digital**.
3. Elige **Aplicación de asistente digital predeterminada** = **Parental OpControl**.
4. Si el teléfono lo permite: Ajustes > Sistema > Gestos > Mantener presionado el botón de encendido > **Asistente digital**.

## Turning the assistant toggle off

When the parent turns **Luna as the phone's assistant (Android)** off (or turns Luna itself off), the app disables its assistant entry components with `DONT_KILL_APP`: the `ACTION_ASSIST` activity and the `LunaVoiceInteractionService` / session / recognition services. The app then no longer appears in the Digital assistant app list. If Parental OpControl was the default assistant, Android's package-change role check removes it from `android.app.role.ASSISTANT` and falls back to the ROM's default assistant if one is configured, otherwise to **None**. The parent may need to pick the assistant again in Settings > Apps > Default apps > Digital assistant app. The pill moon face and My OpControl Luna button still open Luna whenever Luna is enabled for the child.

## Over ADB (for technicians)

Replace `10` with the child's Android user id (`adb shell pm list users`).

```bash
# Check current assistant holders
adb shell dumpsys role | grep -A 6 android.app.role.ASSISTANT

# Grant the assistant role to Parental OpControl
adb shell cmd role add-role-holder --user 10 android.app.role.ASSISTANT net.opcontrol.parental

# Verify the role and the legacy secure settings derived from it
adb shell cmd role get-role-holders --user 10 android.app.role.ASSISTANT 2>/dev/null || true
adb shell settings get secure assistant
adb shell settings get secure voice_interaction_service
adb shell settings get secure assist_gesture_enabled
```

Expected: role holder `net.opcontrol.parental`; `assistant` = `net.opcontrol.parental/net.opcontrol.parental.ui.LunaAssistantActivity` (or the activity/alias chosen by the ROM) and `voice_interaction_service` = `net.opcontrol.parental/net.opcontrol.parental.service.LunaVoiceInteractionService`.

If the role command is unavailable on an older ROM, the legacy keys can be set through the shell, but the role command is preferred because the ROM updates both keys and the power-button behaviour:

```bash
adb shell settings put secure assistant net.opcontrol.parental/.ui.LunaAssistantActivity
adb shell settings put secure voice_interaction_service net.opcontrol.parental/.service.LunaVoiceInteractionService
adb shell settings put secure assist_gesture_enabled 1
```

The app cannot request this role itself: AOSP declares `android.app.role.ASSISTANT` as `requestable="false"`, so the checklist item opens Settings instead.

## Why both an ASSIST activity and a VoiceInteractionService

AOSP `AssistantRoleBehavior` (API 29-37) qualifies an app for the assistant role when it either:

- has an exported activity handling `android.intent.action.ASSIST` with `CATEGORY_DEFAULT`, or
- declares a service with `android.permission.BIND_VOICE_INTERACTION`, action `android.service.voice.VoiceInteractionService` and `android.voice_interaction` metadata containing `sessionService`, `recognitionService` and `supportsAssist="true"`.

Parental OpControl declares both. API 26-28 use the legacy assist picker that queries `ACTION_ASSIST` and `VoiceInteractionService`. The minimal `LunaVoiceInteractionService` + session opens the same Luna floating window so the later voice job can replace the session with speech input/output. The session is not allowed to launch from the keyguard; Luna stays paused while the phone is locked.

## Current limits

- Text only: the mic button is disabled and shows "Voice coming soon".
- Games (Moon Tower and friends) are not ported to Android yet.
- Chat history shows non-hidden chats; rename/hide and child avatars are Windows-only for now.
- Luna sessions count toward daily screen time like Windows; the per-app lists hide the app's own rows.
