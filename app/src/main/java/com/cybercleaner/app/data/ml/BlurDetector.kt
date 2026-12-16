package com.cybercleaner.app.data.ml

import android.graphics.Bitmap
import com.cybercleaner.app.util.luma
import kotlin.math.exp

/**
 * Detección de desenfoque mediante la Varianza del Laplaciano.
 *
 * Se convoluciona la imagen en escala de grises con el kernel
 *      0  1  0
 *      1 -4  1
 *      0  1  0
 * y se calcula la varianza de la respuesta. Imágenes nítidas tienen muchos bordes fuertes
 * (varianza alta); imágenes movidas o desenfocadas tienen bordes suaves (varianza baja).
 *
 * La métrica depende de la resolución, por eso siempre se analiza una versión reducida
 * (lado mayor = [TARGET_SIZE]) para que los umbrales sean comparables entre fotos.
 */
object BlurDetector {
    const val TARGET_SIZE = 512

    /** Por debajo de este valor (a 512 px) la foto se considera borrosa. Ajustable. */
    const val BLUR_THRESHOLD = 60.0

    fun laplacianVariance(bitmap: Bitmap): Double {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return 0.0

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = FloatArray(w * h) { luma(pixels[it]) }

        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val lap = gray[i - w] + gray[i + w] + gray[i - 1] + gray[i + 1] - 4f * gray[i]
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        if (n == 0) return 0.0
        val mean = sum / n
        return sumSq / n - mean * mean
    }

    fun isBlurry(variance: Double): Boolean = variance < BLUR_THRESHOLD

    /** Normaliza la varianza a 0..1 (curva saturante) para poder combinarla con otras métricas. */
    fun normalizedScore(variance: Double): Float =
        (1.0 - exp(-variance.coerceAtLeast(0.0) / 150.0)).toFloat()
}
