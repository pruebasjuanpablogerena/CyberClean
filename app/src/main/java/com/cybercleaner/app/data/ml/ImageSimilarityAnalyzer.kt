package com.cybercleaner.app.data.ml

import android.graphics.Bitmap
import com.cybercleaner.app.util.luma
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

data class PhotoSignature(
    val id: Long,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val hash: Long,
)

/**
 * - dHash (difference hash) de 64 bits: compara la luminancia de celdas adyacentes de una rejilla 9x8.
 * - Agrupación de ráfagas: fotos tomadas con <= 15 s de diferencia y hash parecido (distancia de Hamming).
 * - Duplicados exactos: misma huella y misma resolución, aunque estén en fechas distintas.
 * - Calidad de rostros con Google ML Kit Face Detection (modelo local, 100% offline).
 */
@Singleton
class ImageSimilarityAnalyzer @Inject constructor() {

    private val faceDetector: FaceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.08f)
                .build()
        )
    }

    fun dHash(bitmap: Bitmap): Long {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)

        val cols = 9
        val rows = 8
        val cell = FloatArray(cols * rows)
        for (cy in 0 until rows) {
            val y0 = cy * h / rows
            val y1 = minOf(h, maxOf(y0 + 1, (cy + 1) * h / rows))
            for (cx in 0 until cols) {
                val x0 = cx * w / cols
                val x1 = minOf(w, maxOf(x0 + 1, (cx + 1) * w / cols))
                var sum = 0f
                var n = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        sum += luma(px[y * w + x])
                        n++
                    }
                }
                cell[cy * cols + cx] = if (n > 0) sum / n else 0f
            }
        }

        var hash = 0L
        var bit = 0
        for (cy in 0 until rows) {
            for (cx in 0 until 8) {
                if (cell[cy * cols + cx] > cell[cy * cols + cx + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Devuelve grupos (listas de ids) con al menos 2 fotos similares. */
    fun cluster(
        signatures: List<PhotoSignature>,
        maxGapMs: Long = 15_000L,
        burstDistance: Int = 10,
        maxNeighbors: Int = 30,
    ): List<List<Long>> {
        if (signatures.size < 2) return emptyList()
        val sorted = signatures.sortedBy { it.dateTakenMs }
        val parent = IntArray(sorted.size) { it }

        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // 1) Ráfagas: ventana temporal
        for (i in sorted.indices) {
            var j = i + 1
            while (j < sorted.size && j - i <= maxNeighbors &&
                sorted[j].dateTakenMs - sorted[i].dateTakenMs <= maxGapMs
            ) {
                if (hamming(sorted[i].hash, sorted[j].hash) <= burstDistance) union(i, j)
                j++
            }
        }

        // 2) Duplicados exactos en cualquier fecha (misma huella + misma resolución)
        val buckets = HashMap<Pair<Long, Long>, MutableList<Int>>()
        sorted.forEachIndexed { index, s ->
            val resolution = (s.width.toLong() shl 32) or s.height.toLong()
            buckets.getOrPut(s.hash to resolution) { mutableListOf() }.add(index)
        }
        for (members in buckets.values) {
            for (k in 1 until members.size) union(members[0], members[k])
        }

        return sorted.indices
            .groupBy { find(it) }
            .values
            .filter { it.size >= 2 }
            .map { idxs -> idxs.map { sorted[it].id } }
    }

    /** Puntuación 0..1 de los rostros (sonrisa + ojos abiertos). `null` si no hay rostros. */
    suspend fun faceQuality(bitmap: Bitmap): Float? {
        val faces = faceDetector.process(InputImage.fromBitmap(bitmap, 0)).await()
        if (faces.isEmpty()) return null
        val scores = faces.map { face ->
            val smile = face.smilingProbability ?: 0.5f
            val left = face.leftEyeOpenProbability
            val right = face.rightEyeOpenProbability
            val eyes = if (left != null && right != null) minOf(left, right) else 0.7f
            0.4f * smile + 0.6f * eyes
        }
        return scores.average().toFloat()
    }

    /** Mezcla nitidez, exposición y rostros en una única puntuación de "mejor toma". */
    fun qualityScore(sharpness: Float, exposure: Float, face: Float?): Float =
        if (face != null) 0.45f * sharpness + 0.25f * exposure + 0.30f * face
        else 0.65f * sharpness + 0.35f * exposure
}
