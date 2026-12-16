package com.cybercleaner.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Servicio OPCIONAL. Solo actúa mientras [CacheCleanCoordinator] tiene una cola activa
 * (el usuario pulsó "Iniciar asistente" en CyberClean). Busca por texto los botones de
 * "Almacenamiento" y "Borrar caché" en la pantalla de ajustes de la app y los pulsa.
 * No lee ni almacena contenido de otras apps. Funciona "al mejor esfuerzo": los textos
 * varían según fabricante e idioma.
 */
class CacheCleanerAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastPackage: String? = null
    private var storageClickedAt = 0L
    private var clearClicked = false

    private val packageTimeout = Runnable {
        // La app actual no respondió: se sale y se pasa a la siguiente.
        if (CacheCleanCoordinator.state.value.running) finishCurrentPackage()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        lastPackage = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val state = CacheCleanCoordinator.state.value
        val current = state.currentPackage
        if (!state.running || current == null || event == null) return
        if (event.packageName == packageName) return

        if (current != lastPackage) {
            lastPackage = current
            storageClickedAt = 0L
            clearClicked = false
            handler.removeCallbacks(packageTimeout)
            handler.postDelayed(packageTimeout, PACKAGE_TIMEOUT_MS)
        }
        if (clearClicked) return

        val root = rootInActiveWindow ?: return
        try {
            val clear = findClickable(root, CLEAR_CACHE_LABELS)
            if (clear != null) {
                clearClicked = true
                if (clear.isEnabled) clear.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                handler.removeCallbacks(packageTimeout)
                handler.postDelayed({ finishCurrentPackage() }, 700)
                return
            }
            val now = System.currentTimeMillis()
            if (now - storageClickedAt > 900) {
                val storage = findClickable(root, STORAGE_LABELS)
                if (storage != null) {
                    storageClickedAt = now
                    storage.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun finishCurrentPackage() {
        handler.removeCallbacks(packageTimeout)
        performGlobalAction(GLOBAL_ACTION_BACK)
        handler.postDelayed({
            performGlobalAction(GLOBAL_ACTION_BACK)
            handler.postDelayed({
                lastPackage = null
                CacheCleanCoordinator.markProcessed(applicationContext)
            }, 450)
        }, 450)
    }

    private fun findClickable(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        for (label in labels) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (node in nodes) {
                var candidate: AccessibilityNodeInfo? = node
                var depth = 0
                while (candidate != null && !candidate.isClickable && depth < 4) {
                    candidate = candidate.parent
                    depth++
                }
                if (candidate != null && candidate.isClickable) return candidate
            }
        }
        return null
    }

    override fun onInterrupt() {
        handler.removeCallbacks(packageTimeout)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        CacheCleanCoordinator.stop()
        super.onDestroy()
    }

    private companion object {
        const val PACKAGE_TIMEOUT_MS = 9_000L
        val STORAGE_LABELS = listOf("Storage", "Almacenamiento", "Armazenamento", "Stockage", "Speicher")
        val CLEAR_CACHE_LABELS = listOf(
            "Clear cache", "Borrar caché", "Borrar cache", "Vaciar caché", "Limpiar caché",
            "Limpar cache", "Vider le cache", "Cache leeren"
        )
    }
}
