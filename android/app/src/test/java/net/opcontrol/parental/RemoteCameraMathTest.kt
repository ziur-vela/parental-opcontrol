// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.core.RemoteCameraMath
import net.opcontrol.parental.core.RemoteCameraMath.Plane
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteCameraMathTest {
    @Test
    fun picksTheRangeThatAllowsLongExposures() {
        assertEquals(7 to 30, RemoteCameraMath.pickFpsRange(listOf(7 to 7, 10 to 10, 15 to 15, 30 to 30, 7 to 30, 60 to 60)))
        assertEquals(10 to 30, RemoteCameraMath.pickFpsRange(listOf(10 to 10, 10 to 15, 10 to 30, 30 to 30)))
        assertEquals(5 to 5, RemoteCameraMath.pickFpsRange(listOf(5 to 5)))
        assertNull(RemoteCameraMath.pickFpsRange(emptyList()))
    }

    @Test
    fun turnsFramesUpright() {
        assertEquals(270, RemoteCameraMath.uprightRotation(270, 0, true))
        assertEquals(0, RemoteCameraMath.uprightRotation(270, 90, true))
        assertEquals(90, RemoteCameraMath.uprightRotation(90, 0, false))
        assertEquals(0, RemoteCameraMath.uprightRotation(90, 90, false))
    }

    @Test
    fun packsPlanesWithStrides() {
        val y = Plane(byteArrayOf(1, 2, 0, 3, 4), 3, 1)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 9, 8), RemoteCameraMath.toNv21(2, 2, y, Plane(byteArrayOf(8), 2, 2), Plane(byteArrayOf(9), 2, 2)))
    }
}
