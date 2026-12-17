package com.cybercleaner.app.ui.converter

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.ai.ClaudeClient
import com.cybercleaner.app.data.converter.AudioSettings
import com.cybercleaner.app.data.converter.ConversionManager
import com.cybercleaner.app.data.converter.ConversionSpec
import com.cybercleaner.app.data.converter.ConversionTask
import com.cybercleaner.app.data.converter.FfmpegEngine
import com.cybercleaner.app.data.converter.ImageConverter
import com.cybercleaner.app.data.converter.ImageSettings
import com.cybercleaner.app.data.converter.MediaProbe
import com.cybercleaner.app.data.converter.SmartGoal
import com.cybercleaner.app.data.converter.SmartPresetAdvisor
import com.cybercleaner.app.data.converter.VideoSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ConverterTab(val label: String) { VIDEO("Video"), AUDIO("Audio · MP3"), IMAGE("Fotos") }

data class PickedMedia(val uri: Uri, val name: String, val sizeBytes: Long)

data class ConverterUiState(
    val tab: ConverterTab = ConverterTab.VIDEO,
    val videoInputs: List<PickedMedia> = emptyList(),
    val audioInputs: List<PickedMedia> = emptyList(),
    val imageInputs: List<PickedMedia> = emptyList(),
    val video: VideoSettings = VideoSettings(),
    val audio: AudioSettings = AudioSettings(),
    val image: ImageSettings = ImageSettings(),
    val videoProbe: MediaProbe? = null,
    val audioProbe: MediaProbe? = null,
    val imagePreview: Bitmap? = null,
    val previewLoading: Boolean = false,
    val aiBusy: Boolean = false,
    val hasKey: Boolean = false,
    val message: String? = null,
) {
    val inputs: List<PickedMedia>
        get() = when (tab) {
            ConverterTab.VIDEO -> videoInputs
            ConverterTab.AUDIO -> audioInputs
            ConverterTab.IMAGE -> imageInputs
        }
}

@HiltViewModel
class ConverterViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: FfmpegEngine,
    private val manager: ConversionManager,
    private val advisor: SmartPresetAdvisor,
    private val images: ImageConverter,
    private val claude: ClaudeClient,
) : ViewModel() {

    private val _ui = MutableStateFlow(ConverterUiState(hasKey = claude.hasKey()))
    val ui: StateFlow<ConverterUiState> = _ui.asStateFlow()
    val tasks = manager.tasks

    fun refreshKeyState() = _ui.update { it.copy(hasKey = claude.hasKey()) }
    fun selectTab(tab: ConverterTab) = _ui.update { it.copy(tab = tab) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun updateVideo(transform: (VideoSettings) -> VideoSettings) = _ui.update { it.copy(video = transform(it.video).normalized()) }
    fun updateAudio(transform: (AudioSettings) -> AudioSettings) = _ui.update { it.copy(audio = transform(it.audio)) }
    fun updateImage(transform: (ImageSettings) -> ImageSettings) {
        _ui.update { it.copy(image = transform(it.image)) }
        refreshPreview()
    }

    private var previewJob: Job? = null

    /** Regenera la vista previa (con pequeña espera para no recalcular en cada movimiento del deslizador). */
    private fun refreshPreview() {
        previewJob?.cancel()
        val first = _ui.value.imageInputs.firstOrNull()
        if (first == null) {
            _ui.update { it.copy(imagePreview = null, previewLoading = false) }
            return
        }
        previewJob = viewModelScope.launch {
            _ui.update { it.copy(previewLoading = true) }
            delay(250)
            val settings = _ui.value.image
            val bitmap = withContext(Dispatchers.Default) { runCatching { images.preview(first.uri, settings) }.getOrNull() }
            _ui.update { it.copy(imagePreview = bitmap, previewLoading = false) }
        }
    }

    fun estimateBytes(state: ConverterUiState): Long? = advisor.estimateBytes(state.video, state.videoProbe)

    fun pick(tab: ConverterTab, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val media = uris.map { uri ->
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                resolve(uri)
            }
            _ui.update {
                when (tab) {
                    ConverterTab.VIDEO -> it.copy(videoInputs = media, videoProbe = null)
                    ConverterTab.AUDIO -> it.copy(audioInputs = media, audioProbe = null)
                    ConverterTab.IMAGE -> it.copy(imageInputs = media)
                }
            }
            if (tab == ConverterTab.IMAGE) refreshPreview()
            if (tab != ConverterTab.IMAGE) {
                val first = media.first()
                val probe = engine.probe(first.uri, first.name, first.sizeBytes)
                _ui.update { if (tab == ConverterTab.VIDEO) it.copy(videoProbe = probe) else it.copy(audioProbe = probe) }
            }
        }
    }

    fun removeInput(tab: ConverterTab, uri: Uri) {
        _ui.update {
            when (tab) {
                ConverterTab.VIDEO -> it.copy(videoInputs = it.videoInputs.filterNot { m -> m.uri == uri })
                ConverterTab.AUDIO -> it.copy(audioInputs = it.audioInputs.filterNot { m -> m.uri == uri })
                ConverterTab.IMAGE -> it.copy(imageInputs = it.imageInputs.filterNot { m -> m.uri == uri })
            }
        }
        if (tab == ConverterTab.IMAGE) refreshPreview()
    }

    fun applyGoal(goal: SmartGoal) {
        val suggestion = advisor.suggest(goal, _ui.value.videoProbe)
        _ui.update { it.copy(video = suggestion.copy(trimStartMs = it.video.trimStartMs, trimEndMs = it.video.trimEndMs).normalized()) }
    }

    fun suggestWithAi(goalText: String) {
        if (goalText.isBlank() || _ui.value.aiBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(aiBusy = true, message = null) }
            val result = claude.recommendVideoSettings(_ui.value.videoProbe, goalText, _ui.value.video)
            _ui.update { state ->
                result.fold(
                    onSuccess = { state.copy(aiBusy = false, video = it, message = "Ajustes aplicados por la IA. Revísalos antes de convertir.") },
                    onFailure = { state.copy(aiBusy = false, message = it.message ?: "No se pudo consultar a la IA") },
                )
            }
        }
    }

    fun start() {
        val s = _ui.value
        val single = s.inputs.size == 1
        val tasks = s.inputs.map { m ->
            val spec: ConversionSpec = when (s.tab) {
                ConverterTab.VIDEO -> ConversionSpec.Video(if (single) s.video else s.video.copy(trimStartMs = 0, trimEndMs = null))
                ConverterTab.AUDIO -> ConversionSpec.Audio(if (single) s.audio else s.audio.copy(trimStartMs = 0, trimEndMs = null))
                ConverterTab.IMAGE -> ConversionSpec.Image(s.image)
            }
            ConversionTask(manager.newId(), m.name, m.uri, m.sizeBytes, spec)
        }
        manager.enqueue(tasks)
        _ui.update { it.copy(message = if (tasks.isEmpty()) "Elige primero un archivo" else "En cola: ${tasks.size} archivo(s)") }
    }

    fun cancelAll() = manager.cancelAll()
    fun clearFinished() = manager.clearFinished()

    private fun resolve(uri: Uri): PickedMedia {
        var name = uri.lastPathSegment ?: "archivo"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    size = if (c.isNull(1)) 0L else c.getLong(1)
                }
            }
        }
        return PickedMedia(uri, name, size)
    }
}
