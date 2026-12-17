package com.cybercleaner.app.data.converter

import android.graphics.Bitmap

/** Desenfoque de caja (3 pasadas ≈ gaussiano), O(n) por pasada, sin RenderScript ni librerías. */
object BoxBlur {

    fun blur(src: Bitmap, radius: Int, passes: Int = 3): Bitmap {
        val w = src.width
        val h = src.height
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        if (radius < 1 || w < 2 || h < 2) return out

        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)
        val r = IntArray(w * h) { (px[it] shr 16) and 0xFF }
        val g = IntArray(w * h) { (px[it] shr 8) and 0xFF }
        val b = IntArray(w * h) { px[it] and 0xFF }
        val tmp = IntArray(w * h)

        for (channel in arrayOf(r, g, b)) {
            repeat(passes) {
                horizontal(channel, tmp, w, h, radius)
                vertical(tmp, channel, w, h, radius)
            }
        }
        for (i in px.indices) px[i] = (0xFF shl 24) or (r[i] shl 16) or (g[i] shl 8) or b[i]
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun horizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (i in -r..r) sum += src[row + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[row + x] = sum / div
                sum += src[row + minOf(x + r + 1, w - 1)] - src[row + maxOf(x - r, 0)]
            }
        }
    }

    private fun vertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = 2 * r + 1
        for (x in 0 until w) {
            var sum = 0
            for (i in -r..r) sum += src[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                dst[y * w + x] = sum / div
                sum += src[minOf(y + r + 1, h - 1) * w + x] - src[maxOf(y - r, 0) * w + x]
            }
        }
    }
}
