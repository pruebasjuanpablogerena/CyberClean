package com.cybercleaner.app.ui.ram

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.repository.HistoryRepository
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.data.repository.SystemCleanerRepository
import com.cybercleaner.app.domain.model.AppInfo
import com.cybercleaner.app.domain.model.BackgroundApp
import com.cybercleaner.app.domain.model.RamInfo
import com.cybercleaner.app.service.CacheCleanCoordinator
import com.cybercleaner.app.util.formatBytes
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

data class RamUiState(
    val loadingApps: Boolean = false,
    val background: List<BackgroundApp> = emptyList(),
    val backgroundSelected: Set<String> = emptySet(),
    val boosting: Boolean = false,
    val message: String? = null,
    val heavyCache: List<AppInfo> = emptyList(),
    val cacheSelected: Set<String> = emptySet(),
    val unused: List<AppInfo> = emptyList(),
    val unusedSelected: Set<String> = emptySet(),
    val accessibilityEnabled: Boolean = false,
)

@HiltViewModel
class RamBoosterViewModel @Inject constructor(
    private val systemCleaner: SystemCleanerRepository,
    private val permissionRepository: PermissionRepository,
    private val history: HistoryRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val permissions = permissionRepository.state

    val ram: StateFlow<RamInfo?> = flow {
        while (true) {
            emit(systemCleaner.readRam())
            delay(2000)
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _ui = MutableStateFlow(RamUiState())
    val ui: StateFlow<RamUiState> = _ui.asStateFlow()

    val cacheAssistant = CacheCleanCoordinator.state

    private val _uninstallQueue = MutableStateFlow<List<String>>(emptyList())
    val currentUninstall: StateFlow<String?> = _uninstallQueue.map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var cacheBefore = 0L
    private var cachePackages: List<String> = emptyList()

    init {
        viewModelScope.launch {
            var wasRunning = false
            CacheCleanCoordinator.state.collect { st ->
                if (wasRunning && !st.running) onAssistantFinished()
                wasRunning = st.running
            }
        }
    }

    fun refresh() {
        val perms = permissionRepository.readNow()
        _ui.update { it.copy(accessibilityEnabled = CacheCleanCoordinator.isServiceEnabled(context)) }
        if (!perms.usageStats) return
        viewModelScope.launch {
            _ui.update { it.copy(loadingApps = true) }
            val background = runCatching { systemCleaner.listRecentBackgroundApps() }.getOrDefault(emptyList())
            val installed = runCatching { systemCleaner.listInstalledApps() }.getOrDefault(emptyList())
            val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
            _ui.update {
                it.copy(
                    loadingApps = false,
                    background = background,
                    backgroundSelected = background.map { app -> app.packageName }.toSet(),
                    heavyCache = installed.filter { app -> app.cacheBytes > 1_000_000 }.sortedByDescending { app -> app.cacheBytes },
                    unused = installed.filter { app -> app.lastUsedMs < cutoff }.sortedByDescending { app -> app.sizeBytes },
                )
            }
        }
    }

    fun refreshPermissions() {
        permissionRepository.refresh()
        refresh()
    }

    // ───── RAM ─────
    fun toggleBackground(pkg: String) = _ui.update { it.copy(backgroundSelected = it.backgroundSelected.toggle(pkg)) }

    fun boost() {
        val targets = _ui.value.backgroundSelected
        if (targets.isEmpty() || _ui.value.boosting) return
        viewModelScope.launch {
            _ui.update { it.copy(boosting = true, message = null) }
            val freed = systemCleaner.killBackground(targets)
            _ui.update {
                it.copy(
                    boosting = false,
                    message = if (freed > 0) "RAM liberada: ${formatBytes(freed)}" else "Esas apps ya estaban cerradas o Android las protege",
                )
            }
            refresh()
        }
    }

    // ───── Caché de apps ─────
    fun toggleCache(pkg: String) = _ui.update { it.copy(cacheSelected = it.cacheSelected.toggle(pkg)) }

    fun startCacheAssistant() {
        val state = _ui.value
        cachePackages = state.cacheSelected.toList()
        cacheBefore = state.heavyCache.filter { it.packageName in cachePackages }.sumOf { it.cacheBytes }
        if (!CacheCleanCoordinator.start(context, cachePackages)) {
            _ui.update { it.copy(message = "Activa primero el asistente en Accesibilidad") }
        }
    }

    fun openAppDetails(pkg: String) = systemCleaner.openAppDetails(pkg)

    private fun onAssistantFinished() {
        viewModelScope.launch {
            val installed = runCatching { systemCleaner.listInstalledApps() }.getOrDefault(emptyList())
            val after = installed.filter { it.packageName in cachePackages }.sumOf { it.cacheBytes }
            val freed = (cacheBefore - after).coerceAtLeast(0)
            history.record(freed)
            _ui.update { it.copy(message = "Caché liberada: ${formatBytes(freed)}") }
            refresh()
        }
    }

    // ───── Desinstalación por lotes ─────
    fun toggleUnused(pkg: String) = _ui.update { it.copy(unusedSelected = it.unusedSelected.toggle(pkg)) }

    private var uninstallBytes = mutableMapOf<String, Long>()

    fun startUninstall() {
        val state = _ui.value
        val pkgs = state.unusedSelected.toList()
        if (pkgs.isEmpty()) return
        uninstallBytes = state.unused.filter { it.packageName in pkgs }.associate { it.packageName to it.sizeBytes }.toMutableMap()
        _uninstallQueue.value = pkgs
    }

    fun onUninstallFinished() {
        val finished = _uninstallQueue.value.firstOrNull()
        _uninstallQueue.update { it.drop(1) }
        if (finished != null && !systemCleaner.isInstalled(finished)) {
            val bytes = uninstallBytes[finished] ?: 0L
            viewModelScope.launch { history.record(bytes) }
        }
        if (_uninstallQueue.value.isEmpty()) {
            _ui.update { it.copy(unusedSelected = emptySet()) }
            refresh()
        }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun Set<String>.toggle(item: String) = if (item in this) this - item else this + item
}
