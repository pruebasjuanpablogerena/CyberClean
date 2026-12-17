package com.cybercleaner.app.data.converter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cambia tamaño, proporción (vertical ↔ horizontal, 1:1, 4:5...), formato y calidad de imágenes.
 * Al cambiar la proporción, las franjas que sobran pueden rellenarse con la propia foto desenfocada,
 * barras negras o recortando. Re-codificar elimina EXIF/GPS.
 */
@Singleton
class ImageConverter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Output(val file: File, val width: Int, val height: Int)

    fun convert(uri: Uri, s: ImageSettings, outFile: File): Output {
        var bitmap = decode(uri, 8192) ?: throw IllegalStateException("No se pudo leer la imagen.")
        try {
            val (cw, ch) = canvasSize(bitmap.width, bitmap.height, s)
            val composed = compose(bitmap, cw, ch, s)
            if (composed !== bitmap) bitmap.recycle()
            bitmap = composed
            if (s.format == ImageFormat.JPEG && bitmap.hasAlpha()) bitmap = flattenOnWhite(bitmap)

            outFile.writeBytes(encode(bitmap, s))
            return Output(outFile, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    /** Vista previa pequeña con exactamente la misma composición que el resultado final. */
    fun preview(uri: Uri, s: ImageSettings, maxSide: Int = 720): Bitmap? {
        val src = decode(uri, maxSide) ?: return null
        val ps = s.copy(resizeMode = ResizeMode.ORIGINAL)
        val (cw, ch) = canvasSize(src.width, src.height, ps)
        val composed = compose(src, cw, ch, ps)
        if (composed !== src) src.recycle()
        return composed
    }

    // ───────────── Tamaño del lienzo ─────────────

    /** Lienzo final: primero se ajusta la proporción (sin recortar la foto) y luego se aplica el tamaño elegido. */
    private fun canvasSize(sw: Int, sh: Int, s: ImageSettings): Pair<Int, Int> {
        var cw = sw
        var ch = sh
        val ratio = s.targetRatio
        if (ratio != null) {
            val srcRatio = sw.toFloat() / sh
            if (srcRatio > ratio) {
                ch = (sw / ratio).roundToInt()
            } else {
                cw = (sh * ratio).roundToInt()
            }
        }
        val (w, h) = when (s.resizeMode) {
            ResizeMode.ORIGINAL -> cw to ch
            ResizeMode.PERCENT -> (cw * s.percent / 100f).roundToInt() to (ch * s.percent / 100f).roundToInt()
            ResizeMode.MAX_SIDE -> {
                val k = s.maxSide.toFloat() / max(cw, ch)
                (cw * k).roundToInt() to (ch * k).roundToInt()
            }
            ResizeMode.PIXELS ->
                if (s.keepAspect || ratio != null) {
                    val k = min(s.width.toFloat() / cw, s.height.toFloat() / ch)
                    (cw * k).roundToInt() to (ch * k).roundToInt()
                } else s.width to s.height
        }
        return clamp(w) to clamp(h)
    }

    private fun clamp(v: Int) = v.coerceIn(1, 12000)

    // ───────────── Composición ─────────────

    private fun compose(src: Bitmap, cw: Int, ch: Int, s: ImageSettings): Bitmap {
        if (s.targetRatio == null) {
            return if (cw == src.width && ch == src.height) src else scaleHighQuality(src, cw, ch)
        }
        return when (s.fill) {
            FillMode.CROP -> cover(src, cw, ch)
            FillMode.BLACK -> withForeground(src, cw, ch, background = null)
            FillMode.BLUR -> withForeground(src, cw, ch, background = blurredBackground(src, cw, ch, s.blur))
        }
    }

    /** Foto entera centrada sobre el fondo indicado. */
    private fun withForeground(src: Bitmap, cw: Int, ch: Int, background: Bitmap?): Bitmap {
        val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (background != null) {
            canvas.drawBitmap(background, 0f, 0f, null)
            background.recycle()
        } else {
            canvas.drawColor(Color.BLACK)
        }
        val k = min(cw.toFloat() / src.width, ch.toFloat() / src.height)
        val fw = max(1, (src.width * k).roundToInt())
        val fh = max(1, (src.height * k).roundToInt())
        val fg = if (fw == src.width && fh == src.height) src else scaleHighQuality(src, fw, fh)
        canvas.drawBitmap(fg, ((cw - fw) / 2).toFloat(), ((ch - fh) / 2).toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        if (fg !== src) fg.recycle()
        return out
    }

    /** La misma foto ampliada para cubrir todo el lienzo, y desenfocada según [blur] (0-100). */
    private fun blurredBackground(src: Bitmap, cw: Int, ch: Int, blur: Int): Bitmap {
        // Se trabaja en pequeño (≈320 px): es rápido y el desenfoque se ve igual de suave al reescalar
        val work = min(1f, WORK_SIZE / max(cw, ch).toFloat())
        val ww = max(2, (cw * work).roundToInt())
        val wh = max(2, (ch * work).roundToInt())
        val small = cover(src, ww, wh)
        val radius = (blur.coerceIn(0, 100) * 0.4f).roundToInt()
        val blurred = if (radius >= 1) BoxBlur.blur(small, radius) else small.copy(Bitmap.Config.ARGB_8888, true)
        if (small !== blurred) small.recycle()
        val full = Bitmap.createScaledBitmap(blurred, cw, ch, true)
        if (full !== blurred) blurred.recycle()
        return full
    }

    /** Ampliar/reducir hasta cubrir el rectángulo y recortar el centro. */
    private fun cover(src: Bitmap, cw: Int, ch: Int): Bitmap {
        val k = max(cw.toFloat() / src.width, ch.toFloat() / src.height)
        val sw = max(cw, (src.width * k).roundToInt())
        val sh = max(ch, (src.height * k).roundToInt())
        val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val scaled = if (sw == src.width && sh == src.height) src else scaleHighQuality(src, sw, sh)
        Canvas(out).drawBitmap(
            scaled,
            Rect((sw - cw) / 2, (sh - ch) / 2, (sw - cw) / 2 + cw, (sh - ch) / 2 + ch),
            Rect(0, 0, cw, ch),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        if (scaled !== src) scaled.recycle()
        return out
    }

    // ───────────── Utilidades ─────────────

    private fun decode(uri: Uri, maxSide: Int): Bitmap? = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val ratio = max(info.size.width, info.size.height).toFloat() / maxSide
            var sample = 1
            while (ratio / (sample * 2) >= 1f) sample *= 2
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
        if (max(bmp.width, bmp.height) > maxSide) {
            val k = maxSide.toFloat() / max(bmp.width, bmp.height)
            val scaled = scaleHighQuality(bmp, max(1, (bmp.width * k).roundToInt()), max(1, (bmp.height * k).roundToInt()))
            if (scaled !== bmp) bmp.recycle()
            scaled
        } else bmp
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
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
        repeat(4) {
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
            val next = Bitmap.createScaledBitmap(current, (current.width * 0.85f).toInt().coerceAtLeast(1), (current.height * 0.85f).toInt().coerceAtLeast(1), true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        val fallback = compress(current, s.format, 30)
        if (current !== bitmap) current.recycle()
        return fallback
    }

    private companion object {
        const val WORK_SIZE = 320f
    }
}
