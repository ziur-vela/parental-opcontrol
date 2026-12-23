// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Edge-to-edge screen background with one shared safe-drawing inset pass
 * (status bar, navigation bar, display cutout and IME keyboard).
 * Apply background before the inset padding so the background still paints
 * behind the system bars.
 */
@Composable
fun Modifier.insetScreenBackground(background: Color): Modifier =
    this
        .fillMaxSize()
        .background(background)
        .windowInsetsPadding(WindowInsets.safeDrawing)
