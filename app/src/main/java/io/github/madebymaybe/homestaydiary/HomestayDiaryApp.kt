package io.github.madebymaybe.homestaydiary

import android.app.Application
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.HomestayRepository
import io.github.madebymaybe.homestaydiary.data.SettingsStore
import io.github.madebymaybe.homestaydiary.sync.AndroidCalendarGateway
import io.github.madebymaybe.homestaydiary.sync.AndroidDeviceCalendarReader
import io.github.madebymaybe.homestaydiary.sync.BackupRestoreManager
import io.github.madebymaybe.homestaydiary.sync.CalendarGateway
import io.github.madebymaybe.homestaydiary.sync.CalendarSyncManager
import io.github.madebymaybe.homestaydiary.sync.DeviceCalendarReader
import io.github.madebymaybe.homestaydiary.sync.ExternalSourceManager
import io.github.madebymaybe.homestaydiary.sync.HomestaySyncWorker
import io.github.madebymaybe.homestaydiary.sync.RoomBackupRestoreStore
import io.github.madebymaybe.homestaydiary.sync.RoomCalendarSyncStore
import io.github.madebymaybe.homestaydiary.sync.RoomExternalSourceStore
import io.github.madebymaybe.homestaydiary.update.HttpUpdateFetcher
import io.github.madebymaybe.homestaydiary.update.UpdateCheckWorker
import io.github.madebymaybe.homestaydiary.update.UpdateFetcher
import io.github.madebymaybe.homestaydiary.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Manual dependency container. No DI framework on purpose. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.build(appContext)
    val settingsStore = SettingsStore(appContext)
    val gateway: CalendarGateway = AndroidCalendarGateway(appContext.contentResolver)
    private val deviceReader: DeviceCalendarReader = AndroidDeviceCalendarReader(appContext.contentResolver)
    val calendarSync = CalendarSyncManager(RoomCalendarSyncStore(database), gateway, settingsStore)
    val externalSources = ExternalSourceManager(
        store = RoomExternalSourceStore(database),
        settings = settingsStore,
        deviceReader = deviceReader
    )
    val backupRestore = BackupRestoreManager(RoomBackupRestoreStore(database), gateway, settingsStore)
    val updateFetcher: UpdateFetcher = HttpUpdateFetcher()
    val updateManager = UpdateManager(appContext, settingsStore, updateFetcher)
    val repository = HomestayRepository(
        db = database,
        settingsStore = settingsStore,
        calendarSync = calendarSync,
        externalSources = externalSources,
        gateway = gateway,
        backupRestore = backupRestore,
        updateManager = updateManager
    )
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val startupSyncStarted = AtomicBoolean(false)

    fun schedulePeriodicSync() {
        val request = PeriodicWorkRequestBuilder<HomestaySyncWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            HomestaySyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /**
     * Starts the lightweight startup sync once per process, from the first Activity (never from
     * Application.onCreate, so a WorkManager-only process start does not fetch feeds twice).
     */
    fun runStartupSyncOnce() {
        if (!startupSyncStarted.compareAndSet(false, true)) return
        applicationScope.launch {
            try {
                repository.ensureSeeded()
                repository.startupSync()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Startup sync is best effort; errors are stored per source and shown in Settings.
            }
        }
    }
}

class HomestayDiaryApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.schedulePeriodicSync()
        container.updateManager.pruneStaleAvailableUpdate()
        if (container.settingsStore.current.updateAutoCheck) {
            UpdateCheckWorker.schedule(this)
        }
    }
}
