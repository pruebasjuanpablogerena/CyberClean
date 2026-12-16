package com.cybercleaner.app.data.converter

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSessionCompleteCallback
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.LogCallback
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StatisticsCallback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class RunResult(val success: Boolean, val cancelled: Boolean, val message: String?)

/** Envoltorio de FFmpegKit: lectura de URIs de Android (SAF), análisis y ejecución con progreso. */
@Singleton
class FfmpegEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Parámetro "saf:..." que FFmpeg sabe leer a partir de un content:// Uri. */
    fun readParam(uri: Uri): String =
        FFmpegKitConfig.getSafParameterForRead(context, uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo de entrada.")

    suspend fun probe(uri: Uri, name: String, sizeBytes: Long): MediaProbe = withContext(Dispatchers.IO) {
        val empty = MediaProbe(name, sizeBytes, 0L, 0, 0, null, 0L, 0f, false, false, null)
        try {
            val info = FFprobeKit.getMediaInformation(readParam(uri)).mediaInformation ?: return@withContext empty
            val duration = ((info.duration?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
            val streams = info.streams.orEmpty()
            val video = streams.firstOrNull { it.type == "video" && it.codec != "mjpeg" && it.codec != "png" }
                ?: streams.firstOrNull { it.type == "video" }
            val audio = streams.firstOrNull { it.type == "audio" }
            MediaProbe(
                name = name,
                sizeBytes = sizeBytes,
                durationMs = duration,
                width = video?.width?.toInt() ?: 0,
                height = video?.height?.toInt() ?: 0,
                videoCodec = video?.codec,
                videoBitrate = video?.bitrate?.toLongOrNull() ?: info.bitrate?.toLongOrNull() ?: 0L,
                fps = parseFps(video?.averageFrameRate),
                hasVideo = video != null,
                hasAudio = audio != null,
                audioCodec = audio?.codec,
            )
        } catch (e: Exception) {
            empty
        }
    }

    private fun parseFps(raw: String?): Float {
        if (raw.isNullOrBlank()) return 0f
        val parts = raw.split('/')
        val num = parts.getOrNull(0)?.toFloatOrNull() ?: return 0f
        val den = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
        return if (den == 0f) 0f else num / den
    }

    /** Ejecuta FFmpeg; es cancelable (cancelar la corrutina cancela la sesión). */
    suspend fun run(args: List<String>, totalMs: Long, onProgress: (Float) -> Unit): RunResult =
        suspendCancellableCoroutine { cont ->
            val session = FFmpegKit.executeWithArgumentsAsync(
                args.toTypedArray(),
                FFmpegSessionCompleteCallback { s ->
                    val rc = s.returnCode
                    if (cont.isActive) {
                        val tail = s.allLogsAsString?.takeLast(600)
                        cont.resume(RunResult(ReturnCode.isSuccess(rc), ReturnCode.isCancel(rc), tail))
                    }
                },
                LogCallback { },
                StatisticsCallback { stats ->
                    if (totalMs > 0) onProgress((stats.time.toFloat() / totalMs).coerceIn(0f, 1f))
                },
            )
            cont.invokeOnCancellation { FFmpegKit.cancel(session.sessionId) }
        }
}
