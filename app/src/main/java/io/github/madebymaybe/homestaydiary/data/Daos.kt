package io.github.madebymaybe.homestaydiary.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UnitDao {
    @Query("SELECT * FROM units ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<UnitEntity>>

    @Query("SELECT * FROM units ORDER BY sortOrder, id")
    suspend fun getAll(): List<UnitEntity>

    @Query("SELECT * FROM units WHERE id = :id")
    suspend fun getById(id: Long): UnitEntity?

    @Query("SELECT COUNT(*) FROM units")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM units")
    suspend fun nextSortOrder(): Int

    @Insert
    suspend fun insert(unit: UnitEntity): Long

    @Insert
    suspend fun insertAll(units: List<UnitEntity>)

    @Update
    suspend fun update(unit: UnitEntity)

    @Query("DELETE FROM units WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM units")
    suspend fun deleteAll()
}

@Dao
interface BookingDao {
    @Query("SELECT * FROM bookings ORDER BY checkInEpochDay DESC, id DESC")
    fun observeAll(): Flow<List<BookingEntity>>

    @Query("SELECT * FROM bookings")
    suspend fun getAllOnce(): List<BookingEntity>

    @Query("SELECT * FROM bookings WHERE id = :id")
    suspend fun getById(id: Long): BookingEntity?

    @Query("SELECT COUNT(*) FROM bookings WHERE unitId = :unitId")
    suspend fun countForUnit(unitId: Long): Int

    @Query("SELECT * FROM bookings WHERE unitId = :unitId")
    suspend fun getForUnit(unitId: Long): List<BookingEntity>

    @Query("SELECT id FROM bookings WHERE unitId = :unitId AND status != 'CANCELLED'")
    suspend fun getActiveIdsForUnit(unitId: Long): List<Long>

    /**
     * Bookings that need a calendar write: either flagged dirty, or missing an event id
     * while not cancelled (e.g. created before a calendar was connected).
     */
    @Query("SELECT * FROM bookings WHERE dirty = 1 OR (calendarEventId IS NULL AND status != 'CANCELLED')")
    suspend fun getPendingForCalendarPush(): List<BookingEntity>

    @Insert
    suspend fun insert(booking: BookingEntity): Long

    @Insert
    suspend fun insertAll(bookings: List<BookingEntity>)

    @Update
    suspend fun update(booking: BookingEntity)

    /**
     * Compare-and-set of the sync state: only clears dirty when the row has not been edited since
     * [seenUpdatedAt]. Returns 0 when a newer revision exists, so the caller re-pushes it.
     */
    @Query(
        "UPDATE bookings SET calendarEventId = :eventId, calendarEventUid = :eventUid, " +
            "dirty = 0, lastSyncedSignature = :signature WHERE id = :id AND updatedAt = :seenUpdatedAt"
    )
    suspend fun updateSyncStateCas(
        id: Long,
        seenUpdatedAt: Long,
        eventId: Long?,
        eventUid: String?,
        signature: String?
    ): Int

    @Query(
        "UPDATE bookings SET status = 'CANCELLED', calendarEventId = NULL, calendarEventUid = NULL, " +
            "dirty = 0, lastSyncedSignature = :signature, updatedAt = :updatedAt " +
            "WHERE id = :id AND updatedAt = :seenUpdatedAt AND dirty = 0"
    )
    suspend fun markCancelledFromCalendarCas(
        id: Long,
        seenUpdatedAt: Long,
        updatedAt: Long,
        signature: String?
    ): Int

    /** Targeted "mark fully paid" so it can never overwrite a concurrent pull edit. */
    @Query(
        "UPDATE bookings SET advanceAmount = totalAmount, updatedAt = :updatedAt, dirty = 1 " +
            "WHERE id = :id AND totalAmount > 0 AND advanceAmount < totalAmount"
    )
    suspend fun markFullyPaid(id: Long, updatedAt: Long): Int

    @Query(
        "UPDATE bookings SET dirty = 1, updatedAt = :updatedAt " +
            "WHERE unitId = :unitId AND status != 'CANCELLED'"
    )
    suspend fun markDirtyForUnit(unitId: Long, updatedAt: Long)

    @Query("DELETE FROM bookings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookings")
    suspend fun deleteAll()

    /**
     * Called on disconnect / when connecting a calendar: forget event ids from the old calendar and
     * queue every active booking for the next connected calendar. Existing events stay in the old calendar.
     */
    @Query(
        "UPDATE bookings SET calendarEventId = NULL, calendarEventUid = NULL, lastSyncedSignature = NULL, " +
            "dirty = CASE WHEN status = 'CANCELLED' THEN 0 ELSE 1 END"
    )
    suspend fun clearCalendarLinks()
}

@Dao
interface DeletedBookingDao {
    @Query("SELECT * FROM deleted_bookings")
    suspend fun getAll(): List<DeletedBookingEntity>

    @Query("SELECT * FROM deleted_bookings WHERE bookingId = :bookingId")
    suspend fun getById(bookingId: Long): DeletedBookingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tombstone: DeletedBookingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tombstones: List<DeletedBookingEntity>)

    @Query("DELETE FROM deleted_bookings WHERE bookingId = :bookingId")
    suspend fun deleteById(bookingId: Long)

    @Query("DELETE FROM deleted_bookings WHERE bookingId IN (:bookingIds)")
    suspend fun deleteByIds(bookingIds: List<Long>)

    @Query("DELETE FROM deleted_bookings")
    suspend fun deleteAll()
}

@Dao
interface ExternalBlockDao {
    @Query("SELECT * FROM external_blocks ORDER BY startEpochDay, id")
    fun observeAll(): Flow<List<ExternalBlockEntity>>

    @Query("SELECT * FROM external_blocks")
    suspend fun getAllOnce(): List<ExternalBlockEntity>

    @Query("SELECT COUNT(*) FROM external_blocks WHERE feedId = :feedId")
    suspend fun countForFeed(feedId: Long): Int

    @Query("SELECT COUNT(*) FROM external_blocks WHERE unitId = :unitId")
    suspend fun countForUnit(unitId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReplace(block: ExternalBlockEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReplaceAll(blocks: List<ExternalBlockEntity>)

    @Query("DELETE FROM external_blocks WHERE feedId = :feedId")
    suspend fun deleteForFeed(feedId: Long)

    @Query("DELETE FROM external_blocks WHERE feedId IS NULL AND sourceKey = :sourceKey")
    suspend fun deleteDeviceBlocksForSourceKey(sourceKey: String)

    @Query("DELETE FROM external_blocks WHERE feedId IS NULL AND sourceKey NOT IN (:sourceKeys)")
    suspend fun deleteDeviceBlocksNotInSourceKeys(sourceKeys: List<String>)

    @Query("DELETE FROM external_blocks WHERE feedId IS NULL")
    suspend fun deleteAllDeviceBlocks()

    @Query("DELETE FROM external_blocks")
    suspend fun deleteAll()
}

@Dao
interface IcalFeedDao {
    @Query("SELECT * FROM ical_feeds ORDER BY id")
    fun observeAll(): Flow<List<IcalFeedEntity>>

    @Query("SELECT * FROM ical_feeds ORDER BY id")
    suspend fun getAll(): List<IcalFeedEntity>

    @Query("SELECT * FROM ical_feeds WHERE id = :id")
    suspend fun getById(id: Long): IcalFeedEntity?

    @Query("SELECT COUNT(*) FROM ical_feeds WHERE unitId = :unitId")
    suspend fun countForUnit(unitId: Long): Int

    @Insert
    suspend fun insert(feed: IcalFeedEntity): Long

    @Insert
    suspend fun insertAll(feeds: List<IcalFeedEntity>)

    @Update
    suspend fun update(feed: IcalFeedEntity)

    @Query("UPDATE ical_feeds SET enabled = :enabled WHERE id = :feedId")
    suspend fun setEnabled(feedId: Long, enabled: Boolean): Int

    @Query(
        "UPDATE ical_feeds SET lastFetchedAt = :fetchedAt, lastError = :lastError, emptyStreak = :emptyStreak " +
            "WHERE id = :id"
    )
    suspend fun updateFeedAfterFetch(id: Long, fetchedAt: Long?, lastError: String?, emptyStreak: Int): Int

    @Query("UPDATE ical_feeds SET lastError = :message, emptyStreak = :emptyStreak WHERE id = :id")
    suspend fun keepBlocksAndRecordEmpty(id: Long, message: String, emptyStreak: Int): Int

    @Query("UPDATE ical_feeds SET lastError = :message WHERE id = :id")
    suspend fun updateFetchError(id: Long, message: String): Int

    @Query("DELETE FROM ical_feeds WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM ical_feeds")
    suspend fun deleteAll()
}
