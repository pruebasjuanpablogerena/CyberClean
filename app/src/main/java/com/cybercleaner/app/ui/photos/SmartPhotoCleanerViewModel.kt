package com.cybercleaner.app.ui.photos

import android.content.Context
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.repository.HistoryRepository
import com.cybercleaner.app.data.repository.MediaDeleter
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.data.repository.PhotoAnalysisRepository
import com.cybercleaner.app.domain.model.PhotoAlbum
import com.cybercleaner.app.domain.model.PhotoAnalysisResult
import com.cybercleaner.app.domain.model.PhotoAnalysisState
import com.cybercleaner.app.util.formatBytes
import com.cybercleaner.app.worker.PhotoAnalysisWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface PhotoEvent {
    data class Confirm(val sender: IntentSender) : PhotoEvent
    data class Message(val text: String) : PhotoEvent
}

enum class PhotoTab(val label: String) { SIMILAR("Repetidas"), BLURRY("Mala calidad") }

@HiltViewModel
class SmartPhotoCleanerViewModel @Inject constructor(
    private val analysis: PhotoAnalysisRepository,
    private val deleter: MediaDeleter,
    private val history: HistoryRepository,
    private val permissionRepository: PermissionRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val state: StateFlow<PhotoAnalysisState> = analysis.state
    val permissions = permissionRepository.state

    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected.asStateFlow()

    private val _albums = MutableStateFlow<List<PhotoAlbum>>(emptyList())
    val albums: StateFlow<List<PhotoAlbum>> = _albums.asStateFlow()

    private val _albumsLoading = MutableStateFlow(false)
    val albumsLoading: StateFlow<Boolean> = _albumsLoading.asStateFlow()

    /** Carpetas elegidas; vacío = toda la galería. */
    private val _folders = MutableStateFlow<Set<String>>(emptySet())
    val folders: StateFlow<Set<String>> = _folders.asStateFlow()

    private val _includeSub = MutableStateFlow(true)
    val includeSubfolders: StateFlow<Boolean> = _includeSub.asStateFlow()

    private val _tab = MutableStateFlow(PhotoTab.SIMILAR)
    val tab: StateFlow<PhotoTab> = _tab.asStateFlow()

    private val _events = Channel<PhotoEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var lastRunId = -1L
    private var pendingIds: Set<Long> = emptySet()
    private var pendingBytes = 0L

    init {
        viewModelScope.launch {
            analysis.state.collect { s ->
                if (s is PhotoAnalysisState.Done && s.result.runId != lastRunId) {
                    lastRunId = s.result.runId
                    _selected.value = preselect(s.result)
                }
            }
        }
    }

    fun refreshPermissions() = permissionRepository.refresh()

    /** Se preseleccionan solo las claramente peores que la "Mejor Foto" (o copias idénticas) y las de mala calidad; nunca las favoritas. */
    private fun preselect(result: PhotoAnalysisResult): Set<Long> =
        result.groups.flatMap { g -> g.safeIds }.toSet() +
            result.blurryPhotos.filter { !it.favorite }.map { it.id }

    fun loadAlbums() {
        if (!permissionRepository.readNow().media || _albumsLoading.value) return
        viewModelScope.launch {
            _albumsLoading.value = true
            _albums.value = runCatching { analysis.listAlbums() }.getOrDefault(emptyList())
            _albumsLoading.value = false
        }
    }

    fun toggleFolder(path: String) = _folders.update { if (path in it) it - path else it + path }
    fun clearFolders() { _folders.value = emptySet() }
    fun setIncludeSubfolders(on: Boolean) { _includeSub.value = on }

    /** Vuelve al selector de carpetas para analizar otra. */
    fun changeFolder() {
        analysis.reset()
        _selected.value = emptySet()
        loadAlbums()
    }

    fun startAnalysis() {
        if (state.value is PhotoAnalysisState.Running) return
        analysis.markQueued()
        PhotoAnalysisWorker.enqueue(context, _folders.value.toList(), _includeSub.value)
    }

    fun selectTab(tab: PhotoTab) {
        _tab.value = tab
    }

    fun toggle(id: Long) {
        val result = (state.value as? PhotoAnalysisState.Done)?.result ?: return
        // La mejor foto de cada grupo está protegida
        if (result.groups.any { it.bestPhotoId == id }) return
        _selected.update { if (id in it) it - id else it + id }
    }

    fun selectAll() {
        (state.value as? PhotoAnalysisState.Done)?.result?.let { _selected.value = preselect(it) }
    }

    fun clearSelection() {
        _selected.value = emptySet()
    }

    fun deleteSelected() {
        val result = (state.value as? PhotoAnalysisState.Done)?.result ?: return
        val photos = (result.groups.flatMap { it.photos } + result.blurryPhotos)
            .distinctBy { it.id }
            .filter { it.id in _selected.value }
        if (photos.isEmpty()) return
        pendingIds = photos.map { it.id }.toSet()
        pendingBytes = photos.sumOf { it.sizeBytes }

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { deleter.requestRemoval(photos.map { it.uri }, preferTrash = true) }
            when (outcome) {
                MediaDeleter.Outcome.Done -> finishRemoval()
                is MediaDeleter.Outcome.NeedsConfirmation -> _events.send(PhotoEvent.Confirm(outcome.intentSender))
                is MediaDeleter.Outcome.Failed -> _events.send(PhotoEvent.Message(outcome.message))
            }
        }
    }

    fun onRemovalResult(success: Boolean) {
        if (success) viewModelScope.launch { finishRemoval() } else {
            pendingIds = emptySet()
            pendingBytes = 0L
        }
    }

    private suspend fun finishRemoval() {
        val ids = pendingIds
        val bytes = pendingBytes
        pendingIds = emptySet()
        pendingBytes = 0L
        if (ids.isEmpty()) return
        history.record(bytes)
        analysis.removeDeleted(ids)
        _selected.update { it - ids }
        _events.send(PhotoEvent.Message("Listo: ${ids.size} fotos en la papelera (${formatBytes(bytes)} liberables)"))
    }
}
