package com.cybercleaner.app.data.repository

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AppPermission(val title: String, val reason: String, val buttonLabel: String) {
    MEDIA(
        "Fotos, videos y audio",
        "Necesitamos leer tu galería para detectar fotos borrosas, duplicadas y videos pesados, y para previsualizar videos y audios antes de borrarlos. Todo se analiza en tu teléfono, sin internet.",
        "Conceder acceso"
    ),
    ALL_FILES(
        "Acceso a todos los archivos",
        "Permite encontrar y borrar basura, temporales, APKs obsoletos y documentos fuera de la galería. Android te llevará a Ajustes para activarlo.",
        "Abrir ajustes"
    ),
    USAGE(
        "Acceso de uso de apps",
        "Sirve para saber qué apps están en segundo plano, cuáles no usas y cuánto espacio ocupan. Se activa en los Ajustes del sistema.",
        "Abrir ajustes"
    ),
    NOTIFICATIONS(
        "Notificaciones",
        "Para mostrar el progreso del análisis de fotos y de las conversiones de video mientras trabajan en segundo plano.",
        "Conceder"
    ),
    BATTERY(
        "Sin restricciones de batería",
        "Evita que Android cierre CyberClean a mitad de un análisis o conversión larga. Recomendado en Samsung, Xiaomi, Oppo y similares.",
        "Permitir"
    )
}

data class PermissionState(
    val media: Boolean,
    val allFiles: Boolean,
    val usageStats: Boolean,
    val notifications: Boolean = false,
    val battery: Boolean = false,
) {
    fun isGranted(p: AppPermission): Boolean = when (p) {
        AppPermission.MEDIA -> media
        AppPermission.ALL_FILES -> allFiles
        AppPermission.USAGE -> usageStats
        AppPermission.NOTIFICATIONS -> notifications
        AppPermission.BATTERY -> battery
    }
}

@Singleton
class PermissionRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _state = MutableStateFlow(read())
    val state: StateFlow<PermissionState> = _state.asStateFlow()

    fun refresh() {
        _state.value = read()
    }

    fun readNow(): PermissionState = read().also { _state.value = it }

    private fun read() = PermissionState(
        media = hasMedia(),
        allFiles = hasAllFiles(),
        usageStats = hasUsageStats(),
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        battery = isIgnoringBatteryOptimizations(),
    )

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasMedia(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO) &&
            granted(Manifest.permission.READ_MEDIA_AUDIO)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        else ->
            granted(Manifest.permission.READ_EXTERNAL_STORAGE) && granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun hasAllFiles(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else hasMedia()

    private fun hasUsageStats(): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
        // En varios fabricantes (Samsung, Xiaomi...) el modo es MODE_DEFAULT aunque el permiso esté concedido
        return mode == AppOpsManager.MODE_ALLOWED ||
            (mode == AppOpsManager.MODE_DEFAULT &&
                context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
    }

    companion object {
        fun mediaPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            else ->
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}
