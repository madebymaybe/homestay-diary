package io.github.madebymaybe.homestaydiary.sync

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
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
 * the backup, clears all per-slot links, removes tombstones for restored booking ids, and inserts
 * per-calendar tombstones for events of removed linked bookings.
 */
interface BackupRestoreStore {
    suspend fun getBookings(): List<BookingEntity>
    suspend fun getBookingEvents(): List<BookingEventEntity>
    suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity>
    suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long)
    suspend fun deleteTombstone(bookingId: Long)
    suspend fun replaceAll(
        data: BackupData,
        restoredIds: Set<Long>,
        removedEvents: List<DeletedBookingEventEntity>,
        removedMarkers: List<DeletedBookingEntity>,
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
    private val bookingEventDao = db.bookingEventDao()
    private val deletedEventDao = db.deletedBookingEventDao()

    override suspend fun getBookings(): List<BookingEntity> = bookingDao.getAllOnce()

    override suspend fun getBookingEvents(): List<BookingEventEntity> = bookingEventDao.getAll()

    override suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity> =
        deletedEventDao.getForBooking(bookingId)

    override suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long) =
        deletedEventDao.deleteOne(bookingId, calendarId)

    override suspend fun deleteTombstone(bookingId: Long) = tombstoneDao.deleteById(bookingId)

    override suspend fun replaceAll(
        data: BackupData,
        restoredIds: Set<Long>,
        removedEvents: List<DeletedBookingEventEntity>,
        removedMarkers: List<DeletedBookingEntity>,
        now: Long
    ) {
        database.withTransaction {
            bookingDao.deleteAll()
            blockDao.deleteAll()
            feedDao.deleteAll()
            unitDao.deleteAll()
            // Every booking -> slot link is rebuilt by the sync after the restore (adoption by footer id).
            bookingEventDao.deleteAll()

            // Restored booking ids must never stay suppressed by older tombstones or tombstone events.
            restoredIds.toList().chunked(500).forEach { chunk ->
                deletedEventDao.deleteForBookings(chunk)
                tombstoneDao.deleteByIds(chunk)
            }
            // Events of removed linked bookings stay tombstoned until a sync confirms them deleted.
            if (removedEvents.isNotEmpty()) deletedEventDao.upsertAll(removedEvents)
            if (removedMarkers.isNotEmpty()) tombstoneDao.upsertAll(removedMarkers)

            unitDao.insertAll(data.units)
            bookingDao.insertAll(
                data.bookings.map { booking ->
                    val total = booking.totalAmount.coerceAtLeast(0)
                    booking.copy(
                        calendarEventId = null,
                        calendarEventUid = null,
                        lastSyncedSignature = null,
                        // Cancelled bookings have nothing to push; active ones are queued for every slot.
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
 * interleave with the restore.
 *
 * Events of removed linked bookings are deleted best-effort from every connected, valid slot; when
 * a deletion fails or the calendar is not connected, a per-calendar tombstone keeps the event from
 * being re-imported later. The post-restore sync adopts existing events by footer id in every slot.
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
        val removedIds = current.map { it.id }.filter { it !in restoredIds }.toSet()
        val removedLinks = store.getBookingEvents().filter { it.bookingId in removedIds }
        val removedEvents = removedLinks
            .map { link ->
                DeletedBookingEventEntity(
                    bookingId = link.bookingId,
                    calendarId = link.calendarId,
                    eventId = link.eventId,
                    eventUid = link.eventUid,
                    deletedAt = now
                )
            }
            .distinctBy { it.bookingId to it.calendarId }
        val removedBookingIds = removedEvents.map { it.bookingId }.distinct()
        val removedMarkers = removedBookingIds.map { bookingId ->
            DeletedBookingEntity(
                bookingId = bookingId,
                calendarEventId = null,
                calendarEventUid = null,
                deletedAt = now,
                calendarId = null
            )
        }

        // One atomic swap: backup data in, all links cleared, restored tombstones gone, removed copies tombstoned.
        store.replaceAll(data, restoredIds, removedEvents, removedMarkers, now)
        settings.setPropertyName(data.propertyName)

        var deletedEvents = 0
        var pendingEvents = 0
        if (removedEvents.isNotEmpty()) {
            val validCalendarIds = HashSet<Long>()
            for (slot in settings.calendarSlots()) {
                if (!slot.isConnected) continue
                if (gateway.validateCalendar(slot.toConnection()).valid) validCalendarIds.add(slot.calendarId)
            }
            for (row in removedEvents) {
                if (row.calendarId in validCalendarIds && gateway.deleteEvent(row.eventId)) {
                    store.deleteDeletedBookingEvent(row.bookingId, row.calendarId)
                    deletedEvents++
                } else {
                    pendingEvents++
                }
            }
            for (bookingId in removedBookingIds) {
                if (store.getDeletedBookingEventsForBooking(bookingId).isEmpty()) {
                    store.deleteTombstone(bookingId)
                }
            }
        }

        val message = when {
            removedEvents.isEmpty() -> "Backup imported."
            pendingEvents == 0 -> "Backup imported. Removed $deletedEvents old calendar event(s) that are not in the backup."
            else -> "Backup imported. Removed $deletedEvents old calendar event(s); $pendingEvents will be removed on the next calendar sync."
        }
        return RestoreReport(
            removedBookings = removedMarkers.size,
            removedEventsDeleted = deletedEvents,
            removedEventsPending = pendingEvents,
            message = message
        )
    }
}
