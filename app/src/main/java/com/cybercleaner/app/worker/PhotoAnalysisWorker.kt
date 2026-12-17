package com.cybercleaner.app.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cybercleaner.app.data.repository.PhotoAnalysisRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Análisis de galería. Se ejecuta en primer plano (con notificación) para que Android no cierre la app
 * en mitad del proceso, algo habitual en Samsung/Xiaomi con trabajos largos en segundo plano.
 */
@HiltWorker
class PhotoAnalysisWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: PhotoAnalysisRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = buildForegroundInfo()

    override suspend fun doWork(): Result {
        runCatching { setForeground(buildForegroundInfo()) }
        return try {
            val folders = inputData.getStringArray(KEY_FOLDERS)?.toList().orEmpty()
            repository.analyze(folders = folders, includeSubfolders = inputData.getBoolean(KEY_SUBFOLDERS, true))
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            repository.fail(e.message ?: e.javaClass.simpleName)
            Result.failure()
        }
    }

    private fun buildForegroundInfo(): ForegroundInfo {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Análisis de fotos", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("CyberClean · Analizando fotos")
            .setContentText("Buscando borrosas y duplicadas en tu teléfono")
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val UNIQUE_NAME = "photo_analysis"
        private const val CHANNEL_ID = "photo_analysis"
        private const val NOTIFICATION_ID = 43

        private const val KEY_FOLDERS = "folders"
        private const val KEY_SUBFOLDERS = "subfolders"

        /** [folders] vacío = toda la galería. */
        fun enqueue(context: Context, folders: List<String> = emptyList(), includeSubfolders: Boolean = true) {
            val data = Data.Builder()
                .putStringArray(KEY_FOLDERS, folders.toTypedArray())
                .putBoolean(KEY_SUBFOLDERS, includeSubfolders)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<PhotoAnalysisWorker>().setInputData(data).build()
            )
        }
    }
}
