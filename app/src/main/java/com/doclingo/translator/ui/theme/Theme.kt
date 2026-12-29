package com.doclingo.translator.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val PrimaryBlue = Color(0xFF1B56C6)
val PrimaryBlueDark = Color(0xFF93B8FF)
val OfflineGreen = Color(0xFF0E9F6E)
val OfflineGreenContainer = Color(0xFFD9F7EC)
val WarningAmber = Color(0xFFD97706)
val WarningAmberContainer = Color(0xFFFEF3C7)

private val LightColorScheme = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE6FF),
    onPrimaryContainer = Color(0xFF001B47),
    secondary = OfflineGreen,
    onSecondary = Color.White,
    secondaryContainer = OfflineGreenContainer,
    onSecondaryContainer = Color(0xFF002114),
    tertiary = Color(0xFF6B4EFF),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF121826),
    surface = Color.White,
    onSurface = Color(0xFF121826),
    surfaceVariant = Color(0xFFE9EEF7),
    onSurfaceVariant = Color(0xFF444E63),
    outline = Color(0xFFC7D0E0)
)

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryBlueDark,
    onPrimary = Color(0xFF002D6F),
    primaryContainer = Color(0xFF0F409C),
    onPrimaryContainer = Color(0xFFDBE6FF),
    secondary = Color(0xFF5CE1B1),
    onSecondary = Color(0xFF003824),
    secondaryContainer = Color(0xFF005136),
    onSecondaryContainer = Color(0xFFD9F7EC),
    tertiary = Color(0xFFC2B5FF),
    background = Color(0xFF0E131D),
    onBackground = Color(0xFFE8EDF6),
    surface = Color(0xFF161D2B),
    onSurface = Color(0xFFE8EDF6),
    surfaceVariant = Color(0xFF232C3F),
    onSurfaceVariant = Color(0xFFB5C0D6),
    outline = Color(0xFF3E4B66)
)

@Composable
fun DocLingoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
