package com.smartkey.keyboard.clipboard

import android.content.Context
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.smartkey.keyboard.SmartKeyApplication
import java.util.concurrent.TimeUnit

class ClipboardCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SmartKeyApplication ?: return Result.success()
        app.repository.purgeExpired()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "smartkey_clipboard_4h_cleanup"

        fun schedule(context: Context) {
            if (!WorkManager.isInitialized()) {
                WorkManager.initialize(
                    context.applicationContext,
                    Configuration.Builder().build()
                )
            }
            val request = PeriodicWorkRequestBuilder<ClipboardCleanupWorker>(
                15,
                TimeUnit.MINUTES
            ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
