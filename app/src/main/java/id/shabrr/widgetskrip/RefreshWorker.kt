package id.shabrr.widgetskrip

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class RefreshWorker(ctx: Context, params: WorkerParameters) :
    CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val widgetId = inputData.getLong("widgetId", -1)
        if (widgetId > 0) Engine.refresh(applicationContext, widgetId)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, widgetId: Long, refreshMinutes: Int) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(
                refreshMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf("widgetId" to widgetId))
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "refresh-$widgetId", ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun cancel(context: Context, widgetId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork("refresh-$widgetId")
        }
    }
}
