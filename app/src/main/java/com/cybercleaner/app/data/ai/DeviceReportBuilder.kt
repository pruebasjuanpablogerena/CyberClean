package com.cybercleaner.app.data.ai

import com.cybercleaner.app.data.repository.FileScannerRepository
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.data.repository.PhotoAnalysisRepository
import com.cybercleaner.app.data.repository.SystemCleanerRepository
import com.cybercleaner.app.domain.model.PhotoAnalysisState
import com.cybercleaner.app.util.formatBytes
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resume el estado del teléfono en texto para dárselo a la IA. Por privacidad solo incluye tamaños,
 * categorías y (opcionalmente) nombres de archivo; jamás contenido de fotos, videos o documentos.
 */
@Singleton
class DeviceReportBuilder @Inject constructor(
    private val systemCleaner: SystemCleanerRepository,
    private val fileScanner: FileScannerRepository,
    private val photoAnalysis: PhotoAnalysisRepository,
    private val permissions: PermissionRepository,
) {
    suspend fun build(includeFileNames: Boolean): String {
        val perms = permissions.readNow()
        val storage = systemCleaner.readStorage()
        val ram = systemCleaner.readRam()
        return buildString {
            appendLine("INFORME DEL DISPOSITIVO")
            appendLine("- Almacenamiento: ${formatBytes(storage.usedBytes)} usados de ${formatBytes(storage.totalBytes)} (${formatBytes(storage.freeBytes)} libres, ${(storage.usedFraction * 100).toInt()} % lleno)")
            appendLine("- RAM: ${formatBytes(ram.usedBytes)} usados de ${formatBytes(ram.totalBytes)}${if (ram.lowMemory) " (memoria baja)" else ""}")

            fileScanner.lastJunkScan.value?.let { junk ->
                appendLine("- Basura detectada: ${formatBytes(junk.totalBytes)} en ${junk.items.size} elementos")
                junk.byCategory.forEach { (cat, items) -> appendLine("    · ${cat.label}: ${formatBytes(items.sumOf { it.sizeBytes })}") }
            } ?: appendLine("- Basura: aún no se ha ejecutado la limpieza profunda")

            when (val photos = photoAnalysis.state.value) {
                is PhotoAnalysisState.Done -> appendLine(
                    "- Fotos analizadas: ${photos.result.analyzedCount}; ${photos.result.groups.size} grupos similares y ${photos.result.blurryPhotos.size} borrosas; recuperables ${formatBytes(photos.result.reclaimableBytes)}"
                )
                else -> appendLine("- Fotos: aún sin analizar")
            }

            if (perms.media || perms.allFiles) {
                val large = runCatching { fileScanner.queryLargeFiles(limit = 15) }.getOrDefault(emptyList())
                if (large.isNotEmpty()) {
                    appendLine("- Archivos más grandes (>50 MB):")
                    large.forEachIndexed { i, f ->
                        val label = if (includeFileNames) f.name else "${f.mimeType.ifBlank { "archivo" }} #${i + 1}"
                        appendLine("    · $label — ${formatBytes(f.sizeBytes)}")
                    }
                }
                val docs = runCatching { fileScanner.queryDocuments(limit = 500) }.getOrDefault(emptyList())
                if (docs.isNotEmpty()) appendLine("- Documentos/descargas antiguas: ${docs.size} archivos, ${formatBytes(docs.sumOf { it.sizeBytes })}")
            }

            if (perms.usageStats) {
                val cutoff = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
                val unused = runCatching { systemCleaner.listInstalledApps() }.getOrDefault(emptyList())
                    .filter { it.lastUsedMs < cutoff }.sortedByDescending { it.sizeBytes }.take(10)
                if (unused.isNotEmpty()) {
                    appendLine("- Apps sin usar en 30 días (mayores):")
                    unused.forEach { appendLine("    · ${it.label} — ${formatBytes(it.sizeBytes)}") }
                }
            }
        }
    }
}
