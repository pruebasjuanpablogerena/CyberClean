package com.cybercleaner.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cybercleaner.app.data.repository.PhotoAnalysisRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class PhotoAnalysisWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: PhotoAnalysisRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        repository.analyze()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        repository.fail(e.message)
        Result.failure()
    }

    companion object {
        const val UNIQUE_NAME = "photo_analysis"

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<PhotoAnalysisWorker>().build()
            )
        }
    }
}
