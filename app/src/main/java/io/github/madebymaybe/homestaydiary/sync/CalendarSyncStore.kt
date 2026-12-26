package io.github.madebymaybe.homestaydiary.sync

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity

/**
 * Storage operations needed by [CalendarSyncManager]. Kept as an interface so the whole sync and
 * reconciliation logic can be unit-tested on the JVM with an in-memory fake.
 */
interface CalendarSyncStore {
    suspend fun getBooking(id: Long): BookingEntity?
    suspend fun getAllBookings(): List<BookingEntity>
    suspend fun insertBooking(booking: BookingEntity): Long
    suspend fun updateBooking(booking: BookingEntity)
    suspend fun getUnits(): List<UnitEntity>
    suspend fun getUnit(id: Long): UnitEntity?
    suspend fun getPendingForCalendarPush(): List<BookingEntity>

    /** Compare-and-set sync state write; false means the row changed since it was read. */
    suspend fun updateSyncStateCas(
        id: Long,
        seenUpdatedAt: Long,
        eventId: Long?,
        eventUid: String?,
        signature: String?
    ): Boolean

    /** Compare-and-set cancellation caused by a missing calendar event. */
    suspend fun markCancelledFromCalendarCas(
        id: Long,
        seenUpdatedAt: Long,
        updatedAt: Long,
        signature: String?
    ): Boolean

    suspend fun getTombstones(): List<DeletedBookingEntity>
    suspend fun getTombstone(bookingId: Long): DeletedBookingEntity?
    suspend fun upsertTombstone(tombstone: DeletedBookingEntity)
    suspend fun deleteTombstone(bookingId: Long)

    /** Deletes the booking row and writes its tombstone in one atomic transaction. */
    suspend fun deleteBookingWithTombstone(bookingId: Long, tombstone: DeletedBookingEntity)

    /** Clears event links on every booking and queues active ones for the next calendar. */
    suspend fun clearBookingCalendarLinks()
}

class RoomCalendarSyncStore(db: AppDatabase) : CalendarSyncStore {
    private val database = db
    private val bookingDao = db.bookingDao()
    private val unitDao = db.unitDao()
    private val tombstoneDao = db.deletedBookingDao()

    override suspend fun getBooking(id: Long): BookingEntity? = bookingDao.getById(id)

    override suspend fun getAllBookings(): List<BookingEntity> = bookingDao.getAllOnce()

    override suspend fun insertBooking(booking: BookingEntity): Long = bookingDao.insert(booking)

    override suspend fun updateBooking(booking: BookingEntity) = bookingDao.update(booking)

    override suspend fun getUnits(): List<UnitEntity> = unitDao.getAll()

    override suspend fun getUnit(id: Long): UnitEntity? = unitDao.getById(id)

    override suspend fun getPendingForCalendarPush(): List<BookingEntity> = bookingDao.getPendingForCalendarPush()

    override suspend fun updateSyncStateCas(
        id: Long,
        seenUpdatedAt: Long,
        eventId: Long?,
        eventUid: String?,
        signature: String?
    ): Boolean = bookingDao.updateSyncStateCas(id, seenUpdatedAt, eventId, eventUid, signature) > 0

    override suspend fun markCancelledFromCalendarCas(
        id: Long,
        seenUpdatedAt: Long,
        updatedAt: Long,
        signature: String?
    ): Boolean = bookingDao.markCancelledFromCalendarCas(id, seenUpdatedAt, updatedAt, signature) > 0

    override suspend fun getTombstones(): List<DeletedBookingEntity> = tombstoneDao.getAll()

    override suspend fun getTombstone(bookingId: Long): DeletedBookingEntity? = tombstoneDao.getById(bookingId)

    override suspend fun upsertTombstone(tombstone: DeletedBookingEntity) = tombstoneDao.upsert(tombstone)

    override suspend fun deleteTombstone(bookingId: Long) = tombstoneDao.deleteById(bookingId)

    override suspend fun deleteBookingWithTombstone(bookingId: Long, tombstone: DeletedBookingEntity) {
        database.withTransaction {
            bookingDao.deleteById(bookingId)
            tombstoneDao.upsert(tombstone)
        }
    }

    override suspend fun clearBookingCalendarLinks() {
        bookingDao.clearCalendarLinks()
    }
}
