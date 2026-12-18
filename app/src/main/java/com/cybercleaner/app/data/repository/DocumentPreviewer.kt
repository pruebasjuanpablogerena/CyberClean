package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import com.cybercleaner.app.domain.model.MediaFile
import com.cybercleaner.app.domain.model.PreviewKind
import com.cybercleaner.app.domain.model.previewKind
import com.cybercleaner.app.util.formatBytes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ApkDetails(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val installedVersion: String?,
    val icon: Bitmap?,
)

data class AudioDetails(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val bitrateKbps: Int,
    val art: Bitmap?,
)

sealed interface DocPreview {
    data class Image(val uri: Uri) : DocPreview
    data class Video(val uri: Uri) : DocPreview
    data class Audio(val uri: Uri, val details: AudioDetails) : DocPreview
    data class Pdf(val uri: Uri) : DocPreview
    data class Text(val content: String, val truncated: Boolean) : DocPreview
    data class Listing(val title: String, val entries: List<String>, val truncated: Boolean) : DocPreview
    data class Apk(val details: ApkDetails) : DocPreview
    data class Hex(val typeLabel: String, val dump: String) : DocPreview
    data class Unsupported(val message: String) : DocPreview
}

/** Genera previsualizaciones para casi cualquier archivo, para que el usuario vea QUÉ va a borrar. */
@Singleton
class DocumentPreviewer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: ContentResolver,
) {
    suspend fun load(file: MediaFile): DocPreview = withContext(Dispatchers.IO) {
        try {
            when (file.previewKind) {
                PreviewKind.IMAGE -> DocPreview.Image(file.uri)
                PreviewKind.VIDEO -> DocPreview.Video(file.uri)
                PreviewKind.AUDIO -> DocPreview.Audio(file.uri, readAudio(file.uri))
                PreviewKind.PDF -> DocPreview.Pdf(file.uri)
                PreviewKind.TEXT -> readText(file.uri)
                PreviewKind.OFFICE -> readOffice(file)
                PreviewKind.APK -> readApk(file)
                PreviewKind.ARCHIVE -> readArchive(file)
                PreviewKind.OTHER -> readHex(file.uri)
            }
        } catch (e: Throwable) {
            DocPreview.Unsupported("No se pudo abrir el archivo: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ───────────── Audio ─────────────

    private fun readAudio(uri: Uri): AudioDetails {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            val art = r.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
            AudioDetails(
                title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                bitrateKbps = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L).toInt() / 1000,
                art = art,
            )
        } catch (e: Exception) {
            AudioDetails(null, null, null, 0L, 0, null)
        } finally {
            r.release()
        }
    }

    // ───────────── Texto y Office ─────────────

    private fun readText(uri: Uri): DocPreview {
        val bytes = resolver.openInputStream(uri)?.use { it.readUpTo(MAX_TEXT_BYTES + 1) } ?: ByteArray(0)
        val truncated = bytes.size > MAX_TEXT_BYTES
        val text = String(bytes, 0, minOf(bytes.size, MAX_TEXT_BYTES), Charsets.UTF_8)
        return DocPreview.Text(text, truncated)
    }

    private fun readOffice(file: MediaFile): DocPreview {
        val name = file.name.lowercase()
        return when {
            name.endsWith(".docx") -> readDocx(file.uri)
            name.endsWith(".xlsx") -> readOfficeSample(file.uri, "xlsx")
            name.endsWith(".pptx") -> readOfficeSample(file.uri, "pptx")
            name.endsWith(".odt") || name.endsWith(".ods") || name.endsWith(".odp") -> readOpenDocument(file.uri)
            else -> listZip(file.uri, "Contenido del libro electrónico")
        }
    }

    private fun readDocx(uri: Uri): DocPreview {
        var xml: String? = null
        ZipInputStream(resolver.openInputStream(uri)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    xml = String(zip.readUpTo(MAX_XML_BYTES), Charsets.UTF_8)
                    break
                }
                entry = zip.nextEntry
            }
        }
        val raw = xml ?: return DocPreview.Unsupported("El DOCX no contiene texto legible.")
        val text = raw.replace("</w:p>", "\n").replace("<w:tab/>", "\t").replace(Regex("<[^>]+>"), "").let(::decodeEntities).trim()
        return DocPreview.Text(text.take(MAX_TEXT_CHARS).ifBlank { "(Documento sin texto)" }, text.length > MAX_TEXT_CHARS)
    }

    private fun readOpenDocument(uri: Uri): DocPreview {
        var xml: String? = null
        ZipInputStream(resolver.openInputStream(uri)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "content.xml") { xml = String(zip.readUpTo(MAX_XML_BYTES), Charsets.UTF_8); break }
                entry = zip.nextEntry
            }
        }
        val raw = xml ?: return DocPreview.Unsupported("El documento no contiene texto legible.")
        val text = raw.replace(Regex("</text:(p|h)>"), "\n").replace(Regex("<[^>]+>"), "").let(::decodeEntities).trim()
        return DocPreview.Text(text.take(MAX_TEXT_CHARS).ifBlank { "(Documento sin texto)" }, text.length > MAX_TEXT_CHARS)
    }

    private fun readOfficeSample(uri: Uri, type: String): DocPreview {
        val isXlsx = type == "xlsx"
        val sheets = mutableListOf<String>()
        val texts = mutableListOf<String>()
        var slideCount = 0
        ZipInputStream(resolver.openInputStream(uri)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    isXlsx && name == "xl/workbook.xml" -> {
                        val xml = String(zip.readUpTo(MAX_XML_BYTES), Charsets.UTF_8)
                        Regex("<sheet [^>]*name=\"([^\"]+)\"").findAll(xml).forEach { sheets += "Hoja: ${decodeEntities(it.groupValues[1])}" }
                    }
                    isXlsx && name == "xl/sharedStrings.xml" -> {
                        val xml = String(zip.readUpTo(MAX_XML_BYTES), Charsets.UTF_8)
                        Regex("<t[^>]*>([^<]*)</t>").findAll(xml).take(60).forEach { texts += decodeEntities(it.groupValues[1]) }
                    }
                    !isXlsx && name.startsWith("ppt/slides/slide") && name.endsWith(".xml") -> {
                        slideCount++
                        if (texts.size < 60) {
                            val xml = String(zip.readUpTo(MAX_XML_BYTES), Charsets.UTF_8)
                            Regex("<a:t>([^<]*)</a:t>").findAll(xml).take(6).forEach { texts += decodeEntities(it.groupValues[1]) }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val entries = buildList {
            if (!isXlsx) add("Diapositivas: $slideCount")
            addAll(sheets)
            if (texts.isNotEmpty()) { add("— Muestra de contenido —"); addAll(texts.filter { it.isNotBlank() }) }
        }
        return DocPreview.Listing(if (isXlsx) "Libro de Excel" else "Presentación", entries, texts.size >= 60)
    }

    // ───────────── APK ─────────────

    private fun readApk(file: MediaFile): DocPreview {
        val apk = localFile(file, MAX_COPY_BYTES) ?: return DocPreview.Unsupported("No se pudo leer el APK (¿concediste «Acceso a todos los archivos»?).")
        try {
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_PERMISSIONS)
                ?: return DocPreview.Unsupported("APK dañado o no válido.")
            val appInfo = info.applicationInfo
            appInfo?.sourceDir = apk.absolutePath
            appInfo?.publicSourceDir = apk.absolutePath
            val icon = runCatching { appInfo?.loadIcon(pm)?.toBitmap(96, 96) }.getOrNull()
            val installed = runCatching { pm.getPackageInfo(info.packageName, 0).versionName }.getOrNull()
            return DocPreview.Apk(
                ApkDetails(
                    label = appInfo?.loadLabel(pm)?.toString() ?: file.name,
                    packageName = info.packageName,
                    versionName = info.versionName ?: "?",
                    versionCode = info.longVersionCode,
                    minSdk = appInfo?.minSdkVersion ?: 0,
                    targetSdk = appInfo?.targetSdkVersion ?: 0,
                    permissions = info.requestedPermissions?.map { it.substringAfterLast('.') }.orEmpty(),
                    installedVersion = installed,
                    icon = icon,
                )
            )
        } finally {
            if (apk.parentFile == context.cacheDir) apk.delete()
        }
    }

    // ───────────── Comprimidos ─────────────

    private fun readArchive(file: MediaFile): DocPreview {
        val name = file.name.lowercase()
        return when {
            name.endsWith(".zip") || name.endsWith(".jar") || name.endsWith(".cbz") -> listZip(file.uri, "Contenido del ZIP")
            name.endsWith(".tar") || name.endsWith(".tar.gz") || name.endsWith(".tgz") -> listTar(file, gz = !name.endsWith(".tar"))
            name.endsWith(".gz") -> DocPreview.Listing("Archivo GZIP", listOf("Un único archivo comprimido: ${file.name.removeSuffix(".gz")}", "Tamaño comprimido: ${formatBytes(file.sizeBytes)}"), false)
            name.endsWith(".7z") -> list7z(file)
            name.endsWith(".rar") || name.endsWith(".cbr") -> listRar(file)
            else -> listZip(file.uri, "Contenido")
        }
    }

    private fun listZip(uri: Uri, title: String): DocPreview {
        val entries = mutableListOf<String>()
        var truncated = false
        ZipInputStream(resolver.openInputStream(uri)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entries.size >= MAX_ENTRIES) { truncated = true; break }
                entries += if (entry.isDirectory) "📁 ${entry.name}" else entry.name
                entry = zip.nextEntry
            }
        }
        return DocPreview.Listing(title, entries, truncated)
    }

    private fun listTar(file: MediaFile, gz: Boolean): DocPreview {
        val entries = mutableListOf<String>()
        var truncated = false
        val raw = BufferedInputStream(resolver.openInputStream(file.uri))
        val stream: InputStream = if (gz) org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream(raw) else raw
        org.apache.commons.compress.archivers.tar.TarArchiveInputStream(stream).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                if (entries.size >= MAX_ENTRIES) { truncated = true; break }
                entries += if (e.isDirectory) "📁 ${e.name}" else "${e.name}  (${formatBytes(e.size)})"
            }
        }
        return DocPreview.Listing("Contenido del TAR", entries, truncated)
    }

    @Suppress("DEPRECATION")
    private fun list7z(file: MediaFile): DocPreview {
        val local = localFile(file, MAX_COPY_BYTES) ?: return DocPreview.Unsupported("No se pudo leer el archivo 7z.")
        val entries = mutableListOf<String>()
        var truncated = false
        try {
            org.apache.commons.compress.archivers.sevenz.SevenZFile(local).use { sz ->
                while (true) {
                    val e = sz.nextEntry ?: break
                    if (entries.size >= MAX_ENTRIES) { truncated = true; break }
                    entries += if (e.isDirectory) "📁 ${e.name}" else "${e.name}  (${formatBytes(e.size)})"
                }
            }
        } catch (e: Exception) {
            return DocPreview.Unsupported("No se pudo listar el 7z (¿cifrado?): ${e.message}")
        } finally {
            if (local.parentFile == context.cacheDir) local.delete()
        }
        return DocPreview.Listing("Contenido del 7z", entries, truncated)
    }

    private fun listRar(file: MediaFile): DocPreview {
        val local = localFile(file, MAX_COPY_BYTES) ?: return DocPreview.Unsupported("No se pudo leer el archivo RAR.")
        val entries = mutableListOf<String>()
        var truncated = false
        try {
            com.github.junrar.Archive(local).use { rar ->
                for (h in rar.fileHeaders) {
                    if (entries.size >= MAX_ENTRIES) { truncated = true; break }
                    entries += if (h.isDirectory) "📁 ${h.fileName}" else "${h.fileName}  (${formatBytes(h.fullUnpackSize)})"
                }
            }
        } catch (e: Throwable) {
            return DocPreview.Unsupported("No se pudo listar el RAR (puede ser RAR5 o estar cifrado): ${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (local.parentFile == context.cacheDir) local.delete()
        }
        return DocPreview.Listing("Contenido del RAR", entries, truncated)
    }

    // ───────────── Desconocidos: firma + volcado hexadecimal ─────────────

    private fun readHex(uri: Uri): DocPreview {
        val bytes = resolver.openInputStream(uri)?.use { it.readUpTo(512) } ?: return DocPreview.Unsupported("No se pudo leer el archivo.")
        val sb = StringBuilder()
        for (offset in bytes.indices step 16) {
            val line = bytes.copyOfRange(offset, minOf(offset + 16, bytes.size))
            sb.append(String.format("%04X  ", offset))
            sb.append(line.joinToString(" ") { String.format("%02X", it) }.padEnd(47))
            sb.append("  ")
            sb.append(line.map { b -> val c = b.toInt() and 0xFF; if (c in 32..126) c.toChar() else '.' }.joinToString(""))
            sb.append('\n')
        }
        return DocPreview.Hex(detectSignature(bytes), sb.toString())
    }

    private fun detectSignature(b: ByteArray): String {
        fun starts(vararg v: Int) = b.size >= v.size && v.indices.all { (b[it].toInt() and 0xFF) == v[it] }
        return when {
            starts(0x7F, 0x45, 0x4C, 0x46) -> "Ejecutable/biblioteca ELF"
            starts(0x53, 0x51, 0x4C, 0x69) -> "Base de datos SQLite"
            starts(0x4D, 0x5A) -> "Ejecutable de Windows (EXE/DLL)"
            starts(0x50, 0x4B) -> "Archivo ZIP (o derivado)"
            starts(0x52, 0x61, 0x72, 0x21) -> "Archivo RAR"
            starts(0x37, 0x7A, 0xBC, 0xAF) -> "Archivo 7z"
            starts(0x25, 0x50, 0x44, 0x46) -> "Documento PDF"
            starts(0xFF, 0xD8, 0xFF) -> "Imagen JPEG"
            starts(0x89, 0x50, 0x4E, 0x47) -> "Imagen PNG"
            starts(0x1F, 0x8B) -> "Archivo GZIP"
            starts(0x64, 0x65, 0x78, 0x0A) -> "Código Dalvik (DEX)"
            else -> "Tipo no reconocido"
        }
    }

    // ───────────── Utilidades ─────────────

    /** Archivo local legible: la ruta real si existe, o una copia temporal en caché (hasta [limit] bytes). */
    private fun localFile(file: MediaFile, limit: Long): File? {
        file.path?.let { p -> File(p).takeIf { it.exists() && it.canRead() }?.let { return it } }
        if (file.sizeBytes > limit) return null
        val out = File(context.cacheDir, "preview_${System.nanoTime()}_${file.name.takeLast(40).replace('/', '_')}")
        return try {
            resolver.openInputStream(file.uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            out.takeIf { it.length() > 0 }
        } catch (e: Exception) {
            out.delete(); null
        }
    }

    private fun InputStream.readUpTo(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (total < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - total))
            if (n <= 0) break
            out.write(buffer, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun decodeEntities(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private companion object {
        const val MAX_TEXT_BYTES = 12 * 1024
        const val MAX_XML_BYTES = 2 * 1024 * 1024
        const val MAX_TEXT_CHARS = 8000
        const val MAX_ENTRIES = 300
        const val MAX_COPY_BYTES = 300L * 1024 * 1024
    }
}
