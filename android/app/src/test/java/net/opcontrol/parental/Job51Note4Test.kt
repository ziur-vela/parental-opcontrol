// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.AppIdentity
import net.opcontrol.parental.core.LockEngine
import net.opcontrol.parental.core.LockRules
import net.opcontrol.parental.core.LockRuntime
import net.opcontrol.parental.core.TvConnectGate
import net.opcontrol.parental.core.TvConnectPolicy
import net.opcontrol.parental.core.TvCrashGuard
import net.opcontrol.parental.core.TvCrashGuardState
import net.opcontrol.parental.core.TvGuardInput
import net.opcontrol.parental.core.TvMainScreenPolicy
import net.opcontrol.parental.core.TvPermissionPolicy
import net.opcontrol.parental.core.TvPinEvent
import net.opcontrol.parental.core.TvPinSession
import net.opcontrol.parental.core.TvPinVerifyReason
import net.opcontrol.parental.core.TvPinVerifyRequest
import net.opcontrol.parental.core.TvRunningAppPolicy
import net.opcontrol.parental.core.TvSettingsGuard
import net.opcontrol.parental.core.TvTileState
import net.opcontrol.parental.storage.AppDailyUsageDto
import net.opcontrol.parental.storage.AppRuleDto
import net.opcontrol.parental.storage.DeviceStateDto
import net.opcontrol.parental.storage.PinLockoutRules
import net.opcontrol.parental.storage.PinLockoutState
import net.opcontrol.parental.storage.ScheduleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class Job51Note4Test {
    private val now = Instant.parse("2026-12-27T20:00:00Z")
    private val utc = ZoneOffset.UTC

    private class FakeLockout(private val at: Instant) {
        var state = PinLockoutState()
        var registerCount = 0
        var resetCount = 0
        fun check() = PinLockoutRules.check(state, at)
        fun register(): net.opcontrol.parental.storage.LockoutCheck {
            registerCount++
            state = PinLockoutRules.registerFailure(state, at)
            return PinLockoutRules.check(state, at)
        }
        fun reset() {
            resetCount++
            state = PinLockoutRules.reset()
        }
    }

    private fun session(
        pin: String?,
        lockout: FakeLockout,
        events: MutableList<TvPinEvent>
    ): TvPinSession = TvPinSession(
        hasPin = { pin != null },
        checkLockout = { lockout.check() },
        registerFailure = { lockout.register() },
        resetLockout = { lockout.reset() },
        onEvent = { events.add(it) }
    )

    private fun typing(session: TvPinSession, digits: String): List<TvPinVerifyRequest> {
        val requests = ArrayList<TvPinVerifyRequest>()
        for (c in digits) session.append(c.toString())?.let { requests.add(it) }
        return requests
    }

    // Note 4 items 6 and 7: PIN guessing limits and background-safe results.
    @Test
    fun wrong_four_digits_count_once_on_idle_without_a_second_verification() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session("2468", lockout, events)
        val requests = typing(s, "1234")
        assertEquals(1, requests.size)
        assertEquals(TvPinVerifyReason.PREFIX_FOUR, requests[0].reason)
        assertEquals("1234", requests[0].input)
        assertFalse(s.onVerifyResult(requests[0].version, false))
        assertEquals("1234", s.currentInput())
        assertEquals(0, lockout.registerCount)
        assertNull(s.idleSubmit())
        assertEquals(1, lockout.registerCount)
        assertEquals("", s.currentInput())
        assertEquals(1, events.size)
        assertTrue(events[0] is TvPinEvent.Wrong)
        assertNull(s.idleSubmit())
        assertEquals(1, lockout.registerCount)
    }

    @Test
    fun abandoned_entry_counts_once_only_when_four_or_more_digits() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val short = session("2468", lockout, events)
        typing(short, "123")
        assertFalse(short.abandonEntry())
        assertEquals(0, lockout.registerCount)
        assertEquals("", short.currentInput())
        assertFalse(short.abandonEntry())

        val long = session("2468", lockout, events)
        typing(long, "1234")
        assertTrue(long.abandonEntry())
        assertEquals(1, lockout.registerCount)
        assertTrue(events.single() is TvPinEvent.Wrong)
        assertFalse(long.abandonEntry())
        assertEquals(1, lockout.registerCount)
    }

    @Test
    fun longer_pins_verify_at_four_and_then_only_on_idle_or_submit() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session("246810", lockout, events)
        val requests = ArrayList<TvPinVerifyRequest>()
        typing(s, "2468").forEach { requests.add(it) }
        assertEquals(1, requests.size)
        assertEquals(TvPinVerifyReason.PREFIX_FOUR, requests[0].reason)
        assertFalse(s.onVerifyResult(requests[0].version, false))
        assertEquals(0, lockout.registerCount)
        // More digits do not verify one by one.
        assertEquals(0, typing(s, "10").size)
        val submit = s.idleSubmit()
        assertNotNull(submit)
        assertEquals("246810", submit?.input)
        assertEquals(TvPinVerifyReason.SUBMIT, submit?.reason)
        assertTrue(s.onVerifyResult(submit!!.version, true))
        assertTrue(events.last() == TvPinEvent.Verified)
        assertEquals(1, lockout.resetCount)
        assertEquals("", s.currentInput())
        assertEquals(0, lockout.registerCount)
    }

    @Test
    fun twelve_digits_give_at_most_two_verifications_not_nine_free_guesses() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session("123456789012", lockout, events)
        val requests = ArrayList<TvPinVerifyRequest>()
        for (digit in "123456789012") {
            s.append(digit.toString())?.let { requests.add(it) }
        }
        assertEquals(2, requests.size)
        assertEquals(TvPinVerifyReason.PREFIX_FOUR, requests[0].reason)
        assertEquals(TvPinVerifyReason.SUBMIT, requests[1].reason)
        assertEquals("123456789012", requests[1].input)
        assertTrue(s.onVerifyResult(requests[1].version, true))
        assertTrue(events.last() == TvPinEvent.Verified)
    }

    @Test
    fun stale_results_for_a_changed_input_are_ignored() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session("246810", lockout, events)
        val first = typing(s, "2468").single()
        assertNull(s.append("1"))
        // Old four-digit result arrives after the input changed: ignore both success and failure.
        assertFalse(s.onVerifyResult(first.version, true))
        assertFalse(s.onVerifyResult(first.version, false))
        assertTrue(events.isEmpty())
        assertEquals("24681", s.currentInput())
        val submit = s.idleSubmit()
        assertNotNull(submit)
        assertEquals("24681", submit?.input)
        assertFalse(s.onVerifyResult(submit!!.version, false))
        assertEquals(1, lockout.registerCount)
        assertEquals("", s.currentInput())
    }

    @Test
    fun five_failed_entries_trigger_the_existing_lockout_and_show_too_many() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session("9999", lockout, events)
        repeat(5) {
            val request = typing(s, "1234").single()
            assertFalse(s.onVerifyResult(request.version, false))
            assertNull(s.idleSubmit())
        }
        assertEquals(5, lockout.registerCount)
        assertTrue(events.last() is TvPinEvent.TooMany)
        assertEquals(60, (events.last() as TvPinEvent.TooMany).remainingSeconds)
        assertNull(s.append("1"))
        assertTrue(events.last() is TvPinEvent.TooMany)
        assertEquals("", s.currentInput())
    }

    @Test
    fun no_pin_refuses_without_verifying() {
        val lockout = FakeLockout(now)
        val events = ArrayList<TvPinEvent>()
        val s = session(null, lockout, events)
        assertNull(s.append("1"))
        assertEquals(listOf<TvPinEvent>(TvPinEvent.NoPin), events)
        assertEquals("", s.currentInput())
        assertNull(s.idleSubmit())
        assertFalse(s.abandonEntry())
        assertEquals(0, lockout.registerCount)
    }

    @Test
    fun pin_wheel_abandon_wiring_is_in_the_activity_and_lock_overlay() {
        val dir = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        fun source(rel: String) = File(dir, "java/net/opcontrol/parental/$rel").readText()
        val pin = source("tv/TvPinView.kt")
        assertTrue(pin.contains("Executors.newSingleThreadExecutor()"))
        assertTrue(pin.contains("verifyExecutor.execute"))
        assertTrue(pin.contains("TvPinSession"))
        assertTrue(pin.contains("fun abandonEntry()"))
        assertTrue(pin.contains("session.abandonEntry()"))
        val activity = source("tv/TvPinActivity.kt")
        assertTrue(activity.contains("pinView?.abandonEntry()"))
        val lock = source("tv/TvLockScreenView.kt")
        assertTrue(lock.contains("pinView.abandonEntry()"))
    }

    // Note 4 item 14: phone behavior is unchanged.
    @Test
    fun pin_lockout_rules_match_the_original_phone_limits() {
        var state = PinLockoutState()
        assertEquals(5, PinLockoutRules.check(state, now).attemptsRemaining)
        state = PinLockoutRules.registerFailure(state, now)
        assertEquals(4, PinLockoutRules.check(state, now).attemptsRemaining)
        state = PinLockoutRules.registerFailure(state, now)
        state = PinLockoutRules.registerFailure(state, now)
        state = PinLockoutRules.registerFailure(state, now)
        assertFalse(PinLockoutRules.check(state, now).lockedOut)
        state = PinLockoutRules.registerFailure(state, now)
        val locked = PinLockoutRules.check(state, now)
        assertTrue(locked.lockedOut)
        assertEquals(60, locked.remainingSeconds)
        assertEquals(0, locked.attemptsRemaining)
        assertTrue(PinLockoutRules.check(state, now.plusSeconds(59)).lockedOut)
        assertEquals(1, PinLockoutRules.check(state, now.plusSeconds(59)).remainingSeconds)
        val after = PinLockoutRules.check(state, now.plusSeconds(60))
        assertFalse(after.lockedOut)
        assertEquals(5, after.attemptsRemaining)
        // A failure registered during the lockout keeps the existing lockout (old behavior).
        val during = PinLockoutRules.registerFailure(state, now.plusSeconds(10))
        assertTrue(PinLockoutRules.check(during, now.plusSeconds(10)).lockedOut)
        assertEquals(1, during.failedAttempts)
        val reset = PinLockoutRules.reset()
        assertEquals(0, reset.failedAttempts)
        assertNull(reset.lockoutUntil)
    }

    private fun baseState(
        deviceLockActive: Boolean = false,
        deviceLockUntilUtc: String? = null,
        deviceLockKind: String? = null,
        deviceLockSuspendedUntilUtc: String? = null,
        devicePinUnlockStartUtc: String? = null,
        devicePinUnlockUntilUtc: String? = null,
        devicePinBonusStartUtc: String? = null,
        devicePinBonusUntilUtc: String? = null,
        devicePinBonusMinutes: Int? = null,
        unlockStartUtc: String? = null,
        unlockUntilUtc: String? = null,
        bonusStartUtc: String? = null,
        bonusUntilUtc: String? = null,
        bonusMinutes: Int? = null,
        manualLock: Boolean = false,
        schedules: List<ScheduleDto> = emptyList(),
        childName: String = "Sam"
    ) = DeviceStateDto(
        childId = "c1",
        childName = childName,
        parentDisplayName = "Dad",
        manualLock = manualLock,
        unlockStartUtc = unlockStartUtc,
        unlockUntilUtc = unlockUntilUtc,
        bonusStartUtc = bonusStartUtc,
        bonusUntilUtc = bonusUntilUtc,
        bonusMinutes = bonusMinutes,
        schedules = schedules,
        deviceLockActive = deviceLockActive,
        deviceLockUntilUtc = deviceLockUntilUtc,
        deviceLockKind = deviceLockKind,
        deviceLockSuspendedUntilUtc = deviceLockSuspendedUntilUtc,
        devicePinUnlockStartUtc = devicePinUnlockStartUtc,
        devicePinUnlockUntilUtc = devicePinUnlockUntilUtc,
        devicePinBonusStartUtc = devicePinBonusStartUtc,
        devicePinBonusUntilUtc = devicePinBonusUntilUtc,
        devicePinBonusMinutes = devicePinBonusMinutes,
        serverUtc = now.toString()
    )

    @Test
    fun lock_runtime_device_lock_overrides_are_identical_to_phone_behavior() {
        val deviceLock = baseState(
            deviceLockActive = true,
            deviceLockUntilUtc = now.plusSeconds(7200).toString(),
            deviceLockKind = "focus"
        )
        val runtime = LockRuntime({ now }, { utc })
        runtime.initialize(deviceLock)
        assertTrue(runtime.compute(now)?.isLocked == true)

        val unlocked = runtime.applyLocalOverride("unlock-until-next", null, now)
        assertNotNull(unlocked)
        assertFalse(unlocked!!.deviceLockActive)
        assertNull(unlocked.deviceLockUntilUtc)
        assertNull(unlocked.deviceLockKind)
        assertNull(unlocked.deviceLockSuspendedUntilUtc)
        assertNull(unlocked.devicePinUnlockUntilUtc)
        assertFalse(runtime.compute(now)?.isLocked == true)

        val suspendedLock = deviceLock.copy(deviceLockSuspendedUntilUtc = now.plusSeconds(600).toString())
        val runtime2 = LockRuntime({ now }, { utc })
        runtime2.initialize(suspendedLock)
        val bonus = runtime2.applyLocalOverride("bonus", 15, now)
        assertNotNull(bonus)
        assertTrue(bonus!!.deviceLockActive)
        // Existing suspension is extended from its current end (now + 600s + 900s).
        assertEquals(now.plusSeconds(1500).toString(), bonus.deviceLockSuspendedUntilUtc)
        assertEquals("focus", bonus.deviceLockKind)
        assertFalse(runtime2.compute(now)?.isLocked == true)

        val runtime3 = LockRuntime({ now }, { utc })
        runtime3.initialize(baseState(deviceLockActive = true, deviceLockUntilUtc = now.plusSeconds(7200).toString()))
        val bonusFresh = runtime3.applyLocalOverride("bonus", 30, now)
        assertEquals(now.plusSeconds(1800).toString(), bonusFresh?.deviceLockSuspendedUntilUtc)
    }

    @Test
    fun lock_runtime_pin_overrides_are_identical_to_phone_behavior() {
        val schedule = ScheduleDto("s1", "Bedtime", 0x7F, 19 * 60, 22 * 60, true)
        val plain = baseState(schedules = listOf(schedule), bonusStartUtc = now.toString(), bonusUntilUtc = now.plusSeconds(600).toString(), bonusMinutes = 10)
        val runtime = LockRuntime({ now }, { utc })
        runtime.initialize(plain)
        val expectedUntil = LockRules.nextLockCycleUtc(listOf(schedule), utc, now, null)
        val unlocked = runtime.applyLocalOverride("unlock-until-next", null, now)
        assertEquals(now.toString(), unlocked?.devicePinUnlockStartUtc)
        assertEquals(expectedUntil.toString(), unlocked?.devicePinUnlockUntilUtc)
        assertNull(unlocked?.devicePinBonusStartUtc)
        assertNull(unlocked?.devicePinBonusUntilUtc)
        assertNull(unlocked?.devicePinBonusMinutes)
        assertFalse(runtime.compute(now)?.isLocked == true)

        val runtime2 = LockRuntime({ now }, { utc })
        runtime2.initialize(
            baseState(
                devicePinUnlockStartUtc = now.toString(),
                devicePinUnlockUntilUtc = expectedUntil.toString(),
                devicePinBonusStartUtc = now.toString(),
                devicePinBonusUntilUtc = now.plusSeconds(600).toString(),
                devicePinBonusMinutes = 10
            )
        )
        val (expectedStart, expectedEnd) = LockEngine.extendBonus(now, now.plusSeconds(600), now, 15)
        val bonus = runtime2.applyLocalOverride("bonus", 15, now)
        assertEquals(expectedStart.toString(), bonus?.devicePinBonusStartUtc)
        assertEquals(expectedEnd.toString(), bonus?.devicePinBonusUntilUtc)
        assertEquals(15, bonus?.devicePinBonusMinutes)
        assertNull(bonus?.devicePinUnlockStartUtc)
        assertNull(bonus?.devicePinUnlockUntilUtc)
    }

    @Test
    fun local_lock_now_survives_same_server_sync_and_drops_on_newer_lock_or_unlock_or_parent_unlock() {
        val base = baseState()
        val runtime = LockRuntime({ now }, { utc })
        runtime.initialize(base)
        runtime.applyLocalOverride("lock-now", null, now)
        val signature = runtime.localLockNowSignature()
        assertNotNull(signature)
        assertEquals(true, runtime.deviceState()?.deviceLockActive)
        assertTrue(runtime.compute(now)?.isLocked == true)

        // Server sync with unchanged lock fields and a changed unrelated field keeps the record.
        val sameLockFields = base.copy(childName = "Changed")
        runtime.applyServerState(sameLockFields)
        assertEquals("Changed", runtime.deviceState()?.childName)
        assertEquals(true, runtime.deviceState()?.deviceLockActive)
        assertTrue(runtime.compute(now)?.isLocked == true)
        assertEquals(signature, runtime.localLockNowSignature())

        // A newer server unlock (changed lock fields) wins and drops the local record.
        val serverUnlock = base.copy(
            unlockStartUtc = now.toString(),
            unlockUntilUtc = now.plusSeconds(3600).toString()
        )
        runtime.applyServerState(serverUnlock)
        assertNull(runtime.localLockNowSignature())
        assertEquals(serverUnlock, runtime.deviceState())
        assertFalse(runtime.compute(now)?.isLocked == true)

        // A newer server lock also drops the record and is accepted.
        val runtimeServerLock = LockRuntime({ now }, { utc })
        runtimeServerLock.initialize(base)
        runtimeServerLock.applyLocalOverride("lock-now", null, now)
        val serverLock = base.copy(manualLock = true, baseManualLock = true)
        runtimeServerLock.applyServerState(serverLock)
        assertNull(runtimeServerLock.localLockNowSignature())
        assertTrue(runtimeServerLock.compute(now)?.isLocked == true)

        // Parent unlocks here (unlock until next or bonus) clear the local record.
        val runtimeUnlock = LockRuntime({ now }, { utc })
        runtimeUnlock.initialize(base)
        runtimeUnlock.applyLocalOverride("lock-now", null, now)
        runtimeUnlock.applyLocalOverride("unlock-until-next", null, now)
        assertNull(runtimeUnlock.localLockNowSignature())
        assertFalse(runtimeUnlock.compute(now)?.isLocked == true)

        val runtimeBonus = LockRuntime({ now }, { utc })
        runtimeBonus.initialize(base)
        runtimeBonus.applyLocalOverride("lock-now", null, now)
        runtimeBonus.applyLocalOverride("bonus", 15, now)
        assertNull(runtimeBonus.localLockNowSignature())
        assertFalse(runtimeBonus.compute(now)?.isLocked == true)

        // Process restart: the stored signature restores the local record.
        val restarted = LockRuntime({ now }, { utc })
        restarted.initialize(base)
        restarted.restoreLocalLockNow(signature)
        assertTrue(restarted.compute(now)?.isLocked == true)
        restarted.applyServerState(sameLockFields)
        assertTrue(restarted.compute(now)?.isLocked == true)
        restarted.applyServerState(serverUnlock)
        assertNull(restarted.localLockNowSignature())
        assertFalse(restarted.compute(now)?.isLocked == true)
    }

    // Note 4 item 5: running apps on TV.
    @Test
    fun running_app_policy_blocks_rules_limits_and_schedules_but_never_system_screens() {
        val pkg = "com.example.app"
        val identity = AppIdentity.forPackage(pkg)
        val schedule = ScheduleDto("s1", "Homework", 0x7F, 19 * 60, 22 * 60, true)
        val blockedState = baseState(
            schedules = listOf(schedule),
            childName = "Sam"
        ).copy(
            appRules = listOf(AppRuleDto("r1", identity, "App", null, isBlocked = true, mode = 0)),
            appUsage = emptyList()
        )
        val blocked = TvRunningAppPolicy.evaluate(blockedState, pkg, now, utc, "net.opcontrol.parental")
        assertTrue(blocked.blocked)
        assertEquals(TvTileState.BLOCKED, blocked.tile?.state)

        val limitState = blockedState.copy(
            appRules = emptyList(),
            appUsage = listOf(AppDailyUsageDto(identity, usedTodaySeconds = 1800, limitMinutes = 30))
        )
        val usedUp = TvRunningAppPolicy.evaluate(limitState, pkg, now, utc, "net.opcontrol.parental")
        assertTrue(usedUp.blocked)
        assertEquals(TvTileState.USED_UP, usedUp.tile?.state)

        val scheduleState = blockedState.copy(
            appRules = listOf(AppRuleDto("r2", identity, "App", null, isBlocked = true, mode = 1, scheduleId = "s1"))
        )
        val scheduled = TvRunningAppPolicy.evaluate(scheduleState, pkg, now, utc, "net.opcontrol.parental")
        assertTrue(scheduled.blocked)
        assertEquals(TvTileState.SCHEDULED, scheduled.tile?.state)
        assertEquals("Homework", scheduled.scheduleName)

        val freeState = blockedState.copy(appRules = emptyList())
        assertFalse(TvRunningAppPolicy.evaluate(freeState, pkg, now, utc, "net.opcontrol.parental").blocked)

        // Never blocked: our app, system UI, keyboards, permission dialogs, Google sign-in/cast.
        val rulesForAll = listOf(
            "net.opcontrol.parental", "com.android.systemui", "com.example.ime",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.google.android.gms", "com.google.android.gms.auth", "com.google.android.gsf",
            "com.google.android.apps.mediashell", "com.google.android.apps.cast", "com.google.android.backdrop"
        )
        val allBlocked = baseState().copy(
            appRules = rulesForAll.mapIndexed { index, pkgName ->
                AppRuleDto("r$index", AppIdentity.forPackage(pkgName), pkgName, null, isBlocked = true, mode = 0)
            }
        )
        for (allowed in rulesForAll) {
            val result = TvRunningAppPolicy.evaluate(
                allBlocked, allowed, now, utc, "net.opcontrol.parental", setOf("com.example.ime")
            )
            assertFalse("$allowed must never be blocked", result.blocked)
        }
    }

    @Test
    fun settings_guard_only_acts_while_our_screen_is_the_chosen_main_screen() {
        val base = TvGuardInput(
            packageName = "com.android.tv.settings",
            ourPackage = "net.opcontrol.parental",
            tvMode = true,
            enrolled = true,
            crashGuardActive = false,
            mainScreenActive = false,
            settingsPermitUntilMs = 0L,
            nowMs = now.toEpochMilli(),
            homeLauncherPackages = setOf("com.google.android.tvlauncher")
        )
        for (pkg in listOf("com.android.tv.settings", "com.android.packageinstaller", "com.android.vending", "com.google.android.tvlauncher")) {
            assertFalse(decide(base, pkg).closeAndShowHome)
            assertTrue(decide(base.copy(mainScreenActive = true), pkg).closeAndShowHome)
        }
        assertEquals("not-main-screen", decide(base, "com.android.tv.settings").reason)
        // Crash guard tripped still wins over main screen active.
        assertFalse(decide(base.copy(mainScreenActive = true, crashGuardActive = true), "com.android.vending").closeAndShowHome)
    }

    private fun decide(base: TvGuardInput, pkg: String) = TvSettingsGuard.decide(base.copy(packageName = pkg))

    // Note 4 items 1, 2, 3, 4, 8, 9, 11, 13: pure policies plus targeted structural checks.
    @Test
    fun crash_guard_reset_and_main_screen_policy() {
        var state = TvCrashGuardState()
        state = TvCrashGuard.record(state, 1_000L)
        state = TvCrashGuard.record(state, 2_000L)
        assertTrue(TvMainScreenPolicy.shouldEnable(true, true, true, false))
        state = TvCrashGuard.record(state, 3_000L)
        assertTrue(state.tripped)
        assertFalse(TvMainScreenPolicy.shouldEnable(true, true, true, true))
        val reset = TvCrashGuard.reset()
        assertFalse(reset.tripped)
        assertTrue(TvMainScreenPolicy.shouldEnable(true, true, true, reset.tripped))
        assertFalse(TvMainScreenPolicy.shouldEnable(false, true, true, false))
        assertFalse(TvMainScreenPolicy.shouldEnable(true, false, true, false))
        assertFalse(TvMainScreenPolicy.shouldEnable(true, true, false, false))
    }

    @Test
    fun connect_gate_and_vpn_permission_policies() {
        assertEquals(TvConnectGate.PROCEED, TvConnectPolicy.gate(enrolled = false, hasPin = false))
        assertEquals(TvConnectGate.PROCEED, TvConnectPolicy.gate(enrolled = false, hasPin = true))
        assertEquals(TvConnectGate.REFUSE_NO_PIN, TvConnectPolicy.gate(enrolled = true, hasPin = false))
        assertEquals(TvConnectGate.ASK_PIN, TvConnectPolicy.gate(enrolled = true, hasPin = true))

        assertTrue(TvPermissionPolicy.vpnRunning(consent = true, active = true))
        assertFalse(TvPermissionPolicy.vpnRunning(consent = true, active = false))
        assertFalse(TvPermissionPolicy.vpnRunning(consent = false, active = true))
        assertFalse(TvPermissionPolicy.vpnRunning(consent = false, active = false))
    }

    @Test
    fun note4_wiring_checks_for_android_only_parts() {
        val dir = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        fun source(rel: String) = File(dir, "java/net/opcontrol/parental/$rel").readText()
        // 1. MainActivity calls super first.
        val main = source("MainActivity.kt")
        val createBlock = main.substringAfter("override fun onCreate").substringBefore("override fun onStart")
        assertTrue(createBlock.indexOf("super.onCreate(savedInstanceState)") >= 0)
        assertTrue(createBlock.indexOf("super.onCreate(savedInstanceState)") < createBlock.indexOf("TvMode.isTv"))
        // 2. Lifecycle safety guards exist.
        assertTrue(source("tv/TvHomeActivity.kt").contains("uiReady"))
        assertTrue(source("tv/TvHomeActivity.kt").contains("private var root: FrameLayout?"))
        assertTrue(source("tv/TvParentActivity.kt").contains("protected var aborted = false"))
        for (file in listOf("tv/TvSettingsActivity.kt", "tv/TvEditActivity.kt", "tv/TvLookActivity.kt")) {
            assertTrue("$file must stop after base abort", source(file).contains("if (aborted) return"))
        }
        assertTrue(source("tv/TvPinActivity.kt").contains("uiReady"))
        assertTrue(source("tv/TvConnectActivity.kt").contains("uiReady"))
        // 3. Crash guard commit, pending alert outside crash handler, order, newer handler safe.
        val store = source("tv/TvStore.kt")
        val crashStore = store.substringAfter("class TvCrashGuardStore").substringBefore("object TvCrashAlerts")
        assertTrue(crashStore.contains(".commit()"))
        assertFalse(crashStore.contains(".apply()"))
        assertTrue(store.contains("fun takePendingAlert()"))
        assertTrue(store.contains("TvCrashAlerts"))
        assertTrue(store.contains("AppRepository.enqueueTamper("))
        val home = source("tv/TvHomeActivity.kt")
        assertTrue(home.indexOf("installCrashGuard()") < home.indexOf("AppRepository.init(applicationContext)"))
        val guardBlock = home.substringAfter("private fun installCrashGuard()").substringBefore("private fun restoreCrashGuard()")
        assertFalse(guardBlock.contains("enqueueTamper"))
        assertFalse(guardBlock.contains("DeviceSyncManager"))
        assertTrue(home.contains("Thread.getDefaultUncaughtExceptionHandler() === installed"))
        assertTrue(source("service/BootReceiver.kt").contains("TvCrashAlerts.sendIfPending(app)"))
        assertTrue(source("service/ConnectionService.kt").contains("TvCrashAlerts.sendIfPending(applicationContext)"))
        assertTrue(source("service/LockAccessibilityService.kt").contains("TvCrashAlerts.sendIfPending(applicationContext)"))
        // 4. Parent choosing again resets the guard.
        assertTrue(store.contains("fun enableFromParent(context: Context): Boolean"))
        assertTrue(source("tv/TvSettingsActivity.kt").contains("TvMainScreen.enableFromParent(applicationContext)"))
        // 5. Running app block + event + no Force stop automation on TV branch.
        val service = source("service/LockAccessibilityService.kt")
        assertTrue(service.contains("TvRunningAppPolicy.evaluate("))
        assertTrue(service.contains("TvLockContentFactory.forBlockedApp(this, state, pkg, label, tile, now)"))
        assertTrue(service.contains("AppRepository.appendBlockEvent("))
        assertTrue(service.contains("tvBlockedEventKey"))
        assertTrue(service.contains("setOnBackAtLocked(onBack)"))
        // 8. Leanback launch intent first.
        assertTrue(store.indexOf("getLeanbackLaunchIntentForPackage(packageName)") < store.indexOf("getLaunchIntentForPackage(packageName)"))
        val settings = source("tv/TvSettingsActivity.kt")
        assertTrue(settings.contains("getLeanbackLaunchIntentForPackage(pkg)"))
        assertTrue(settings.indexOf("getLeanbackLaunchIntentForPackage(pkg)") < settings.indexOf("getLaunchIntentForPackage(pkg)"))
        // 9. Direct boot removed.
        val boot = source("service/BootReceiver.kt")
        assertFalse(boot.contains("LOCKED_BOOT_COMPLETED"))
        assertFalse(File(dir, "AndroidManifest.xml").readText().contains("directBootAware"))
        // 10. mainScreenActive wired into guard input.
        assertTrue(service.contains("mainScreenActive = mainScreenActive"))
        val guardInput = service.substringAfter("private fun tvGuardInput").substringBefore("private fun updateTvOverlay")
        assertTrue(guardInput.contains("config.mainScreenChosen && TvMainScreen.isEnabled(app)"))
        // 11. Connect PIN gate wired.
        val connect = source("tv/TvConnectActivity.kt")
        assertTrue(connect.contains("TvConnectPolicy.gate(AppRepository.isEnrolled()"))
        assertTrue(connect.indexOf("TvConnectPolicy.gate") < connect.indexOf("buildUi(pendingServer, pendingCode)"))
        assertTrue(connect.contains("showNoPinRefusal()"))
        // 12. Local lock-now persisted.
        assertTrue(source("storage/AppRepository.kt").contains("persistLocalLockNow()"))
        assertTrue(source("storage/AppRepository.kt").contains("restoreLocalLockNow("))
        // 13. VPN row uses both consent and active.
        assertTrue(settings.contains("TvPermissionPolicy.vpnRunning(status.vpnConsent, AppRepository.vpnActive.value)"))
        assertTrue(settings.contains("R.string.tv_this_tv_perm_not_running"))
    }
}
