// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import net.opcontrol.parental.storage.DeviceStateDto
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

data class ActiveBonus(
    val minutes: Int? = null,
    val startUtc: Instant? = null,
    val untilUtc: Instant? = null
) {
    val isActive: Boolean get() = untilUtc != null

    companion object {
        val NONE = ActiveBonus()

        fun select(
            childStartUtc: Instant?,
            childUntilUtc: Instant?,
            childMinutes: Int?,
            deviceStartUtc: Instant?,
            deviceUntilUtc: Instant?,
            deviceMinutes: Int?,
            nowUtc: Instant
        ): ActiveBonus {
            val childActive = childUntilUtc != null && childUntilUtc.isAfter(nowUtc)
            val deviceActive = deviceUntilUtc != null && deviceUntilUtc.isAfter(nowUtc)
            if (!childActive && !deviceActive) return NONE
            if (childActive && !deviceActive) {
                return build(childStartUtc, childUntilUtc, childMinutes)
            }
            if (deviceActive && !childActive) {
                return build(deviceStartUtc, deviceUntilUtc, deviceMinutes)
            }

            val childUntil = childUntilUtc!!
            val deviceUntil = deviceUntilUtc!!
            val childStart = effectiveStart(childStartUtc, childUntil, childMinutes)
            val deviceStart = effectiveStart(deviceStartUtc, deviceUntil, deviceMinutes)
            return if (!deviceStart.isBefore(childStart)) {
                ActiveBonus(
                    minutes = deviceMinutes ?: deriveMinutes(deviceStart, deviceUntil),
                    startUtc = deviceStart,
                    untilUtc = deviceUntil
                )
            } else {
                ActiveBonus(
                    minutes = childMinutes ?: deriveMinutes(childStart, childUntil),
                    startUtc = childStart,
                    untilUtc = childUntil
                )
            }
        }

        fun fromState(state: DeviceStateDto?, nowUtc: Instant): ActiveBonus = select(
            TimeUtils.parseServerInstant(state?.bonusStartUtc),
            TimeUtils.parseServerInstant(state?.bonusUntilUtc),
            state?.bonusMinutes,
            TimeUtils.parseServerInstant(state?.devicePinBonusStartUtc),
            TimeUtils.parseServerInstant(state?.devicePinBonusUntilUtc),
            state?.devicePinBonusMinutes,
            nowUtc
        )

        private fun build(startUtc: Instant?, untilUtc: Instant, minutes: Int?): ActiveBonus {
            val start = effectiveStart(startUtc, untilUtc, minutes)
            return ActiveBonus(
                minutes = minutes ?: deriveMinutes(start, untilUtc),
                startUtc = start,
                untilUtc = untilUtc
            )
        }

        private fun effectiveStart(startUtc: Instant?, untilUtc: Instant, minutes: Int?): Instant =
            startUtc ?: minutes?.let { untilUtc.minusSeconds(it * 60L) } ?: untilUtc

        private fun deriveMinutes(startUtc: Instant, untilUtc: Instant): Int? {
            val millis = Duration.between(startUtc, untilUtc).toMillis()
            if (millis <= 0) return null
            return ceil(millis / 60_000.0).toInt()
        }
    }
}
