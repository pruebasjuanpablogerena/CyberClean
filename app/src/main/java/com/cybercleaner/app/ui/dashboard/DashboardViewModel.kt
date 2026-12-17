package com.cybercleaner.app.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.repository.FileScannerRepository
import com.cybercleaner.app.data.repository.HistoryRepository
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.data.repository.PhotoAnalysisRepository
import com.cybercleaner.app.data.repository.SystemCleanerRepository
import com.cybercleaner.app.domain.model.JunkCategory
import com.cybercleaner.app.domain.model.RamInfo
import com.cybercleaner.app.domain.model.ScanSummary
import com.cybercleaner.app.domain.model.StorageInfo
import com.cybercleaner.app.worker.PhotoAnalysisWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data class Scanning(val step: String) : ScanUiState
    data class Done(val summary: ScanSummary) : ScanUiState
}

data class Metrics(val storage: StorageInfo?, val ram: RamInfo?)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val systemCleaner: SystemCleanerRepository,
    private val fileScanner: FileScannerRepository,
    private val photoAnalysis: PhotoAnalysisRepository,
    private val permissionRepository: PermissionRepository,
    historyRepository: HistoryRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val metrics: StateFlow<Metrics> = flow {
        while (true) {
            emit(Metrics(systemCleaner.readStorage(), systemCleaner.readRam()))
            delay(3000)
        }
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Metrics(null, null))

    val permissions = permissionRepository.state
    val photoState = photoAnalysis.state

    val history = historyRepository.entries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val totalReclaimed = historyRepository.totalBytes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private val _scan = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val scan: StateFlow<ScanUiState> = _scan.asStateFlow()

    private val _diagnostics = MutableStateFlow(com.cybercleaner.app.util.CrashReporter.pendingReport(context))
    val diagnostics: StateFlow<String?> = _diagnostics.asStateFlow()

    fun dismissDiagnostics() {
        com.cybercleaner.app.util.CrashReporter.dismiss(context)
        _diagnostics.value = null
    }

    fun refreshPermissions() = permissionRepository.refresh()

    /** Análisis inteligente con 1 toque: basura, videos, archivos grandes, documentos y fotos. */
    fun startSmartScan() {
        if (_scan.value is ScanUiState.Scanning) return
        viewModelScope.launch {
            val perms = permissionRepository.readNow()
            val canQueryFiles = perms.media || perms.allFiles

            _scan.value = ScanUiState.Scanning("Buscando archivos basura…")
            val junk = if (perms.allFiles) runCatching { fileScanner.scanJunk() }.getOrNull() else null

            _scan.value = ScanUiState.Scanning("Midiendo videos y archivos grandes…")
            val videos = if (canQueryFiles) runCatching { fileScanner.queryVideos() }.getOrDefault(emptyList()) else emptyList()
            val large = if (canQueryFiles) runCatching { fileScanner.queryLargeFiles() }.getOrDefault(emptyList()) else emptyList()

            _scan.value = ScanUiState.Scanning("Revisando documentos…")
            val docs = if (canQueryFiles) runCatching { fileScanner.queryDocuments() }.getOrDefault(emptyList()) else emptyList()

            if (perms.media) {
                photoAnalysis.markQueued()
                PhotoAnalysisWorker.enqueue(context)
            }

            val byCategory: Map<JunkCategory, Long> = junk?.byCategory
                ?.mapValues { (_, items) -> items.sumOf { it.sizeBytes } }
                .orEmpty()

            _scan.value = ScanUiState.Done(
                ScanSummary(
                    junkBytes = junk?.totalBytes ?: 0L,
                    junkCount = junk?.items?.size ?: 0,
                    junkByCategory = byCategory,
                    videoBytes = videos.sumOf { it.sizeBytes },
                    videoCount = videos.size,
                    largeBytes = large.sumOf { it.sizeBytes },
                    largeCount = large.size,
                    docBytes = docs.sumOf { it.sizeBytes },
                    docCount = docs.size,
                    allFilesGranted = perms.allFiles,
                )
            )
        }
    }
}
