// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

/** Pure helpers for the remote camera view, kept free of Android classes for tests. */
object RemoteCameraMath {
    class Plane(val data: ByteArray, val rowStride: Int, val pixelStride: Int)

    /**
     * The lowest minimum lets the camera use long exposures in dim rooms; among
     * those, the highest maximum up to 30 keeps bright scenes smooth.
     */
    fun pickFpsRange(ranges: List<Pair<Int, Int>>): Pair<Int, Int>? {
        val usable = ranges.filter { it.first > 0 && it.second in 15..30 }.ifEmpty { ranges }
        return usable.minWithOrNull(compareBy({ it.first }, { -it.second }))
    }

    /** Clockwise turn that makes a sensor frame upright for the current display rotation. */
    fun uprightRotation(sensorDegrees: Int, displayDegrees: Int, front: Boolean): Int =
        if (front) (sensorDegrees + displayDegrees) % 360
        else (sensorDegrees - displayDegrees + 360) % 360

    /** Packs YUV_420_888 planes (any row or pixel stride) into NV21. */
    fun toNv21(width: Int, height: Int, y: Plane, u: Plane, v: Plane): ByteArray {
        val out = ByteArray(width * height + 2 * ((width + 1) / 2) * ((height + 1) / 2))
        var pos = 0
        for (row in 0 until height) {
            if (y.pixelStride == 1) {
                y.data.copyInto(out, pos, row * y.rowStride, row * y.rowStride + width)
                pos += width
            } else {
                for (col in 0 until width) out[pos++] = y.data[row * y.rowStride + col * y.pixelStride]
            }
        }
        for (row in 0 until (height + 1) / 2) {
            for (col in 0 until (width + 1) / 2) {
                out[pos++] = v.data[row * v.rowStride + col * v.pixelStride]
                out[pos++] = u.data[row * u.rowStride + col * u.pixelStride]
            }
        }
        return out
    }
}
