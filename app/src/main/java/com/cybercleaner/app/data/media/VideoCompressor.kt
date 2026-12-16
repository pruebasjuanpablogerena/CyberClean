package com.cybercleaner.app.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.cybercleaner.app.domain.model.MediaFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class CompressedVideo(val uri: Uri, val originalBytes: Long, val newBytes: Long)

/**
 * Compresión de video re-codificando a H.264 con Media3 Transformer, que usa MediaCodec
 * (decodificador + codificador por hardware) internamente. Reduce bitrate y, si el video
 * es mayor de 720p, también la resolución.
 */
@Singleton
class VideoCompressor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @OptIn(UnstableApi::class)
    suspend fun compress(file: MediaFile, onProgress: (Float) -> Unit): CompressedVideo =
        withContext(Dispatchers.Main) {
            val (srcBitrate, srcHeight) = readVideoInfo(file.uri)
            val targetBitrate = if (srcBitrate > 0) (srcBitrate * 0.55).toInt().coerceIn(1_200_000, 6_000_000) else 3_000_000
            val tmp = File(context.cacheDir, "compress_${System.currentTimeMillis()}.mp4")

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(targetBitrate).build())
                .build()

            val finished = CompletableDeferred<Unit>()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished.complete(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        finished.completeExceptionally(exportException)
                    }
                })
                .build()

            val videoEffects = if (srcHeight > 720) listOf(Presentation.createForHeight(720)) else emptyList()
            val edited = EditedMediaItem.Builder(MediaItem.fromUri(file.uri))
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            transformer.start(edited, tmp.absolutePath)

            val poller = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        onProgress(holder.progress / 100f)
                    }
                    delay(300)
                }
            }
            try {
                finished.await()
            } catch (e: CancellationException) {
                transformer.cancel()
                tmp.delete()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                throw e
            } finally {
                poller.cancel()
            }

            withContext(Dispatchers.IO) {
                val newSize = tmp.length()
                if (newSize <= 0L || newSize >= file.sizeBytes) {
                    tmp.delete()
                    throw IllegalStateException("El video ya está muy optimizado: la compresión no reduce su tamaño.")
                }
                val uri = saveToMediaStore(tmp, file.name)
                tmp.delete()
                CompressedVideo(uri, file.sizeBytes, newSize)
            }
        }

    private fun readVideoInfo(uri: Uri): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val effectiveHeight = if (rotation == 90 || rotation == 270) w else h
            bitrate to effectiveHeight
        } catch (e: Exception) {
            0 to 0
        } finally {
            retriever.release()
        }
    }

    private fun saveToMediaStore(source: File, originalName: String): Uri {
        val resolver = context.contentResolver
        val base = originalName.substringBeforeLast('.')
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${base}_comprimido.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CyberClean")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("No se pudo crear el archivo de salida.")
        try {
            resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("No se pudo escribir el archivo de salida.")
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
