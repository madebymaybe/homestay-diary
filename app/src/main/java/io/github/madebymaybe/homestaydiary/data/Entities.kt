package io.github.madebymaybe.homestaydiary.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus

@Entity(tableName = "units")
data class UnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val capacity: Int = 2,
    val sortOrder: Int = 0,
    val isActive: Boolean = true
)

@Entity(
    tableName = "bookings",
    indices = [Index("unitId"), Index("checkInEpochDay"), Index("calendarEventId")]
)
data class BookingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** null means the Whole Villa. */
    val unitId: Long? = null,
    val guestName: String = "",
    val phone: String = "",
    val checkInEpochDay: Long,
    /** Exclusive end date. */
    val checkOutEpochDay: Long,
    val adults: Int = 1,
    val children: Int = 0,
    val totalAmount: Long = 0,
    val advanceAmount: Long = 0,
    val source: BookingSource = BookingSource.OTHER,
    val status: BookingStatus = BookingStatus.CONFIRMED,
    val notes: String = "",
    val calendarEventId: Long? = null,
    val calendarEventUid: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val dirty: Boolean = true,
    val lastSyncedSignature: String? = null
)

/**
 * Per-slot event link: one row per booking and calendar slot. The slot's syncedSignature records
 * which revision of the booking is present in that particular calendar.
 */
@Entity(
    tableName = "booking_events",
    primaryKeys = ["bookingId", "slotKey"],
    indices = [Index("calendarId"), Index("eventId"), Index("slotKey")]
)
data class BookingEventEntity(
    val bookingId: Long,
    val slotKey: String,
    val calendarId: Long,
    val eventId: Long,
    val eventUid: String? = null,
    val syncedSignature: String? = null
)

/**
 * An event that must still be deleted from a particular calendar after its booking was deleted
 * (or removed by a backup restore). Rows are removed once the event is confirmed deleted; when a
 * booking has no rows left, its [DeletedBookingEntity] marker is pruned too.
 */
@Entity(
    tableName = "deleted_booking_events",
    primaryKeys = ["bookingId", "calendarId"],
    indices = [Index("eventId"), Index("calendarId")]
)
data class DeletedBookingEventEntity(
    val bookingId: Long,
    val calendarId: Long,
    val eventId: Long,
    val eventUid: String? = null,
    val deletedAt: Long
)

/**
 * "This booking id was deleted" marker (one per deleted booking). The actual per-calendar events
 * still to delete live in [DeletedBookingEventEntity]. Legacy single-event columns are kept only
 * for the one-time v2 -> v3 link migration.
 */
@Entity(tableName = "deleted_bookings")
data class DeletedBookingEntity(
    @PrimaryKey val bookingId: Long,
    val calendarEventId: Long? = null,
    val calendarEventUid: String? = null,
    val deletedAt: Long,
    /**
     * Calendar the event belonged to when known. null means "deleted while disconnected / unknown",
     * in which case the tombstone is kept until a sync actually finds and deletes the event.
     */
    val calendarId: Long? = null
)

@Entity(
    tableName = "external_blocks",
    indices = [
        Index("feedId"),
        Index(value = ["feedId", "uid"], unique = true),
        Index("unitId"),
        Index("startEpochDay"),
        Index("sourceKey")
    ]
)
data class ExternalBlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** null for blocks mirrored from device calendars. */
    val feedId: Long? = null,
    val sourceLabel: String,
    /** null means the Whole Villa. */
    val unitId: Long? = null,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val uid: String,
    val summary: String = "",
    /**
     * For device-calendar mirrors this is "calendar:<calendarId>", so two calendars with the same
     * display name never overwrite each other's blocks. null for iCal feed blocks.
     */
    val sourceKey: String? = null
)

@Entity(tableName = "ical_feeds", indices = [Index("unitId")])
data class IcalFeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val url: String,
    /** null means Whole Villa. */
    val unitId: Long? = null,
    val enabled: Boolean = true,
    val lastFetchedAt: Long? = null,
    val lastError: String? = null,
    /**
     * Counts consecutive valid fetches that returned zero events. The first empty result keeps
     * existing blocks; only the second one in a row removes them.
     */
    val emptyStreak: Int = 0
)
