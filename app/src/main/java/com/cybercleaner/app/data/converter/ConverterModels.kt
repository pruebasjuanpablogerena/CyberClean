package com.cybercleaner.app.data.converter

import android.net.Uri
import org.json.JSONObject

enum class VideoContainer(val label: String, val ext: String, val mime: String) {
    MP4("MP4", "mp4", "video/mp4"),
    MKV("MKV", "mkv", "video/x-matroska"),
    MOV("MOV", "mov", "video/quicktime"),
    WEBM("WebM", "webm", "video/webm"),
    AVI("AVI", "avi", "video/x-msvideo"),
    GIF("GIF animado", "gif", "image/gif"),
}

enum class VideoCodec(val label: String) {
    H264("H.264 (AVC)"), H265("H.265 (HEVC)"), VP9("VP9"), COPY("Sin recodificar")
}

enum class QualityPreset(val label: String) { HIGH("Alta"), BALANCED("Equilibrada"), SMALL("Más pequeño") }

enum class EncodeSpeed(val label: String, val x26xPreset: String) {
    FAST("Rápido", "veryfast"), BALANCED("Equilibrado", "medium"), BEST("Mejor compresión", "slow")
}

enum class ResolutionCap(val label: String, val height: Int?) {
    ORIGINAL("Original", null), P1080("1080p", 1080), P720("720p", 720), P480("480p", 480), P360("360p", 360)
}

enum class FpsCap(val label: String, val fps: Int?) {
    ORIGINAL("Original", null), FPS30("30 fps", 30), FPS24("24 fps", 24)
}

data class VideoSettings(
    val container: VideoContainer = VideoContainer.MP4,
    val codec: VideoCodec = VideoCodec.H264,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val speed: EncodeSpeed = EncodeSpeed.BALANCED,
    val resolution: ResolutionCap = ResolutionCap.ORIGINAL,
    val fps: FpsCap = FpsCap.ORIGINAL,
    val keepAudio: Boolean = true,
    val audioKbps: Int = 128,
    /** Si no es null, se calcula el bitrate para acercarse a este tamaño (MB). */
    val targetSizeMb: Int? = null,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,
) {
    /** Corrige combinaciones imposibles contenedor/códec. */
    fun normalized(): VideoSettings {
        var c = codec
        when (container) {
            VideoContainer.WEBM -> c = VideoCodec.VP9
            VideoContainer.AVI -> if (c == VideoCodec.VP9 || c == VideoCodec.H265) c = VideoCodec.H264
            VideoContainer.MP4, VideoContainer.MOV -> if (c == VideoCodec.VP9) c = VideoCodec.H264
            VideoContainer.MKV, VideoContainer.GIF -> Unit
        }
        return copy(codec = c)
    }

    companion object {
        /** Interpreta la respuesta JSON de la IA, ignorando valores inválidos. */
        fun fromJson(json: JSONObject, base: VideoSettings = VideoSettings()): VideoSettings {
            fun <E : Enum<E>> parse(name: String, values: Array<E>, fallback: E): E =
                values.firstOrNull { it.name.equals(json.optString(name), ignoreCase = true) } ?: fallback
            val target = if (json.isNull("targetSizeMb")) null else json.optInt("targetSizeMb", 0).takeIf { it in 1..4000 }
            return base.copy(
                container = parse("container", VideoContainer.entries.toTypedArray(), base.container),
                codec = parse("codec", VideoCodec.entries.toTypedArray(), base.codec),
                quality = parse("quality", QualityPreset.entries.toTypedArray(), base.quality),
                resolution = parse("resolution", ResolutionCap.entries.toTypedArray(), base.resolution),
                fps = parse("fps", FpsCap.entries.toTypedArray(), base.fps),
                keepAudio = json.optBoolean("keepAudio", base.keepAudio),
                audioKbps = json.optInt("audioKbps", base.audioKbps).coerceIn(32, 320),
                targetSizeMb = target,
            ).normalized()
        }
    }
}

enum class AudioFormat(val label: String, val ext: String, val mime: String, val lossy: Boolean) {
    MP3("MP3", "mp3", "audio/mpeg", true),
    AAC("AAC (M4A)", "m4a", "audio/mp4", true),
    OGG("OGG Vorbis", "ogg", "audio/ogg", true),
    OPUS("Opus", "opus", "audio/ogg", true),
    FLAC("FLAC (sin pérdida)", "flac", "audio/flac", false),
    WAV("WAV (sin comprimir)", "wav", "audio/x-wav", false),
}

data class AudioSettings(
    val format: AudioFormat = AudioFormat.MP3,
    val kbps: Int = 320,
    val sampleRateHz: Int? = null,
    val mono: Boolean = false,
    val normalize: Boolean = false,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,
) {
    companion object {
        val BITRATES = listOf(64, 96, 128, 160, 192, 256, 320)
    }
}

enum class ResizeMode(val label: String) {
    ORIGINAL("Tamaño original"), PIXELS("Ancho × alto (px)"), PERCENT("Porcentaje"), MAX_SIDE("Lado mayor (px)")
}

enum class ImageFormat(val label: String, val ext: String, val mime: String) {
    JPEG("JPG", "jpg", "image/jpeg"), PNG("PNG", "png", "image/png"), WEBP("WebP", "webp", "image/webp")
}

data class ImageSettings(
    val resizeMode: ResizeMode = ResizeMode.MAX_SIDE,
    val width: Int = 1920,
    val height: Int = 1080,
    val keepAspect: Boolean = true,
    val percent: Int = 50,
    val maxSide: Int = 1920,
    val format: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 85,
    /** Si no es null se ajusta la calidad (y si hace falta la resolución) para no superar estos KB. */
    val targetKb: Int? = null,
)

data class MediaProbe(
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val videoCodec: String?,
    val videoBitrate: Long,
    val fps: Float,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val audioCodec: String?,
) {
    val summary: String
        get() = buildList {
            if (hasVideo) add("${width}×${height}")
            videoCodec?.let { add(it.uppercase()) }
            if (fps > 0f) add("${"%.0f".format(fps)} fps")
            if (videoBitrate > 0) add("${videoBitrate / 1000} kb/s")
            if (!hasVideo && hasAudio) add("Solo audio")
        }.joinToString(" · ")
}

sealed interface ConversionSpec {
    data class Video(val settings: VideoSettings) : ConversionSpec
    data class Audio(val settings: AudioSettings) : ConversionSpec
    data class Image(val settings: ImageSettings) : ConversionSpec
}

enum class TaskState { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

data class ConversionResult(val uri: Uri, val mime: String, val outputBytes: Long)

data class ConversionTask(
    val id: Long,
    val name: String,
    val input: Uri,
    val inputBytes: Long,
    val spec: ConversionSpec,
    val state: TaskState = TaskState.QUEUED,
    val progress: Float = 0f,
    val result: ConversionResult? = null,
    val error: String? = null,
)
