// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.graphics.Bitmap

sealed interface RemoteScreenshotOutcome {
    data class Captured(val bitmap: Bitmap) : RemoteScreenshotOutcome
    data object IntervalTooShort : RemoteScreenshotOutcome
    data object Unsupported : RemoteScreenshotOutcome
    data class Failed(val errorCode: Int) : RemoteScreenshotOutcome
}
