package com.cybercleaner.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CyberCobalt = Color(0xFF1F5BFF)
val CyberCyan = Color(0xFF3CE0F0)
val CyberGold = Color(0xFFFFC83D)
val CyberDanger = Color(0xFFFF5C6C)
val CyberSuccess = Color(0xFF3DDC97)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6E9BFF),
    onPrimary = Color(0xFF00164A),
    primaryContainer = Color(0xFF123A99),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF4DDDEB),
    onSecondary = Color(0xFF00363B),
    secondaryContainer = Color(0xFF0E4B52),
    onSecondaryContainer = Color(0xFFBFF6FB),
    tertiary = CyberGold,
    background = Color(0xFF0A0E16),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0F1521),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF182131),
    onSurfaceVariant = Color(0xFFA9B6CC),
    outline = Color(0xFF3A465A),
    error = CyberDanger,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0047AB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E4FF),
    onPrimaryContainer = Color(0xFF001A4D),
    secondary = Color(0xFF00899A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC7F3F8),
    onSecondaryContainer = Color(0xFF00363B),
    tertiary = Color(0xFFB07A00),
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF0E1726),
    surface = Color.White,
    onSurface = Color(0xFF0E1726),
    surfaceVariant = Color(0xFFE4EBF6),
    onSurfaceVariant = Color(0xFF4A5568),
    outline = Color(0xFF9AA7BB),
    error = Color(0xFFBA1A2B),
)

@Composable
fun CyberCleanTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = Typography(),
        content = content,
    )
}
