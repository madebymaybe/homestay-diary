package io.github.madebymaybe.homestaydiary.data

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import io.github.madebymaybe.homestaydiary.domain.StayMath
import io.github.madebymaybe.homestaydiary.sync.BackupRestoreManager
import io.github.madebymaybe.homestaydiary.sync.CalendarConnection
import io.github.madebymaybe.homestaydiary.sync.CalendarGateway
import io.github.madebymaybe.homestaydiary.sync.CalendarSyncManager
import io.github.madebymaybe.homestaydiary.sync.CalendarSyncReport
import io.github.madebymaybe.homestaydiary.sync.ExternalSourceManager
import io.github.madebymaybe.homestaydiary.sync.FeedFetchResult
import io.github.madebymaybe.homestaydiary.sync.HttpIcalFetcher
import io.github.madebymaybe.homestaydiary.sync.OutOfSyncWarning
import io.github.madebymaybe.homestaydiary.sync.RestoreReport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UnitUsage(val bookings: Int, val feeds: Int, val blocks: Int) {
    val total: Int get() = bookings + feeds + blocks
    val isUsed: Boolean get() = total > 0
}

data class SyncOutcome(val message: String, val calendar: CalendarSyncReport)

/**
 * Single place that coordinates Room writes with the calendar sync, external sources and backup
 * restore. Every booking/room mutation that touches sync state runs inside the CalendarSyncManager
 * lock, so UI edits can never interleave with a pull.
 */
class HomestayRepository(
    private val db: AppDatabase,
    val settingsStore: SettingsStore,
    private val calendarSync: CalendarSyncManager,
    private val externalSources: ExternalSourceManager,
    val gateway: CalendarGateway,
    private val backupRestore: BackupRestoreManager,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val unitDao = db.unitDao()
    private val bookingDao = db.bookingDao()
    private val blockDao = db.externalBlockDao()
    private val feedDao = db.icalFeedDao()
    private val seedMutex = Mutex()

    val units: Flow<List<UnitEntity>> = unitDao.observeAll()
    val bookings: Flow<List<BookingEntity>> = bookingDao.observeAll()
    val blocks: Flow<List<ExternalBlockEntity>> = blockDao.observeAll()
    val feeds: Flow<List<IcalFeedEntity>> = feedDao.observeAll()

    /** Non-null when the most recent calendar sync ended in the out-of-sync guard warning. */
    val calendarOutOfSync: StateFlow<OutOfSyncWarning?> = calendarSync.outOfSync

    /** First launch: four rooms named Room 1 .. Room 4. */
    suspend fun ensureSeeded() {
        seedMutex.withLock {
            if (unitDao.count() == 0) {
                for (index in 0 until 4) {
                    unitDao.insert(
                        UnitEntity(
                            name = "Room ${index + 1}",
                            colorArgb = RoomPalette.colorForIndex(index),
                            capacity = 2,
                            sortOrder = index,
                            isActive = true
                        )
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- bookings

    /**
     * Saves a new or edited booking.
     *
     * - New bookings get a fresh auto-generated id and a clean sync state.
     * - Edits re-read the latest row inside the sync lock and apply only the user-editable fields,
     *   so a concurrent pull can never be overwritten with stale sync columns from the UI snapshot.
     * - The calendar push happens right after the DB write (still serialized by the sync mutex).
     */
    suspend fun saveBooking(input: BookingEntity): BookingEntity {
        val id = calendarSync.runExclusive {
            val now = clock()
            val total = input.totalAmount.coerceAtLeast(0)
            val advance = StayMath.clampAdvance(input.advanceAmount, total)
            val checkIn = input.checkInEpochDay
            val checkOut = if (input.checkOutEpochDay > checkIn) input.checkOutEpochDay else checkIn + 1
            val adults = input.adults.coerceIn(1, 99)
            val children = input.children.coerceIn(0, 99)

            if (input.id == 0L) {
                bookingDao.insert(
                    input.copy(
                        id = 0L,
                        guestName = input.guestName.trim(),
                        phone = input.phone.trim(),
                        checkInEpochDay = checkIn,
                        checkOutEpochDay = checkOut,
                        adults = adults,
                        children = children,
                        totalAmount = total,
                        advanceAmount = advance,
                        notes = input.notes.trim(),
                        calendarEventId = null,
                        calendarEventUid = null,
                        createdAt = now,
                        updatedAt = now,
                        dirty = true,
                        lastSyncedSignature = null
                    )
                )
            } else {
                val latest = bookingDao.getById(input.id)
                    ?: throw IllegalStateException("This booking is no longer available.")
                bookingDao.update(
                    latest.copy(
                        unitId = input.unitId,
                        guestName = input.guestName.trim(),
                        phone = input.phone.trim(),
                        checkInEpochDay = checkIn,
                        checkOutEpochDay = checkOut,
                        adults = adults,
                        children = children,
                        totalAmount = total,
                        advanceAmount = advance,
                        source = input.source,
                        status = input.status,
                        notes = input.notes.trim(),
                        updatedAt = now,
                        dirty = true
                    )
                )
                input.id
            }
        }
        calendarSync.pushBooking(id)
        return bookingDao.getById(id) ?: input.copy(id = id)
    }

    /** Deletes a booking (row + tombstone in one transaction) and best-effort deletes its calendar event. */
    suspend fun deleteBooking(booking: BookingEntity) {
        calendarSync.deleteBooking(booking)
    }

    /** Marks a booking fully paid with a targeted SQL update against the latest row. */
    suspend fun markFullyPaid(bookingId: Long): BookingEntity? {
        val changed = calendarSync.runExclusive {
            bookingDao.markFullyPaid(bookingId, clock()) > 0
        }
        if (changed) calendarSync.pushBooking(bookingId)
        return bookingDao.getById(bookingId)
    }

    // ------------------------------------------------------------------- rooms

    suspend fun addUnit(): UnitEntity? = calendarSync.runExclusive {
        val existing = unitDao.getAll()
        if (existing.size >= MAX_ROOMS) return@runExclusive null
        val names = existing.map { it.name.trim().lowercase() }.toSet()
        val number = (1..MAX_ROOMS).firstOrNull { "room $it" !in names } ?: (existing.size + 1)
        val unit = UnitEntity(
            name = "Room $number",
            colorArgb = RoomPalette.colorForIndex(existing.size),
            capacity = 2,
            sortOrder = unitDao.nextSortOrder(),
            isActive = true
        )
        val id = unitDao.insert(unit)
        unit.copy(id = id)
    }

    suspend fun updateUnit(unitId: Long, name: String, colorArgb: Int): Boolean {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return false
        var idsToPush = emptyList<Long>()
        val ok = calendarSync.runExclusive {
            val existing = unitDao.getById(unitId) ?: return@runExclusive false
            val nameChanged = cleanName != existing.name
            unitDao.update(existing.copy(name = cleanName, colorArgb = colorArgb))
            if (nameChanged) {
                // Calendar event titles contain the room name, so queue that room's bookings for a re-push.
                idsToPush = bookingDao.getActiveIdsForUnit(unitId)
                bookingDao.markDirtyForUnit(unitId, clock())
            }
            true
        }
        if (ok) {
            for (id in idsToPush) calendarSync.pushBooking(id)
        }
        return ok
    }

    suspend fun unitUsage(unitId: Long): UnitUsage = UnitUsage(
        bookings = bookingDao.countForUnit(unitId),
        feeds = feedDao.countForUnit(unitId),
        blocks = blockDao.countForUnit(unitId)
    )

    /** Deletes a room only when nothing refers to it; check and delete run in one transaction. */
    suspend fun deleteUnit(unitId: Long): Boolean = calendarSync.runExclusive {
        db.withTransaction {
            when {
                unitDao.count() <= 1 -> false
                bookingDao.countForUnit(unitId) > 0 -> false
                feedDao.countForUnit(unitId) > 0 -> false
                blockDao.countForUnit(unitId) > 0 -> false
                else -> {
                    unitDao.deleteById(unitId)
                    true
                }
            }
        }
    }

    // ---------------------------------------------------------------- settings

    fun setPropertyName(name: String) {
        settingsStore.setPropertyName(name)
    }

    // -------------------------------------------------------- calendar connection

    suspend fun connectCalendar(
        calendarId: Long,
        accountName: String,
        accountType: String,
        displayName: String,
        ownerAccount: String
    ): CalendarSyncReport {
        calendarSync.connectCalendar(
            CalendarConnection(
                calendarId = calendarId,
                accountName = accountName,
                accountType = accountType,
                displayName = displayName,
                ownerAccount = ownerAccount
            )
        )
        externalSources.syncDeviceCalendars()
        return calendarSync.syncAll()
    }

    suspend fun disconnectCalendar() {
        calendarSync.resetForDisconnect()
    }

    /** Returns null when the stored calendar connection is still valid, otherwise a plain-language reason. */
    suspend fun checkCalendarConnection(): String? = calendarSync.checkConnection()

    // ------------------------------------------------------------- external data

    suspend fun addFeed(label: String, url: String, unitId: Long?): Long? {
        val cleanLabel = label.trim()
        val cleanUrl = HttpIcalFetcher.normalizeUrl(url)
        if (cleanLabel.isEmpty()) return null
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) return null
        return feedDao.insert(IcalFeedEntity(label = cleanLabel, url = cleanUrl, unitId = unitId, enabled = true))
    }

    /** Toggles a feed with a targeted SQL write inside the external-source mutex (never a stale whole-row update). */
    suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): FeedFetchResult? =
        externalSources.setFeedEnabled(feedId, enabled)

    suspend fun deleteFeed(feedId: Long) {
        externalSources.deleteFeed(feedId)
    }

    suspend fun fetchFeed(feedId: Long): FeedFetchResult = externalSources.fetchFeed(feedId)

    suspend fun setDeviceSourceCalendars(ids: Set<Long>) {
        settingsStore.setDeviceSourceCalendarIds(ids)
        externalSources.syncDeviceCalendars()
    }

    /** Adds or removes one mirrored device calendar using the latest stored selection. */
    suspend fun setDeviceCalendarSelected(calendarId: Long, selected: Boolean) {
        val current = settingsStore.deviceSourceCalendarIds()
        val next = if (selected) current + calendarId else current - calendarId
        settingsStore.setDeviceSourceCalendarIds(next)
        externalSources.syncDeviceCalendars()
    }

    // --------------------------------------------------------------------- sync

    /**
     * Cheap sync started once per process by the first Activity:
     * calendar pull/push + only feeds never fetched or older than 30 minutes; skipped entirely when
     * any full sync (worker/manual/startup) finished less than 5 minutes ago.
     */
    suspend fun startupSync(): SyncOutcome {
        val now = clock()
        val lastRun = settingsStore.lastSyncRunAt()
        if (lastRun > 0 && now - lastRun in 0 until FRESH_SYNC_WINDOW_MS) {
            return SyncOutcome(
                message = "Already synced recently.",
                calendar = CalendarSyncReport(connected = settingsStore.calendarConnection().isConnected, message = "Already synced recently.")
            )
        }
        return syncEverythingInternal(forceFeeds = false, now = now)
    }

    /**
     * Full sync: calendar pull/push, all enabled iCal feeds, device calendar mirrors.
     * @param forceFeeds true for the periodic worker and manual "Sync now"; false for startup (stale feeds only).
     */
    suspend fun syncEverything(forceFeeds: Boolean = true): SyncOutcome = syncEverythingInternal(forceFeeds, clock())

    /**
     * Explicit user override for the out-of-sync guard: re-runs cancellation of missing linked
     * bookings (after the UI has shown a confirmation). Does not fetch feeds.
     */
    suspend fun acceptCalendarDeletions(): SyncOutcome {
        val report = calendarSync.syncAll(ignoreMissingGuard = true)
        return SyncOutcome(report.message, report)
    }

    private suspend fun syncEverythingInternal(forceFeeds: Boolean, now: Long): SyncOutcome {
        val calendarReport = calendarSync.syncAll()
        val (feedOk, feedFailed) = if (forceFeeds) {
            externalSources.fetchAllEnabled()
        } else {
            externalSources.fetchStaleEnabled(STALE_FEED_MS, now)
        }
        externalSources.syncDeviceCalendars()
        // Only a clean run may start the 5-minute startup freshness gate; warnings, unreadable
        // calendars, reconnect-needed states, failed pushes or failed feeds must be retried.
        if (shouldRecordFreshRun(calendarReport, feedFailed)) {
            settingsStore.setLastSyncRunAt(clock())
        }

        val parts = mutableListOf<String>()
        parts.add(calendarReport.message)
        when {
            feedOk > 0 && feedFailed > 0 -> parts.add("Booking sources: $feedOk updated, $feedFailed failed (see Settings).")
            feedOk > 0 -> parts.add("Booking sources: $feedOk updated.")
            feedFailed > 0 -> parts.add("Booking sources: $feedFailed failed (see Settings).")
            else -> Unit
        }
        return SyncOutcome(parts.filter { it.isNotBlank() }.joinToString(" "), calendarReport)
    }

    // ------------------------------------------------------------------- backup

    suspend fun snapshotForBackup(): BackupData = calendarSync.runExclusive {
        externalSources.runExclusive {
            BackupData(
                propertyName = settingsStore.propertyName(),
                units = unitDao.getAll(),
                bookings = bookingDao.getAllOnce(),
                feeds = feedDao.getAll()
            )
        }
    }

    /**
     * Replaces all rooms, bookings and sources with backup data, under both the calendar sync lock
     * and the external source lock. The backup-restore manager swaps data + tombstones atomically,
     * deletes old linked events that are not in the backup, and sets the property name inside the
     * same critical section. Callers run a sync afterwards (outside this call).
     */
    suspend fun replaceAllFromBackup(data: BackupData): RestoreReport = calendarSync.runExclusive {
        externalSources.runExclusive {
            backupRestore.restore(data)
        }
    }

    companion object {
        const val MAX_ROOMS = 12
        const val MIN_ROOMS = 1
        const val STALE_FEED_MS = 30 * 60 * 1000L
        const val FRESH_SYNC_WINDOW_MS = 5 * 60 * 1000L

        /** True only when a sync completed cleanly enough to suppress the next startup sync for 5 minutes. */
        fun shouldRecordFreshRun(calendarReport: CalendarSyncReport, feedFailed: Int): Boolean =
            !calendarReport.needsReconnect &&
                !calendarReport.readFailed &&
                calendarReport.warning == null &&
                calendarReport.failedPushes == 0 &&
                feedFailed == 0
    }
}
