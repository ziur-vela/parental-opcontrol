// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.WidgetSky
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetSkyTest {
    @Test
    fun skyFollowsTheLocalHour() {
        assertEquals(WidgetSky.NIGHT, WidgetSky.forHour(4))
        assertEquals(WidgetSky.MORNING, WidgetSky.forHour(5))
        assertEquals(WidgetSky.DAY, WidgetSky.forHour(9))
        assertEquals(WidgetSky.EVENING, WidgetSky.forHour(17))
        assertEquals(WidgetSky.NIGHT, WidgetSky.forHour(20))
    }

    @Test
    fun rowsFitUnderTheClock() {
        assertEquals(1, WidgetSky.rowsFor(250))
        assertEquals(2, WidgetSky.rowsFor(270))
        assertEquals(3, WidgetSky.rowsFor(310))
    }
}
