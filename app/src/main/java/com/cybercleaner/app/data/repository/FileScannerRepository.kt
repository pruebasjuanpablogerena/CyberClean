package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import com.cybercleaner.app.domain.model.JunkCategory
import com.cybercleaner.app.domain.model.JunkItem
import com.cybercleaner.app.domain.model.JunkScanResult
import com.cybercleaner.app.domain.model.MediaFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileScannerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: ContentResolver,
    private val packageManager: PackageManager,
) {
    private val _lastJunkScan = MutableStateFlow<JunkScanResult?>(null)
    val lastJunkScan: StateFlow<JunkScanResult?> = _lastJunkScan.asStateFlow()

    private val storageRoot: File get() = Environment.getExternalStorageDirectory()

    // ───────────────────────────── Basura / temporales ─────────────────────────────

    /** Requiere MANAGE_EXTERNAL_STORAGE (acceso a todos los archivos). */
    suspend fun scanJunk(): JunkScanResult = withContext(Dispatchers.IO) {
        val installed = installedVersions()
        val items = ArrayList<JunkItem>()
        walk(storageRoot, 0, items, installed)
        JunkScanResult(items).also { _lastJunkScan.value = it }
    }

    private suspend fun walk(dir: File, depth: Int, out: MutableList<JunkItem>, installed: Map<String, Long>) {
        currentCoroutineContext().ensureActive()
        val children = dir.listFiles() ?: return
        val underAndroid = dir.absolutePath.contains("/Android")
        if (children.isEmpty()) {
            if (depth >= 2 && !underAndroid) {
                out += JunkItem(dir.absolutePath, 0L, JunkCategory.EMPTY_FOLDER, isDirectory = true)
            }
            return
        }
        for (child in children) {
            if (child.isDirectory) {
                if (isProtectedDir(child)) continue
                val category = junkDirCategory(child)
                if (category != null) {
                    val size = directorySize(child)
                    if (size > 0) out += JunkItem(child.absolutePath, size, category, isDirectory = true)
                    continue
                }
                if (child.name.startsWith(".")) continue
                walk(child, depth + 1, out, installed)
            } else {
                classifyFile(child, installed)?.let { out += it }
            }
        }
    }

    private fun isProtectedDir(dir: File): Boolean {
        val path = dir.absolutePath
        val root = storageRoot.absolutePath
        return path == "$root/Android/data" || path == "$root/Android/obb"
    }

    private fun junkDirCategory(dir: File): JunkCategory? = when (dir.name.lowercase()) {
        ".thumbnails" -> JunkCategory.CACHE
        ".cache" -> JunkCategory.CACHE
        ".temp", ".tmp" -> JunkCategory.TEMP
        ".statuses" -> JunkCategory.MESSAGING
        else -> null
    }

    private fun classifyFile(file: File, installed: Map<String, Long>): JunkItem? {
        val name = file.name.lowercase()
        val ext = file.extension.lowercase()
        val category = when {
            ext in TEMP_EXTENSIONS -> JunkCategory.TEMP
            ext == "log" -> JunkCategory.LOG
            ext == "cache" || name.startsWith("thumbdata") -> JunkCategory.CACHE
            ext == "apk" -> if (isObsoleteApk(file, installed)) JunkCategory.OBSOLETE_APK else null
            else -> null
        } ?: return null
        return JunkItem(file.absolutePath, file.length(), category)
    }

    private fun isObsoleteApk(file: File, installed: Map<String, Long>): Boolean {
        val info = packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return false
        val installedVersion = installed[info.packageName] ?: return false
        return installedVersion >= info.longVersionCode
    }

    private fun installedVersions(): Map<String, Long> =
        packageManager.getInstalledPackages(0).associate { it.packageName to it.longVersionCode }

    private fun directorySize(dir: File): Long =
        dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Borra los elementos indicados y devuelve los bytes liberados. */
    suspend fun deleteJunk(items: List<JunkItem>): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        for (item in items) {
            ensureActive()
            val file = File(item.path)
            val ok = if (item.isDirectory && item.category != JunkCategory.EMPTY_FOLDER) {
                file.deleteRecursively()
            } else {
                file.delete()
            }
            if (ok || !file.exists()) freed += item.sizeBytes
        }
        _lastJunkScan.value = _lastJunkScan.value?.let { current ->
            JunkScanResult(current.items.filter { File(it.path).exists() })
        }
        freed
    }

    // ───────────────────────────── MediaStore: videos, documentos, grandes ─────────────────────────────

    suspend fun queryVideos(limit: Int = 300): List<MediaFile> = withContext(Dispatchers.IO) {
        queryMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, null, limit)
    }

    suspend fun queryImages(limit: Int = 400): List<MediaFile> = withContext(Dispatchers.IO) {
        queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null, limit)
    }

    suspend fun queryAudio(limit: Int = 400): List<MediaFile> = withContext(Dispatchers.IO) {
        queryMedia(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null, limit)
    }

    suspend fun queryLargeFiles(minBytes: Long = LARGE_FILE_BYTES, limit: Int = 300): List<MediaFile> =
        withContext(Dispatchers.IO) {
            queryMedia(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.MediaColumns.SIZE} >= ?",
                arrayOf(minBytes.toString()),
                limit,
            )
        }

    /** PDF, Office, ZIP/RAR/7z y descargas con más de 60 días. */
    suspend fun queryDocuments(limit: Int = 500): List<MediaFile> = withContext(Dispatchers.IO) {
        val placeholders = DOCUMENT_MIME_TYPES.joinToString(",") { "?" }
        val sixtyDaysAgoSec = (System.currentTimeMillis() / 1000L) - 60L * 24 * 3600
        val extClauses = DOCUMENT_EXTENSIONS.joinToString(" OR ") { "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?" }
        val selection = "(${MediaStore.MediaColumns.MIME_TYPE} IN ($placeholders) OR $extClauses OR " +
            "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DATE_MODIFIED} < ?)) " +
            "AND ${MediaStore.MediaColumns.SIZE} > 0"
        val args = (DOCUMENT_MIME_TYPES + DOCUMENT_EXTENSIONS.map { "%.$it" } +
            listOf("Download/%", sixtyDaysAgoSec.toString())).toTypedArray()
        queryMedia(MediaStore.Files.getContentUri("external"), selection, args, limit)
    }

    @Suppress("DEPRECATION")
    private fun queryMedia(collection: Uri, selection: String?, args: Array<String>?, limit: Int): List<MediaFile> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATA,
        )
        val bundle = Bundle().apply {
            if (selection != null) putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            if (args != null) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.SIZE))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val out = ArrayList<MediaFile>()
        resolver.query(collection, projection, bundle, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val iDate = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val iDur = c.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val iRel = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val iData = c.getColumnIndex(MediaStore.MediaColumns.DATA)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                out += MediaFile(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = c.getString(iName) ?: "archivo_$id",
                    sizeBytes = c.getLong(iSize),
                    mimeType = c.getString(iMime) ?: "",
                    dateModifiedSec = c.getLong(iDate),
                    durationMs = if (iDur >= 0 && !c.isNull(iDur)) c.getLong(iDur) else 0L,
                    relativePath = if (iRel >= 0) c.getString(iRel).orEmpty() else "",
                    path = if (iData >= 0) c.getString(iData) else null,
                )
            }
        }
        return out
    }

    companion object {
        const val LARGE_FILE_BYTES = 50L * 1024 * 1024
        private val TEMP_EXTENSIONS = setOf("tmp", "temp", "crdownload", "part", "partial")
        private val DOCUMENT_MIME_TYPES = listOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/zip",
            "application/x-zip-compressed",
            "application/x-rar-compressed",
            "application/x-7z-compressed",
            "application/vnd.android.package-archive",
            "application/vnd.rar",
            "application/x-rar",
            "application/x-tar",
            "application/gzip",
            "application/x-gzip",
            "application/vnd.oasis.opendocument.text",
            "application/vnd.oasis.opendocument.spreadsheet",
            "application/vnd.oasis.opendocument.presentation",
            "application/epub+zip",
            "application/rtf",
            "text/csv",
        )
        // Algunos APK/RAR/7z llegan con tipo MIME genérico; se buscan también por extensión
        private val DOCUMENT_EXTENSIONS = listOf("apk", "rar", "7z", "tar", "gz", "tgz", "zip")
    }
}
