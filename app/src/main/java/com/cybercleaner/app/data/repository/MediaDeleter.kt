package com.cybercleaner.app.data.repository

import android.content.ContentResolver
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Elimina fotos/videos/documentos de forma segura.
 *
 * Android 11+: usa MediaStore.createTrashRequest → el archivo va a la papelera del sistema
 * (recuperable ~30 días desde Galería/Archivos) y Android pide confirmación al usuario.
 * Android 10: no existe papelera del sistema; se borra directamente (con permiso de almacenamiento).
 */
@Singleton
class MediaDeleter @Inject constructor(
    private val resolver: ContentResolver,
    private val permissions: PermissionRepository,
) {
    sealed interface Outcome {
        data object Done : Outcome
        data class NeedsConfirmation(val intentSender: IntentSender) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** Operación bloqueante: llamar desde Dispatchers.IO. */
    fun requestRemoval(uris: List<Uri>, preferTrash: Boolean = true): Outcome {
        if (uris.isEmpty()) return Outcome.Done
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val pendingIntent = if (preferTrash) {
                    MediaStore.createTrashRequest(resolver, uris, true)
                } else {
                    MediaStore.createDeleteRequest(resolver, uris)
                }
                return Outcome.NeedsConfirmation(pendingIntent.intentSender)
            } catch (e: Exception) {
                // Algunos archivos no multimedia no admiten la solicitud: se intenta el borrado directo
                // (solo posible con el permiso "Acceso a todos los archivos").
                if (!permissions.readNow().allFiles) {
                    return Outcome.Failed("Android no permite borrar estos archivos sin el acceso a todos los archivos.")
                }
            }
        }
        return deleteDirectly(uris)
    }

    private fun deleteDirectly(uris: List<Uri>): Outcome {
        var failures = 0
        for (uri in uris) {
            try {
                if (resolver.delete(uri, null, null) <= 0) failures++
            } catch (e: Exception) {
                failures++
            }
        }
        return if (failures == 0) Outcome.Done
        else Outcome.Failed("No se pudieron eliminar $failures de ${uris.size} archivos.")
    }
}
