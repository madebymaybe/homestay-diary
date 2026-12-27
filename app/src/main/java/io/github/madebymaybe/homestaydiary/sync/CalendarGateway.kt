package io.github.madebymaybe.homestaydiary.sync

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.TimeZone

data class CalendarInfo(
    val id: Long,
    val accountName: String,
    val accountType: String,
    val displayName: String,
    val ownerAccount: String,
    val accessLevel: Int,
    val colorArgb: Int,
    /** Number of non-deleted events already in this calendar (used to warn before importing). */
    val eventCount: Int = 0
) {
    val isLocal: Boolean get() = accountType == CalendarContract.ACCOUNT_TYPE_LOCAL
}

data class CreatedCalendar(
    val id: Long,
    val accountName: String,
    val accountType: String,
    val displayName: String,
    val ownerAccount: String = accountName
)

data class CalendarEventRef(val eventId: Long, val eventUid: String?)

data class CalendarEvent(
    val eventId: Long,
    val uid: String?,
    val title: String,
    val description: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    /** Derived from AVAILABILITY: TENTATIVE -> Hold, anything else -> Confirmed. */
    val status: BookingStatus
)

/** Result of re-validating the stored calendar connection against the real calendar row. */
data class CalendarValidation(val valid: Boolean, val reason: String? = null)

/**
 * Thin gateway around CalendarContract so sync logic stays testable and permission-safe.
 * Every method returns null / an invalid [CalendarValidation] instead of throwing on permission
 * or provider errors, and [queryEvents] distinguishes "unreadable" (null) from "zero rows" (empty list).
 */
interface CalendarGateway {
    suspend fun getWritableCalendars(): List<CalendarInfo>
    /** All calendars the user can read, used for read-only device calendar mirroring. */
    suspend fun getReadableCalendars(): List<CalendarInfo>
    suspend fun createCalendar(accountName: String, accountType: String, displayName: String = "Homestay Diary"): CreatedCalendar?
    /** Checks that the calendar row at the stored id still has the stored account, type, name and write access. */
    suspend fun validateCalendar(connection: CalendarConnection): CalendarValidation
    /** Finds an event in this calendar whose machine footer already carries this booking id. */
    suspend fun findEventByBookingId(calendarId: Long, bookingId: Long): CalendarEventRef?
    suspend fun queryEvents(calendarId: Long): List<CalendarEvent>?
    /**
     * Creates or updates this booking's event in one calendar. [existingEventId] is the event to
     * update (from the slot's booking_events link); null inserts a new event. When
     * [shareOnlyDates] is true (privacy slot) the title is `Booked · <room>` and the description
     * carries only the minimal machine footer.
     */
    suspend fun upsertEvent(
        calendarId: Long,
        booking: BookingEntity,
        unitName: String?,
        existingEventId: Long? = null,
        shareOnlyDates: Boolean = false
    ): CalendarEventRef?
    suspend fun deleteEvent(eventId: Long): Boolean
}

class AndroidCalendarGateway(private val resolver: ContentResolver) : CalendarGateway {

    override suspend fun getWritableCalendars(): List<CalendarInfo> = queryCalendars(writableOnly = true, withCounts = true)

    // Counts are included so the connect dialog can warn before importing a non-empty calendar.
    override suspend fun getReadableCalendars(): List<CalendarInfo> = queryCalendars(writableOnly = false, withCounts = true)

    private suspend fun queryCalendars(writableOnly: Boolean, withCounts: Boolean): List<CalendarInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<CalendarInfo>()
        try {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.OWNER_ACCOUNT,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.CALENDAR_COLOR
            )
            val selection = if (writableOnly) "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?" else null
            val selectionArgs = if (writableOnly) arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()) else null
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val accountIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val typeIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val ownerIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.OWNER_ACCOUNT)
                val accessIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    result.add(
                        CalendarInfo(
                            id = id,
                            accountName = cursor.getString(accountIdx) ?: "",
                            accountType = cursor.getString(typeIdx) ?: "",
                            displayName = cursor.getString(nameIdx) ?: "(Unnamed calendar)",
                            ownerAccount = cursor.getString(ownerIdx) ?: "",
                            accessLevel = cursor.getInt(accessIdx),
                            colorArgb = if (cursor.isNull(colorIdx)) DEFAULT_CALENDAR_COLOR else cursor.getInt(colorIdx),
                            eventCount = if (withCounts) countEvents(id) else 0
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        result.sortedWith(compareBy({ it.accountName.lowercase() }, { it.displayName.lowercase() }))
    }

    private fun countEvents(calendarId: Long): Int {
        return try {
            resolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0",
                arrayOf(calendarId.toString()),
                null
            )?.use { it.count } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    override suspend fun createCalendar(accountName: String, accountType: String, displayName: String): CreatedCalendar? =
        withContext(Dispatchers.IO) {
            val name = displayName.trim().ifEmpty { CALENDAR_NAME }.take(MAX_CALENDAR_NAME_LENGTH)
            val first = insertCalendar(accountName, accountType, name)
            if (first != null) return@withContext CreatedCalendar(first, accountName, accountType, name, accountName)
            if (accountType == CalendarContract.ACCOUNT_TYPE_LOCAL) {
                // Some providers expect the conventional "local" account name for local calendars.
                val alternate = if (accountName == "local") CALENDAR_NAME else "local"
                val second = insertCalendar(alternate, accountType, name)
                if (second != null) return@withContext CreatedCalendar(second, alternate, accountType, name, alternate)
            }
            null
        }

    private fun insertCalendar(accountName: String, accountType: String, calendarName: String): Long? {
        return try {
            val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, accountName)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
                .build()
            val values = ContentValues().apply {
                put(CalendarContract.Calendars.ACCOUNT_NAME, accountName)
                put(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
                put(CalendarContract.Calendars.NAME, calendarName)
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, calendarName)
                put(CalendarContract.Calendars.CALENDAR_COLOR, DEFAULT_CALENDAR_COLOR)
                put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
                put(CalendarContract.Calendars.OWNER_ACCOUNT, accountName)
                put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            }
            val inserted = resolver.insert(uri, values) ?: return null
            ContentUris.parseId(inserted).takeIf { it > 0 }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun validateCalendar(connection: CalendarConnection): CalendarValidation = withContext(Dispatchers.IO) {
        if (!connection.isConnected) {
            return@withContext CalendarValidation(false, "Calendar not connected.")
        }
        try {
            val projection = arrayOf(
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.OWNER_ACCOUNT,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
            )
            val cursor = resolver.query(
                ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, connection.calendarId),
                projection,
                null,
                null,
                null
            ) ?: return@withContext CalendarValidation(
                false,
                "The connected calendar could not be read. Check calendar permission in Settings."
            )
            cursor.use { c ->
                if (!c.moveToFirst()) {
                    return@withContext CalendarValidation(
                        false,
                        "The connected calendar was not found on this phone. Please reconnect it in Settings."
                    )
                }
                val accountName = c.getString(c.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)) ?: ""
                val accountType = c.getString(c.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)) ?: ""
                val displayName = c.getString(c.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)) ?: ""
                val ownerAccount = c.getString(c.getColumnIndexOrThrow(CalendarContract.Calendars.OWNER_ACCOUNT)) ?: ""
                val accessLevel = c.getInt(c.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL))

                return@withContext when {
                    accountName != connection.accountName || accountType != connection.accountType ->
                        CalendarValidation(false, "The connected calendar now belongs to a different account. Please reconnect it in Settings.")
                    displayName != connection.displayName ->
                        CalendarValidation(false, "The connected calendar has changed. Please reconnect it in Settings.")
                    connection.ownerAccount.isNotBlank() && ownerAccount.isNotBlank() && ownerAccount != connection.ownerAccount ->
                        CalendarValidation(false, "The connected calendar has a different owner now. Please reconnect it in Settings.")
                    accessLevel < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR ->
                        CalendarValidation(false, "The connected calendar is read-only now. Please connect a writable calendar in Settings.")
                    else -> CalendarValidation(true)
                }
            }
        } catch (_: SecurityException) {
            CalendarValidation(false, "Calendar access is off. Allow calendar permission in Settings, or reconnect the calendar.")
        } catch (_: Exception) {
            CalendarValidation(false, "The connected calendar could not be checked. Please reconnect it in Settings.")
        }
    }

    override suspend fun findEventByBookingId(calendarId: Long, bookingId: Long): CalendarEventRef? =
        withContext(Dispatchers.IO) {
            try {
                resolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    arrayOf(CalendarContract.Events._ID, "uid2445"),
                    "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0 " +
                        "AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
                    arrayOf(calendarId.toString(), "%hd:v1;id=$bookingId;%"),
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val uidIdx = cursor.getColumnIndex("uid2445")
                        CalendarEventRef(
                            eventId = cursor.getLong(0),
                            eventUid = if (uidIdx >= 0 && !cursor.isNull(uidIdx)) cursor.getString(uidIdx) else null
                        )
                    } else {
                        null
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

    override suspend fun queryEvents(calendarId: Long): List<CalendarEvent>? = withContext(Dispatchers.IO) {
        try {
            val projection = arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.ALL_DAY,
                CalendarContract.Events.AVAILABILITY,
                "uid2445",
                CalendarContract.Events.STATUS,
                CalendarContract.Events.DELETED
            )
            // A null cursor means the provider could not be read; that is different from zero rows.
            val cursor = resolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0",
                arrayOf(calendarId.toString()),
                "${CalendarContract.Events.DTSTART} ASC"
            ) ?: return@withContext null

            val events = mutableListOf<CalendarEvent>()
            cursor.use { c ->
                val idIdx = c.getColumnIndexOrThrow(CalendarContract.Events._ID)
                val titleIdx = c.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
                val descIdx = c.getColumnIndexOrThrow(CalendarContract.Events.DESCRIPTION)
                val startIdx = c.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
                val endIdx = c.getColumnIndexOrThrow(CalendarContract.Events.DTEND)
                val allDayIdx = c.getColumnIndexOrThrow(CalendarContract.Events.ALL_DAY)
                val availIdx = c.getColumnIndexOrThrow(CalendarContract.Events.AVAILABILITY)
                val uidIdx = c.getColumnIndex("uid2445")
                val statusIdx = c.getColumnIndexOrThrow(CalendarContract.Events.STATUS)
                while (c.moveToNext()) {
                    if (c.getInt(statusIdx) == EVENTS_STATUS_CANCELED) continue
                    if (c.isNull(startIdx) || c.isNull(endIdx)) continue
                    val startMillis = c.getLong(startIdx)
                    val endMillis = c.getLong(endIdx)
                    val allDay = c.getInt(allDayIdx) != 0
                    val (startDay, endDay) = if (allDay) {
                        CalendarDates.allDayRangeToEpochDays(startMillis, endMillis)
                    } else {
                        CalendarDates.timedMillisToEpochRange(startMillis, endMillis, ZoneId.systemDefault())
                    }
                    val availability = if (c.isNull(availIdx)) 0 else c.getInt(availIdx)
                    events.add(
                        CalendarEvent(
                            eventId = c.getLong(idIdx),
                            uid = if (uidIdx >= 0 && !c.isNull(uidIdx)) c.getString(uidIdx) else null,
                            title = if (c.isNull(titleIdx)) "" else c.getString(titleIdx),
                            description = if (c.isNull(descIdx)) "" else c.getString(descIdx),
                            startEpochDay = startDay,
                            endEpochDay = endDay,
                            status = if (availability == CalendarContract.Events.AVAILABILITY_TENTATIVE) {
                                BookingStatus.TENTATIVE
                            } else {
                                BookingStatus.CONFIRMED
                            }
                        )
                    )
                }
            }
            events
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun upsertEvent(
        calendarId: Long,
        booking: BookingEntity,
        unitName: String?,
        existingEventId: Long?,
        shareOnlyDates: Boolean
    ): CalendarEventRef? = withContext(Dispatchers.IO) {
        val snapshot = BookingSync.snapshotOf(booking)
        try {
            val title = if (shareOnlyDates) {
                BookingSync.privacyTitleFor(booking, unitName)
            } else {
                BookingSync.titleFor(snapshot.guestName, snapshot.status, unitName)
            }
            val description = if (shareOnlyDates) {
                BookingSync.encodePrivateDescription(booking)
            } else {
                BookingSync.encodeDescription(booking)
            }
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, description)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.DTSTART, CalendarDates.epochDayToUtcMillis(snapshot.checkInEpochDay))
                put(CalendarContract.Events.DTEND, CalendarDates.epochDayToUtcMillis(snapshot.checkOutEpochDay))
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                put(CalendarContract.Events.EVENT_END_TIMEZONE, "UTC")
                put(CalendarContract.Events.HAS_ALARM, 0)
                put(
                    CalendarContract.Events.AVAILABILITY,
                    if (snapshot.status == BookingStatus.TENTATIVE) {
                        CalendarContract.Events.AVAILABILITY_TENTATIVE
                    } else {
                        CalendarContract.Events.AVAILABILITY_BUSY
                    }
                )
            }

            if (existingEventId != null) {
                val rows = resolver.update(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingEventId),
                    values,
                    null,
                    null
                )
                if (rows > 0) {
                    return@withContext CalendarEventRef(existingEventId, readUid(existingEventId))
                }
                // The event vanished (for example it was deleted in another calendar app). Insert a fresh one.
            }

            val inserted = resolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return@withContext null
            val newId = ContentUris.parseId(inserted)
            CalendarEventRef(newId, readUid(newId))
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun deleteEvent(eventId: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            resolver.delete(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                null,
                null
            )
            // Deleting an event that is already gone counts as success.
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun readUid(eventId: Long): String? {
        return try {
            resolver.query(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                arrayOf("uid2445"),
                null,
                null,
                null
            )?.use { cursor ->
                val uidIdx = cursor.getColumnIndex("uid2445")
                if (uidIdx >= 0 && cursor.moveToFirst() && !cursor.isNull(uidIdx)) cursor.getString(uidIdx) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val CALENDAR_NAME = "Homestay Diary"
        const val MAX_CALENDAR_NAME_LENGTH = 60
        const val DEFAULT_CALENDAR_COLOR = 0xFF00796B.toInt()
        private const val EVENTS_STATUS_CANCELED = 2
    }
}
