package com.cybercleaner.app.data.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri

object BitmapLoader {
    /** Decodifica (ya reducida y con la orientación EXIF aplicada) una imagen de MediaStore. */
    fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap? = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val ratio = maxOf(w, h).toFloat() / maxSide
            // Muestreo previo (potencias de 2) para no decodificar fotos de 50-200 MP completas
            var sample = 1
            while (ratio / (sample * 2) >= 1f) sample *= 2
            if (sample > 1) decoder.setTargetSampleSize(sample)
            if (ratio > 1f) {
                decoder.setTargetSize(
                    (w / ratio).toInt().coerceAtLeast(1),
                    (h / ratio).toInt().coerceAtLeast(1)
                )
            }
        }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}
