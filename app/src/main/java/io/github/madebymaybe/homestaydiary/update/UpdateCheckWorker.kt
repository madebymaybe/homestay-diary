package io.github.madebymaybe.homestaydiary.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.madebymaybe.homestaydiary.BuildConfig
import io.github.madebymaybe.homestaydiary.HomestayDiaryApp
import java.util.concurrent.TimeUnit

/** Opt-in weekly update check against GitHub's public releases API. */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? HomestayDiaryApp ?: return Result.success()
        val settings = app.container.settingsStore
        if (!settings.current.updateAutoCheck) return Result.success()
        val fetch = app.container.updateFetcher.fetchLatest()
        if (fetch is UpdateFetchResult.Failed) {
            // Transient failure: let WorkManager retry with backoff instead of waiting a week.
            return Result.retry()
        }
        val decision = UpdateChecker.decideUpdateCheck(fetch, BuildConfig.VERSION_NAME)
        if (decision.updateLastCheckedAt) settings.setUpdateLastCheckedAt(System.currentTimeMillis())
        if (decision.clearAvailable) settings.setUpdateAvailable(null, null, null)
        decision.persistAvailable?.let { available ->
            settings.setUpdateAvailable(available.version, available.htmlUrl, available.apkUrl)
        }
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "homestay_diary_update_check"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(7, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }
    }
}
