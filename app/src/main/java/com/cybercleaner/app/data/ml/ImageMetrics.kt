package com.cybercleaner.app.data.ml

import android.graphics.Bitmap
import com.cybercleaner.app.util.luma
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Imagen reducida con píxeles y luminancia ya calculados (se calcula UNA vez y la usan todos los análisis). */
class GrayImage(val w: Int, val h: Int, val pixels: IntArray, val gray: FloatArray) {
    companion object {
        fun from(bitmap: Bitmap): GrayImage {
            val w = bitmap.width
            val h = bitmap.height
            val px = IntArray(w * h)
            bitmap.getPixels(px, 0, w, 0, 0, w, h)
            return GrayImage(w, h, px, FloatArray(w * h) { luma(px[it]) })
        }
    }
}

/** [global] = varianza del Laplaciano de toda la imagen; [focus] = percentil 75 de 16 zonas (mide la zona enfocada). */
data class SharpnessInfo(val global: Double, val focus: Double)

object Sharpness {
    /**
     * Mide nitidez global Y por zonas. Una foto de retrato con fondo desenfocado (bokeh) tiene la zona principal nítida
     * aunque el promedio sea bajo: no debe considerarse borrosa.
     */
    fun measure(g: GrayImage): SharpnessInfo {
        val w = g.w
        val h = g.h
        val gray = g.gray
        if (w < 8 || h < 8) return SharpnessInfo(0.0, 0.0)
        val grid = 4
        val tileSum = DoubleArray(grid * grid)
        val tileSq = DoubleArray(grid * grid)
        val tileN = IntArray(grid * grid)
        var sum = 0.0
        var sq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            val ty = min(grid - 1, y * grid / h)
            for (x in 1 until w - 1) {
                val i = y * w + x
                val lap = (gray[i - w] + gray[i + w] + gray[i - 1] + gray[i + 1] - 4f * gray[i]).toDouble()
                sum += lap
                sq += lap * lap
                n++
                val t = ty * grid + min(grid - 1, x * grid / w)
                tileSum[t] += lap
                tileSq[t] += lap * lap
                tileN[t]++
            }
        }
        if (n == 0) return SharpnessInfo(0.0, 0.0)
        val mean = sum / n
        val global = sq / n - mean * mean
        val vars = (0 until grid * grid).filter { tileN[it] > 0 }
            .map { tileSq[it] / tileN[it] - (tileSum[it] / tileN[it]).let { m -> m * m } }
            .sorted()
        val p75 = if (vars.isEmpty()) global else vars[(vars.size * 3 / 4).coerceAtMost(vars.lastIndex)]
        return SharpnessInfo(global, p75)
    }
}

/**
 * @property tiltDeg inclinación estimada del horizonte/verticales en grados (null si no hay líneas fiables).
 * @property thirdsScore 0..1: qué tan cerca está el "peso visual" de la imagen del centro o de los puntos de tercios.
 * @property noise estimación del ruido (método de Immerkaer); más alto = más grano.
 */
data class CompositionInfo(val tiltDeg: Float?, val thirdsScore: Float, val noise: Float)

object CompositionAnalyzer {
    private const val BINS = 61 // -15°..+15° en pasos de 0.5°

    fun analyze(g: GrayImage): CompositionInfo {
        val w = g.w
        val h = g.h
        val gray = g.gray
        if (w < 8 || h < 8) return CompositionInfo(null, 0.5f, 0f)

        val histH = DoubleArray(BINS)
        val histV = DoubleArray(BINS)
        var strongTotal = 0.0
        var cx = 0.0
        var cy = 0.0
        var noiseSum = 0.0

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = (gray[i + 1] - gray[i - 1]) * 0.5f
                val gy = (gray[i + w] - gray[i - w]) * 0.5f
                val mag = hypot(gx.toDouble(), gy.toDouble())
                if (mag > 12.0) {
                    strongTotal += mag
                    cx += mag * x
                    cy += mag * y
                    var theta = Math.toDegrees(atan2(gy.toDouble(), gx.toDouble()))
                    if (theta < 0) theta += 180.0 // 0..180 (dirección de la normal al borde)
                    val dH = theta - 90.0            // bordes horizontales: normal ≈ 90°
                    if (abs(dH) <= 15.0) histH[((dH + 15.0) * 2).toInt().coerceIn(0, BINS - 1)] += mag
                    val dV = if (theta > 90.0) theta - 180.0 else theta // bordes verticales: normal ≈ 0°/180°
                    if (abs(dV) <= 15.0) histV[((dV + 15.0) * 2).toInt().coerceIn(0, BINS - 1)] += mag
                }
                val n = 4f * gray[i] - 2f * (gray[i - 1] + gray[i + 1] + gray[i - w] + gray[i + w]) +
                    (gray[i - w - 1] + gray[i - w + 1] + gray[i + w - 1] + gray[i + w + 1])
                noiseSum += abs(n)
            }
        }

        val noise = (noiseSum * sqrt(PI / 2.0) / (6.0 * (w - 2) * (h - 2))).toFloat()

        // Centro de "peso visual" y distancia al centro o a los puntos de tercios
        val px = if (strongTotal > 0) (cx / strongTotal / w).toFloat() else 0.5f
        val py = if (strongTotal > 0) (cy / strongTotal / h).toFloat() else 0.5f
        val thirds = thirdsScore(px, py)

        val tilt = estimateTilt(histH, histV, strongTotal)
        return CompositionInfo(tilt, thirds, noise)
    }

    fun thirdsScore(px: Float, py: Float): Float {
        val points = arrayOf(0.5f to 0.5f, 1f / 3 to 1f / 3, 2f / 3 to 1f / 3, 1f / 3 to 2f / 3, 2f / 3 to 2f / 3)
        val d = points.minOf { (x, y) -> hypot((px - x).toDouble(), (py - y).toDouble()) }.toFloat()
        return (1f - min(1f, d / 0.40f)).coerceIn(0f, 1f)
    }

    private fun estimateTilt(histH: DoubleArray, histV: DoubleArray, strongTotal: Double): Float? {
        if (strongTotal <= 0) return null
        data class Peak(val offsetDeg: Float, val mass: Double)

        fun peak(hist: DoubleArray): Peak? {
            val mass = hist.sum()
            if (mass / strongTotal < 0.12) return null
            var bestIdx = -1
            var best = 0.0
            for (i in 2 until BINS - 2) {
                val s = hist[i - 2] + hist[i - 1] + hist[i] + hist[i + 1] + hist[i + 2]
                if (s > best) { best = s; bestIdx = i }
            }
            if (bestIdx < 0 || best / mass < 0.30) return null
            return Peak(bestIdx * 0.5f - 15f, mass)
        }

        val candidates = listOfNotNull(peak(histH), peak(histV))
        return candidates.maxByOrNull { it.mass }?.offsetDeg
    }

    /** 1 = recta; baja al inclinarse entre ~1.5° y ~8°. Inclinaciones grandes se consideran intencionales. */
    fun tiltScore(tiltDeg: Float?): Float {
        val t = abs(tiltDeg ?: return 1f)
        return when {
            t < 1.5f -> 1f
            t > 12f -> 0.85f
            else -> (1f - min(1f, (t - 1f) / 7f) * 0.8f).coerceIn(0.2f, 1f)
        }
    }
}
