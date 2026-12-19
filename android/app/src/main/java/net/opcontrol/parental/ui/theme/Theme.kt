// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NightBackground = Color(0xFF0B1026)
val NightSurface = Color(0xFF151D3D)
val NightSurfaceVariant = Color(0xFF1E2952)
val NightPrimary = Color(0xFF8FB4FF)
val NightOnPrimary = Color(0xFF08102A)
val NightText = Color(0xFFEDF2FF)
val NightMuted = Color(0xFF9AA7C7)
val NightGold = Color(0xFFFFD27D)
val NightGreen = Color(0xFF7DE2A7)
val NightRed = Color(0xFFFF8A8A)
val NightOutline = Color(0xFF334170)

private val ParentalColors = darkColorScheme(
    primary = NightPrimary,
    onPrimary = NightOnPrimary,
    secondary = NightGold,
    onSecondary = NightOnPrimary,
    background = NightBackground,
    onBackground = NightText,
    surface = NightSurface,
    onSurface = NightText,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = NightMuted,
    outline = NightOutline,
    error = NightRed,
    onError = NightOnPrimary
)

@Composable
fun ParentalTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ParentalColors, content = content)
}
