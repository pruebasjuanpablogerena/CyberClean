package com.cybercleaner.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Cola compartida entre la UI y el [CacheCleanerAccessibilityService].
 * Android no permite borrar la caché de otras apps sin root; este asistente abre los ajustes de
 * cada app y el servicio de accesibilidad (activado explícitamente por el usuario) pulsa
 * "Almacenamiento" → "Borrar caché".
 */
object CacheCleanCoordinator {

    data class State(
        val running: Boolean = false,
        val total: Int = 0,
        val processed: Int = 0,
        val currentPackage: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val queue = ArrayDeque<String>()

    fun isServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, CacheCleanerAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    /** @return false si el servicio de accesibilidad no está activado. */
    fun start(context: Context, packages: List<String>): Boolean {
        if (packages.isEmpty() || !isServiceEnabled(context)) return false
        queue.clear()
        queue.addAll(packages)
        _state.value = State(running = true, total = packages.size, processed = 0, currentPackage = null)
        advance(context)
        return true
    }

    fun markProcessed(context: Context) {
        val s = _state.value
        if (!s.running) return
        _state.value = s.copy(processed = s.processed + 1)
        advance(context)
    }

    fun stop() {
        queue.clear()
        _state.value = _state.value.copy(running = false, currentPackage = null)
    }

    private fun advance(context: Context) {
        val next = queue.removeFirstOrNull()
        if (next == null) {
            _state.value = _state.value.copy(running = false, currentPackage = null)
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                runCatching { context.startActivity(it) }
            }
            return
        }
        _state.value = _state.value.copy(currentPackage = next)
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", next, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { markProcessed(context) }
    }
}
