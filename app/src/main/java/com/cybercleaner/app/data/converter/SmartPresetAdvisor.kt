package com.cybercleaner.app.data.converter

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

enum class SmartGoal(val label: String) {
    WHATSAPP("WhatsApp (≤ 16 MB)"),
    EMAIL("Correo (≤ 25 MB)"),
    ARCHIVE("Archivar (H.265)"),
    MAX_QUALITY("Máxima calidad"),
}

/** Recomendador 100 % offline: traduce un objetivo a ajustes concretos usando los datos del video. */
@Singleton
class SmartPresetAdvisor @Inject constructor() {

    fun suggest(goal: SmartGoal, probe: MediaProbe?): VideoSettings {
        val durationSec = (probe?.durationMs ?: 0L) / 1000.0
        val srcHeight = probe?.height ?: 0
        return when (goal) {
            SmartGoal.WHATSAPP, SmartGoal.EMAIL -> {
                val mb = if (goal == SmartGoal.WHATSAPP) 15 else 24
                // kbps de vídeo disponibles; si son muy pocos se baja la resolución
                val kbps = if (durationSec > 0) (mb * 8192.0 / durationSec) - 96 else 2000.0
                val res = when {
                    kbps >= 3000 && srcHeight > 1080 -> ResolutionCap.P1080
                    kbps >= 1200 && srcHeight > 720 -> ResolutionCap.P720
                    kbps >= 600 && srcHeight > 480 -> ResolutionCap.P480
                    kbps < 600 && srcHeight > 360 -> ResolutionCap.P360
                    else -> ResolutionCap.ORIGINAL
                }
                VideoSettings(
                    container = VideoContainer.MP4, codec = VideoCodec.H264, quality = QualityPreset.BALANCED,
                    resolution = res, audioKbps = 96, rateMode = RateMode.TARGET_SIZE, targetSizeMb = mb,
                )
            }
            SmartGoal.ARCHIVE -> VideoSettings(
                container = VideoContainer.MP4, codec = VideoCodec.H265, quality = QualityPreset.BALANCED,
                speed = EncodeSpeed.BEST, audioKbps = 128,
            )
            SmartGoal.MAX_QUALITY -> VideoSettings(
                container = VideoContainer.MP4, codec = VideoCodec.H265, quality = QualityPreset.HIGH,
                speed = EncodeSpeed.BALANCED, audioKbps = 192,
            )
        }
    }

    /** Estimación aproximada del tamaño final (en bytes) para mostrarla antes de empezar. */
    fun estimateBytes(s: VideoSettings, probe: MediaProbe?): Long? {
        probe ?: return null
        if (probe.durationMs <= 0) return null
        val duration = BuilderDuration.effective(s, probe)
        val seconds = duration / 1000.0
        if (s.codec != VideoCodec.COPY) {
            when (s.rateMode) {
                RateMode.TARGET_SIZE -> return s.targetSizeMb * 1024L * 1024L
                RateMode.BITRATE -> return ((s.videoKbps + if (s.keepAudio) s.audioKbps else 0) * 125.0 * seconds).toLong()
                RateMode.QUALITY -> Unit
            }
        }
        if (s.codec == VideoCodec.COPY) return probe.sizeBytes * duration / probe.durationMs
        val base = when (s.codec) {
            VideoCodec.H264 -> when (s.quality) { QualityPreset.HIGH -> 0.70; QualityPreset.BALANCED -> 0.45; QualityPreset.SMALL -> 0.30 }
            VideoCodec.H265 -> when (s.quality) { QualityPreset.HIGH -> 0.50; QualityPreset.BALANCED -> 0.30; QualityPreset.SMALL -> 0.20 }
            else -> when (s.quality) { QualityPreset.HIGH -> 0.50; QualityPreset.BALANCED -> 0.35; QualityPreset.SMALL -> 0.25 }
        }
        val capH = s.resolution.height
        val scale = if (capH != null && probe.height > capH) (capH.toDouble() / probe.height).pow(2) else 1.0
        return (probe.sizeBytes * base * scale * duration / probe.durationMs).toLong()
    }

    private object BuilderDuration {
        fun effective(s: VideoSettings, p: MediaProbe) =
            FfmpegCommandBuilder.effectiveDurationMs(s.trimStartMs, s.trimEndMs, p.durationMs)
    }
}
