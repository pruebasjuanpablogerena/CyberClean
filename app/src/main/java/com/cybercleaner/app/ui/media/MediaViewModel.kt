package com.cybercleaner.app.ui.media

import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.media.VideoCompressor
import com.cybercleaner.app.data.repository.DocPreview
import com.cybercleaner.app.data.repository.DocumentPreviewer
import com.cybercleaner.app.data.repository.FileScannerRepository
import com.cybercleaner.app.data.repository.HistoryRepository
import com.cybercleaner.app.data.repository.MediaDeleter
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.domain.model.MediaFile
import com.cybercleaner.app.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class MediaTab(val label: String) {
    VIDEOS("Videos"), IMAGES("Fotos"), AUDIO("Audio"), DOCUMENTS("Documentos y APK"), LARGE("Grandes +50 MB")
}

data class MediaUiState(
    val tab: MediaTab = MediaTab.VIDEOS,
    val loading: Boolean = false,
    val videos: List<MediaFile> = emptyList(),
    val images: List<MediaFile> = emptyList(),
    val audio: List<MediaFile> = emptyList(),
    val documents: List<MediaFile> = emptyList(),
    val large: List<MediaFile> = emptyList(),
    val selected: Set<String> = emptySet(),
    val preview: MediaFile? = null,
    val docPreview: DocPreview? = null,
) {
    val current: List<MediaFile>
        get() = when (tab) {
            MediaTab.VIDEOS -> videos
            MediaTab.IMAGES -> images
            MediaTab.AUDIO -> audio
            MediaTab.DOCUMENTS -> documents
            MediaTab.LARGE -> large
        }
}

sealed interface CompressState {
    data object Idle : CompressState
    data class Running(val file: MediaFile, val progress: Float) : CompressState
    data class Done(val original: MediaFile, val newUri: Uri, val newBytes: Long) : CompressState
    data class Failed(val file: MediaFile, val message: String) : CompressState
}

sealed interface MediaEvent {
    data class Confirm(val sender: IntentSender) : MediaEvent
    data class Message(val text: String) : MediaEvent
}

@HiltViewModel
class MediaViewModel @Inject constructor(
    private val fileScanner: FileScannerRepository,
    private val previewer: DocumentPreviewer,
    private val compressor: VideoCompressor,
    private val deleter: MediaDeleter,
    private val history: HistoryRepository,
    private val permissionRepository: PermissionRepository,
) : ViewModel() {

    private val _ui = MutableStateFlow(MediaUiState())
    val ui: StateFlow<MediaUiState> = _ui.asStateFlow()

    private val _compress = MutableStateFlow<CompressState>(CompressState.Idle)
    val compress: StateFlow<CompressState> = _compress.asStateFlow()

    private val _events = Channel<MediaEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val permissions = permissionRepository.state

    private var pending: List<MediaFile> = emptyList()
    private var compressJob: Job? = null

    fun refreshPermissions() {
        val before = permissionRepository.state.value
        val now = permissionRepository.readNow()
        if (before != now || (_ui.value.videos.isEmpty() && _ui.value.documents.isEmpty() && !_ui.value.loading)) load()
    }

    fun load() {
        val perms = permissionRepository.readNow()
        if (!perms.media && !perms.allFiles) return
        viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val videos = runCatching { fileScanner.queryVideos() }.getOrDefault(emptyList())
            val images = runCatching { fileScanner.queryImages() }.getOrDefault(emptyList())
            val audio = runCatching { fileScanner.queryAudio() }.getOrDefault(emptyList())
            val docs = runCatching { fileScanner.queryDocuments() }.getOrDefault(emptyList())
            val large = runCatching { fileScanner.queryLargeFiles() }.getOrDefault(emptyList())
            _ui.update {
                it.copy(loading = false, videos = videos, images = images, audio = audio, documents = docs, large = large, selected = emptySet())
            }
        }
    }

    fun selectTab(tab: MediaTab) = _ui.update { it.copy(tab = tab, selected = emptySet()) }

    fun toggle(file: MediaFile) = _ui.update {
        it.copy(selected = if (file.key in it.selected) it.selected - file.key else it.selected + file.key)
    }

    fun clearSelection() = _ui.update { it.copy(selected = emptySet()) }

    fun openPreview(file: MediaFile) {
        _ui.update { it.copy(preview = file, docPreview = null) }
        viewModelScope.launch {
            val doc = previewer.load(file)
            _ui.update { s -> if (s.preview?.key == file.key) s.copy(docPreview = doc) else s }
        }
    }

    fun closePreview() = _ui.update { it.copy(preview = null, docPreview = null) }

    // ───────── Borrado (papelera del sistema) ─────────

    fun deleteSelected() {
        val state = _ui.value
        val files = state.current.filter { it.key in state.selected }
        removeFiles(files)
    }

    fun deleteOne(file: MediaFile) = removeFiles(listOf(file))

    private fun removeFiles(files: List<MediaFile>) {
        if (files.isEmpty()) return
        pending = files
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { deleter.requestRemoval(files.map { it.uri }, true) }) {
                MediaDeleter.Outcome.Done -> finishRemoval()
                is MediaDeleter.Outcome.NeedsConfirmation -> _events.send(MediaEvent.Confirm(outcome.intentSender))
                is MediaDeleter.Outcome.Failed -> _events.send(MediaEvent.Message(outcome.message))
            }
        }
    }

    fun onRemovalResult(success: Boolean) {
        if (success) viewModelScope.launch { finishRemoval() } else pending = emptyList()
    }

    private suspend fun finishRemoval() {
        val files = pending
        pending = emptyList()
        if (files.isEmpty()) return
        val keys = files.map { it.key }.toSet()
        val bytes = files.sumOf { it.sizeBytes }
        history.record(bytes)
        _ui.update { s ->
            s.copy(
                videos = s.videos.filterNot { it.key in keys },
                images = s.images.filterNot { it.key in keys },
                audio = s.audio.filterNot { it.key in keys },
                documents = s.documents.filterNot { it.key in keys },
                large = s.large.filterNot { it.key in keys },
                selected = s.selected - keys,
                preview = if (s.preview?.key in keys) null else s.preview,
            )
        }
        _events.send(MediaEvent.Message("${files.size} archivos a la papelera · ${formatBytes(bytes)}"))
    }

    // ───────── Compresión de video ─────────

    fun compressVideo(file: MediaFile) {
        if (compressJob?.isActive == true) return
        _compress.value = CompressState.Running(file, 0f)
        compressJob = viewModelScope.launch {
            try {
                val result = compressor.compress(file) { p ->
                    _compress.value = CompressState.Running(file, p)
                }
                _compress.value = CompressState.Done(file, result.uri, result.newBytes)
                load()
            } catch (e: CancellationException) {
                _compress.value = CompressState.Idle
                throw e
            } catch (e: Exception) {
                _compress.value = CompressState.Failed(file, e.message ?: "Error al comprimir")
            }
        }
    }

    fun cancelCompression() {
        compressJob?.cancel()
        _compress.value = CompressState.Idle
    }

    fun dismissCompression() {
        _compress.value = CompressState.Idle
    }
}
