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
import com.cybercleaner.app.domain.model.PhotoAlbum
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

    /**
     * "Píldora venenosa": si la app muere (fallo nativo, falta de memoria, el sistema la cierra) mientras se procesa una
     * foto, esa foto queda marcada. A la 2ª vez se omite para que el análisis pueda terminar.
     */
    private class AnalysisGuard(context: Context) {
        private val prefs = context.getSharedPreferences("analysis_guard", Context.MODE_PRIVATE)
        private val inflight = HashSet<String>()

        @Synchronized
        fun promoteStuck(): Set<String> {
            val stuck = prefs.getStringSet(KEY_INFLIGHT, emptySet()).orEmpty()
            val suspect = HashSet(prefs.getStringSet(KEY_SUSPECT, emptySet()).orEmpty())
            val bad = HashSet(prefs.getStringSet(KEY_BAD, emptySet()).orEmpty())
            for (id in stuck) if (id in suspect) bad += id else suspect += id
            prefs.edit().putStringSet(KEY_SUSPECT, suspect).putStringSet(KEY_BAD, bad)
                .putStringSet(KEY_INFLIGHT, emptySet()).commit()
            inflight.clear()
            return bad
        }

        @Synchronized
        fun enter(id: Long) {
            inflight += id.toString()
            prefs.edit().putStringSet(KEY_INFLIGHT, HashSet(inflight)).commit()
        }

        @Synchronized
        fun leave(id: Long) {
            inflight -= id.toString()
            prefs.edit().putStringSet(KEY_INFLIGHT, HashSet(inflight)).apply()
        }

        private companion object {
            const val KEY_INFLIGHT = "inflight"
            const val KEY_SUSPECT = "suspect"
            const val KEY_BAD = "bad"
        }
    }

    private val guard = AnalysisGuard(context)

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

    /** Lista las carpetas que contienen imágenes, de la que tiene más fotos a la que tiene menos. */
    suspend fun listAlbums(): List<PhotoAlbum> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH)
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        }
        val counts = LinkedHashMap<String, Int>()
        val covers = HashMap<String, Uri>()
        resolver.query(collection, projection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iPath = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            while (c.moveToNext()) {
                val path = c.getString(iPath)?.takeIf { it.isNotBlank() } ?: continue
                counts[path] = (counts[path] ?: 0) + 1
                if (path !in covers) covers[path] = ContentUris.withAppendedId(collection, c.getLong(iId))
            }
        }
        counts.map { (path, n) ->
            val parts = path.trimEnd('/').split('/')
            val name = if (parts.size > 1) "${parts.last()}  ·  ${parts.dropLast(1).joinToString("/")}" else parts.last()
            PhotoAlbum(path, name, n, covers[path])
        }.sortedByDescending { it.count }
    }

    /**
     * @param folders rutas relativas a analizar (vacío = toda la galería, con tope de [maxPhotos]).
     * @param includeSubfolders si es true también se analizan las subcarpetas de cada ruta.
     */
    suspend fun analyze(
        maxPhotos: Int = 2000,
        folders: List<String> = emptyList(),
        includeSubfolders: Boolean = true,
    ) = withContext(Dispatchers.Default) {
        try {
            _state.value = PhotoAnalysisState.Running(0, 0, "Leyendo galería…")
            val allCandidates = queryImages(if (folders.isEmpty()) maxPhotos else 8000, folders, includeSubfolders)
            val bad = guard.promoteStuck()
            val candidates = allCandidates.filter { it.id.toString() !in bad }
            val skipped = allCandidates.size - candidates.size
            val runId = System.currentTimeMillis()
            if (candidates.isEmpty()) {
                _state.value = PhotoAnalysisState.Done(PhotoAnalysisResult(runId, emptyList(), emptyList(), 0, skipped))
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

            _state.value = PhotoAnalysisState.Done(PhotoAnalysisResult(runId, groups, blurry, metrics.size, skipped))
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
        guard.enter(c.id)
        try {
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
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            return null
        } finally {
            guard.leave(c.id)
        }
    }

    private suspend fun faceScore(c: Candidate): Float? {
        guard.enter(c.id)
        return try {
            val bmp = BitmapLoader.decode(context, c.uri, 720) ?: return null
            try {
                analyzer.faceQuality(bmp)
            } finally {
                bmp.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } finally {
            guard.leave(c.id)
        }
    }

    private fun queryImages(maxPhotos: Int, folders: List<String>, includeSubfolders: Boolean): List<Candidate> {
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
            if (folders.isNotEmpty()) {
                fun escape(v: String) = v.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
                val clause = folders.joinToString(" OR ") { "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? ESCAPE '\\'" }
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, clause)
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    folders.map { if (includeSubfolders) escape(it) + "%" else escape(it) }.toTypedArray(),
                )
            }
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
        const val PARALLELISM = 3
    }
}
