// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaPalette
import net.opcontrol.parental.core.LunaThemes

val LunaDisplayFont: FontFamily = FontFamily(
    Font(R.font.fredoka, FontWeight.Normal),
    Font(R.font.fredoka, FontWeight.Medium),
    Font(R.font.fredoka, FontWeight.SemiBold),
    Font(R.font.fredoka, FontWeight.Bold),
    Font(R.font.fredoka, FontWeight.ExtraBold)
)

val LunaBodyFont: FontFamily = FontFamily(
    Font(R.font.nunito, FontWeight.Normal),
    Font(R.font.nunito, FontWeight.Medium),
    Font(R.font.nunito, FontWeight.SemiBold),
    Font(R.font.nunito, FontWeight.Bold),
    Font(R.font.nunito, FontWeight.ExtraBold)
)

fun Int.lunaColor(): Color = Color(this)

fun LunaPalette.highlight(): Color =
    if (key == LunaThemes.GRAY) success.lunaColor() else accent.lunaColor()

@Composable
fun LunaTheme(themeKey: String, content: @Composable () -> Unit) {
    val palette = LunaThemes.from(themeKey)
    val scheme = if (palette.key == LunaThemes.GRAY) {
        lightColorScheme(
            primary = palette.accentInk.lunaColor(),
            onPrimary = palette.surface.lunaColor(),
            secondary = palette.success.lunaColor(),
            onSecondary = palette.surface.lunaColor(),
            background = palette.bg.lunaColor(),
            onBackground = palette.text.lunaColor(),
            surface = palette.surface.lunaColor(),
            onSurface = palette.text.lunaColor(),
            surfaceVariant = palette.surface2.lunaColor(),
            onSurfaceVariant = palette.muted.lunaColor(),
            outline = palette.border.lunaColor(),
            error = palette.danger.lunaColor(),
            onError = Color.White
        )
    } else {
        darkColorScheme(
            primary = palette.accent.lunaColor(),
            onPrimary = palette.accentInk.lunaColor(),
            secondary = palette.success.lunaColor(),
            onSecondary = palette.accentInk.lunaColor(),
            background = palette.bg.lunaColor(),
            onBackground = palette.text.lunaColor(),
            surface = palette.surface.lunaColor(),
            onSurface = palette.text.lunaColor(),
            surfaceVariant = palette.surface2.lunaColor(),
            onSurfaceVariant = palette.muted.lunaColor(),
            outline = palette.border.lunaColor(),
            error = palette.danger.lunaColor(),
            onError = palette.accentInk.lunaColor()
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
