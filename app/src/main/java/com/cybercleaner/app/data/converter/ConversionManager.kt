package com.cybercleaner.app.data.converter

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.cybercleaner.app.service.ConversionService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cola de conversiones a nivel de aplicación (sobrevive a la pantalla). Las tareas se ejecutan de una en una
 * y un servicio en primer plano evita que Android mate el proceso mientras se convierte.
 */
@Singleton
class ConversionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: FfmpegEngine,
    private val images: ImageConverter,
    private val saver: MediaSaver,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ids = AtomicLong(System.currentTimeMillis())

    private val _tasks = MutableStateFlow<List<ConversionTask>>(emptyList())
    val tasks: StateFlow<List<ConversionTask>> = _tasks.asStateFlow()

    private var worker: Job? = null

    fun newId(): Long = ids.incrementAndGet()

    fun enqueue(newTasks: List<ConversionTask>) {
        if (newTasks.isEmpty()) return
        _tasks.update { it + newTasks }
        if (worker?.isActive != true) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ConversionService::class.java)) }
            worker = scope.launch { processQueue() }
        }
    }

    fun cancelAll() {
        worker?.cancel()
        _tasks.update { list ->
            list.map { if (it.state == TaskState.QUEUED || it.state == TaskState.RUNNING) it.copy(state = TaskState.CANCELLED) else it }
        }
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING } }
    }

    private suspend fun processQueue() {
        while (true) {
            val next = _tasks.value.firstOrNull { it.state == TaskState.QUEUED } ?: break
            update(next.id) { it.copy(state = TaskState.RUNNING, progress = 0f) }
            try {
                val result = execute(next)
                update(next.id) { it.copy(state = TaskState.DONE, progress = 1f, result = result) }
            } catch (e: CancellationException) {
                update(next.id) { it.copy(state = TaskState.CANCELLED) }
                throw e
            } catch (e: Exception) {
                update(next.id) { it.copy(state = TaskState.FAILED, error = e.message ?: "Error desconocido") }
            }
        }
    }

    private fun update(id: Long, transform: (ConversionTask) -> ConversionTask) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private suspend fun execute(task: ConversionTask): ConversionResult {
        val base = task.name.substringBeforeLast('.').ifBlank { "archivo" }
        return when (val spec = task.spec) {
            is ConversionSpec.Video -> {
                val s = spec.settings.normalized()
                val probe = engine.probe(task.input, task.name, task.inputBytes)
                val tmp = File(context.cacheDir, "conv_${task.id}.${s.container.ext}")
                val args = FfmpegCommandBuilder.video(engine.readParam(task.input), tmp.absolutePath, s, probe)
                val total = FfmpegCommandBuilder.effectiveDurationMs(s.trimStartMs, s.trimEndMs, probe.durationMs)
                runAndSave(task, tmp, args, total, "${base}_${suffix(s)}.${s.container.ext}", s.container.mime,
                    if (s.container == VideoContainer.GIF) MediaKind.IMAGE else MediaKind.VIDEO)
            }
            is ConversionSpec.Audio -> {
                val s = spec.settings
                val probe = engine.probe(task.input, task.name, task.inputBytes)
                val tmp = File(context.cacheDir, "conv_${task.id}.${s.format.ext}")
                val args = FfmpegCommandBuilder.audio(engine.readParam(task.input), tmp.absolutePath, s)
                val total = FfmpegCommandBuilder.effectiveDurationMs(s.trimStartMs, s.trimEndMs, probe.durationMs)
                val label = if (s.format.lossy) "${s.kbps}k" else "lossless"
                runAndSave(task, tmp, args, total, "${base}_$label.${s.format.ext}", s.format.mime, MediaKind.AUDIO)
            }
            is ConversionSpec.Image -> {
                val s = spec.settings
                val tmp = File(context.cacheDir, "conv_${task.id}.${s.format.ext}")
                try {
                    val out = kotlinx.coroutines.withContext(Dispatchers.IO) { images.convert(task.input, s, tmp) }
                    val uri = saver.save(tmp, "${base}_${out.width}x${out.height}.${s.format.ext}", s.format.mime, MediaKind.IMAGE)
                    ConversionResult(uri, s.format.mime, tmp.length())
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    private suspend fun runAndSave(
        task: ConversionTask, tmp: File, args: List<String>, totalMs: Long,
        displayName: String, mime: String, kind: MediaKind,
    ): ConversionResult {
        try {
            val run = engine.run(args, totalMs) { p -> update(task.id) { it.copy(progress = p) } }
            if (run.cancelled) throw CancellationException("Cancelado")
            if (!run.success || !tmp.exists() || tmp.length() == 0L) {
                throw IllegalStateException("FFmpeg no pudo convertir este archivo.\n${run.message.orEmpty()}")
            }
            val size = tmp.length()
            val uri = kotlinx.coroutines.withContext(Dispatchers.IO) { saver.save(tmp, displayName, mime, kind) }
            return ConversionResult(uri, mime, size)
        } finally {
            tmp.delete()
        }
    }

    private fun suffix(s: VideoSettings): String = when (s.codec) {
        VideoCodec.H264 -> "h264"
        VideoCodec.H265 -> "hevc"
        VideoCodec.VP9 -> "vp9"
        VideoCodec.COPY -> "remux"
    }
}
