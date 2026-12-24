package com.cleanx.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ElectricBlue = Color(0xFF2E8BFF)
val Purple = Color(0xFF9B5CFF)
val Black = Color(0xFF07070C)
val Surface1 = Color(0xFF12121C)
val Surface2 = Color(0xFF1B1B2A)
val Cyan = Color(0xFF3DDCE8)
val Pink = Color(0xFFFF5CA8)
val Amber = Color(0xFFFFB547)
val Gray = Color(0xFF55556A)

private val colors = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF173A6B),
    onPrimaryContainer = Color.White,
    secondary = Purple,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF33215C),
    onSecondaryContainer = Color.White,
    background = Black,
    onBackground = Color(0xFFEDEDF7),
    surface = Black,
    onSurface = Color(0xFFEDEDF7),
    surfaceVariant = Surface2,
    onSurfaceVariant = Color(0xFFB4B4CC),
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface2
)

@Composable
fun CleanXTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
