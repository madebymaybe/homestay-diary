package io.github.madebymaybe.homestaydiary.sync

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity

/**
 * Storage operations needed by [CalendarSyncManager]. Kept as an interface so the whole multi-slot
 * sync and reconciliation logic can be unit-tested on the JVM with an in-memory fake.
 */
interface CalendarSyncStore {
    suspend fun getBooking(id: Long): BookingEntity?
    suspend fun getAllBookings(): List<BookingEntity>
    suspend fun insertBooking(booking: BookingEntity): Long
    suspend fun updateBooking(booking: BookingEntity)
    suspend fun getUnits(): List<UnitEntity>
    suspend fun getUnit(id: Long): UnitEntity?

    /** Compare-and-set: clears dirty only if the booking still has [seenUpdatedAt]. */
    suspend fun clearDirtyCas(id: Long, seenUpdatedAt: Long, signature: String?): Boolean

    /** Compare-and-set cancellation caused by a missing event in a slot's calendar. */
    suspend fun cancelBookingCas(id: Long, seenUpdatedAt: Long, updatedAt: Long): Boolean

    suspend fun getAllBookingEvents(): List<BookingEventEntity>
    suspend fun getBookingEventsForBooking(bookingId: Long): List<BookingEventEntity>
    suspend fun getBookingEventsForSlot(slotKey: String): List<BookingEventEntity>
    suspend fun upsertBookingEvent(link: BookingEventEntity)
    suspend fun deleteBookingEvent(bookingId: Long, slotKey: String)

    /** Sets syncedSignature = null for every link of one slot (next push rewrites that calendar). */
    suspend fun clearSignaturesForSlot(slotKey: String)

    /**
     * Deletes all event links of one slot. Not used when disconnecting/reconnecting a slot anymore:
     * those links are parked and adopted when the same calendar returns.
     */
    suspend fun clearBookingEventsForSlot(slotKey: String)

    suspend fun getTombstones(): List<DeletedBookingEntity>
    suspend fun getTombstone(bookingId: Long): DeletedBookingEntity?
    suspend fun deleteTombstone(bookingId: Long)

    suspend fun getDeletedBookingEvents(): List<DeletedBookingEventEntity>
    suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity>
    suspend fun getDeletedBookingEventsForCalendar(calendarId: Long): List<DeletedBookingEventEntity>
    suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long)

    /** Deletes event-tombstone rows older than [cutoff] for calendars outside [connectedCalendarIds]. */
    suspend fun expireDeletedBookingEvents(cutoff: Long, connectedCalendarIds: Set<Long>): Int
    suspend fun pruneTombstoneMarkersWithoutEvents(): Int

    /** Atomically deletes a booking row, its links, per-calendar tombstone rows and (when given) the marker. */
    suspend fun deleteBookingWithTombstones(
        bookingId: Long,
        deletedEvents: List<DeletedBookingEventEntity>,
        marker: DeletedBookingEntity?
    )

    /** Applies the one-time v2 -> v3 link migration atomically. */
    suspend fun applyLegacyLinkMigration(plan: LegacyLinkMigrationPlan)
}

class RoomCalendarSyncStore(db: AppDatabase) : CalendarSyncStore {
    private val database = db
    private val bookingDao = db.bookingDao()
    private val unitDao = db.unitDao()
    private val bookingEventDao = db.bookingEventDao()
    private val tombstoneDao = db.deletedBookingDao()
    private val deletedEventDao = db.deletedBookingEventDao()

    override suspend fun getBooking(id: Long): BookingEntity? = bookingDao.getById(id)

    override suspend fun getAllBookings(): List<BookingEntity> = bookingDao.getAllOnce()

    override suspend fun insertBooking(booking: BookingEntity): Long = bookingDao.insert(booking)

    override suspend fun updateBooking(booking: BookingEntity) = bookingDao.update(booking)

    override suspend fun getUnits(): List<UnitEntity> = unitDao.getAll()

    override suspend fun getUnit(id: Long): UnitEntity? = unitDao.getById(id)

    override suspend fun clearDirtyCas(id: Long, seenUpdatedAt: Long, signature: String?): Boolean =
        bookingDao.clearDirtyCas(id, seenUpdatedAt, signature) > 0

    override suspend fun cancelBookingCas(id: Long, seenUpdatedAt: Long, updatedAt: Long): Boolean =
        bookingDao.cancelBookingCas(id, seenUpdatedAt, updatedAt) > 0

    override suspend fun getAllBookingEvents(): List<BookingEventEntity> = bookingEventDao.getAll()

    override suspend fun getBookingEventsForBooking(bookingId: Long): List<BookingEventEntity> =
        bookingEventDao.getForBooking(bookingId)

    override suspend fun getBookingEventsForSlot(slotKey: String): List<BookingEventEntity> =
        bookingEventDao.getForSlot(slotKey)

    override suspend fun upsertBookingEvent(link: BookingEventEntity) = bookingEventDao.upsert(link)

    override suspend fun deleteBookingEvent(bookingId: Long, slotKey: String) =
        bookingEventDao.deleteLink(bookingId, slotKey)

    override suspend fun clearSignaturesForSlot(slotKey: String) =
        bookingEventDao.clearSignaturesForSlot(slotKey)

    override suspend fun clearBookingEventsForSlot(slotKey: String) = bookingEventDao.deleteForSlot(slotKey)

    override suspend fun getTombstones(): List<DeletedBookingEntity> = tombstoneDao.getAll()

    override suspend fun getTombstone(bookingId: Long): DeletedBookingEntity? = tombstoneDao.getById(bookingId)

    override suspend fun deleteTombstone(bookingId: Long) = tombstoneDao.deleteById(bookingId)

    override suspend fun getDeletedBookingEvents(): List<DeletedBookingEventEntity> = deletedEventDao.getAll()

    override suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity> =
        deletedEventDao.getForBooking(bookingId)

    override suspend fun getDeletedBookingEventsForCalendar(calendarId: Long): List<DeletedBookingEventEntity> =
        deletedEventDao.getForCalendar(calendarId)

    override suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long) =
        deletedEventDao.deleteOne(bookingId, calendarId)

    override suspend fun expireDeletedBookingEvents(cutoff: Long, connectedCalendarIds: Set<Long>): Int {
        val ids = connectedCalendarIds.toList()
        return if (ids.isEmpty()) {
            deletedEventDao.deleteExpiredAll(cutoff)
        } else {
            deletedEventDao.deleteExpiredForOtherCalendars(ids, cutoff)
        }
    }

    override suspend fun pruneTombstoneMarkersWithoutEvents(): Int = tombstoneDao.pruneMarkersWithoutEvents()

    override suspend fun deleteBookingWithTombstones(
        bookingId: Long,
        deletedEvents: List<DeletedBookingEventEntity>,
        marker: DeletedBookingEntity?
    ) {
        database.withTransaction {
            bookingDao.deleteById(bookingId)
            bookingEventDao.deleteForBooking(bookingId)
            if (deletedEvents.isNotEmpty()) deletedEventDao.upsertAll(deletedEvents)
            if (marker != null) tombstoneDao.upsert(marker)
        }
    }

    override suspend fun applyLegacyLinkMigration(plan: LegacyLinkMigrationPlan) {
        database.withTransaction {
            if (plan.bookingLinks.isNotEmpty()) bookingEventDao.insertIgnore(plan.bookingLinks)
            if (plan.deletedEvents.isNotEmpty()) deletedEventDao.upsertAll(plan.deletedEvents)
            plan.bookingIdsToClear.chunked(500).forEach { chunk ->
                bookingDao.clearLegacyCalendarLinkColumns(chunk)
            }
            plan.markerIdsToClear.chunked(500).forEach { chunk ->
                tombstoneDao.clearLegacyColumns(chunk)
            }
            tombstoneDao.pruneMarkersWithoutEvents()
        }
    }
}
