package com.cybercleaner.app.domain.model

enum class PreviewKind { IMAGE, VIDEO, AUDIO, PDF, TEXT, OFFICE, APK, ARCHIVE, OTHER }

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "dng", "ico", "wbmp", "jfif")
private val VIDEO_EXT = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "3gpp", "ts", "m4v", "flv", "wmv", "mpg", "mpeg")
private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "oga", "opus", "amr", "mid", "midi", "wma", "3ga", "mka")
private val ARCHIVE_EXT = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "jar", "cbz", "cbr")
private val OFFICE_EXT = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub")
private val TEXT_EXT = setOf(
    "txt", "log", "csv", "json", "xml", "md", "ini", "html", "htm", "js", "kt", "java", "py", "yml", "yaml", "srt", "vtt",
    "conf", "cfg", "properties", "sql", "sh", "bat", "css", "tsv", "rtf", "gradle", "toml", "vcf", "ics",
)

fun previewKindOf(name: String, mimeType: String): PreviewKind {
    val ext = name.substringAfterLast('.', "").lowercase()
    val mime = mimeType.lowercase()
    return when {
        mime.startsWith("image/") || ext in IMAGE_EXT -> PreviewKind.IMAGE
        mime.startsWith("video/") || ext in VIDEO_EXT -> PreviewKind.VIDEO
        mime.startsWith("audio/") || ext in AUDIO_EXT -> PreviewKind.AUDIO
        mime == "application/pdf" || ext == "pdf" -> PreviewKind.PDF
        ext == "apk" || mime == "application/vnd.android.package-archive" -> PreviewKind.APK
        ext in ARCHIVE_EXT || mime.contains("zip") || mime.contains("rar") || mime.contains("7z") || mime.contains("x-tar") -> PreviewKind.ARCHIVE
        ext in OFFICE_EXT -> PreviewKind.OFFICE
        mime.startsWith("text/") || ext in TEXT_EXT -> PreviewKind.TEXT
        else -> PreviewKind.OTHER
    }
}

val MediaFile.previewKind: PreviewKind get() = previewKindOf(name, mimeType)
