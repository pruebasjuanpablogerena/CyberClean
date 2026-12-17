package com.cybercleaner.app.data.converter

import java.util.Locale

/** Construye los argumentos de FFmpeg (como lista, sin shell: no hace falta escapar espacios). */
object FfmpegCommandBuilder {

    fun video(input: String, output: String, raw: VideoSettings, probe: MediaProbe?): List<String> {
        val s = raw.normalized()
        val a = mutableListOf("-y", "-hide_banner", "-nostdin")
        addTrim(a, s.trimStartMs, s.trimEndMs)
        a += listOf("-i", input)

        if (s.container == VideoContainer.GIF) {
            val h = s.resolution.height ?: 480
            a += listOf(
                "-an", "-loop", "0",
                "-vf", "fps=${s.fps ?: 12},scale=-2:trunc(min($h\\,ih)/2)*2:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse",
            )
            a += output
            return a
        }

        a += listOf("-map", "0:v:0", "-map", "0:a:0?")

        val totalSec = effectiveDurationMs(s.trimStartMs, s.trimEndMs, probe?.durationMs ?: 0L) / 1000.0
        val videoKbps: Int? = when (s.rateMode) {
            RateMode.QUALITY -> null
            RateMode.BITRATE -> s.videoKbps
            RateMode.TARGET_SIZE ->
                if (totalSec <= 0.0) null else {
                    val audioKbps = if (s.keepAudio) s.audioKbps else 0
                    (((s.targetSizeMb * 8192.0) / totalSec) - audioKbps).toInt().coerceAtLeast(150)
                }
        }

        when (s.codec) {
            VideoCodec.COPY -> a += listOf("-c:v", "copy")
            VideoCodec.H264 -> {
                a += listOf("-c:v", "libx264", "-preset", s.speed.x26xPreset, "-pix_fmt", "yuv420p")
                a += rate(videoKbps, crf = when (s.quality) { QualityPreset.HIGH -> 20; QualityPreset.BALANCED -> 23; QualityPreset.SMALL -> 28 })
            }
            VideoCodec.H265 -> {
                a += listOf("-c:v", "libx265", "-preset", s.speed.x26xPreset, "-pix_fmt", "yuv420p", "-x265-params", "log-level=error")
                if (s.container == VideoContainer.MP4 || s.container == VideoContainer.MOV) a += listOf("-tag:v", "hvc1")
                a += rate(videoKbps, crf = when (s.quality) { QualityPreset.HIGH -> 24; QualityPreset.BALANCED -> 28; QualityPreset.SMALL -> 32 })
            }
            VideoCodec.VP9 -> {
                a += listOf("-c:v", "libvpx-vp9", "-row-mt", "1", "-deadline", "good",
                    "-cpu-used", when (s.speed) { EncodeSpeed.FAST -> "5"; EncodeSpeed.BALANCED -> "3"; EncodeSpeed.BEST -> "1" })
                a += if (videoKbps != null) listOf("-b:v", "${videoKbps}k")
                else listOf("-crf", when (s.quality) { QualityPreset.HIGH -> "28"; QualityPreset.BALANCED -> "33"; QualityPreset.SMALL -> "38" }, "-b:v", "0")
            }
        }

        if (s.codec != VideoCodec.COPY) {
            val filters = mutableListOf<String>()
            val cap = s.resolution.height
            filters += if (cap != null) "scale=-2:trunc(min($cap\\,ih)/2)*2" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
            s.fps?.let { filters += "fps=$it" }
            a += listOf("-vf", filters.joinToString(","))
        }

        if (!s.keepAudio) {
            a += "-an"
        } else if (s.codec == VideoCodec.COPY) {
            a += listOf("-c:a", "copy")
        } else {
            a += when (s.container) {
                VideoContainer.WEBM -> listOf("-c:a", "libopus", "-b:a", "${s.audioKbps.coerceAtMost(256)}k")
                VideoContainer.AVI -> listOf("-c:a", "libmp3lame", "-b:a", "${s.audioKbps}k")
                else -> listOf("-c:a", "aac", "-b:a", "${s.audioKbps}k")
            }
        }

        if (s.container == VideoContainer.MP4 || s.container == VideoContainer.MOV) a += listOf("-movflags", "+faststart")
        a += output
        return a
    }

    fun audio(input: String, output: String, s: AudioSettings): List<String> {
        val a = mutableListOf("-y", "-hide_banner", "-nostdin")
        addTrim(a, s.trimStartMs, s.trimEndMs)
        a += listOf("-i", input, "-vn", "-map", "0:a:0", "-map_metadata", "0")
        when (s.format) {
            AudioFormat.MP3 -> a += listOf("-c:a", "libmp3lame", "-b:a", "${s.kbps}k", "-id3v2_version", "3", "-write_id3v1", "1")
            AudioFormat.AAC -> a += listOf("-c:a", "aac", "-b:a", "${s.kbps}k")
            AudioFormat.OGG -> a += listOf("-c:a", "libvorbis", "-b:a", "${s.kbps}k")
            AudioFormat.OPUS -> a += listOf("-c:a", "libopus", "-b:a", "${s.kbps.coerceAtMost(256)}k")
            AudioFormat.FLAC -> a += listOf("-c:a", "flac")
            AudioFormat.WAV -> a += listOf("-c:a", "pcm_s16le")
        }
        s.sampleRateHz?.let { a += listOf("-ar", it.toString()) }
        if (s.mono) a += listOf("-ac", "1")
        if (s.normalize) a += listOf("-af", "loudnorm=I=-16:TP=-1.5:LRA=11")
        a += output
        return a
    }

    private fun rate(videoKbps: Int?, crf: Int): List<String> =
        if (videoKbps != null) listOf("-b:v", "${videoKbps}k", "-maxrate", "${(videoKbps * 1.5).toInt()}k", "-bufsize", "${videoKbps * 2}k")
        else listOf("-crf", crf.toString())

    private fun addTrim(a: MutableList<String>, startMs: Long, endMs: Long?) {
        if (startMs > 0) a += listOf("-ss", seconds(startMs))
        if (endMs != null && endMs > startMs) a += listOf("-to", seconds(endMs))
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    fun effectiveDurationMs(startMs: Long, endMs: Long?, total: Long): Long {
        val end = if (endMs != null && endMs > startMs) minOf(endMs, if (total > 0) total else endMs) else total
        return (end - startMs).coerceAtLeast(0L)
    }
}
