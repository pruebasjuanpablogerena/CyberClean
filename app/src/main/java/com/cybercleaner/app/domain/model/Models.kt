package com.cybercleaner.app.domain.model

import android.net.Uri

data class StorageInfo(val totalBytes: Long, val usedBytes: Long, val freeBytes: Long) {
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

data class RamInfo(val totalBytes: Long, val usedBytes: Long, val availableBytes: Long, val lowMemory: Boolean) {
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

enum class JunkCategory(val label: String, val description: String) {
    TEMP("Archivos temporales", "Archivos .tmp, descargas incompletas y residuos"),
    LOG("Registros", "Archivos .log que las apps dejan en el almacenamiento"),
    CACHE("Caché y miniaturas", "Carpetas .cache, .thumbnails y bases de miniaturas huérfanas"),
    OBSOLETE_APK("APKs obsoletos", "Instaladores que ya tienes instalados en igual o mayor versión"),
    MESSAGING("Temporales de mensajería", "Estados de WhatsApp en caché y similares"),
    EMPTY_FOLDER("Carpetas vacías", "Carpetas sin contenido")
}

data class JunkItem(
    val path: String,
    val sizeBytes: Long,
    val category: JunkCategory,
    val isDirectory: Boolean = false,
)

data class JunkScanResult(val items: List<JunkItem>) {
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
    val byCategory: Map<JunkCategory, List<JunkItem>> get() = items.groupBy { it.category }
}

data class MediaFile(
    val id: Long,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val dateModifiedSec: Long,
    val durationMs: Long = 0L,
    val relativePath: String = "",
    val path: String? = null,
) {
    val key: String get() = uri.toString()
}

data class ReclaimEntry(val timestamp: Long, val bytes: Long)

/** Carpeta (álbum) con imágenes. [path] es la ruta relativa de MediaStore, p. ej. "DCIM/Camera/". */
data class PhotoAlbum(val path: String, val name: String, val count: Int, val coverUri: Uri?)

data class PhotoItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val laplacianVariance: Double,
    val sharpnessScore: Float,
    val isBlurry: Boolean,
    val exposureScore: Float,
    val faceScore: Float?,
    val qualityScore: Float,
    val compositionScore: Float = 0.5f,
    val noiseLevel: Float = 0f,
    val tiltDeg: Float? = null,
    val faceCount: Int = 0,
    val eyesClosed: Boolean = false,
    val smiling: Boolean = false,
    val faceCut: Boolean = false,
    val favorite: Boolean = false,
    /** Motivo por el que se considera de mala calidad (borrosa, casi negra...), o null. */
    val lowQualityReason: String? = null,
    /** Problemas detectados (ojos cerrados, horizonte inclinado, mucho ruido...). */
    val issues: List<String> = emptyList(),
) {
    val megapixels: Float get() = width * height / 1_000_000f
}

enum class GroupKind(val label: String) { BURST("Ráfaga"), DUPLICATE("Duplicadas / copias") }

/**
 * @property reason por qué se eligió la mejor foto.
 * @property notes explicación por foto (por qué es peor que la mejor).
 * @property safeIds fotos que se recomienda borrar con seguridad (claramente peores o copias idénticas).
 */
data class SimilarGroup(
    val id: Int,
    val photos: List<PhotoItem>,
    val bestPhotoId: Long,
    val kind: GroupKind = GroupKind.BURST,
    val reason: String = "",
    val notes: Map<Long, String> = emptyMap(),
    val safeIds: Set<Long> = emptySet(),
) {
    val best: PhotoItem get() = photos.first { it.id == bestPhotoId }
    val removable: List<PhotoItem> get() = photos.filter { it.id != bestPhotoId }
}

data class PhotoAnalysisResult(
    val runId: Long,
    val groups: List<SimilarGroup>,
    val blurryPhotos: List<PhotoItem>,
    val analyzedCount: Int,
    val skippedCount: Int = 0,
) {
    val reclaimableBytes: Long
        get() = groups.sumOf { g -> g.removable.sumOf { it.sizeBytes } } + blurryPhotos.sumOf { it.sizeBytes }
}

sealed interface PhotoAnalysisState {
    data object Idle : PhotoAnalysisState
    data class Running(val done: Int, val total: Int, val phase: String) : PhotoAnalysisState
    data class Done(val result: PhotoAnalysisResult) : PhotoAnalysisState
    data class Error(val message: String) : PhotoAnalysisState
}

data class BackgroundApp(val packageName: String, val label: String, val lastUsedMs: Long)

data class AppInfo(
    val packageName: String,
    val label: String,
    val lastUsedMs: Long,
    val sizeBytes: Long,
    val cacheBytes: Long,
)

data class ScanSummary(
    val junkBytes: Long,
    val junkCount: Int,
    val junkByCategory: Map<JunkCategory, Long>,
    val videoBytes: Long,
    val videoCount: Int,
    val largeBytes: Long,
    val largeCount: Int,
    val docBytes: Long,
    val docCount: Int,
    val allFilesGranted: Boolean,
)
