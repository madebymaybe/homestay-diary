package io.github.madebymaybe.homestaydiary.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.madebymaybe.homestaydiary.HomestayDiaryApp
import kotlinx.coroutines.CancellationException

/**
 * Periodic background job (every 6 hours, survives app restarts):
 * calendar pull/push, then ALL enabled iCal feeds (the worker passes forceFeeds = true so the
 * startup path cannot double-fetch), then device calendar mirrors.
 */
class HomestaySyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? HomestayDiaryApp ?: return Result.success()
        return try {
            app.container.repository.ensureSeeded()
            app.container.repository.syncEverything(forceFeeds = true)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Errors are stored per source (feed.lastError) and shown in Settings; no crash and no retry storm.
            Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "homestay_diary_periodic_sync"
    }
}
