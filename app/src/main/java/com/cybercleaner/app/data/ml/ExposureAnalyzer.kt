package com.cybercleaner.app.data.ml

import android.graphics.Bitmap
import com.cybercleaner.app.util.luma
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Evalúa iluminación y contraste con el histograma de luminancia. */
object ExposureAnalyzer {

    data class Result(
        val score: Float,
        val mean: Float,
        val underExposed: Float,
        val overExposed: Float,
        val contrast: Float,
    )

    fun analyze(bitmap: Bitmap): Result {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val histogram = IntArray(256)
        for (p in pixels) histogram[luma(p).toInt().coerceIn(0, 255)]++
        val total = pixels.size.toFloat().coerceAtLeast(1f)

        var mean = 0f
        for (i in 0..255) mean += i * histogram[i]
        mean /= total

        var variance = 0f
        for (i in 0..255) variance += histogram[i] * (i - mean) * (i - mean)
        val std = sqrt(variance / total)

        var under = 0
        var over = 0
        for (i in 0..15) under += histogram[i]
        for (i in 240..255) over += histogram[i]
        val underFrac = under / total
        val overFrac = over / total

        val meanScore = (1f - abs(mean - 125f) / 125f).coerceIn(0f, 1f)
        val contrastScore = min(1f, std / 60f)
        val clipScore = (1f - (underFrac + overFrac) * 2f).coerceIn(0f, 1f)

        return Result(
            score = 0.40f * meanScore + 0.35f * contrastScore + 0.25f * clipScore,
            mean = mean,
            underExposed = underFrac,
            overExposed = overFrac,
            contrast = std,
        )
    }
}
