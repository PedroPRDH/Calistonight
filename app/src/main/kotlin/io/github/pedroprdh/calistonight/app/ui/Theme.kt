// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The night sky of the icon: indigo, with the amber of its star.
private val Light = lightColorScheme(
    primary = Color(0xFF3B47A8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDFE0FF),
    onPrimaryContainer = Color(0xFF0A1366),
    secondary = Color(0xFF7A5900),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDF9C),
    onSecondaryContainer = Color(0xFF261A00),
    background = Color(0xFFF8F7FD),
    onBackground = Color(0xFF1A1B23),
    surface = Color(0xFFF8F7FD),
    onSurface = Color(0xFF1A1B23),
    surfaceVariant = Color(0xFFE3E1EF),
    onSurfaceVariant = Color(0xFF464652),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEFEEF8),
    surfaceContainerHigh = Color(0xFFE9E8F3),
    surfaceContainerHighest = Color(0xFFE3E2ED),
    outline = Color(0xFF777684),
    outlineVariant = Color(0xFFC8C5D5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFBCC2FF),
    onPrimary = Color(0xFF101D78),
    primaryContainer = Color(0xFF2B3790),
    onPrimaryContainer = Color(0xFFDFE0FF),
    secondary = Color(0xFFFFCA45),
    onSecondary = Color(0xFF402D00),
    secondaryContainer = Color(0xFF5C4300),
    onSecondaryContainer = Color(0xFFFFDF9C),
    background = Color(0xFF0D0F1C),
    onBackground = Color(0xFFE4E1EE),
    surface = Color(0xFF0D0F1C),
    onSurface = Color(0xFFE4E1EE),
    surfaceVariant = Color(0xFF464652),
    onSurfaceVariant = Color(0xFFC7C5D6),
    surfaceContainerLowest = Color(0xFF080A15),
    surfaceContainerLow = Color(0xFF171A2B),
    surfaceContainer = Color(0xFF15182A),
    surfaceContainerHigh = Color(0xFF222540),
    surfaceContainerHighest = Color(0xFF2C2F4B),
    outline = Color(0xFF91909F),
    outlineVariant = Color(0xFF3A3D57),
)

@Composable
fun CalistonightTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
