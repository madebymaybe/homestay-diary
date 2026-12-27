package io.github.madebymaybe.homestaydiary

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.madebymaybe.homestaydiary.data.AppSettings
import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BackupManager
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ConnectSlotOutcome
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.HomestayRepository
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.SyncOutcome
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.data.UnitUsage
import io.github.madebymaybe.homestaydiary.domain.Conflict
import io.github.madebymaybe.homestaydiary.domain.ConflictChecker
import io.github.madebymaybe.homestaydiary.domain.TestHoldResult
import io.github.madebymaybe.homestaydiary.sync.CalendarInfo
import io.github.madebymaybe.homestaydiary.sync.CalendarSlot
import io.github.madebymaybe.homestaydiary.sync.CreatedCalendar
import io.github.madebymaybe.homestaydiary.sync.FeedFetchResult
import io.github.madebymaybe.homestaydiary.sync.OutOfSyncWarning
import io.github.madebymaybe.homestaydiary.update.AvailableUpdate
import io.github.madebymaybe.homestaydiary.update.UpdateCheckResult
import io.github.madebymaybe.homestaydiary.update.UpdateDownloadResult
import io.github.madebymaybe.homestaydiary.update.UpdateInstallResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Progress, confirmation and persistent result message for backup export / import. */
data class BackupUiState(
    val busyLabel: String? = null,
    val pendingImport: BackupData? = null,
    val message: String? = null,
    val messageIsError: Boolean = false
)

class MainViewModel(
    private val repo: HomestayRepository,
    private val appContext: Context
) : ViewModel() {

    // Eagerly collected so conflict checks always see fresh bookings and external blocks,
    // even when Today or the booking editor is open (those screens do not display blocks).
    val units: StateFlow<List<UnitEntity>> = repo.units
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val bookings: StateFlow<List<BookingEntity>> = repo.bookings
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** True once Room has emitted the first bookings list (which may legitimately be empty). */
    val bookingsLoaded: StateFlow<Boolean> = repo.bookings
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val blocks: StateFlow<List<ExternalBlockEntity>> = repo.blocks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val feeds: StateFlow<List<IcalFeedEntity>> = repo.feeds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val settings: StateFlow<AppSettings> = repo.settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.settingsStore.current)

    private val _backupState = MutableStateFlow(BackupUiState())
    val backupState: StateFlow<BackupUiState> = _backupState.asStateFlow()

    /** Non-null when the last calendar sync ended in the out-of-sync guard warning. */
    val calendarOutOfSync: StateFlow<OutOfSyncWarning?> = repo.calendarOutOfSync

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
        }
    }

    // ---- conflict checks (pure, read the current Room flows) ----
    fun findConflicts(candidate: BookingEntity, excludeBookingId: Long?): List<Conflict> =
        ConflictChecker.findConflicts(
            candidate = candidate,
            excludeBookingId = excludeBookingId,
            bookings = bookings.value,
            blocks = blocks.value,
            unitNames = units.value.associate { it.id to it.name }
        )

    // ---- bookings ----
    suspend fun saveBooking(booking: BookingEntity): BookingEntity = repo.saveBooking(booking)

    suspend fun deleteBooking(booking: BookingEntity) = repo.deleteBooking(booking)

    suspend fun markFullyPaid(bookingId: Long): BookingEntity? = repo.markFullyPaid(bookingId)

    // ---- rooms / property ----
    fun setPropertyName(name: String) = repo.setPropertyName(name)

    suspend fun addUnit(): UnitEntity? = repo.addUnit()

    suspend fun updateUnit(unitId: Long, name: String, colorArgb: Int): Boolean = repo.updateUnit(unitId, name, colorArgb)

    suspend fun unitUsage(unitId: Long): UnitUsage = repo.unitUsage(unitId)

    suspend fun deleteUnit(unitId: Long): Boolean = repo.deleteUnit(unitId)

    // ---- calendar slots ----
    suspend fun loadWritableCalendars(): List<CalendarInfo> = repo.gateway.getWritableCalendars()

    suspend fun loadReadableCalendars(): List<CalendarInfo> = repo.gateway.getReadableCalendars()

    suspend fun createCalendar(accountName: String, accountType: String, displayName: String): CreatedCalendar? =
        repo.gateway.createCalendar(accountName, accountType, displayName)

    /** Connects/replaces one slot (shared or a room) and syncs, pushing existing bookings there. */
    suspend fun connectSlot(slot: CalendarSlot): ConnectSlotOutcome = repo.connectSlot(slot)

    /** Removes one slot from settings; events in the removed calendar are not deleted. */
    suspend fun removeSlot(slotKey: String) = repo.removeSlot(slotKey)

    /** slotKey -> reason for connected slots whose calendar no longer validates. */
    suspend fun checkSlotConnections(): Map<String, String> = repo.checkSlotConnections()

    /** Turns "Share only dates" privacy mode on/off for one connected slot and syncs. */
    suspend fun setSlotPrivacy(slotKey: String, enabled: Boolean): SyncOutcome? =
        repo.setSlotPrivacy(slotKey, enabled)

    /** Persists a manual checkmark of the per-room "Set up go-mmt" wizard. */
    fun setWizardStep(unitId: Long, step: String, done: Boolean) = repo.setWizardStep(unitId, step, done)

    // ---- test hold ----

    suspend fun sendTestHold(unitId: Long): TestHoldResult = repo.sendTestHold(unitId)

    suspend fun removeTestHold(unitId: Long): String = repo.removeTestHold(unitId)

    // ---- sources ----
    suspend fun addFeed(label: String, url: String, unitId: Long?): Long? = repo.addFeed(label, url, unitId)

    suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): FeedFetchResult? = repo.setFeedEnabled(feedId, enabled)

    suspend fun deleteFeed(feedId: Long) = repo.deleteFeed(feedId)

    suspend fun fetchFeed(feedId: Long): FeedFetchResult = repo.fetchFeed(feedId)

    suspend fun setDeviceCalendarSelected(calendarId: Long, selected: Boolean) =
        repo.setDeviceCalendarSelected(calendarId, selected)

    suspend fun setDeviceCalendarMapping(calendarId: Long, unitId: Long?) =
        repo.setDeviceCalendarMapping(calendarId, unitId)

    // ---- updates ----

    suspend fun checkForUpdatesNow(): UpdateCheckResult = repo.checkForUpdatesNow()

    fun setAutoUpdateCheck(enabled: Boolean) = repo.setAutoUpdateCheck(enabled)

    fun availableUpdate(): AvailableUpdate? = repo.availableUpdate()

    suspend fun downloadUpdate(apkUrl: String): UpdateDownloadResult = repo.downloadUpdate(apkUrl)

    fun installUpdate(download: UpdateDownloadResult.Ready): UpdateInstallResult = repo.installUpdate(download)

    // ---- sync ----
    suspend fun syncEverything(): SyncOutcome = repo.syncEverything(forceFeeds = true)

    /** Re-runs cancellation of missing linked bookings after the user confirmed "Accept these deletions". */
    suspend fun acceptCalendarDeletions(): SyncOutcome = repo.acceptCalendarDeletions()

    // ---- backup (runs in viewModelScope so it survives tab switches and rotation) ----
    fun exportBackup(uri: Uri) {
        if (_backupState.value.busyLabel != null) return
        _backupState.update { it.copy(busyLabel = "Saving backup\u2026", pendingImport = null, message = null, messageIsError = false) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val snapshot = repo.snapshotForBackup()
                    val json = BackupManager.buildJson(
                        propertyName = snapshot.propertyName,
                        units = snapshot.units,
                        bookings = snapshot.bookings,
                        feeds = snapshot.feeds,
                        exportedAt = System.currentTimeMillis()
                    )
                    val output = appContext.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open the selected file.")
                    output.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                _backupState.update {
                    it.copy(
                        busyLabel = null,
                        message = "Backup saved to the file you chose. It contains guest details and booking source links.",
                        messageIsError = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _backupState.update {
                    it.copy(busyLabel = null, message = "Could not save the backup. Please try again.", messageIsError = true)
                }
            }
        }
    }

    fun readBackupForImport(uri: Uri) {
        if (_backupState.value.busyLabel != null) return
        _backupState.update { it.copy(busyLabel = "Reading backup file\u2026", pendingImport = null, message = null, messageIsError = false) }
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val text = appContext.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalArgumentException("The selected file could not be read.")
                    BackupManager.parseBackup(text)
                }
                _backupState.update { it.copy(busyLabel = null, pendingImport = data) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? IllegalArgumentException)?.message ?: "The backup file could not be read."
                _backupState.update { it.copy(busyLabel = null, message = message, messageIsError = true) }
            }
        }
    }

    fun cancelPendingImport() {
        _backupState.update { it.copy(pendingImport = null) }
    }

    /** Replaces all data, then runs a full sync, all inside viewModelScope with a blocking progress state. */
    fun confirmImport() {
        val data = _backupState.value.pendingImport ?: return
        if (_backupState.value.busyLabel != null) return
        _backupState.update {
            it.copy(busyLabel = "Importing backup and syncing\u2026", pendingImport = null, message = null, messageIsError = false)
        }
        viewModelScope.launch {
            try {
                val report = repo.replaceAllFromBackup(data)
                val outcome = try {
                    repo.syncEverything(forceFeeds = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val message = if (outcome != null) {
                    "${report.message} ${outcome.message}"
                } else {
                    "${report.message} Syncing failed for now — you can press Sync now in Calendar sync."
                }
                _backupState.update { it.copy(busyLabel = null, message = message, messageIsError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _backupState.update {
                    it.copy(
                        busyLabel = null,
                        message = "The backup could not be imported. Your data was not changed.",
                        messageIsError = true
                    )
                }
            }
        }
    }

    fun dismissBackupMessage() {
        _backupState.update { it.copy(message = null, messageIsError = false) }
    }

    class Factory(
        private val repo: HomestayRepository,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(repo, appContext.applicationContext) as T
    }
}
