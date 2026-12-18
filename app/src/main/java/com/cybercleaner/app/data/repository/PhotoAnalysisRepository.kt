package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.cybercleaner.app.data.ml.BitmapLoader
import com.cybercleaner.app.data.ml.BlurDetector
import com.cybercleaner.app.data.ml.CompositionAnalyzer
import com.cybercleaner.app.data.ml.CompositionInfo
import com.cybercleaner.app.data.ml.ExposureAnalyzer
import com.cybercleaner.app.data.ml.FaceReport
import com.cybercleaner.app.data.ml.GrayImage
import com.cybercleaner.app.data.ml.ImageSimilarityAnalyzer
import com.cybercleaner.app.data.ml.PhotoSignature
import com.cybercleaner.app.data.ml.Sharpness
import com.cybercleaner.app.data.ml.SharpnessInfo
import com.cybercleaner.app.domain.model.GroupKind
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
import kotlin.math.abs
import kotlin.math.max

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
        val favorite: Boolean,
    )

    private class Metrics(
        val candidate: Candidate,
        val sharp: SharpnessInfo,
        val exposure: ExposureAnalyzer.Result,
        val comp: CompositionInfo,
        val hash: Long,
        val thumb: ByteArray,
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

            // Fase 1: nitidez (global y por zonas), exposición, encuadre, ruido y huella perceptual
            val metrics = ArrayList<Metrics>(candidates.size)
            var done = 0
            for (chunk in candidates.chunked(PARALLELISM)) {
                val results = chunk.map { c -> async { measure(c) } }.awaitAll()
                metrics += results.filterNotNull()
                done += chunk.size
                _state.value = PhotoAnalysisState.Running(done, candidates.size, "Midiendo nitidez, luz y encuadre")
            }

            // Fase 2: agrupar ráfagas y duplicados (con verificación por correlación)
            _state.value = PhotoAnalysisState.Running(done, candidates.size, "Buscando duplicados y ráfagas")
            val byId = metrics.associateBy { it.candidate.id }
            val clusters = analyzer.cluster(
                metrics.map {
                    PhotoSignature(it.candidate.id, it.candidate.dateTakenMs, it.candidate.width, it.candidate.height, it.hash, it.thumb)
                }
            )
            val memberIds = clusters.flatMap { it.ids }

            // Fase 3: rostros (sonrisa, ojos, cara cortada) solo en fotos que están en grupos
            val faceById = HashMap<Long, FaceReport?>()
            var faceDone = 0
            for (chunk in memberIds.chunked(2)) {
                val results = chunk.map { id -> async { id to faceReport(byId.getValue(id).candidate) } }.awaitAll()
                results.forEach { (id, report) -> faceById[id] = report }
                faceDone += chunk.size
                _state.value = PhotoAnalysisState.Running(faceDone, memberIds.size, "Eligiendo la mejor toma")
            }

            val groups = clusters.mapIndexed { index, cluster ->
                val items = cluster.ids.map { id -> toItem(byId.getValue(id), faceById[id]) }
                buildGroup(index, cluster.kind, items, byId)
            }.sortedByDescending { g -> g.removable.sumOf { it.sizeBytes } }

            val memberSet = memberIds.toSet()
            val lowQuality = metrics
                .filter { it.candidate.id !in memberSet }
                .map { toItem(it, null) }
                .filter { it.isBlurry }
                .sortedBy { it.sharpnessScore }

            _state.value = PhotoAnalysisState.Done(PhotoAnalysisResult(runId, groups, lowQuality, metrics.size, skipped))
        } catch (e: CancellationException) {
            _state.value = PhotoAnalysisState.Idle
            throw e
        }
        Unit
    }

    // ───────────── Construcción de resultados ─────────────

    private fun toItem(m: Metrics, face: FaceReport?): PhotoItem {
        val focus = max(m.sharp.global, m.sharp.focus)
        val sharpness = BlurDetector.normalizedScore(0.6 * m.sharp.focus + 0.4 * m.sharp.global)
        val composition = analyzer.compositionScore(m.comp.thirdsScore, CompositionAnalyzer.tiltScore(m.comp.tiltDeg), face)
        val noise = (m.comp.noise / 5f).coerceIn(0f, 1f)
        val quality = analyzer.qualityScore(sharpness, m.exposure.score, composition, face?.quality, noise)

        val lowReason: String? = if (m.candidate.isScreenshot) null else when {
            BlurDetector.isBlurry(focus) -> "Borrosa o movida"
            m.exposure.mean < 30f && m.exposure.contrast < 35f -> "Casi negra"
            m.exposure.score < 0.22f -> "Muy mal expuesta"
            else -> null
        }

        val issues = buildList {
            if (lowReason != null) add(lowReason)
            if (m.exposure.mean < 55f && lowReason == null) add("Subexpuesta (oscura)")
            if (m.exposure.overExposed > 0.25f) add("Zonas quemadas (sobreexpuesta)")
            m.comp.tiltDeg?.let { if (abs(it) in 2f..12f) add("Horizonte inclinado ${"%.0f".format(abs(it))}°") }
            if (m.comp.noise > 3.5f) add("Mucho ruido/grano")
            if (face?.eyesClosed == true) add("Ojos cerrados")
            if (face?.cutOff == true) add("Cara cortada por el borde")
        }

        return PhotoItem(
            id = m.candidate.id,
            uri = m.candidate.uri,
            name = m.candidate.name,
            sizeBytes = m.candidate.size,
            dateTakenMs = m.candidate.dateTakenMs,
            width = m.candidate.width,
            height = m.candidate.height,
            laplacianVariance = focus,
            sharpnessScore = sharpness,
            isBlurry = lowReason != null,
            exposureScore = m.exposure.score,
            faceScore = face?.quality,
            qualityScore = quality,
            compositionScore = composition,
            noiseLevel = noise,
            tiltDeg = m.comp.tiltDeg,
            faceCount = face?.count ?: 0,
            eyesClosed = face?.eyesClosed ?: false,
            smiling = face?.smiling ?: false,
            faceCut = face?.cutOff ?: false,
            favorite = m.candidate.favorite,
            lowQualityReason = lowReason,
            issues = issues,
        )
    }

    /** Elige la mejor foto y explica por qué; marca como "seguras de borrar" solo las claramente peores o copias idénticas. */
    private fun buildGroup(index: Int, kind: GroupKind, items: List<PhotoItem>, byId: Map<Long, Metrics>): SimilarGroup {
        val maxMp = items.maxOf { it.megapixels }.coerceAtLeast(0.01f)
        fun pickScore(p: PhotoItem): Float =
            p.qualityScore + (if (p.favorite) 0.05f else 0f) + (if (kind == GroupKind.DUPLICATE) 0.12f * (p.megapixels / maxMp) else 0f)

        val best = items.maxWith(compareBy<PhotoItem> { pickScore(it) }.thenBy { it.sizeBytes })
        val others = items.filter { it.id != best.id }

        val strengths = buildList {
            if (others.all { best.sharpnessScore >= it.sharpnessScore + 0.05f }) add("la más nítida")
            if (others.all { best.exposureScore >= it.exposureScore + 0.05f }) add("mejor iluminada")
            if (best.faceCount > 0 && !best.eyesClosed && others.any { it.eyesClosed }) add("ojos abiertos")
            if (best.smiling && others.any { it.faceCount > 0 && !it.smiling }) add("sonríe")
            if (others.all { best.compositionScore >= it.compositionScore + 0.08f }) add("mejor encuadre")
            if (kind == GroupKind.DUPLICATE && others.all { best.megapixels >= it.megapixels }) add("mayor resolución")
            if (best.favorite) add("marcada como favorita")
        }
        val reason = if (strengths.isEmpty()) "Mejor puntuación global" else "Elegida: " + strengths.joinToString(", ")

        val notes = HashMap<Long, String>()
        val safe = HashSet<Long>()
        val bestMetrics = byId[best.id]
        for (o in others) {
            val diffs = buildList {
                if (best.sharpnessScore - o.sharpnessScore > 0.10f) add("más borrosa")
                if (best.exposureScore - o.exposureScore > 0.10f) add("peor iluminada")
                if (o.eyesClosed && !best.eyesClosed) add("ojos cerrados")
                if (best.smiling && !o.smiling && best.faceCount > 0 && o.faceCount > 0) add("sin sonrisa")
                if (o.faceCut && !best.faceCut) add("cara cortada")
                if (abs(o.tiltDeg ?: 0f) - abs(best.tiltDeg ?: 0f) >= 2f) add("horizonte más inclinado")
                if (o.noiseLevel - best.noiseLevel > 0.15f) add("más ruido")
                if (kind == GroupKind.DUPLICATE && o.megapixels < best.megapixels * 0.85f) add("menor resolución")
                if (best.compositionScore - o.compositionScore > 0.15f) add("peor encuadre")
            }
            val oMetrics = byId[o.id]
            val identical = bestMetrics != null && oMetrics != null &&
                bestMetrics.hash == oMetrics.hash && o.width == best.width && o.height == best.height
            val qualityGap = best.qualityScore - o.qualityScore
            when {
                o.favorite -> notes[o.id] = "Favorita: protegida"
                identical -> { notes[o.id] = "Copia idéntica: se puede borrar"; safe += o.id }
                diffs.isNotEmpty() || qualityGap >= 0.03f -> {
                    notes[o.id] = "Peor: " + (diffs.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "puntuación menor")
                    safe += o.id
                }
                else -> notes[o.id] = "Muy parecida a la mejor: revísala antes de borrar"
            }
        }
        return SimilarGroup(index, items.sortedBy { it.dateTakenMs }, best.id, kind, reason, notes, safe)
    }

    /** Quita de los resultados las fotos ya borradas (sin volver a analizar). */
    fun removeDeleted(ids: Set<Long>) {
        val current = _state.value as? PhotoAnalysisState.Done ?: return
        val groups = current.result.groups.mapNotNull { g ->
            val remaining = g.photos.filter { it.id !in ids }
            if (remaining.size < 2) null
            else {
                val best = remaining.firstOrNull { it.id == g.bestPhotoId } ?: remaining.maxBy { it.qualityScore }
                g.copy(photos = remaining, bestPhotoId = best.id, safeIds = g.safeIds.filter { it !in ids && it != best.id }.toSet())
            }
        }
        val lowQuality = current.result.blurryPhotos.filter { it.id !in ids }
        _state.value = PhotoAnalysisState.Done(current.result.copy(groups = groups, blurryPhotos = lowQuality))
    }

    // ───────────── Medición de cada foto ─────────────

    private fun measure(c: Candidate): Metrics? {
        guard.enter(c.id)
        try {
            val bmp = BitmapLoader.decode(context, c.uri, BlurDetector.TARGET_SIZE) ?: return null
            return try {
                val g = GrayImage.from(bmp)
                Metrics(
                    candidate = c,
                    sharp = Sharpness.measure(g),
                    exposure = ExposureAnalyzer.analyze(g),
                    comp = CompositionAnalyzer.analyze(g),
                    hash = analyzer.dHash(g),
                    thumb = analyzer.thumb(g),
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

    private suspend fun faceReport(c: Candidate): FaceReport? {
        guard.enter(c.id)
        return try {
            val bmp = BitmapLoader.decode(context, c.uri, 720) ?: return null
            try {
                analyzer.faceReport(bmp)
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
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.DATE_TAKEN)
            add(MediaStore.Images.Media.DATE_ADDED)
            add(MediaStore.Images.Media.WIDTH)
            add(MediaStore.Images.Media.HEIGHT)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(MediaStore.MediaColumns.IS_FAVORITE)
        }.toTypedArray()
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
            val iFav = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE) else -1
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
                    favorite = iFav >= 0 && c.getInt(iFav) == 1,
                )
            }
        }
        return out
    }

    private companion object {
        const val PARALLELISM = 3
    }
}
