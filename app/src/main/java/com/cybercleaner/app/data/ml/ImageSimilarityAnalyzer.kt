package com.cybercleaner.app.data.ml

import android.graphics.Bitmap
import com.cybercleaner.app.domain.model.GroupKind
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/** [thumb]: miniatura de 16×16 en grises (256 bytes), usada para VERIFICAR que dos fotos son realmente la misma escena. */
class PhotoSignature(
    val id: Long,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val hash: Long,
    val thumb: ByteArray,
)

data class PhotoCluster(val ids: List<Long>, val kind: GroupKind)

data class FaceReport(
    val quality: Float,
    val count: Int,
    val eyesClosed: Boolean,
    val smiling: Boolean,
    val cutOff: Boolean,
    val composition: Float,
)

/**
 * Similitud en dos pasos (rápido + verificación):
 * 1) dHash de 64 bits descarta lo evidentemente distinto.
 * 2) Correlación de Pearson entre miniaturas 16×16 confirma que es la misma escena (evita falsos positivos).
 * Se buscan RÁFAGAS (fotos casi seguidas) y DUPLICADOS/COPIAS en cualquier fecha (p. ej. la misma foto reenviada por WhatsApp).
 */
@Singleton
class ImageSimilarityAnalyzer @Inject constructor() {

    private val faceDetector: FaceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.06f)
                .build()
        )
    }

    fun dHash(g: GrayImage): Long {
        val w = g.w
        val h = g.h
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
                for (y in y0 until y1) for (x in x0 until x1) { sum += g.gray[y * w + x]; n++ }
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

    fun dHash(bitmap: Bitmap): Long = dHash(GrayImage.from(bitmap))

    fun thumb(g: GrayImage): ByteArray {
        val size = 16
        val out = ByteArray(size * size)
        for (cy in 0 until size) {
            val y0 = cy * g.h / size
            val y1 = minOf(g.h, maxOf(y0 + 1, (cy + 1) * g.h / size))
            for (cx in 0 until size) {
                val x0 = cx * g.w / size
                val x1 = minOf(g.w, maxOf(x0 + 1, (cx + 1) * g.w / size))
                var sum = 0f
                var n = 0
                for (y in y0 until y1) for (x in x0 until x1) { sum += g.gray[y * g.w + x]; n++ }
                out[cy * size + cx] = (if (n > 0) sum / n else 0f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Correlación de Pearson (−1..1) entre dos miniaturas. */
    fun correlation(a: ByteArray, b: ByteArray): Float {
        val n = a.size
        var ma = 0f
        var mb = 0f
        for (i in 0 until n) { ma += (a[i].toInt() and 0xFF); mb += (b[i].toInt() and 0xFF) }
        ma /= n
        mb /= n
        var cov = 0f
        var va = 0f
        var vb = 0f
        for (i in 0 until n) {
            val da = (a[i].toInt() and 0xFF) - ma
            val db = (b[i].toInt() and 0xFF) - mb
            cov += da * db
            va += da * da
            vb += db * db
        }
        val denom = sqrt(va * vb)
        return if (denom < 1e-3f) 0f else cov / denom
    }

    private fun isFlat(thumb: ByteArray): Boolean {
        var mean = 0f
        for (v in thumb) mean += (v.toInt() and 0xFF)
        mean /= thumb.size
        var variance = 0f
        for (v in thumb) { val d = (v.toInt() and 0xFF) - mean; variance += d * d }
        return sqrt(variance / thumb.size) < 3f
    }

    fun cluster(
        signatures: List<PhotoSignature>,
        burstGapMs: Long = 15_000L,
        burstDistance: Int = 12,
        burstCorrelation: Float = 0.80f,
        duplicateDistance: Int = 6,
        duplicateCorrelation: Float = 0.95f,
        maxNeighbors: Int = 30,
    ): List<PhotoCluster> {
        if (signatures.size < 2) return emptyList()
        val s = signatures.sortedBy { it.dateTakenMs }
        val n = s.size
        val parent = IntArray(n) { it }
        val flat = BooleanArray(n) { isFlat(s[it].thumb) } // fotos negras/lisas no se agrupan

        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // 1) Ráfagas: ventana temporal corta
        for (i in 0 until n) {
            if (flat[i]) continue
            var j = i + 1
            while (j < n && j - i <= maxNeighbors && s[j].dateTakenMs - s[i].dateTakenMs <= burstGapMs) {
                if (!flat[j] && hamming(s[i].hash, s[j].hash) <= burstDistance &&
                    correlation(s[i].thumb, s[j].thumb) >= burstCorrelation
                ) union(i, j)
                j++
            }
        }
        // 2) Duplicados/copias en cualquier fecha y resolución
        for (i in 0 until n) {
            if (flat[i]) continue
            for (j in i + 1 until n) {
                if (flat[j]) continue
                if (hamming(s[i].hash, s[j].hash) <= duplicateDistance &&
                    correlation(s[i].thumb, s[j].thumb) >= duplicateCorrelation
                ) union(i, j)
            }
        }

        return (0 until n).groupBy { find(it) }.values.filter { it.size >= 2 }.map { idxs ->
            val times = idxs.map { s[it].dateTakenMs }
            val span = (times.maxOrNull() ?: 0L) - (times.minOrNull() ?: 0L)
            PhotoCluster(idxs.map { s[it].id }, if (span <= 30_000L) GroupKind.BURST else GroupKind.DUPLICATE)
        }
    }

    /** Analiza los rostros: sonrisa, ojos abiertos, cara cortada por el borde y su colocación en el encuadre. */
    suspend fun faceReport(bitmap: Bitmap): FaceReport? {
        val faces = faceDetector.process(InputImage.fromBitmap(bitmap, 0)).await()
        if (faces.isEmpty()) return null
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        var eyesClosed = false
        var smilingCount = 0
        var cut = false
        val qualities = ArrayList<Float>()
        val compositions = ArrayList<Float>()

        for (face in faces) {
            val smile = face.smilingProbability ?: 0.5f
            val left = face.leftEyeOpenProbability
            val right = face.rightEyeOpenProbability
            val eyes = if (left != null && right != null) min(left, right) else 0.7f
            if (eyes < 0.35f) eyesClosed = true
            if (smile > 0.6f) smilingCount++
            qualities += 0.4f * smile + 0.6f * eyes

            val box = face.boundingBox
            val cutThis = box.left < 0.01f * w || box.right > 0.99f * w || box.top < 0.005f * h
            if (cutThis) cut = true
            val placement = CompositionAnalyzer.thirdsScore(box.exactCenterX() / w, box.exactCenterY() / h)
            compositions += 0.6f * placement + 0.4f * (if (cutThis) 0f else 1f)
        }
        var quality = qualities.average().toFloat()
        if (eyesClosed) quality *= 0.8f
        return FaceReport(
            quality = quality,
            count = faces.size,
            eyesClosed = eyesClosed,
            smiling = smilingCount * 2 >= faces.size,
            cutOff = cut,
            composition = compositions.average().toFloat(),
        )
    }

    /** Puntuación global 0..1 de "mejor toma": nitidez, iluminación, encuadre, rostros y ruido. */
    fun qualityScore(sharpness: Float, exposure: Float, composition: Float, face: Float?, noise: Float): Float {
        val base = if (face != null) 0.38f * sharpness + 0.18f * exposure + 0.14f * composition + 0.30f * face
        else 0.50f * sharpness + 0.26f * exposure + 0.24f * composition
        return (base * (1f - 0.12f * noise.coerceIn(0f, 1f))).coerceIn(0f, 1f)
    }

    /** Combina encuadre general (tercios, horizonte) con el de los rostros si los hay. */
    fun compositionScore(thirds: Float, tiltScore: Float, face: FaceReport?): Float =
        if (face != null) 0.55f * face.composition + 0.15f * thirds + 0.30f * tiltScore
        else 0.55f * thirds + 0.45f * tiltScore
}
