// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omegaz.linux.container.MaterialYouPalette
import com.omegaz.linux.container.ThemeMode

private val OmegaDarkFallback = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFC2E7FF),
    onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF004A77),
    onSecondaryContainer = Color(0xFFC2E7FF),
    tertiary = Color(0xFF6DD58C),
    onTertiary = Color(0xFF003919),
    background = Color(0xFF10131A),
    onBackground = Color(0xFFE3E2E9),
    surface = Color(0xFF10131A),
    onSurface = Color(0xFFE3E2E9),
    surfaceContainer = Color(0xFF1A1E28),
    surfaceContainerHigh = Color(0xFF242936),
    onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E9099),
)

private val OmegaLightFallback = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC2E7FF),
    onSecondaryContainer = Color(0xFF001D35),
    tertiary = Color(0xFF146C2E),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFF),
    onBackground = Color(0xFF191C22),
    surface = Color(0xFFF8FAFF),
    onSurface = Color(0xFF191C22),
    surfaceContainer = Color(0xFFEDF1FA),
    surfaceContainerHigh = Color(0xFFE4E9F4),
    onSurfaceVariant = Color(0xFF44474F),
    outline = Color(0xFF74777F),
)

private val OmegaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun OmegaTheme(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val context = LocalContext.current
    val colorScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (useDark) OmegaDarkFallback else OmegaLightFallback
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = OmegaShapes,
        content = content,
    )
}

/** Converts Compose's active Material You [ColorScheme] into a plain palette for Hyprland/GTK syncing. */
fun ColorScheme.toMaterialYouPalette(isDark: Boolean): MaterialYouPalette = MaterialYouPalette(
    isDark = isDark,
    primary = primary.toArgb(),
    onPrimary = onPrimary.toArgb(),
    primaryContainer = primaryContainer.toArgb(),
    onPrimaryContainer = onPrimaryContainer.toArgb(),
    secondary = secondary.toArgb(),
    secondaryContainer = secondaryContainer.toArgb(),
    onSecondaryContainer = onSecondaryContainer.toArgb(),
    background = background.toArgb(),
    surface = surface.toArgb(),
    surfaceContainer = surfaceContainer.toArgb(),
    surfaceContainerHigh = surfaceContainerHigh.toArgb(),
    onSurface = onSurface.toArgb(),
    onSurfaceVariant = onSurfaceVariant.toArgb(),
    outline = outline.toArgb(),
    error = error.toArgb(),
)
