package com.cybercleaner.app.data.converter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/** Cambia tamaño en píxeles, formato y calidad de imágenes (JPG/PNG/WebP). Re-codificar elimina EXIF/GPS. */
@Singleton
class ImageConverter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Output(val file: File, val width: Int, val height: Int)

    fun convert(uri: Uri, s: ImageSettings, outFile: File): Output {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        var bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (max(info.size.width, info.size.height) > 8192) decoder.setTargetSampleSize(2)
        }
        try {
            val (tw, th) = targetSize(bitmap.width, bitmap.height, s)
            if (tw != bitmap.width || th != bitmap.height) {
                val scaled = scaleHighQuality(bitmap, tw, th)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            if (s.format == ImageFormat.JPEG && bitmap.hasAlpha()) bitmap = flattenOnWhite(bitmap)

            val bytes = encode(bitmap, s)
            outFile.writeBytes(bytes)
            return Output(outFile, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    private fun targetSize(w: Int, h: Int, s: ImageSettings): Pair<Int, Int> = when (s.resizeMode) {
        ResizeMode.ORIGINAL -> w to h
        ResizeMode.PERCENT -> max(1, (w * s.percent / 100f).roundToInt()) to max(1, (h * s.percent / 100f).roundToInt())
        ResizeMode.MAX_SIDE -> {
            val ratio = s.maxSide.toFloat() / max(w, h)
            max(1, (w * ratio).roundToInt()) to max(1, (h * ratio).roundToInt())
        }
        ResizeMode.PIXELS -> if (s.keepAspect) {
            val ratio = minOf(s.width.toFloat() / w, s.height.toFloat() / h)
            max(1, (w * ratio).roundToInt()) to max(1, (h * ratio).roundToInt())
        } else max(1, s.width) to max(1, s.height)
    }

    /** Reduce a la mitad por pasos para evitar el aliasing de un único reescalado brusco. */
    private fun scaleHighQuality(src: Bitmap, tw: Int, th: Int): Bitmap {
        var current = src
        while (current.width / 2 >= tw && current.height / 2 >= th) {
            val next = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== src) current.recycle()
            current = next
        }
        if (current.width == tw && current.height == th) return current
        val result = Bitmap.createScaledBitmap(current, tw, th, true)
        if (current !== src && current !== result) current.recycle()
        return result
    }

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(src, 0f, 0f, null) }
        src.recycle()
        return out
    }

    private fun compressFormat(format: ImageFormat): Bitmap.CompressFormat = when (format) {
        ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ImageFormat.PNG -> Bitmap.CompressFormat.PNG
        ImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
    }

    private fun compress(bitmap: Bitmap, format: ImageFormat, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(compressFormat(format), quality, out)
        return out.toByteArray()
    }

    private fun encode(bitmap: Bitmap, s: ImageSettings): ByteArray {
        val target = s.targetKb?.times(1024L)
        if (target == null || s.format == ImageFormat.PNG) return compress(bitmap, s.format, s.quality)

        // Búsqueda binaria de la mayor calidad que cabe en el tamaño objetivo
        var current = bitmap
        repeat(4) { attempt ->
            var lo = 30
            var hi = 95
            var best: ByteArray? = null
            while (lo <= hi) {
                val mid = (lo + hi) / 2
                val data = compress(current, s.format, mid)
                if (data.size <= target) { best = data; lo = mid + 1 } else hi = mid - 1
            }
            if (best != null) {
                if (current !== bitmap) current.recycle()
                return best
            }
            // Ni con calidad 30 cabe: reducir un 15 % y reintentar
            val next = Bitmap.createScaledBitmap(current, (current.width * 0.85f).toInt().coerceAtLeast(1), (current.height * 0.85f).toInt().coerceAtLeast(1), true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        val fallback = compress(current, s.format, 30)
        if (current !== bitmap) current.recycle()
        return fallback
    }
}
