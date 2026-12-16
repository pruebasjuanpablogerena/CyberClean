package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.net.Uri
import com.cybercleaner.app.domain.model.MediaFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DocPreview {
    data class Pdf(val uri: Uri) : DocPreview
    data class Text(val content: String, val truncated: Boolean) : DocPreview
    data class Listing(val title: String, val entries: List<String>, val truncated: Boolean) : DocPreview
    data class Unsupported(val message: String) : DocPreview
}

/** Genera previsualizaciones ligeras de documentos para que el usuario verifique antes de borrar. */
@Singleton
class DocumentPreviewer @Inject constructor(
    private val resolver: ContentResolver,
) {
    suspend fun load(file: MediaFile): DocPreview = withContext(Dispatchers.IO) {
        try {
            val name = file.name.lowercase()
            when {
                file.mimeType == "application/pdf" || name.endsWith(".pdf") -> DocPreview.Pdf(file.uri)
                name.endsWith(".docx") -> readDocx(file.uri)
                name.endsWith(".xlsx") || name.endsWith(".pptx") -> readOffice(file.uri, name.endsWith(".xlsx"))
                name.endsWith(".zip") -> listZip(file.uri)
                TEXT_EXTENSIONS.any { name.endsWith(it) } -> readText(file.uri)
                else -> DocPreview.Unsupported("Sin vista previa para este tipo de archivo. Revisa el nombre, tamaño y ruta antes de eliminarlo.")
            }
        } catch (e: Exception) {
            DocPreview.Unsupported("No se pudo abrir el archivo: ${e.message ?: "error desconocido"}")
        }
    }

    private fun readText(uri: Uri): DocPreview {
        val bytes = resolver.openInputStream(uri)?.use { it.readUpTo(MAX_TEXT_BYTES + 1) } ?: ByteArray(0)
        val truncated = bytes.size > MAX_TEXT_BYTES
        val text = String(bytes, 0, minOf(bytes.size, MAX_TEXT_BYTES), Charsets.UTF_8)
        return DocPreview.Text(text, truncated)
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
        val text = raw
            .replace("</w:p>", "\n")
            .replace("<w:tab/>", "\t")
            .replace(Regex("<[^>]+>"), "")
            .let(::decodeEntities)
            .trim()
        val truncated = text.length > MAX_TEXT_CHARS
        return DocPreview.Text(text.take(MAX_TEXT_CHARS).ifBlank { "(Documento sin texto)" }, truncated)
    }

    private fun readOffice(uri: Uri, isXlsx: Boolean): DocPreview {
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
            if (texts.isNotEmpty()) {
                add("— Muestra de contenido —")
                addAll(texts.filter { it.isNotBlank() })
            }
        }
        return DocPreview.Listing(if (isXlsx) "Libro de Excel" else "Presentación", entries, texts.size >= 60)
    }

    private fun listZip(uri: Uri): DocPreview {
        val entries = mutableListOf<String>()
        var truncated = false
        ZipInputStream(resolver.openInputStream(uri)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entries.size >= 200) { truncated = true; break }
                entries += if (entry.isDirectory) "📁 ${entry.name}" else entry.name
                entry = zip.nextEntry
            }
        }
        return DocPreview.Listing("Contenido del ZIP", entries, truncated)
    }

    private fun decodeEntities(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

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

    private companion object {
        const val MAX_TEXT_BYTES = 8 * 1024
        const val MAX_XML_BYTES = 2 * 1024 * 1024
        const val MAX_TEXT_CHARS = 6000
        val TEXT_EXTENSIONS = listOf(".txt", ".log", ".csv", ".json", ".xml", ".md", ".ini", ".html")
    }
}
