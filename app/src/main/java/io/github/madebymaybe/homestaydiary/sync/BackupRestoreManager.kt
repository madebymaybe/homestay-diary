package io.github.madebymaybe.homestaydiary.sync

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.StayMath

data class RestoreReport(
    val removedBookings: Int,
    val removedEventsDeleted: Int,
    val removedEventsPending: Int,
    val message: String
)

/**
 * Storage used by [BackupRestoreManager]. [replaceAll] must be one atomic transaction that swaps in
 * the backup, clears tombstones for restored booking ids, and inserts tombstones for removed linked
 * bookings whose ids are not in the backup.
 */
interface BackupRestoreStore {
    suspend fun getBookings(): List<BookingEntity>
    suspend fun deleteTombstone(bookingId: Long)
    suspend fun replaceAll(
        data: BackupData,
        removedTombstones: List<DeletedBookingEntity>,
        restoredIds: Set<Long>,
        now: Long
    )
}

class RoomBackupRestoreStore(db: AppDatabase) : BackupRestoreStore {
    private val database = db
    private val bookingDao = db.bookingDao()
    private val unitDao = db.unitDao()
    private val feedDao = db.icalFeedDao()
    private val blockDao = db.externalBlockDao()
    private val tombstoneDao = db.deletedBookingDao()

    override suspend fun getBookings(): List<BookingEntity> = bookingDao.getAllOnce()

    override suspend fun deleteTombstone(bookingId: Long) = tombstoneDao.deleteById(bookingId)

    override suspend fun replaceAll(
        data: BackupData,
        removedTombstones: List<DeletedBookingEntity>,
        restoredIds: Set<Long>,
        now: Long
    ) {
        database.withTransaction {
            bookingDao.deleteAll()
            blockDao.deleteAll()
            feedDao.deleteAll()
            unitDao.deleteAll()

            // Restored booking ids must never stay suppressed by an older tombstone. Chunked so a
            // large backup never exceeds SQLite's bind-variable limit.
            restoredIds.toList().chunked(500).forEach { chunk ->
                tombstoneDao.deleteByIds(chunk)
            }
            // Linked bookings that are not part of the backup are treated as deleted: their tombstones
            // keep suppressing old events if deleting those events has to wait for a later sync.
            if (removedTombstones.isNotEmpty()) {
                tombstoneDao.upsertAll(removedTombstones)
            }

            unitDao.insertAll(data.units)
            bookingDao.insertAll(
                data.bookings.map { booking ->
                    val total = booking.totalAmount.coerceAtLeast(0)
                    booking.copy(
                        calendarEventId = null,
                        calendarEventUid = null,
                        lastSyncedSignature = null,
                        // Cancelled bookings have nothing to push; active ones are queued for the next sync.
                        dirty = booking.status != BookingStatus.CANCELLED,
                        totalAmount = total,
                        advanceAmount = StayMath.clampAdvance(booking.advanceAmount, total),
                        createdAt = if (booking.createdAt > 0) booking.createdAt else now,
                        updatedAt = now
                    )
                }
            )
            feedDao.insertAll(data.feeds.map { it.copy(lastFetchedAt = null, lastError = null, emptyStreak = 0) })
        }
    }
}

/**
 * Restores a validated backup over the current data. The caller must hold the CalendarSyncManager
 * lock (and the external source lock) for the whole call, so no push, pull or feed download can
 * interleave with the restore. Events of linked bookings absent from the backup are removed
 * best-effort; if that fails, a tombstone keeps them from being re-imported by the next sync.
 */
class BackupRestoreManager(
    private val store: BackupRestoreStore,
    private val gateway: CalendarGateway,
    private val settings: SyncSettingsProvider,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun restore(data: BackupData): RestoreReport {
        val now = clock()
        val restoredIds = data.bookings.map { it.id }.toSet()
        val current = store.getBookings()
        val removedLinked = current.filter { it.id !in restoredIds && it.calendarEventId != null }
        val connection = settings.calendarConnection()
        val removedTombstones = removedLinked.map { booking ->
            DeletedBookingEntity(
                bookingId = booking.id,
                calendarEventId = booking.calendarEventId,
                calendarEventUid = booking.calendarEventUid,
                deletedAt = now,
                calendarId = if (connection.isConnected) connection.calendarId else null
            )
        }

        // One atomic swap: backup data in, old linked bookings out with tombstones, restored ids un-tombstoned.
        store.replaceAll(data, removedTombstones, restoredIds, now)
        settings.setPropertyName(data.propertyName)

        var deletedEvents = 0
        var pendingEvents = 0
        if (removedTombstones.isNotEmpty()) {
            val canTouchCalendar = connection.isConnected && gateway.validateCalendar(connection).valid
            for (tombstone in removedTombstones) {
                val eventId = tombstone.calendarEventId
                if (canTouchCalendar && eventId != null && gateway.deleteEvent(eventId)) {
                    store.deleteTombstone(tombstone.bookingId)
                    deletedEvents++
                } else {
                    pendingEvents++
                }
            }
        }

        val message = when {
            removedTombstones.isEmpty() -> "Backup imported."
            pendingEvents == 0 -> "Backup imported. Removed $deletedEvents old calendar event(s) that are not in the backup."
            else -> "Backup imported. Removed $deletedEvents old calendar event(s); $pendingEvents will be removed on the next calendar sync."
        }
        return RestoreReport(
            removedBookings = removedLinked.size,
            removedEventsDeleted = deletedEvents,
            removedEventsPending = pendingEvents,
            message = message
        )
    }
}
