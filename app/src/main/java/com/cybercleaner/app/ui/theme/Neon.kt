package com.cybercleaner.app.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/** Fondo animado: degradado oscuro, rejilla que avanza y destellos de neón que flotan. */
@Composable
fun AnimatedBackdrop(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "backdrop")
    val t by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "t",
    )
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(BackdropTop, BackdropBottom)))

        // Destellos de neón que derivan lentamente
        val a = t * 6.2831855f
        drawCircle(
            Brush.radialGradient(listOf(NeonMagenta.copy(alpha = 0.20f), Color.Transparent), center = Offset(size.width * (0.2f + 0.15f * cos(a)), size.height * (0.18f + 0.06f * sin(a))), radius = size.width * 0.75f),
            radius = size.width * 0.75f,
            center = Offset(size.width * (0.2f + 0.15f * cos(a)), size.height * (0.18f + 0.06f * sin(a))),
        )
        drawCircle(
            Brush.radialGradient(listOf(NeonCyan.copy(alpha = 0.16f), Color.Transparent), center = Offset(size.width * (0.85f - 0.12f * sin(a)), size.height * (0.78f + 0.05f * cos(a))), radius = size.width * 0.8f),
            radius = size.width * 0.8f,
            center = Offset(size.width * (0.85f - 0.12f * sin(a)), size.height * (0.78f + 0.05f * cos(a))),
        )

        // Rejilla "retro-futurista" que se desplaza hacia abajo
        val step = 56.dp.toPx()
        val shift = (t * step * 4f) % step
        var y = -step + shift
        while (y < size.height) {
            val fade = (y / size.height).coerceIn(0f, 1f)
            drawLine(NeonCyan.copy(alpha = 0.03f + 0.05f * fade), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
        var x = 0f
        while (x < size.width) {
            drawLine(NeonViolet.copy(alpha = 0.05f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
    }
}

/** Entrada escalonada: aparece desplazándose hacia arriba con fundido. */
fun Modifier.appear(delayMs: Int = 0): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        progress.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 48f
    }
}

/** Borde de neón con resplandor suave (varias capas) sobre cualquier forma. */
fun Modifier.neonGlow(color: Color, shape: Shape, width: Dp = 1.5.dp, glow: Dp = 6.dp): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val g = glow.toPx()
    for (i in 3 downTo 1) {
        drawOutline(outline, color.copy(alpha = 0.07f * (4 - i)), style = Stroke(width = width.toPx() + g * i / 3f))
    }
    drawOutline(outline, color, style = Stroke(width = width.toPx()))
}

@Composable
fun NeonDivider(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(1.dp).background(
            Brush.horizontalGradient(listOf(Color.Transparent, NeonCyan, NeonMagenta, Color.Transparent))
        )
    )
}

/** Radar giratorio para los estados de escaneo. */
@Composable
fun RadarSweep(modifier: Modifier = Modifier, diameter: Dp = 88.dp, color: Color = NeonCyan) {
    val transition = rememberInfiniteTransition(label = "radar")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "angle")
    Canvas(modifier.size(diameter)) {
        val r = size.minDimension / 2f
        for (k in 1..3) drawCircle(color.copy(alpha = 0.25f), radius = r * k / 3f, style = Stroke(1.5f))
        drawLine(color.copy(alpha = 0.2f), Offset(0f, r), Offset(size.width, r), strokeWidth = 1f)
        drawLine(color.copy(alpha = 0.2f), Offset(r, 0f), Offset(r, size.height), strokeWidth = 1f)
        rotate(angle, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(listOf(Color.Transparent, color.copy(alpha = 0.55f)), center = center),
                startAngle = -70f, sweepAngle = 70f, useCenter = true,
            )
            drawLine(color, center, Offset(center.x + r, center.y), strokeWidth = 3f, cap = StrokeCap.Round)
        }
    }
}

/** Barra de progreso de neón con brillo en movimiento. */
@Composable
fun NeonProgressBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 10.dp, color: Color = NeonCyan) {
    val transition = rememberInfiniteTransition(label = "bar")
    val shimmer by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "shimmer",
    )
    val animated = remember { Animatable(0f) }
    LaunchedEffect(fraction) { animated.animateTo(fraction.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing)) }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(Color.White.copy(alpha = 0.07f), cornerRadius = radius)
        val w = size.width * animated.value
        if (w > 0f) {
            drawRoundRect(Brush.horizontalGradient(listOf(NeonViolet, color)), size = Size(w, size.height), cornerRadius = radius)
            val bx = w * shimmer
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent), startX = bx - 40f, endX = bx + 40f),
                size = Size(w, size.height), cornerRadius = radius,
            )
        }
    }
}
