package com.cybercleaner.app.ui.theme

import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ───────── Paleta neón ─────────
val NeonCyan = Color(0xFF00F0FF)
val NeonMagenta = Color(0xFFFF2BD6)
val NeonViolet = Color(0xFF7B5CFF)
val NeonLime = Color(0xFF39FF9C)
val NeonGold = Color(0xFFFFD60A)
val NeonRed = Color(0xFFFF3D71)

// Nombres que ya usa el resto de la app
val CyberCobalt = NeonViolet
val CyberCyan = NeonCyan
val CyberGold = NeonGold
val CyberDanger = NeonRed
val CyberSuccess = NeonLime

val BackdropTop = Color(0xFF05060F)
val BackdropBottom = Color(0xFF0B0620)

private val CyberScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF001B1F),
    primaryContainer = Color(0xFF111B3F),
    onPrimaryContainer = Color(0xFFBFF8FF),
    secondary = NeonMagenta,
    onSecondary = Color(0xFF2B0026),
    secondaryContainer = Color(0xFF3A1038),
    onSecondaryContainer = Color(0xFFFFD1F5),
    tertiary = NeonGold,
    onTertiary = Color(0xFF2B2200),
    background = BackdropTop,
    onBackground = Color(0xFFE8EEFF),
    surface = Color(0xFF0B0F20),
    onSurface = Color(0xFFE8EEFF),
    surfaceVariant = Color(0xFF111833),
    onSurfaceVariant = Color(0xFF9FB0E0),
    outline = Color(0xFF2B3768),
    error = NeonRed,
    errorContainer = Color(0xFF3A0F1F),
    onErrorContainer = Color(0xFFFFC2D0),
)

private val Condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))
val HudFont: FontFamily = FontFamily.Monospace

private val CyberTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = Condensed, letterSpacing = 1.sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = Condensed, letterSpacing = 1.sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = Condensed, letterSpacing = 1.sp),
        titleLarge = base.titleLarge.copy(fontFamily = Condensed, letterSpacing = 0.8.sp),
        titleMedium = base.titleMedium.copy(fontFamily = Condensed, letterSpacing = 0.5.sp),
        labelLarge = base.labelLarge.copy(fontFamily = HudFont),
        labelMedium = base.labelMedium.copy(fontFamily = HudFont),
        labelSmall = base.labelSmall.copy(fontFamily = HudFont),
    )
}

/** Forma "sci-fi": esquinas cortadas en diagonal. */
val NeonCardShape = CutCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomEnd = 4.dp, bottomStart = 20.dp)
val NeonButtonShape = CutCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 4.dp, bottomStart = 16.dp)

/** Borde degradado cian → magenta para tarjetas. */
val NeonBorder = BorderStroke(1.dp, Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.60f), NeonViolet.copy(alpha = 0.35f), NeonMagenta.copy(alpha = 0.45f))))

val NeonGradient: Brush get() = Brush.horizontalGradient(listOf(NeonViolet, NeonCyan))

/** La app usa siempre el tema oscuro neón (estilo gamer). */
@Composable
fun CyberCleanTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CyberScheme, typography = CyberTypography, content = content)
}
