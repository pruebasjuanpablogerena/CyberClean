package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.cybercleaner.app.data.ml.BitmapLoader
import com.cybercleaner.app.data.ml.BlurDetector
import com.cybercleaner.app.data.ml.ExposureAnalyzer
import com.cybercleaner.app.data.ml.ImageSimilarityAnalyzer
import com.cybercleaner.app.data.ml.PhotoSignature
import com.cybercleaner.app.domain.model.PhotoAnalysisResult
import com.cybercleaner.app.domain.model.PhotoAnalysisState
import com.cybercleaner.app.domain.model.PhotoItem
import com.cybercleaner.app.domain.model.SimilarGroup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Motor de análisis local de la galería. Lo ejecuta [com.cybercleaner.app.worker.PhotoAnalysisWorker]
 * en segundo plano y publica el progreso/resultado en [state].
 */
@Singleton
class PhotoAnalysisRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: ContentResolver,
    private val analyzer: ImageSimilarityAnalyzer,
) {
    private val _state = MutableStateFlow<PhotoAnalysisState>(PhotoAnalysisState.Idle)
    val state: StateFlow<PhotoAnalysisState> = _state.asStateFlow()

    private data class Candidate(
        val id: Long,
        val uri: Uri,
        val name: String,
        val size: Long,
        val dateTakenMs: Long,
        val width: Int,
        val height: Int,
        val isScreenshot: Boolean,
    )

    private data class Metrics(
        val candidate: Candidate,
        val laplacian: Double,
        val exposure: Float,
        val hash: Long,
    )

    fun markQueued() {
        _state.value = PhotoAnalysisState.Running(0, 0, "En cola…")
    }

    fun fail(message: String?) {
        _state.value = PhotoAnalysisState.Error(message ?: "Error desconocido")
    }

    fun reset() {
        _state.value = PhotoAnalysisState.Idle
    }

    suspend fun analyze(maxPhotos: Int = 3000) = withContext(Dispatchers.Default) {
        try {
            _state.value = PhotoAnalysisState.Running(0, 0, "Leyendo galería…")
            val candidates = queryImages(maxPhotos)
            val runId = System.currentTimeMillis()
            if (candidates.isEmpty()) {
                _state.value = PhotoAnalysisState.Done(PhotoAnalysisResult(runId, emptyList(), emptyList(), 0))
                return@withContext
            }

            // Fase 1: nitidez, exposición y huella perceptual
            val metrics = ArrayList<Metrics>(candidates.size)
            var done = 0
            for (chunk in candidates.chunked(PARALLELISM)) {
                val results = chunk.map { c -> async { measure(c) } }.awaitAll()
                metrics += results.filterNotNull()
                done += chunk.size
                _state.value = PhotoAnalysisState.Running(done, candidates.size, "Midiendo nitidez y huellas")
            }

            // Fase 2: agrupar similares
            val byId = metrics.associateBy { it.candidate.id }
            val clusters = analyzer.cluster(
                metrics.map {
                    PhotoSignature(it.candidate.id, it.candidate.dateTakenMs, it.candidate.width, it.candidate.height, it.hash)
                }
            )
            val memberIds = clusters.flatten()

            // Fase 3: rostros solo en las fotos que están en grupos
            val faceScores = HashMap<Long, Float?>()
            var faceDone = 0
            for (chunk in memberIds.chunked(2)) {
                val results = chunk.map { id -> async { id to faceScore(byId.getValue(id).candidate) } }.awaitAll()
                results.forEach { (id, score) -> faceScores[id] = score }
                faceDone += chunk.size
                _state.value = PhotoAnalysisState.Running(faceDone, memberIds.size, "Eligiendo la mejor toma")
            }

            fun toItem(m: Metrics, face: Float?): PhotoItem {
                val sharp = BlurDetector.normalizedScore(m.laplacian)
                return PhotoItem(
                    id = m.candidate.id,
                    uri = m.candidate.uri,
                    name = m.candidate.name,
                    sizeBytes = m.candidate.size,
                    dateTakenMs = m.candidate.dateTakenMs,
                    width = m.candidate.width,
                    height = m.candidate.height,
                    laplacianVariance = m.laplacian,
                    sharpnessScore = sharp,
                    isBlurry = BlurDetector.isBlurry(m.laplacian) && !m.candidate.isScreenshot,
                    exposureScore = m.exposure,
                    faceScore = face,
                    qualityScore = analyzer.qualityScore(sharp, m.exposure, face),
                )
            }

            val groups = clusters.mapIndexed { index, ids ->
                val items = ids.map { id -> toItem(byId.getValue(id), faceScores[id]) }
                val best = items.maxWith(compareBy<PhotoItem> { it.qualityScore }.thenBy { it.sizeBytes })
                SimilarGroup(index, items.sortedBy { it.dateTakenMs }, best.id)
            }.sortedByDescending { g -> g.removable.sumOf { it.sizeBytes } }

            val memberSet = memberIds.toSet()
            val blurry = metrics
                .filter { it.candidate.id !in memberSet }
                .map { toItem(it, null) }
                .filter { it.isBlurry }
                .sortedBy { it.laplacianVariance }

            _state.value = PhotoAnalysisState.Done(PhotoAnalysisResult(runId, groups, blurry, metrics.size))
        } catch (e: CancellationException) {
            _state.value = PhotoAnalysisState.Idle
            throw e
        }
        Unit
    }

    /** Quita de los resultados las fotos ya borradas (sin volver a analizar). */
    fun removeDeleted(ids: Set<Long>) {
        val current = _state.value as? PhotoAnalysisState.Done ?: return
        val groups = current.result.groups.mapNotNull { g ->
            val remaining = g.photos.filter { it.id !in ids }
            if (remaining.size < 2) null
            else {
                val best = remaining.firstOrNull { it.id == g.bestPhotoId } ?: remaining.maxBy { it.qualityScore }
                g.copy(photos = remaining, bestPhotoId = best.id)
            }
        }
        val blurry = current.result.blurryPhotos.filter { it.id !in ids }
        _state.value = PhotoAnalysisState.Done(current.result.copy(groups = groups, blurryPhotos = blurry))
    }

    private fun measure(c: Candidate): Metrics? {
        val bmp = BitmapLoader.decode(context, c.uri, BlurDetector.TARGET_SIZE) ?: return null
        return try {
            Metrics(
                candidate = c,
                laplacian = BlurDetector.laplacianVariance(bmp),
                exposure = ExposureAnalyzer.analyze(bmp).score,
                hash = analyzer.dHash(bmp),
            )
        } finally {
            bmp.recycle()
        }
    }

    private suspend fun faceScore(c: Candidate): Float? {
        val bmp = BitmapLoader.decode(context, c.uri, 720) ?: return null
        return try {
            analyzer.faceQuality(bmp)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun queryImages(maxPhotos: Int): List<Candidate> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, maxPhotos)
        }
        val out = ArrayList<Candidate>()
        resolver.query(collection, projection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            while (c.moveToNext()) {
                val width = c.getInt(iW)
                val height = c.getInt(iH)
                if (width in 1..199 || height in 1..199) continue
                val id = c.getLong(iId)
                val taken = c.getLong(iTaken).takeIf { it > 0 } ?: (c.getLong(iAdded) * 1000L)
                val bucket = c.getString(iBucket)?.lowercase().orEmpty()
                out += Candidate(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = c.getString(iName) ?: "foto_$id",
                    size = c.getLong(iSize),
                    dateTakenMs = taken,
                    width = width,
                    height = height,
                    isScreenshot = bucket.contains("screenshot") || bucket.contains("captura"),
                )
            }
        }
        return out
    }

    private companion object {
        const val PARALLELISM = 4
    }
}
