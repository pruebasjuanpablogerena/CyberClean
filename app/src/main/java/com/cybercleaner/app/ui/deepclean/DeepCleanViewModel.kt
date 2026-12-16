package com.cybercleaner.app.ui.deepclean

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.repository.FileScannerRepository
import com.cybercleaner.app.data.repository.HistoryRepository
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.data.repository.SystemCleanerRepository
import com.cybercleaner.app.domain.model.JunkCategory
import com.cybercleaner.app.domain.model.JunkScanResult
import com.cybercleaner.app.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class DeepCleanUiState(
    val scanning: Boolean = false,
    val cleaning: Boolean = false,
    val result: JunkScanResult? = null,
    val selected: Set<JunkCategory> = JunkCategory.entries.toSet(),
    val message: String? = null,
)

@HiltViewModel
class DeepCleanViewModel @Inject constructor(
    private val fileScanner: FileScannerRepository,
    private val systemCleaner: SystemCleanerRepository,
    private val history: HistoryRepository,
    private val permissionRepository: PermissionRepository,
) : ViewModel() {

    private val _ui = MutableStateFlow(DeepCleanUiState(result = fileScanner.lastJunkScan.value))
    val ui: StateFlow<DeepCleanUiState> = _ui.asStateFlow()
    val permissions = permissionRepository.state

    fun refreshPermissions() {
        permissionRepository.refresh()
    }

    fun scan() {
        if (!permissionRepository.readNow().allFiles || _ui.value.scanning) return
        viewModelScope.launch {
            _ui.update { it.copy(scanning = true, message = null) }
            val result = runCatching { fileScanner.scanJunk() }.getOrNull()
            _ui.update { it.copy(scanning = false, result = result ?: it.result) }
        }
    }

    fun toggle(category: JunkCategory) {
        _ui.update { s ->
            s.copy(selected = if (category in s.selected) s.selected - category else s.selected + category)
        }
    }

    fun clean() {
        val state = _ui.value
        val result = state.result ?: return
        val items = result.items.filter { it.category in state.selected }
        if (items.isEmpty() || state.cleaning) return
        viewModelScope.launch {
            _ui.update { it.copy(cleaning = true) }
            val freed = fileScanner.deleteJunk(items)
            history.record(freed)
            _ui.update {
                it.copy(
                    cleaning = false,
                    result = fileScanner.lastJunkScan.value ?: it.result,
                    message = "Se liberaron ${formatBytes(freed)}",
                )
            }
        }
    }

    fun clearOwnCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { systemCleaner.clearOwnCache() }
            history.record(freed)
            _ui.update { it.copy(message = "Caché de CyberClean limpiada: ${formatBytes(freed)}") }
        }
    }

    fun dismissMessage() {
        _ui.update { it.copy(message = null) }
    }
}
