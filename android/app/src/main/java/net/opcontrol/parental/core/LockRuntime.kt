// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.AppDailyUsageDto
import net.opcontrol.parental.storage.DailyLimitDto
import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Port of PolicyRules helpers used on the device for always-allowed apps. */
object PolicyRules {
    fun isAppAlwaysAllowed(state: DeviceStateDto?, identity: String): Boolean {
        val normalized = identity.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        return state?.appRules.orEmpty().any { rule ->
            rule.alwaysAllowed == true && matchesApp(rule.appIdentity, normalized)
        }
    }

    fun matchesApp(ruleIdentity: String?, identity: String): Boolean {
        val rule = ruleIdentity?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (rule.startsWith("path:")) return false
        return identity.trim().equals(rule, ignoreCase = true)
    }
}

/**
 * Local port of the Windows LockRuntime: merges local active usage into the server
 * state, applies local overrides immediately, and evaluates the shared lock engine.
 */
class LockRuntime(
    private val nowProvider: () -> Instant = { Instant.now() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private var state: DeviceStateDto? = null
    private var serverUsedSeconds: Int = 0
    private var localActiveSeconds: Int = 0
    private val appliedUsageIds = HashSet<String>()
    private val localAppSeconds = LinkedHashMap<String, LocalAppUsage>()
    private var localLockNow: LocalLockNow? = null

    private data class LocalLockNow(val signatureAtApply: String)

    @Synchronized
    fun initialize(state: DeviceStateDto) {
        this.state = state
        serverUsedSeconds = state.dailyLimit?.usedTodaySeconds ?: 0
        localActiveSeconds = 0
        appliedUsageIds.clear()
        localAppSeconds.clear()
        localLockNow = null
    }

    @Synchronized
    fun applyServerState(state: DeviceStateDto) {
        val previous = this.state?.dailyLimit
        val next = state.dailyLimit
        val sameDay = previous != null && next != null && previous.dayStartUtc == next.dayStartUtc
        val localUsed = serverUsedSeconds + localActiveSeconds
        val serverUsed = next?.usedTodaySeconds ?: 0
        localActiveSeconds = if (sameDay) (localUsed - serverUsed).coerceAtLeast(0) else 0
        serverUsedSeconds = serverUsed
        if (!sameDay) appliedUsageIds.clear()
        val record = localLockNow
        this.state = if (record != null) {
            if (lockSignature(state) == record.signatureAtApply) {
                applyLocalLockFields(state)
            } else {
                // The server sent a newer lock or unlock: it wins over the local record.
                localLockNow = null
                state
            }
        } else {
            state
        }
        localAppSeconds.clear()
    }

    @Synchronized
    fun localLockNowSignature(): String? = localLockNow?.signatureAtApply

    /** Restores the small local lock-now record after a process restart. */
    @Synchronized
    fun restoreLocalLockNow(signature: String?) {
        val current = state ?: return
        if (signature.isNullOrBlank()) {
            localLockNow = null
            return
        }
        localLockNow = LocalLockNow(signature)
        if (lockSignature(current) == signature) state = applyLocalLockFields(current)
    }

    private fun lockSignature(s: DeviceStateDto): String = listOf(
        s.manualLock, s.baseManualLock,
        s.unlockStartUtc, s.unlockUntilUtc, s.bonusStartUtc, s.bonusUntilUtc, s.bonusMinutes,
        s.deviceLockActive, s.deviceLockUntilUtc, s.deviceLockKind, s.deviceLockSuspendedUntilUtc,
        s.devicePinUnlockStartUtc, s.devicePinUnlockUntilUtc,
        s.devicePinBonusStartUtc, s.devicePinBonusUntilUtc, s.devicePinBonusMinutes
    ).joinToString("|")

    private fun applyLocalLockFields(s: DeviceStateDto): DeviceStateDto = s.copy(
        unlockStartUtc = null,
        unlockUntilUtc = null,
        bonusStartUtc = null,
        bonusUntilUtc = null,
        devicePinUnlockStartUtc = null,
        devicePinUnlockUntilUtc = null,
        devicePinBonusStartUtc = null,
        devicePinBonusUntilUtc = null,
        devicePinBonusMinutes = null,
        deviceLockActive = true,
        deviceLockUntilUtc = null,
        deviceLockKind = null,
        deviceLockSuspendedUntilUtc = null
    )

    @Synchronized
    fun deviceState(): DeviceStateDto? = state

    @Synchronized
    fun clear() {
        state = null
        serverUsedSeconds = 0
        localActiveSeconds = 0
        appliedUsageIds.clear()
        localAppSeconds.clear()
        localLockNow = null
    }

    @Synchronized
    fun applyLocalOverride(option: String, minutes: Int?, nowUtc: Instant = nowProvider()): DeviceStateDto? {
        val current = state ?: return null
        val lockUntil = TimeUtils.parseServerInstant(current.deviceLockUntilUtc)
        val deviceLockRecordActive = current.deviceLockActive &&
            (lockUntil == null || lockUntil.isAfter(nowUtc))
        val updated = if (deviceLockRecordActive) {
            when (option) {
                "lock-now" -> {
                    localLockNow = LocalLockNow(lockSignature(current))
                    applyLocalLockFields(current)
                }
                "unlock-until-next" -> {
                    localLockNow = null
                    current.copy(
                    deviceLockActive = false,
                    deviceLockUntilUtc = null,
                        deviceLockKind = null,
                        deviceLockSuspendedUntilUtc = null
                    )
                }
                "bonus" -> {
                    localLockNow = null
                    val bonusMinutes = (minutes ?: 15).coerceIn(1, 1440)
                    val existing = TimeUtils.parseServerInstant(current.deviceLockSuspendedUntilUtc)
                        ?.takeIf { it.isAfter(nowUtc) }
                    val from = existing ?: nowUtc
                    current.copy(
                        deviceLockSuspendedUntilUtc = from.plusSeconds(bonusMinutes * 60L).toString()
                    )
                }
                else -> return current
            }
        } else {
            when (option) {
                "lock-now" -> {
                    localLockNow = LocalLockNow(lockSignature(current))
                    applyLocalLockFields(current)
                }
                "unlock-until-next" -> {
                    localLockNow = null
                    val until = LockRules.nextLockCycleUtc(
                        current.schedules.orEmpty(), zoneProvider(), nowUtc, current.dailyLimit
                    )
                    current.copy(
                        devicePinUnlockStartUtc = nowUtc.toString(),
                        devicePinUnlockUntilUtc = until.toString(),
                        devicePinBonusStartUtc = null,
                        devicePinBonusUntilUtc = null,
                        devicePinBonusMinutes = null
                    )
                }
                "bonus" -> {
                    localLockNow = null
                    val bonusMinutes = (minutes ?: 15).coerceIn(1, 1440)
                    val (start, end) = LockEngine.extendBonus(
                        TimeUtils.parseServerInstant(current.devicePinBonusStartUtc),
                        TimeUtils.parseServerInstant(current.devicePinBonusUntilUtc),
                        nowUtc,
                        bonusMinutes
                    )
                    current.copy(
                        devicePinUnlockStartUtc = null,
                        devicePinUnlockUntilUtc = null,
                        devicePinBonusStartUtc = start.toString(),
                        devicePinBonusUntilUtc = end.toString(),
                        devicePinBonusMinutes = bonusMinutes
                    )
                }
                else -> return current
            }
        }
        state = updated
        return updated
    }

    /** Gives one app time until [untilUtc], keeping a longer time it already had. */
    @Synchronized
    fun applyLocalAppBonus(identity: String, untilUtc: Instant, minutes: Int): DeviceStateDto? {
        val current = state ?: return null
        val others = ArrayList<net.opcontrol.parental.storage.ItemBonusDto>()
        var until = untilUtc
        for (bonus in current.itemBonuses.orEmpty()) {
            val same = bonus.ruleType.equals("app", ignoreCase = true) && bonus.identity.equals(identity, ignoreCase = true)
            if (!same) others.add(bonus)
            else TimeUtils.parseServerInstant(bonus.untilUtc)?.let { if (it.isAfter(until)) until = it }
        }
        others.add(net.opcontrol.parental.storage.ItemBonusDto("app", identity, until.toString(), minutes))
        val updated = current.copy(itemBonuses = others)
        state = updated
        return updated
    }

    @Synchronized
    fun addLocalUsage(
        id: String,
        identity: String,
        seconds: Int,
        alwaysAllowed: Boolean,
        countsTowardLimit: Boolean,
        displayName: String? = null
    ) {
        if (seconds <= 0) return
        if (id.isNotEmpty() && !appliedUsageIds.add(id)) return
        if (countsTowardLimit) localActiveSeconds += seconds
        if (identity.isNotBlank()) {
            val key = identity.trim().lowercase(Locale.ROOT)
            val existing = localAppSeconds[key]
            localAppSeconds[key] = LocalAppUsage(
                identity = existing?.identity ?: identity,
                displayName = existing?.displayName?.takeIf { it.isNotBlank() } ?: displayName?.trim().orEmpty(),
                seconds = (existing?.seconds ?: 0) + seconds
            )
        } else if (alwaysAllowed) {
            // no-op: only keeps parity with the Windows runtime shape
        }
    }

    data class LocalAppUsage(val identity: String, val displayName: String, val seconds: Int)

    @Synchronized
    fun adjustedState(nowUtc: Instant = nowProvider()): DeviceStateDto? {
        if (state == null) return null
        return adjustedStateLocked(nowUtc)
    }

    @Synchronized
    fun compute(nowUtc: Instant = nowProvider()): LockEngineResult? {
        val current = state ?: return null
        val adjusted = adjustedStateLocked(nowUtc)
        return LockEngine.evaluate(
            LockEngineInput(
                adjusted.baseManualLock ?: (adjusted.manualLock == true),
                TimeUtils.parseServerInstant(adjusted.unlockStartUtc),
                TimeUtils.parseServerInstant(adjusted.unlockUntilUtc),
                TimeUtils.parseServerInstant(adjusted.bonusStartUtc),
                TimeUtils.parseServerInstant(adjusted.bonusUntilUtc),
                adjusted.bonusMinutes,
                adjusted.schedules.orEmpty(),
                adjusted.dailyLimit,
                nowUtc,
                zoneProvider(),
                deviceLockActive = adjusted.deviceLockActive,
                deviceLockUntilUtc = TimeUtils.parseServerInstant(adjusted.deviceLockUntilUtc),
                deviceLockSuspendedUntilUtc = TimeUtils.parseServerInstant(adjusted.deviceLockSuspendedUntilUtc),
                devicePinUnlockStartUtc = TimeUtils.parseServerInstant(adjusted.devicePinUnlockStartUtc),
                devicePinUnlockUntilUtc = TimeUtils.parseServerInstant(adjusted.devicePinUnlockUntilUtc),
                devicePinBonusStartUtc = TimeUtils.parseServerInstant(adjusted.devicePinBonusStartUtc),
                devicePinBonusUntilUtc = TimeUtils.parseServerInstant(adjusted.devicePinBonusUntilUtc),
                devicePinBonusMinutes = adjusted.devicePinBonusMinutes
            )
        )
    }

    private fun adjustedStateLocked(nowUtc: Instant): DeviceStateDto {
        val original = state!!
        var baseState = original
        var daily: DailyLimitDto? = original.dailyLimit
        while (daily != null) {
            val dayEnd = TimeUtils.parseServerInstant(daily.dayEndUtc) ?: break
            if (nowUtc.isBefore(dayEnd)) break
            val tomorrow = daily.tomorrowMinutes ?: daily.todayMinutes
            daily = daily.copy(
                todayMinutes = tomorrow,
                tomorrowMinutes = tomorrow,
                usedTodaySeconds = 0,
                dayStartUtc = dayEnd.toString(),
                dayEndUtc = dayEnd.plusSeconds(86_400).toString()
            )
            baseState = baseState.copy(dailyLimit = daily, appUsage = emptyList())
            serverUsedSeconds = 0
            localActiveSeconds = 0
            appliedUsageIds.clear()
            localAppSeconds.clear()
        }
        if (baseState !== original) state = baseState
        if (daily != null) {
            val used = maxOf(serverUsedSeconds + localActiveSeconds, (daily.usedTodaySeconds ?: 0).coerceAtLeast(0))
            daily = daily.copy(usedTodaySeconds = used)
        }

        val usage = (baseState.appUsage ?: emptyList()).toMutableList()
        for ((key, local) in localAppSeconds) {
            val identity = local.identity
            val seconds = local.seconds
            val index = usage.indexOfFirst { (it.identity ?: "").trim().equals(key, ignoreCase = true) }
            if (index >= 0) {
                val existing = usage[index]
                usage[index] = existing.copy(
                    usedTodaySeconds = (existing.usedTodaySeconds ?: 0) + seconds,
                    displayName = existing.displayName?.takeIf { it.isNotBlank() }
                        ?: local.displayName.takeIf { it.isNotBlank() }
                )
            } else {
                val rule = baseState.appRules.orEmpty().firstOrNull {
                    PolicyRules.matchesApp(it.appIdentity, identity)
                }
                usage.add(
                    AppDailyUsageDto(
                        identity = identity,
                        usedTodaySeconds = seconds,
                        limitMinutes = rule?.dailyLimitMinutes,
                        alwaysAllowed = rule?.alwaysAllowed == true,
                        displayName = local.displayName.takeIf { it.isNotBlank() }
                            ?: rule?.displayName?.takeIf { it.isNotBlank() }
                    )
                )
            }
        }

        return baseState.copy(dailyLimit = daily, appUsage = usage)
    }
}
